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
import org.construct_x.wallet.extension.adminui.Audit;
import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.construct_x.wallet.extension.adminui.facade.Views.ParticipantView;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.participantcontext.spi.types.ParticipantContextState;
import org.eclipse.edc.spi.monitor.Monitor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.construct_x.wallet.extension.adminui.web.UiSupport.model;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pages about one participant name it by its DID (title, breadcrumb, tab title) and show the participant context id
 * only in small print below.
 */
class ParticipantDidTitleTest {

    private static final String DID = "did:web:consumer-wallet:user:consumer";

    private final TemplateRenderer renderer = new TemplateRenderer("/ui");

    @Test
    void uiSupport_resolvesDidForPidAndParticipantId() {
        var captured = mock(TemplateRenderer.class);
        when(captured.render(anyString(), argThat(m -> true))).thenReturn("<html></html>");
        var ui = new UiSupport(captured, UiTestFixtures.config(), id -> "user-consumer".equals(id) ? DID : id, mock(Audit.class), mock(Monitor.class));
        var request = mock(HttpServletRequest.class);
        UiTestFixtures.loggedIn(request);
        when(request.getRequestURI()).thenReturn("/ui/issuer");

        ui.page(request, "issuer", () -> model("pid", "user-consumer"));
        ui.page(request, "credential", () -> model("participantId", "user-consumer"));
        ui.page(request, "issuer", () -> model("pid", "unknown"));

        verify(captured).render(anyString(), argThat(m -> DID.equals(m.get("pidDid"))));
        verify(captured).render(anyString(), argThat(m -> DID.equals(m.get("participantDid"))));
        verify(captured).render(anyString(), argThat(m -> "unknown".equals(m.get("pidDid"))));
    }

    @Test
    void participantPage_titleIsDid_contextIdBelow() {
        var context = mock(IdentityHubParticipantContext.class);
        when(context.getParticipantContextId()).thenReturn("user-consumer");
        when(context.getDid()).thenReturn(DID);
        when(context.getStateAsEnum()).thenReturn(ParticipantContextState.ACTIVATED);
        when(context.getScopes()).thenReturn(List.of());

        var html = renderer.render("participant", UiTestFixtures.pageModel("nav", "participants", "tab", "overview", "p", new ParticipantView(context, false),
                "dids", List.of(), "keys", List.of(), "algorithms", List.of("Ed25519"), "formats", List.of(), "credentialTypePrefix", "x"));

        assertThat(html).contains("<title>" + DID + " · localhost · Wallet Admin</title>")
                .contains("<h1><span class=\"did\">" + DID + "</span>")
                .contains("Participant-Context-ID: <span class=\"mono\">user-consumer</span>");
    }

    @Test
    void issuerPage_titleIsDid_contextIdBelow() {
        var html = renderer.render("issuer", UiTestFixtures.pageModel("nav", "issuer", "pid", "user-consumer", "pidDid", DID, "tab", "holders", "holders", List.of()));

        assertThat(html).contains("<title>Issuer-Aktionen " + DID)
                .contains("Issuer-Aktionen von <span class=\"did\">" + DID + "</span>")
                .contains("Participant-Context-ID: <span class=\"mono\">user-consumer</span>");
    }

    @Test
    void lists_linkTheDid_contextIdBelow() {
        var participants = List.of(new ParticipantView(context("user-consumer", DID), false));

        var list = renderer.render("participants", UiTestFixtures.pageModel("nav", "participants", "participants", participants));
        var issuers = renderer.render("issuers", UiTestFixtures.pageModel("nav", "issuer", "participants", participants));

        assertThat(list).contains("<a class=\"did\" href=\"/ui/participants/view?id=user-consumer\">" + DID + "</a>")
                .contains("ID: <span class=\"mono\">user-consumer</span>");
        assertThat(issuers).contains("<a class=\"did\" href=\"/ui/issuer?pid=user-consumer\">" + DID + "</a>")
                .contains("ID: <span class=\"mono\">user-consumer</span>");
    }

    private static IdentityHubParticipantContext context(String id, String did) {
        var context = mock(IdentityHubParticipantContext.class);
        when(context.getParticipantContextId()).thenReturn(id);
        when(context.getDid()).thenReturn(did);
        when(context.getStateAsEnum()).thenReturn(ParticipantContextState.ACTIVATED);
        when(context.getScopes()).thenReturn(List.of());
        return context;
    }
}
