/*
 *  Copyright (c) 2026 Fraunhofer-Gesellschaft zur Foerderung der angewandten Forschung e.V. (represented by Fraunhofer ISST)
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 *
 *  Contributors:
 *       Fraunhofer ISST - initial API and implementation
 *
 */

package de.fraunhofer.isst.edc.extension.oid4vp;

import de.eecc.oid4vc.oid4vp.Constants;
import de.eecc.oid4vc.oid4vp.DcqlQuery;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialFormat;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialSubject;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.RevocationServiceRegistry;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredential;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.CredentialUsage;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.query.Criterion;
import org.eclipse.edc.spi.query.QuerySpec;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus.ERROR;
import static org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus.EXPIRED;
import static org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus.NOT_YET_VALID;
import static org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus.REVOKED;
import static org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus.SUSPENDED;

/**
 * Finds holder credentials that satisfy a DCQL credential query.
 *
 * <p>A claim path {@code ["id"]} is the W3C credential id. {@code ["credentialSubject", "id"]} is the subject id.
 * {@code type_values} is an OR of alternatives, and each alternative is an AND of type strings. At most
 * {@link #RESULT_LIMIT} matches are returned, lowest credential id first.
 */
public class DcqlCredentialSelector {

    private static final int RESULT_LIMIT = 100;

    private static final String SUPERSEDED_BY = "supersededBy";

    private final CredentialStore credentialStore;
    private final RevocationServiceRegistry revocationServiceRegistry;
    private final Clock clock;
    private final Monitor monitor;

    public DcqlCredentialSelector(CredentialStore credentialStore, RevocationServiceRegistry revocationServiceRegistry, Clock clock, Monitor monitor) {
        this.credentialStore = credentialStore;
        this.revocationServiceRegistry = revocationServiceRegistry;
        this.clock = clock;
        this.monitor = monitor;
    }

    /**
     * Holder credentials that satisfy {@code query}, lowest id first.
     */
    public List<VerifiableCredentialResource> findMatching(String participantContextId, DcqlQuery.CredentialQuery query) {
        var criteria = query.toMatchCriteria();
        monitor.info("Credential query " + criteria.credentialQueryId() + " types " + criteria.typeValues());
        return load(participantContextId).stream()
                .filter(resource -> matches(query, resource))
                .sorted(Comparator.comparing(VerifiableCredentialResource::getId))
                .limit(RESULT_LIMIT)
                .toList();
    }

    private Collection<VerifiableCredentialResource> load(String participantContextId) {
        var query = QuerySpec.Builder.newInstance()
                .filter(new Criterion("participantContextId", "=", participantContextId))
                .filter(new Criterion("usage", "=", CredentialUsage.Holder.toString()))
                .filter(new Criterion("state", "!=", REVOKED.code()))
                .filter(new Criterion("state", "!=", EXPIRED.code()))
                .filter(new Criterion("state", "!=", SUSPENDED.code()))
                .filter(new Criterion("state", "!=", ERROR.code()))
                .filter(new Criterion("state", "!=", NOT_YET_VALID.code()))
                .limit(Integer.MAX_VALUE)
                .build();
        var stored = credentialStore.query(query);
        if (stored.failed()) {
            throw new Oid4VpPresentationException(500, "Credential store query failed: " + stored.getFailureDetail());
        }
        return stored.getContent();
    }

    private boolean matches(DcqlQuery.CredentialQuery query, VerifiableCredentialResource resource) {
        var container = resource.getVerifiableCredential();
        if (container == null || container.credential() == null) {
            return false;
        }
        if (!usable(resource)) {
            return false;
        }
        var criteria = query.toMatchCriteria();
        if (!formatMatches(criteria.format(), container.format())) {
            return false;
        }
        var credential = container.credential();
        if (!typesMatch(criteria.typeValues(), credential.getType())) {
            return false;
        }
        if (!anyMatch(criteria.subjectIds(), subjectIds(credential))) {
            return false;
        }
        if (!containsExpected(criteria.issuers(), issuerId(credential))) {
            return false;
        }
        if (!containsExpected(criteria.credentialIds(), credential.getId())) {
            return false;
        }
        if (query.claims() == null) {
            return true;
        }
        for (var claim : query.claims()) {
            if (claim.values() == null || claim.values().isEmpty()) {
                continue;
            }
            if (claim.isSubjectIdPath() || claim.isIssuerPath() || claim.isCredentialIdPath()) {
                continue;
            }
            if (!valueMatches(resolve(credential, claim.path()), claim.values())) {
                return false;
            }
        }
        return true;
    }

    private boolean usable(VerifiableCredentialResource resource) {
        if (resource.getMetadata() != null && resource.getMetadata().containsKey(SUPERSEDED_BY)) {
            return false;
        }
        var status = resource.getStateAsEnum();
        if (status == REVOKED || status == EXPIRED || status == SUSPENDED || status == ERROR || status == NOT_YET_VALID) {
            return false;
        }
        var credential = resource.getVerifiableCredential().credential();
        var now = clock.instant();
        if (isAfter(credential.getIssuanceDate(), now) || isAfter(credential.getValidFrom(), now)) {
            monitor.debug("Credential '%s' is not yet valid.".formatted(credential.getId()));
            return false;
        }
        if (isBefore(credential.getExpirationDate(), now) || isBefore(credential.getValidUntil(), now)) {
            monitor.debug("Credential '%s' is expired.".formatted(credential.getId()));
            return false;
        }
        var credentialStatus = credential.getCredentialStatus();
        if (credentialStatus != null && !credentialStatus.isEmpty()) {
            var revocation = revocationServiceRegistry.checkValidity(credential);
            if (revocation.failed()) {
                monitor.warning("Credential '%s' is not valid: %s".formatted(credential.getId(), revocation.getFailureDetail()));
                return false;
            }
        }
        return true;
    }

    private static boolean formatMatches(String requested, CredentialFormat actual) {
        if (requested == null || actual == null) {
            return false;
        }
        return switch (requested) {
            case Constants.VP_FORMAT_JWT_VC_JSON -> actual == CredentialFormat.VC1_0_JWT;
            case Constants.VP_FORMAT_LDP_VC -> actual == CredentialFormat.VC1_0_LD;
            default -> false;
        };
    }

    private static boolean typesMatch(List<List<String>> typeValues, List<String> credentialTypes) {
        if (typeValues == null || typeValues.isEmpty()) {
            return true;
        }
        var types = credentialTypes == null ? List.<String>of() : credentialTypes;
        return typeValues.stream().anyMatch(types::containsAll);
    }

    private static boolean anyMatch(List<String> expected, List<String> actual) {
        if (expected == null || expected.isEmpty()) {
            return true;
        }
        if (actual == null || actual.isEmpty()) {
            return false;
        }
        return expected.stream().anyMatch(actual::contains);
    }

    private static boolean containsExpected(List<String> expected, String actual) {
        if (expected == null || expected.isEmpty()) {
            return true;
        }
        return actual != null && expected.contains(actual);
    }

    private static List<String> subjectIds(VerifiableCredential credential) {
        if (credential.getCredentialSubject() == null) {
            return List.of();
        }
        return credential.getCredentialSubject().stream()
                .map(CredentialSubject::getId)
                .filter(id -> id != null && !id.isBlank())
                .toList();
    }

    private static String issuerId(VerifiableCredential credential) {
        return credential.getIssuer() == null ? null : credential.getIssuer().id();
    }

    private static Object resolve(VerifiableCredential credential, List<Object> path) {
        Object current = credential;
        if (path == null) {
            return null;
        }
        for (var segment : path) {
            current = step(current, segment);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private static Object step(Object current, Object segment) {
        var name = String.valueOf(segment);
        if (current instanceof VerifiableCredential credential) {
            return switch (name) {
                case "id" -> credential.getId();
                case "issuer", "iss" -> issuerId(credential);
                case "type" -> credential.getType();
                case "credentialSubject" -> credential.getCredentialSubject();
                default -> null;
            };
        }
        if (current instanceof List<?> list) {
            if (isIndex(name)) {
                var index = Integer.parseInt(name);
                return index >= 0 && index < list.size() ? list.get(index) : null;
            }
            for (var item : list) {
                var value = step(item, segment);
                if (value != null) {
                    return value;
                }
            }
            return null;
        }
        if (current instanceof CredentialSubject subject) {
            if ("id".equals(name)) {
                return subject.getId();
            }
            var claims = subject.getClaims();
            return claims == null ? null : claims.get(name);
        }
        if (current instanceof Map<?, ?> map) {
            return map.get(name);
        }
        return null;
    }

    private static boolean valueMatches(Object actual, List<String> expected) {
        if (actual == null) {
            return false;
        }
        if (actual instanceof Collection<?> values) {
            return values.stream().anyMatch(value -> valueMatches(value, expected));
        }
        var text = String.valueOf(actual);
        return expected.stream().anyMatch(text::equals);
    }

    private static boolean isIndex(String segment) {
        return !segment.isEmpty() && segment.chars().allMatch(Character::isDigit);
    }

    private static boolean isAfter(Instant instant, Instant now) {
        return instant != null && instant.isAfter(now);
    }

    private static boolean isBefore(Instant instant, Instant now) {
        return instant != null && instant.isBefore(now);
    }
}
