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
import org.construct_x.wallet.extension.adminui.facade.DashboardFacade;
import org.construct_x.wallet.extension.adminui.session.UiSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SuperUserSwitchTest {

    private final UiSupport ui = new UiSupport(mock(TemplateRenderer.class), UiTestFixtures.config());
    private final HttpServletRequest request = mock();
    private UiSession session;

    @BeforeEach
    void setUp() {
        session = UiTestFixtures.loggedIn(request);
    }

    @Test
    void offByDefault_andTogglesPerSession() {
        assertThat(ui.showSuperUsers(request)).isFalse();

        var response = ui.toggleSuperUsers(request, true, "/participants/view?id=a&tab=dids");

        assertThat(ui.showSuperUsers(request)).isTrue();
        assertThat(response.getStatus()).isEqualTo(303);
        assertThat(response.getLocation().toString()).isEqualTo("/ui/participants/view?id=a&tab=dids");

        ui.toggleSuperUsers(request, false, "/");
        assertThat(ui.showSuperUsers(request)).isFalse();
    }

    @Test
    void sidebar_rendersSwitchWithStateAndReturnPath() {
        var renderer = new TemplateRenderer("/ui");
        var values = UiTestFixtures.pageModel("dashboard", new DashboardFacade.Dashboard(Map.of(), List.of(), List.of(), Map.of()), "nav", "dashboard", "currentPath", "/participants");

        var off = renderer.render("dashboard", values);
        values.put("showSuperUsers", true);
        var on = renderer.render("dashboard", values);

        assertThat(off).contains("action=\"/ui/view/super-users\"").contains("name=\"back\" value=\"/participants\"")
                .contains("Super-User anzeigen").doesNotContain("checked")
                .contains("Gehaltene Credentials aller Participants").doesNotContain("/overview/credentials");
        assertThat(on).contains("checked=\"checked\"");
    }

    @Test
    void backTarget_outsideUi_fallsBackToDashboard() {
        for (var back : new String[]{"https://evil.example/", "//evil.example/x", "/\\evil.example", "participants", "", null}) {
            var response = ui.toggleSuperUsers(request, true, back);

            assertThat(response.getLocation().toString()).as(back).isEqualTo("/ui/");
        }
    }
}
