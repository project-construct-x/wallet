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

import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The governance hint appears on the issuer selection and stays on the page of a chosen issuer participant.
 */
class GovernanceHintTemplateTest {

    private static final String HINT = "Technisch kann jeder Participant Credentials ausstellen.";

    private final TemplateRenderer renderer = new TemplateRenderer("/ui");

    @Test
    void selectionPage_showsHint() {
        var html = renderer.render("issuers", UiTestFixtures.pageModel("nav", "issuer", "participants", List.of()));

        assertThat(html).contains(HINT);
    }

    @Test
    void issuerPage_showsHint() {
        var html = renderer.render("issuer", UiTestFixtures.pageModel("nav", "issuer", "pid", "issuer", "pidDid", "did:web:example.com:issuer", "tab", "holders", "holders", List.of()));

        assertThat(html).contains(HINT).contains("Issuer-Aktionen von <span class=\"did\">did:web:example.com:issuer</span>");
    }
}
