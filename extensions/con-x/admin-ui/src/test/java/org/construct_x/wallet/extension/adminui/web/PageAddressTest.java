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
import org.construct_x.wallet.extension.adminui.facade.UiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pages rendered in answer to a POST carry a GET address for the browser history, so reload and back/forward work.
 */
class PageAddressTest {

    private final TemplateRenderer renderer = mock();
    private final UiSupport ui = new UiSupport(renderer, UiTestFixtures.config());
    private final HttpServletRequest request = mock();

    @BeforeEach
    void setUp() {
        UiTestFixtures.loggedIn(request);
        when(request.getRequestURI()).thenReturn("/ui/participants/token");
        when(renderer.render(anyString(), any())).thenReturn("<html></html>");
    }

    @Test
    void pageAt_setsReplaceUrlAndReturnPath() {
        var path = ParticipantController.tabLink("a b", "sts");

        var response = ui.pageAt(request, path, "participant", Map::of);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString(UiSupport.REPLACE_URL_HEADER)).isEqualTo("/ui/participants/view?id=a+b&tab=sts");
        // the sidebar switch must return to the GET address, not to the POST one
        verify(renderer).render(anyString(), argThat(model -> path.equals(model.get("currentPath"))));
    }

    @Test
    void pageAt_keepsAddressOnErrorPage() {
        var response = ui.pageAt(request, "/participants", "participant", () -> {
            throw UiException.notFound("weg");
        });

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getHeaderString(UiSupport.REPLACE_URL_HEADER)).isEqualTo("/ui/participants");
    }

    @Test
    void page_setsNoReplaceUrl() {
        var response = ui.page(request, "participant", Map::of);

        assertThat(response.getHeaderString(UiSupport.REPLACE_URL_HEADER)).isNull();
    }

    @Test
    void definitionUrl_pointsToEditorInMode() {
        assertThat(IssuerController.definitionUrl("p", true, "", true)).isEqualTo("/issuer/definition?pid=p&mode=json");
        assertThat(IssuerController.definitionUrl("p", false, "d1", false)).isEqualTo("/issuer/definition?pid=p&id=d1&mode=form");
    }
}
