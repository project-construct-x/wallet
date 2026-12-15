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

import org.construct_x.wallet.extension.adminui.facade.RevocationCheck.Outcome;
import org.construct_x.wallet.extension.adminui.facade.Views.CredentialView;
import org.eclipse.edc.iam.verifiablecredentials.spi.RevocationListService;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialFormat;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialStatus;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialSubject;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.Issuer;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredential;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredentialContainer;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RevocationCheckTest {

    private static final String LIST_URL = "https://issuer.example/statuslist/1";
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC);
    private final RevocationListService bitstring = mock();

    private RevocationCheck check() {
        return new RevocationCheck(() -> Map.of("BitstringStatusListEntry", bitstring), clock, null);
    }

    @Test
    void noStatusEntry_notRevocable_noServiceCalled() {
        var calls = new AtomicInteger();
        var check = new RevocationCheck(() -> {
            calls.incrementAndGet();
            return Map.of();
        }, clock, null);

        var result = check.check(view(null));

        assertThat(result.outcome()).isEqualTo(Outcome.NOT_REVOCABLE);
        assertThat(calls).hasValue(0);
    }

    @Test
    void bitNotSet_valid() {
        when(bitstring.getStatusPurpose(any())).thenReturn(Result.success(null));

        var result = check().check(view(status("BitstringStatusListEntry", "revocation")));

        assertThat(result.outcome()).isEqualTo(Outcome.VALID);
        assertThat(result.statusLists()).containsExactly(LIST_URL);
        assertThat(result.checkedAt()).isEqualTo(clock.instant());
    }

    @Test
    void revocationBitSet_revoked() {
        when(bitstring.getStatusPurpose(any())).thenReturn(Result.success("revocation"));

        assertThat(check().check(view(status("BitstringStatusListEntry", "revocation"))).outcome()).isEqualTo(Outcome.REVOKED);
    }

    @Test
    void suspensionBitSet_suspended() {
        when(bitstring.getStatusPurpose(any())).thenReturn(Result.success("suspension"));

        assertThat(check().check(view(status("BitstringStatusListEntry", "suspension"))).outcome()).isEqualTo(Outcome.SUSPENDED);
    }

    @Test
    void downloadFails_failedWithDetail() {
        when(bitstring.getStatusPurpose(any())).thenReturn(Result.failure("connection refused"));

        var result = check().check(view(status("BitstringStatusListEntry", "revocation")));

        assertThat(result.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(result.detail()).contains("connection refused");
    }

    @Test
    void jwtFailure_getsContentTypeHint_otherFailuresDoNot() {
        var check = new RevocationCheck(() -> Map.of("BitstringStatusListEntry", bitstring), clock, "Set the mimetype.");
        var credential = view(status("BitstringStatusListEntry", "revocation"));

        when(bitstring.getStatusPurpose(any())).thenThrow(new IllegalArgumentException("Validation of status list credential JWT failed."));
        assertThat(check.check(credential).detail()).endsWith("JWT failed. Set the mimetype.");

        doReturn(Result.failure("connection refused")).when(bitstring).getStatusPurpose(any());
        assertThat(check.check(credential).detail()).isEqualTo("connection refused");
    }

    @Test
    void serviceThrows_failed() {
        when(bitstring.getStatusPurpose(any())).thenThrow(new IllegalStateException("bad list"));

        var result = check().check(view(status("BitstringStatusListEntry", "revocation")));

        assertThat(result.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(result.detail()).isEqualTo("bad list");
    }

    @Test
    void unknownStatusType_failed() {
        var result = check().check(view(status("SomeOtherStatusEntry", "revocation")));

        assertThat(result.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(result.detail()).contains("SomeOtherStatusEntry");
    }

    @Test
    void freshServicesOnEveryCheck() {
        var calls = new AtomicInteger();
        when(bitstring.getStatusPurpose(any())).thenReturn(Result.success(null));
        var check = new RevocationCheck(() -> {
            calls.incrementAndGet();
            return Map.of("BitstringStatusListEntry", bitstring);
        }, clock, null);
        var view = view(status("BitstringStatusListEntry", "revocation"));

        check.check(view);
        check.check(view);

        assertThat(calls).hasValue(2);
    }

    private static CredentialStatus status(String type, String purpose) {
        return new CredentialStatus("https://issuer.example/statuslist/1#7", type,
                Map.of("statusPurpose", purpose, "statusListIndex", "7", "statusListCredential", LIST_URL));
    }

    private static CredentialView view(CredentialStatus status) {
        var builder = VerifiableCredential.Builder.newInstance()
                .type("VerifiableCredential")
                .issuer(new Issuer("did:web:issuer"))
                .issuanceDate(Instant.parse("2026-01-01T00:00:00Z"))
                .credentialSubject(CredentialSubject.Builder.newInstance().id("did:web:holder").claim("k", "v").build());
        if (status != null) {
            builder.credentialStatus(status);
        }
        var resource = VerifiableCredentialResource.Builder.newHolder()
                .id("cred-1")
                .issuerId("did:web:issuer")
                .holderId("did:web:holder")
                .participantContextId("holder")
                .credential(new VerifiableCredentialContainer("raw", CredentialFormat.VC1_0_JWT, builder.build()))
                .build();
        return new CredentialView(resource);
    }
}
