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

package org.construct_x.wallet.extension.adminui.facade;

import org.construct_x.wallet.extension.adminui.facade.Views.CredentialView;
import org.eclipse.edc.iam.verifiablecredentials.spi.RevocationListService;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Asks the issuer whether it has revoked or suspended a held credential, by downloading the status list credential
 * named in the credential's status entry and reading the credential's bit.
 * <p>
 * EDC's {@code RevocationServiceRegistry} (used by the credential watchdog) keeps status lists for
 * {@code edc.iam.credential.revocation.cache.validity} (default 15 minutes), so a fresh revocation would show late.
 * This check therefore asks the supplier for new {@link RevocationListService} instances on every call: same EDC
 * code (download, signature check for JWT status lists, bit decoding), but with an empty cache. The result is only
 * shown; the credential store is not changed (the watchdog does that on its own schedule).
 */
public class RevocationCheck {

    private final Supplier<Map<String, RevocationListService>> services;
    private final Clock clock;
    private final String jwtFailureHint;

    /**
     * Creates a check that reads status lists with fresh revocation services on every call.
     *
     * @param services       creates fresh revocation list services, keyed by status entry type
     *                       ({@code BitstringStatusListEntry}, {@code StatusList2021Entry})
     * @param jwtFailureHint appended when EDC could not read the status list as JWT, or null
     */
    public RevocationCheck(Supplier<Map<String, RevocationListService>> services, Clock clock, String jwtFailureHint) {
        this.services = services;
        this.clock = clock;
        this.jwtFailureHint = jwtFailureHint;
    }

    public Result check(CredentialView view) {
        var now = clock.instant();
        var entries = view.statusEntries();
        if (entries.isEmpty()) {
            return new Result(Outcome.NOT_REVOCABLE, "Das Credential hat keinen Status-Eintrag; der Issuer kann es nicht widerrufen.", List.of(), now);
        }
        var urls = entries.stream()
                .map(s -> Views.CredentialView.property(s, "statusListCredential"))
                .filter(Objects::nonNull).map(String::valueOf).distinct().toList();
        var credential = view.resource().getVerifiableCredential().credential();
        var available = services.get();
        var purposes = new LinkedHashSet<String>();
        // Like EDC's RevocationServiceRegistryImpl: one service per status entry type, each asked about the credential.
        for (var type : entries.stream().map(CredentialStatus::type).distinct().toList()) {
            var service = available.get(type);
            if (service == null) {
                return new Result(Outcome.FAILED, "Status-Typ %s wird nicht unterstützt.".formatted(type), urls, now);
            }
            try {
                var result = service.getStatusPurpose(credential);
                if (result.failed()) {
                    return new Result(Outcome.FAILED, withHint(result.getFailureDetail()), urls, now);
                }
                if (result.getContent() != null) {
                    Arrays.stream(result.getContent().split(",")).map(String::trim).filter(p -> !p.isEmpty()).forEach(purposes::add);
                }
            } catch (RuntimeException e) {
                return new Result(Outcome.FAILED, withHint(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()), urls, now);
            }
        }
        if (purposes.stream().anyMatch("revocation"::equalsIgnoreCase)) {
            return new Result(Outcome.REVOKED, null, urls, now);
        }
        if (purposes.stream().anyMatch("suspension"::equalsIgnoreCase)) {
            return new Result(Outcome.SUSPENDED, null, urls, now);
        }
        if (!purposes.isEmpty()) {
            return new Result(Outcome.FLAGGED, "Gesetzter Status: " + String.join(", ", purposes), urls, now);
        }
        return new Result(Outcome.VALID, null, urls, now);
    }

    private String withHint(String detail) {
        return jwtFailureHint != null && detail != null && detail.contains("JWT") ? detail + " " + jwtFailureHint : detail;
    }

    public enum Outcome {
        /** No status bit set at the issuer. */
        VALID,
        REVOKED,
        SUSPENDED,
        /** A status bit with another purpose is set. */
        FLAGGED,
        NOT_REVOCABLE,
        /** Status list could not be fetched or read. */
        FAILED
    }

    /**
     * Outcome of one revocation check.
     *
     * @param statusLists URLs of the status list credentials that were asked
     */
    public record Result(Outcome outcome, String detail, List<String> statusLists, Instant checkedAt) {
        public String outcomeName() {
            return outcome.name();
        }
    }
}
