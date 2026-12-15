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
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialDefinitionFormTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void toJson_convertsFieldsToApiShape() throws Exception {
        var form = new CredentialDefinitionForm(" def-1 ", "MembershipCredential", "VC2_0_JOSE", "1,5", List.of("a1", "a2", "a1"),
                CredentialDefinitionForm.mappings(List.of("content", "", "content.level"), List.of("credentialSubject", "", "credentialSubject.level"),
                        List.of("true", "true", "false")),
                "[{\"type\": \"expression\", \"configuration\": {\"claim\": \"content.isMember\", \"operator\": \"EQ\", \"value\": true}}]",
                "https://example.com/schema.json", "  ", "https://example.com/ctx/v1\n\n");

        var json = mapper.readTree(form.toJson(mapper));

        assertThat(json.get("id").asText()).isEqualTo("def-1");
        assertThat(json.get("validity").asLong()).isEqualTo(129_600);
        assertThat(json.get("attestations")).hasSize(2);
        assertThat(json.get("mappings")).hasSize(2);
        assertThat(json.get("mappings").get(1).get("required").asBoolean()).isFalse();
        assertThat(json.get("rules").get(0).get("type").asText()).isEqualTo("expression");
        assertThat(json.get("jsonSchemaUrl").asText()).isEqualTo("https://example.com/schema.json");
        assertThat(json.get("jsonSchema").isNull()).isTrue();
        assertThat(json.get("additionalContext")).hasSize(1);
    }

    @Test
    void roundTrip_throughFacadeParser_keepsAllFields() {
        var facade = new IssuerFacade(null, null, null, null, null, null, null, null, null, null, mapper);
        var form = IssuerFacade.newCredentialDefinitionForm();
        form = new CredentialDefinitionForm("def-1", "MembershipCredential", form.format(), form.validityDays(), List.of("dev-def-1"),
                form.mappings(), form.rules(), form.jsonSchemaUrl(), form.jsonSchema(), form.additionalContext());

        var parsed = facade.parseCredentialDefinition("issuer", form.toJson(mapper));
        var back = CredentialDefinitionForm.of(parsed);

        assertThat(parsed.getValidity()).isEqualTo(15_552_000);
        assertThat(back).isEqualTo(form);
    }

    @Test
    void toJson_rejectsInvalidInput() {
        assertThatThrownBy(() -> form("0", List.of(), "[]").toJson(mapper)).hasMessageContaining("größer als 0");
        assertThatThrownBy(() -> form("abc", List.of(), "[]").toJson(mapper)).hasMessageContaining("Zahl");
        assertThatThrownBy(() -> form("1", List.of(new CredentialDefinitionForm.Mapping("content", "", true)), "[]").toJson(mapper))
                .hasMessageContaining("Mapping unvollständig");
        assertThatThrownBy(() -> form("1", List.of(), "{}").toJson(mapper)).hasMessageContaining("JSON-Array");
        assertThatThrownBy(() -> form("1", List.of(), "[").toJson(mapper)).hasMessageContaining("kein gültiges JSON");
        assertThatThrownBy(() -> new CredentialDefinitionForm("def-1", "T", "VC1_0_JWT", "1", List.of(), List.of(), "[]", " ", "", null).toJson(mapper))
                .hasMessageContaining("JSON-Schema");
    }

    @Test
    void days_showsFractionsOnlyWhenNeeded() {
        assertThat(CredentialDefinitionForm.days(15_552_000)).isEqualTo("180");
        assertThat(CredentialDefinitionForm.days(129_600)).isEqualTo("1.5");
    }

    @Test
    void newCredentialDefinitionForm_prefillsContentAndSubjectIdMappingsAsOptional() {
        assertThat(IssuerFacade.newCredentialDefinitionForm().mappings()).containsExactly(
                new CredentialDefinitionForm.Mapping("content", "credentialSubject", false),
                new CredentialDefinitionForm.Mapping("id", "credentialSubject.id", false));
    }

    @Test
    void hasDefaultMappingOnly_onlyForTheDefaultMappings() {
        assertThat(IssuerFacade.newCredentialDefinitionForm().hasDefaultMappingOnly()).isTrue();
        // older definitions: content mapping only, and required
        assertThat(form("1", List.of(new CredentialDefinitionForm.Mapping("content", "credentialSubject", true)), "[]")
                .hasDefaultMappingOnly()).isTrue();
        assertThat(form("1", List.of(CredentialDefinitionForm.SUBJECT_ID_MAPPING), "[]").hasDefaultMappingOnly()).isFalse();
        assertThat(form("1", List.of(CredentialDefinitionForm.DEFAULT_MAPPING, CredentialDefinitionForm.SUBJECT_ID_MAPPING,
                new CredentialDefinitionForm.Mapping("country", "credentialSubject.country", true)), "[]").hasDefaultMappingOnly()).isFalse();
        assertThat(form("1", List.of(), "[]").hasDefaultMappingOnly()).isFalse();
        assertThat(form("1", List.of(new CredentialDefinitionForm.Mapping("content.level", "credentialSubject.level", true)), "[]")
                .hasDefaultMappingOnly()).isFalse();
    }

    @Test
    void mappingRows_addEmptyRowsForNewEntries() {
        var form = form("1", List.of(new CredentialDefinitionForm.Mapping("content", "credentialSubject", true)), "[]");

        assertThat(form.mappingRows()).hasSize(3);
    }

    private static CredentialDefinitionForm form(String validityDays, List<CredentialDefinitionForm.Mapping> mappings, String rules) {
        return new CredentialDefinitionForm("def-1", "T", "VC1_0_JWT", validityDays, List.of(), mappings, rules, null, "{}", null);
    }
}
