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
import org.eclipse.edc.iam.verifiablecredentials.spi.model.Issuer;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.RevocationServiceRegistry;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredential;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredentialContainer;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.edc.spi.result.StoreResult.success;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DcqlCredentialSelectorTest {

    private static final String PARTICIPANT = "participant";
    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

    private CredentialStore store;
    private RevocationServiceRegistry revocation;
    private DcqlCredentialSelector selector;

    @BeforeEach
    void setUp() {
        store = mock(CredentialStore.class);
        revocation = mock(RevocationServiceRegistry.class);
        when(revocation.checkValidity(any())).thenReturn(Result.success());
        selector = new DcqlCredentialSelector(store, revocation, Clock.fixed(NOW, ZoneOffset.UTC), mock(Monitor.class));
    }

    @Test
    void matchesTypeIssuerSubjectAndClaim() {
        var matching = credential("cred-1", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of("licenseValue", "4012345"));
        var otherType = credential("cred-2", "did:web:holder", "did:web:issuer", "OtherCredential", Map.of("licenseValue", "4012345"));
        when(store.query(any())).thenReturn(success(List.of(otherType, matching)));

        var selected = selector.findMatching(PARTICIPANT, query(List.of(List.of("VerifiableCredential", "MembershipCredential")),
                List.of(DcqlQuery.subjectClaim("subject", List.of("id"), List.of("did:web:holder")),
                        new DcqlQuery.ClaimsQuery("licenseValue", List.of("credentialSubject", "licenseValue"), List.of("4012345")))));

        assertThat(selected).containsExactly(matching);
    }

    @Test
    void credentialIdClaimKeepsOnlyThatCredential() {
        var named = credential("cred-1", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        var other = credential("cred-2", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        when(store.query(any())).thenReturn(success(List.of(named, other)));

        var selected = selector.findMatching(PARTICIPANT, query(List.of(List.of("MembershipCredential")),
                List.of(new DcqlQuery.ClaimsQuery("credentialId", List.of("id"), List.of("https://example.com/cred-1")))));

        assertThat(selected).containsExactly(named);
    }

    @Test
    void subjectIdClaimDoesNotFilterByCredentialId() {
        var named = credential("cred-1", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        var other = credential("cred-2", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        when(store.query(any())).thenReturn(success(List.of(other, named)));

        var selected = selector.findMatching(PARTICIPANT, query(List.of(List.of("MembershipCredential")),
                List.of(new DcqlQuery.ClaimsQuery("subject", List.of("credentialSubject", "id"), List.of("did:web:holder")))));

        assertThat(selected).containsExactly(named, other);
    }

    @Test
    void typeValuesAreAlternatives() {
        var prefix = credential("cred-b", "did:web:holder", "did:web:issuer", "PrefixCredential", Map.of());
        when(store.query(any())).thenReturn(success(List.of(prefix)));

        var selected = selector.findMatching(PARTICIPANT, query(List.of(
                List.of("VerifiableCredential", "MembershipCredential"),
                List.of("VerifiableCredential", "PrefixCredential")), List.of()));

        assertThat(selected).containsExactly(prefix);
    }

    @Test
    void skipsSupersededAndExpiredCredentials() {
        var superseded = credential("cred-old", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        superseded.getMetadata().put("supersededBy", "cred-new");
        var expired = credential("cred-expired", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of(),
                NOW.minusSeconds(10));
        when(store.query(any())).thenReturn(success(List.of(superseded, expired)));

        var selected = selector.findMatching(PARTICIPANT, query(List.of(List.of("MembershipCredential")), List.of()));

        assertThat(selected).isEmpty();
    }

    @Test
    void returnsTheLowestIdFirstWhenSeveralMatch() {
        var later = credential("cred-2", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        var earlier = credential("cred-1", "did:web:holder", "did:web:issuer", "MembershipCredential", Map.of());
        when(store.query(any())).thenReturn(success(List.of(later, earlier)));

        var selected = selector.findMatching(PARTICIPANT, query(List.of(List.of("MembershipCredential")), List.of()));

        assertThat(selected).containsExactly(earlier, later);
    }

    private static DcqlQuery.CredentialQuery query(List<List<String>> typeValues, List<DcqlQuery.ClaimsQuery> claims) {
        return new DcqlQuery.CredentialQuery("membership", Constants.VP_FORMAT_JWT_VC_JSON,
                Map.of("type_values", typeValues), claims, true);
    }

    private static VerifiableCredentialResource credential(String id, String subjectId, String issuerId, String type, Map<String, Object> claims) {
        return credential(id, subjectId, issuerId, type, claims, NOW.plusSeconds(3600));
    }

    private static VerifiableCredentialResource credential(String id, String subjectId, String issuerId, String type,
                                                           Map<String, Object> claims, Instant expiration) {
        var verifiableCredential = VerifiableCredential.Builder.newInstance()
                .id("https://example.com/" + id)
                .types(List.of("VerifiableCredential", type))
                .issuer(new Issuer(issuerId))
                .issuanceDate(NOW.minusSeconds(60))
                .expirationDate(expiration)
                .credentialSubject(CredentialSubject.Builder.newInstance().id(subjectId).claims(claims.isEmpty() ? Map.of("present", true) : claims).build())
                .build();
        return VerifiableCredentialResource.Builder.newHolder()
                .id(id)
                .participantContextId(PARTICIPANT)
                .holderId(subjectId)
                .issuerId(issuerId)
                .state(VcStatus.ISSUED)
                .credential(new VerifiableCredentialContainer("raw-jwt", CredentialFormat.VC1_0_JWT, verifiableCredential))
                .build();
    }
}
