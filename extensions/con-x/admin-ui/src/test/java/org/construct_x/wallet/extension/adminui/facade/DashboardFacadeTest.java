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
import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.eclipse.edc.identityhub.spi.credential.request.store.HolderCredentialRequestStore;
import org.eclipse.edc.identityhub.spi.did.DidDocumentService;
import org.eclipse.edc.identityhub.spi.keypair.KeyPairService;
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.CredentialRequestManager;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.issuerservice.spi.credentials.CredentialStatusService;
import org.eclipse.edc.issuerservice.spi.holder.HolderService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionValidatorRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationSourceFactoryRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.credentialdefinition.CredentialDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.model.AttestationDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.CredentialDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.IssuanceProcess;
import org.eclipse.edc.issuerservice.spi.issuance.model.MappingDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.process.IssuanceProcessService;
import org.eclipse.edc.participantcontext.spi.types.ParticipantContextState;
import org.eclipse.edc.spi.result.ServiceResult;
import org.eclipse.edc.spi.result.StoreResult;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DashboardFacadeTest {

    private static final List<String> ADMIN_SCOPES = List.of("identity-api:admin", "issuer-admin-api:admin");

    private final IdentityHubParticipantContextService participants = mock();
    private final DidDocumentService dids = mock();
    private final KeyPairService keys = mock();
    private final CredentialStore credentialStore = mock();
    private final AttestationDefinitionService attestations = mock();
    private final CredentialDefinitionService definitions = mock();
    private final IssuanceProcessService processes = mock();
    private final HolderFacade holderFacade = new HolderFacade(participants, dids, keys, credentialStore,
            mock(CredentialRequestManager.class), mock(HolderCredentialRequestStore.class), mock(), UiTestFixtures.config());
    private final IssuerFacade issuerFacade = new IssuerFacade(participants, mock(HolderService.class), attestations,
            mock(AttestationDefinitionValidatorRegistry.class), mock(AttestationSourceFactoryRegistry.class), definitions,
            processes, mock(CredentialStatusService.class), credentialStore, mock(TransactionContext.class), new ObjectMapper());
    private final DashboardFacade dashboard = new DashboardFacade(holderFacade, issuerFacade,
            Clock.fixed(Instant.parse("2026-12-14T10:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        // mocks are built before stubbing: Mockito does not allow stubbing inside another when(...)
        var contexts = List.of(participant("super-user", ADMIN_SCOPES), participant("alice", List.of()), participant("bob", List.of()));
        var processList = List.of(process("p-alice", "alice", "ERRORED"), process("p-bob", "bob", "DELIVERED"),
                process("p-super", "super-user", "ERRORED"));
        when(participants.query(any())).thenReturn(ServiceResult.success(contexts));
        when(dids.queryDocuments(any())).thenReturn(ServiceResult.success(List.of()));
        when(keys.query(any())).thenReturn(ServiceResult.success(List.of()));
        when(credentialStore.query(any())).thenReturn(StoreResult.success(List.of()));
        when(processes.search(any())).thenReturn(ServiceResult.success(processList));
        when(definitions.queryCredentialDefinitions(any())).thenReturn(ServiceResult.success(List.of(
                definition("def-bob", "bob", "att-bob"), definition("def-alice", "alice", "att-missing"), definition("def-super", "super-user", "x"))));
        when(attestations.queryAttestations(any())).thenReturn(ServiceResult.success(List.of(
                AttestationDefinition.Builder.newInstance().id("att-bob").participantContextId("bob").attestationType("dev").configuration(Map.of()).build())));
    }

    @Test
    void loadsEachKindOnce_regardlessOfParticipantsAndDefinitions() {
        dashboard.build("super-user", false);

        verify(participants, times(1)).query(any());
        verify(processes, times(1)).search(any());
        verify(definitions, times(1)).queryCredentialDefinitions(any());
        verify(attestations, times(1)).queryAttestations(any());
        verify(definitions, never()).findCredentialDefinitionById(anyString());
    }

    @Test
    void warningsAndCounts_perVisibleParticipant() {
        var result = dashboard.build("super-user", false);

        assertThat(result.counts()).containsEntry("Participants", 2).containsEntry("Credential Definitions", 2)
                .containsEntry("Fehlgeschlagene Ausstellungen", 1);
        assertThat(result.warnings()).extracting(DashboardFacade.Warning::participant).doesNotContain("super-user");
        assertThat(result.warnings()).anySatisfy(w -> {
            assertThat(w.participant()).isEqualTo("alice");
            assertThat(w.area()).isEqualTo("processes");
        });
        // att-missing belongs to nobody: warning for alice; att-bob exists at bob: no attestation warning there
        assertThat(result.warnings()).filteredOn(w -> "definitions".equals(w.area()))
                .extracting(DashboardFacade.Warning::text)
                .anySatisfy(t -> assertThat(t).contains("def-alice").contains("att-missing"))
                .noneSatisfy(t -> assertThat(t).contains("def-bob").contains("fehlt"));
    }

    @Test
    void attestationsOfAnotherIssuer_doNotCount() {
        when(attestations.queryAttestations(any())).thenReturn(ServiceResult.success(List.of(
                AttestationDefinition.Builder.newInstance().id("att-missing").participantContextId("bob").attestationType("dev").configuration(Map.of()).build())));

        var result = dashboard.build("super-user", false);

        assertThat(result.warnings()).filteredOn(w -> "alice".equals(w.participant()) && "definitions".equals(w.area()))
                .extracting(DashboardFacade.Warning::text).anySatisfy(t -> assertThat(t).contains("att-missing"));
    }

    @Test
    void superUsersIncluded_whenSwitchIsOn() {
        var result = dashboard.build("super-user", true);

        assertThat(result.counts()).containsEntry("Participants", 3).containsEntry("Fehlgeschlagene Ausstellungen", 2);
        assertThat(result.warnings()).extracting(DashboardFacade.Warning::participant).contains("super-user");
    }

    private static IdentityHubParticipantContext participant(String id, List<String> scopes) {
        var pc = mock(IdentityHubParticipantContext.class);
        when(pc.getParticipantContextId()).thenReturn(id);
        when(pc.getScopes()).thenReturn(scopes);
        when(pc.getStateAsEnum()).thenReturn(ParticipantContextState.ACTIVATED);
        return pc;
    }

    private static IssuanceProcess process(String id, String issuer, String state) {
        var process = mock(IssuanceProcess.class);
        when(process.getId()).thenReturn(id);
        when(process.getParticipantContextId()).thenReturn(issuer);
        when(process.stateAsString()).thenReturn(state);
        return process;
    }

    private static CredentialDefinition definition(String id, String issuer, String attestation) {
        return CredentialDefinition.Builder.newInstance().id(id).participantContextId(issuer).credentialType("T")
                .format("VC1_0_JWT").validity(15_552_000).jsonSchemaUrl("https://example.com/s.json").attestations(List.of(attestation))
                .mapping(new MappingDefinition("content", "credentialSubject", true)).build();
    }
}
