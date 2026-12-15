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
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.issuerservice.spi.credentials.CredentialStatusService;
import org.eclipse.edc.issuerservice.spi.holder.HolderService;
import org.eclipse.edc.issuerservice.spi.holder.model.Holder;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionValidatorRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationSourceFactoryRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.credentialdefinition.CredentialDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.model.AttestationDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.CredentialDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.MappingDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.process.IssuanceProcessService;
import org.eclipse.edc.spi.result.ServiceResult;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.validator.spi.ValidationResult;
import org.eclipse.edc.validator.spi.Violation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IssuerFacadeTest {

    private final IdentityHubParticipantContextService participants = mock();
    private final AttestationDefinitionService attestations = mock();
    private final AttestationDefinitionValidatorRegistry validators = mock();
    private final CredentialDefinitionService definitions = mock();
    private final CredentialStatusService statusService = mock();
    private final TransactionContext transactionContext = mock();
    private final HolderService holders = mock();
    private final IssuerFacade facade = new IssuerFacade(participants, holders, attestations, validators,
            mock(AttestationSourceFactoryRegistry.class), definitions, mock(IssuanceProcessService.class), statusService,
            mock(CredentialStore.class), transactionContext, new ObjectMapper());

    @BeforeEach
    void setUp() {
        when(participants.getParticipantContext(anyString())).thenReturn(ServiceResult.success(mock(IdentityHubParticipantContext.class)));
        when(definitions.queryCredentialDefinitions(any())).thenReturn(ServiceResult.success(List.of()));
        when(attestations.getAttestationById("dev-def-1")).thenReturn(ServiceResult.success(attestation("issuer")));
        // the transaction context runs the block; an exception from the block propagates (and would roll back)
        doAnswer(i -> {
            i.<TransactionContext.TransactionBlock>getArgument(0).execute();
            return null;
        }).when(transactionContext).execute(any(TransactionContext.TransactionBlock.class));
    }

    @Test
    void editAttestation_invalidNewVersion_deletesNothing() {
        when(validators.validateDefinition(any())).thenReturn(ValidationResult.failure(Violation.violation("default must be of type object", "default")));

        assertThatThrownBy(() -> facade.editAttestation("issuer", "dev-def-1", "dev", "{\"default\": 1}"))
                .isInstanceOf(UiException.class)
                .hasMessageContaining("nichts geändert");
        verify(attestations, never()).deleteAttestation(anyString());
    }

    @Test
    void editAttestation_deletesThenCreatesInOneTransaction() {
        when(validators.validateDefinition(any())).thenReturn(ValidationResult.success());
        when(attestations.deleteAttestation("dev-def-1")).thenReturn(ServiceResult.success());
        when(attestations.createAttestation(any())).thenReturn(ServiceResult.success());

        facade.editAttestation("issuer", "dev-def-1", "dev", "{\"default\": {\"isMember\": true}}");

        InOrder order = inOrder(transactionContext, attestations);
        order.verify(transactionContext).execute(any(TransactionContext.TransactionBlock.class));
        order.verify(attestations).deleteAttestation("dev-def-1");
        order.verify(attestations).createAttestation(any());
    }

    @Test
    void editAttestation_failedCreateThrowsInsideTransaction_soDeleteRollsBack() {
        when(validators.validateDefinition(any())).thenReturn(ValidationResult.success());
        when(attestations.deleteAttestation("dev-def-1")).thenReturn(ServiceResult.success());
        when(attestations.createAttestation(any())).thenReturn(ServiceResult.badRequest("store failure"));

        assertThatThrownBy(() -> facade.editAttestation("issuer", "dev-def-1", "dev", "{}"))
                .isInstanceOf(UiException.class)
                .hasMessageContaining("Neue Version anlegen");
    }

    @Test
    void attestationOfAnotherIssuer_isNotTouched() {
        when(attestations.getAttestationById("foreign")).thenReturn(ServiceResult.success(attestation("other-issuer")));

        assertThatThrownBy(() -> facade.deleteAttestation("issuer", "foreign")).isInstanceOf(UiException.class);
        verify(attestations, never()).deleteAttestation(anyString());
    }

    @Test
    void deleteAttestation_returnsReferencingDefinitions() {
        var definition = CredentialDefinition.Builder.newInstance().id("def-1").participantContextId("issuer")
                .credentialType("T").format("VC1_0_JWT").jsonSchemaUrl("https://example.com/s.json").attestation("dev-def-1").build();
        when(definitions.queryCredentialDefinitions(any())).thenReturn(ServiceResult.success(List.of(definition)));
        when(attestations.deleteAttestation("dev-def-1")).thenReturn(ServiceResult.success());

        assertThat(facade.deleteAttestation("issuer", "dev-def-1")).containsExactly("def-1");
    }

    @Test
    void createAttestation_holderIgnoresConfiguration() {
        when(attestations.createAttestation(any())).thenReturn(ServiceResult.success());

        facade.createAttestation("issuer", "h1", "holder", "{\"default\": {\"isMember\": true}}");

        verify(attestations).createAttestation(argThat(definition -> definition.getConfiguration().isEmpty()));
    }

    @Test
    void createAttestation_rejectsTypesNotOfferedInUi() {
        assertThatThrownBy(() -> facade.createAttestation("issuer", "x", "database", "{}"))
                .isInstanceOf(UiException.class);
        verify(attestations, never()).createAttestation(any());
    }

    @Test
    void parseCredentialDefinition_readsApiShape() {
        var definition = facade.parseCredentialDefinition("issuer", template());

        assertThat(definition.getId()).isEqualTo("def-1");
        assertThat(definition.getParticipantContextId()).isEqualTo("issuer");
        assertThat(definition.getValidity()).isEqualTo(15_552_000);
        assertThat(definition.getAttestations()).isEmpty();
        assertThat(definition.getMappings()).extracting(MappingDefinition::input, MappingDefinition::output, MappingDefinition::required)
                .containsExactly(tuple("content", "credentialSubject", false), tuple("id", "credentialSubject.id", false));
    }

    @Test
    void credentialDefinitionTemplate_matchesFormDefaults() {
        var fromTemplate = facade.credentialDefinitionForm("issuer", template());

        assertThat(fromTemplate).isEqualTo(new CredentialDefinitionForm("def-1", IssuerFacade.CREDENTIAL_TYPE_PREFIX,
                "VC1_0_JWT", "180", List.of(), CredentialDefinitionForm.DEFAULT_MAPPINGS, "[]", "", "{}", ""));
    }

    /**
     * The JSON template with an id, which a new definition needs before it can be parsed.
     */
    private String template() {
        return facade.credentialDefinitionTemplate().replace("\"id\" : \"\"", "\"id\" : \"def-1\"");
    }

    @Test
    void parseCredentialDefinition_rejectsInvalidJson() {
        assertThatThrownBy(() -> facade.parseCredentialDefinition("issuer", "{not json")).isInstanceOf(UiException.class);
        assertThatThrownBy(() -> facade.parseCredentialDefinition("issuer", "{\"id\": \"x\"}")).isInstanceOf(UiException.class);
    }

    @Test
    void parseCredentialDefinition_requiresPositiveWholeValidity() {
        var template = template();
        for (var invalid : List.of("0", "-5", "1.5", "\"180\"", "null")) {
            var json = template.replace("15552000", invalid);
            assertThatThrownBy(() -> facade.parseCredentialDefinition("issuer", json)).as(invalid)
                    .isInstanceOf(UiException.class).hasMessageContaining("validity");
        }
        var missing = template.replace("\"validity\" : 15552000,", "");
        assertThat(missing).doesNotContain("validity");
        assertThatThrownBy(() -> facade.parseCredentialDefinition("issuer", missing)).isInstanceOf(UiException.class);

        assertThat(facade.parseCredentialDefinition("issuer", template.replace("15552000", "60")).getValidity()).isEqualTo(60);
    }

    @Test
    void validityWarning_forExpiredOrShorterThanOneDay() {
        assertThat(IssuerFacade.validityWarning(definitionWithValidity(0))).get().asString().contains("sofort abgelaufen");
        assertThat(IssuerFacade.validityWarning(definitionWithValidity(180))).get().asString().contains("3 Minuten").contains("Sekunden");
        assertThat(IssuerFacade.validityWarning(definitionWithValidity(7200))).get().asString().contains("2 Stunden");
        assertThat(IssuerFacade.validityWarning(definitionWithValidity(86_400))).isEmpty();
    }

    @Test
    void credentialDefinitionWarnings_includeValidity() {
        when(attestations.queryAttestations(any())).thenReturn(ServiceResult.success(List.of()));
        var definition = CredentialDefinition.Builder.newInstance().id("d").participantContextId("issuer").credentialType("T")
                .format("VC1_0_JWT").jsonSchemaUrl("https://example.com/s.json")
                .mapping(new MappingDefinition("content", "credentialSubject", true)).build();

        assertThat(facade.credentialDefinitionWarnings("issuer", definition)).singleElement().asString().contains("sofort abgelaufen");
    }

    private static CredentialDefinition definitionWithValidity(long seconds) {
        return CredentialDefinition.Builder.newInstance().id("d").participantContextId("issuer").credentialType("T")
                .format("VC1_0_JWT").validity(seconds).jsonSchemaUrl("https://example.com/s.json").build();
    }

    @Test
    void credentialDefinitionWarnings_missingAndDuplicateDev() {
        when(attestations.queryAttestations(any())).thenReturn(ServiceResult.success(List.of(
                attestation("issuer", "a1", "dev"), attestation("issuer", "a2", "dev"))));
        var definition = CredentialDefinition.Builder.newInstance().id("d").participantContextId("issuer").credentialType("T")
                .format("VC1_0_JWT").validity(15_552_000).jsonSchemaUrl("https://example.com/s.json").attestations(List.of("a1", "a2", "missing"))
                .mapping(new MappingDefinition("content", "credentialSubject", true)).build();

        var warnings = facade.credentialDefinitionWarnings("issuer", definition);

        assertThat(warnings).hasSize(2);
        assertThat(warnings.get(0)).contains("missing");
        assertThat(warnings.get(1)).contains("dev-Attestations");
    }

    @Test
    void saveCredentialDefinition_rejectsFormatsWithoutGenerator() {
        var json = template().replace("VC1_0_JWT", "VC1_0_LD");

        assertThatThrownBy(() -> facade.saveCredentialDefinition("issuer", json, true, null))
                .isInstanceOf(UiException.class).hasMessageContaining("VC1_0_LD");
        verify(definitions, never()).createCredentialDefinition(any());
    }

    @Test
    void saveCredentialDefinition_rejectsBareTypePrefix() {
        assertThatThrownBy(() -> facade.saveCredentialDefinition("issuer", template(), true, null))
                .isInstanceOf(UiException.class).hasMessageContaining("Credential-Typ unvollständig");
        verify(definitions, never()).createCredentialDefinition(any());
    }

    @Test
    void credentialDefinitionWarnings_unsupportedFormat() {
        when(attestations.queryAttestations(any())).thenReturn(ServiceResult.success(List.of()));
        var definition = CredentialDefinition.Builder.newInstance().id("d").participantContextId("issuer").credentialType("T")
                .format("VC2_0_SD_JWT").validity(15_552_000).jsonSchemaUrl("https://example.com/s.json")
                .mapping(new MappingDefinition("content", "credentialSubject", true)).build();

        assertThat(facade.credentialDefinitionWarnings("issuer", definition)).singleElement().asString().contains("VC2_0_SD_JWT");
    }

    @Test
    void subjectClaimsWarning_whenNoMappingWritesClaimBesidesSubjectId() {
        assertThat(IssuerFacade.subjectClaimsWarning(definitionWithMappings())).isPresent();
        assertThat(IssuerFacade.subjectClaimsWarning(definitionWithMappings(
                new MappingDefinition("id", "credentialSubject.id", false)))).isPresent();
        assertThat(IssuerFacade.subjectClaimsWarning(definitionWithMappings(
                new MappingDefinition("country", "country", true)))).isPresent();
    }

    @Test
    void subjectClaimsWarning_noneForSubjectClaimOrWholeSubjectMapping() {
        assertThat(IssuerFacade.subjectClaimsWarning(definitionWithMappings(
                new MappingDefinition("id", "credentialSubject.id", false),
                new MappingDefinition("country", "credentialSubject.country", true)))).isEmpty();
        assertThat(IssuerFacade.subjectClaimsWarning(definitionWithMappings(
                new MappingDefinition("content", "credentialSubject", false)))).isEmpty();
    }

    private static CredentialDefinition definitionWithMappings(MappingDefinition... mappings) {
        return CredentialDefinition.Builder.newInstance().id("d").participantContextId("issuer").credentialType("T")
                .format("VC2_0_JOSE").jsonSchemaUrl("https://example.com/s.json").mappings(List.of(mappings)).build();
    }

    @Test
    void checkNewHolderDid_rejectsNonDidWeb() {
        assertThat(facade.checkNewHolderDid("issuer", "did:key:abc").error()).contains("did:web:");
    }

    @Test
    void checkNewHolderDid_rejectsDidAlreadyHolderOfThisIssuer() {
        when(holders.queryHolders(any())).thenReturn(ServiceResult.success(List.of(holder("issuer", "h1", DID))));

        assertThat(facade.checkNewHolderDid("issuer", DID).error()).contains("h1");
    }

    @Test
    void checkNewHolderDid_reportsOtherIssuersAndTakenId() {
        when(holders.queryHolders(any())).thenReturn(ServiceResult.success(List.of(holder("other", DID, DID))));
        when(holders.findById(DID)).thenReturn(ServiceResult.success(holder("other", DID, DID)));

        var check = facade.checkNewHolderDid("issuer", DID);

        assertThat(check.error()).isNull();
        assertThat(check.otherIssuers()).containsExactly("other");
        assertThat(check.notice()).contains("Holder-ID");
    }

    @Test
    void saveHolder_rejectsSecondHolderWithSameDidAtThisIssuer() {
        when(holders.queryHolders(any())).thenReturn(ServiceResult.success(List.of(holder("issuer", "h1", DID))));

        assertThatThrownBy(() -> facade.saveHolder("issuer", "h2", DID, null, "{}", true))
                .isInstanceOf(UiException.class).hasMessageContaining("h1");
        verify(holders, never()).createHolder(any());
    }

    @Test
    void saveHolder_createsWithDidAsId() {
        when(holders.queryHolders(any())).thenReturn(ServiceResult.success(List.of()));
        when(holders.findById(DID)).thenReturn(ServiceResult.notFound("no"));
        when(holders.createHolder(any())).thenReturn(ServiceResult.success());

        facade.saveHolder("issuer", DID, DID, "Consumer", "{}", true);

        verify(holders).createHolder(argThat(h -> h.getHolderId().equals(DID) && h.getDid().equals(DID) && "issuer".equals(h.getParticipantContextId())));
    }

    @Test
    void saveHolder_rejectsDidChangeOnUpdate() {
        when(holders.findById("h1")).thenReturn(ServiceResult.success(holder("issuer", "h1", DID)));

        assertThatThrownBy(() -> facade.saveHolder("issuer", "h1", DID + ":new", null, "{}", false))
                .isInstanceOf(UiException.class).hasMessageContaining("nicht ändern");
        verify(holders, never()).updateHolder(any());
    }

    @Test
    void saveHolder_updatesWithUnchangedDid() {
        when(holders.findById("h1")).thenReturn(ServiceResult.success(holder("issuer", "h1", DID)));
        when(holders.queryHolders(any())).thenReturn(ServiceResult.success(List.of(holder("issuer", "h1", DID))));
        when(holders.updateHolder(any())).thenReturn(ServiceResult.success());

        facade.saveHolder("issuer", "h1", DID, "Neu", "{}", false);

        verify(holders).updateHolder(argThat(h -> "Neu".equals(h.getHolderName()) && h.getDid().equals(DID)));
    }

    private static final String DID = "did:web:consumer-wallet:user:consumer";

    private static Holder holder(String issuer, String id, String did) {
        return Holder.Builder.newInstance().participantContextId(issuer).holderId(id).did(did).build();
    }

    private static AttestationDefinition attestation(String issuer) {
        return attestation(issuer, "dev-def-1", "dev");
    }

    private static AttestationDefinition attestation(String issuer, String id, String type) {
        return AttestationDefinition.Builder.newInstance().id(id).participantContextId(issuer).attestationType(type)
                .configuration(Map.of()).build();
    }
}
