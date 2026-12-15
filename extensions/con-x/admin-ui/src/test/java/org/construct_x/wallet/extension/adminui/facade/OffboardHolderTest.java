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

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialFormat;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialStatus;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialSubject;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.Issuer;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredential;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredentialContainer;
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.issuerservice.spi.credentials.CredentialStatusService;
import org.eclipse.edc.issuerservice.spi.holder.HolderService;
import org.eclipse.edc.issuerservice.spi.holder.model.Holder;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionValidatorRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationSourceFactoryRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.credentialdefinition.CredentialDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.model.IssuanceProcess;
import org.eclipse.edc.issuerservice.spi.issuance.process.IssuanceProcessService;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.spi.result.ServiceResult;
import org.eclipse.edc.spi.result.StoreResult;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OffboardHolderTest {

    private static final String DID = "did:web:consumer-wallet:user:consumer";

    private final IdentityHubParticipantContextService participants = mock();
    private final HolderService holders = mock();
    private final CredentialStatusService statusService = mock();
    private final IssuanceProcessService processes = mock();
    private final CredentialStore credentialStore = mock();
    private final IssuerFacade facade = new IssuerFacade(participants, holders, mock(AttestationDefinitionService.class),
            mock(AttestationDefinitionValidatorRegistry.class), mock(AttestationSourceFactoryRegistry.class), mock(CredentialDefinitionService.class),
            processes, statusService, credentialStore, mock(TransactionContext.class), new ObjectMapper());

    @BeforeEach
    void setUp() {
        when(participants.getParticipantContext(anyString())).thenReturn(ServiceResult.success(mock(IdentityHubParticipantContext.class)));
        when(holders.findById("h1")).thenReturn(ServiceResult.success(
                Holder.Builder.newInstance().participantContextId("issuer").holderId("h1").did(DID).build()));
        when(holders.deleteHolder("h1")).thenReturn(ServiceResult.success());
        when(statusService.revokeCredential(anyString())).thenReturn(ServiceResult.success());
    }

    @Test
    void revokesRevocable_countsAlreadyRevokedAndNotRevocable() {
        issued(credential("c1", true, VcStatus.ISSUED), credential("c2", true, VcStatus.REVOKED), credential("c3", false, VcStatus.ISSUED));
        delivered(2);

        var result = facade.offboardHolder("issuer", "h1");

        assertThat(result).isEqualTo(new IssuerFacade.OffboardResult(1, 1, 1, 3, 2));
        verify(statusService).revokeCredential("c1");
        verify(statusService, never()).revokeCredential("c2");
        verify(statusService, never()).revokeCredential("c3");
        verify(holders).deleteHolder("h1");
        verify(processes).search(argThat(q -> hasFilter(q, "holderId", "h1") && hasFilter(q, "participantContextId", "issuer")));
    }

    @Test
    void deliveredProcessesButNoCredentialUnderDid_changesNothing() {
        issued();
        delivered(1);

        assertThatThrownBy(() -> facade.offboardHolder("issuer", "h1"))
                .isInstanceOf(UiException.class).hasMessageContaining("Nichts geändert").hasMessageContaining(DID);
        verify(holders, never()).deleteHolder(anyString());
        verify(statusService, never()).revokeCredential(anyString());
    }

    @Test
    void nothingIssued_deletesHolder() {
        issued();
        delivered(0);

        assertThat(facade.offboardHolder("issuer", "h1")).isEqualTo(new IssuerFacade.OffboardResult(0, 0, 0, 0, 0));
        verify(holders).deleteHolder("h1");
    }

    private void issued(VerifiableCredentialResource... resources) {
        when(credentialStore.query(any())).thenReturn(StoreResult.success(List.of(resources)));
    }

    private void delivered(int count) {
        var list = new ArrayList<IssuanceProcess>();
        for (var i = 0; i < count; i++) {
            list.add(process("DELIVERED"));
        }
        list.add(process("ERRORED"));
        when(processes.search(any())).thenReturn(ServiceResult.success(list));
    }

    private static IssuanceProcess process(String state) {
        var process = mock(IssuanceProcess.class);
        when(process.stateAsString()).thenReturn(state);
        return process;
    }

    private static boolean hasFilter(QuerySpec query, String field, String value) {
        return query.getFilterExpression().stream().anyMatch(c -> field.equals(c.getOperandLeft()) && value.equals(c.getOperandRight()));
    }

    private static VerifiableCredentialResource credential(String id, boolean revocable, VcStatus state) {
        var builder = VerifiableCredential.Builder.newInstance()
                .id(id)
                .type("VerifiableCredential")
                .issuer(new Issuer("did:web:issuer"))
                .issuanceDate(Instant.parse("2026-01-01T00:00:00Z"))
                .credentialSubject(CredentialSubject.Builder.newInstance().id(DID).claim("k", "v").build());
        if (revocable) {
            builder.credentialStatus(new CredentialStatus("https://issuer.example/statuslist/1#7", "BitstringStatusListEntry",
                    Map.of("statusPurpose", "revocation", "statusListIndex", "7", "statusListCredential", "https://issuer.example/statuslist/1")));
        }
        return VerifiableCredentialResource.Builder.newIssuanceTracker()
                .id(id)
                .issuerId("did:web:issuer")
                .holderId(DID)
                .participantContextId("issuer")
                .state(state)
                .credential(new VerifiableCredentialContainer("raw", CredentialFormat.VC1_0_JWT, builder.build()))
                .build();
    }
}
