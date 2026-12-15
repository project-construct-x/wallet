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

package org.construct_x.wallet.extension.adminui.web;

import jakarta.servlet.http.HttpServletRequest;
import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.construct_x.wallet.extension.adminui.facade.HolderFacade;
import org.construct_x.wallet.extension.adminui.facade.IssuerFacade;
import org.construct_x.wallet.extension.adminui.facade.UiException;
import org.construct_x.wallet.extension.adminui.session.UiSession;
import org.eclipse.edc.issuerservice.spi.issuance.model.CredentialDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.MappingDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Hints after saving a credential definition are optional: a failure while reading the definition back must not turn
 * the successful save into an error.
 */
class SavedDefinitionHintsTest {

    private final IssuerFacade issuers = mock();
    private final IssuerController controller = new IssuerController(new UiSupport(mock(TemplateRenderer.class), UiTestFixtures.config()), issuers,
            mock(HolderFacade.class));
    private final HttpServletRequest request = mock();
    private UiSession session;

    @BeforeEach
    void setUp() {
        session = UiTestFixtures.loggedIn(request);
    }

    @Test
    void readBackFails_becomesHintNotError() {
        when(issuers.credentialDefinition("issuer", "def-1")).thenThrow(new UiException("Datenbank weg"));

        controller.flashSavedDefinitionHints(request, "issuer", "def-1");

        assertThat(session.drainFlashes()).singleElement().satisfies(f -> {
            assertThat(f.level()).isEqualTo(UiSession.Flash.Level.INFO);
            assertThat(f.message()).contains("Gespeichert").contains("Datenbank weg");
        });
    }

    @Test
    void shortValidity_givesHint() {
        when(issuers.credentialDefinition("issuer", "def-1")).thenReturn(CredentialDefinition.Builder.newInstance().id("def-1")
                .participantContextId("issuer").credentialType("T").format("VC1_0_JWT").validity(180)
                .jsonSchemaUrl("https://example.com/s.json").mapping(new MappingDefinition("content", "credentialSubject", true)).build());

        controller.flashSavedDefinitionHints(request, "issuer", "def-1");

        assertThat(session.drainFlashes()).singleElement().satisfies(f -> assertThat(f.message()).contains("3 Minuten"));
    }
}
