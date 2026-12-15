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
import org.construct_x.wallet.extension.adminui.facade.DashboardFacade;
import org.construct_x.wallet.extension.adminui.facade.RevocationCheck;
import org.construct_x.wallet.extension.adminui.facade.RevocationCheck.Outcome;
import org.construct_x.wallet.extension.adminui.facade.Views.CredentialView;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialFormat;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialStatus;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialSubject;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.Issuer;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredential;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredentialContainer;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renders the revocation check fragment (htmx answer) and the credential table that embeds it.
 */
class RevocationCheckTemplateTest {

    private final TemplateRenderer renderer = new TemplateRenderer("/ui");

    @Test
    void fragment_beforeCheck_showsButtonWithCsrfAndIds() {
        var html = renderer.render("revocation-check", checkModel(null, "ISSUED"));

        assertThat(html).contains("hx-post=\"/ui/participants/credential/revocation-check\"")
                .contains("name=\"_csrf\" value=\"token\"")
                .contains("name=\"credential\" value=\"cred-1\"")
                .contains(">Prüfen<")
                .doesNotContain("badge");
    }

    @Test
    void fragment_revokedButWalletStillIssued_showsBadgeAndWatchdogHint() {
        var check = new RevocationCheck.Result(Outcome.REVOKED, null, List.of("https://issuer/list"), Instant.parse("2026-12-10T10:00:00Z"));

        var html = renderer.render("revocation-check", checkModel(check, "ISSUED"));

        assertThat(html).contains("state-revoked").contains(">widerrufen<").contains("geprüft 10:00:00.000 UTC")
                .contains("noch als ISSUED").contains(">Erneut prüfen<");
    }

    @Test
    void fragment_failed_showsDetailEscaped() {
        var check = new RevocationCheck.Result(Outcome.FAILED, "<b>timeout</b>", List.of(), Instant.parse("2026-12-10T10:00:00Z"));

        var html = renderer.render("revocation-check", checkModel(check, null));

        assertThat(html).contains("Prüfung fehlgeschlagen").contains("&lt;b&gt;timeout&lt;/b&gt;").doesNotContain("Watchdog");
    }

    @Test
    void dashboardCredentialTable_buttonOnlyForCredentialsWithStatusEntry() {
        var credentials = List.of(view("with-status", true), view("without-status", false));
        var values = UiTestFixtures.pageModel("dashboard", new DashboardFacade.Dashboard(Map.of(), List.of(), credentials, Map.of()), "nav", "dashboard");

        var html = renderer.render("dashboard", values);

        assertThat(html).contains("Gehaltene Credentials aller Participants <span class=\"muted\">(2)</span>")
                .contains("Widerruf beim Issuer")
                .contains("name=\"credential\" value=\"with-status\"")
                .doesNotContain("name=\"credential\" value=\"without-status\"")
                .contains("nicht widerrufbar");
    }

    @Test
    void dashboard_namesParticipantsByDid_inWarningsAndCredentialTable() {
        var warnings = List.of(new DashboardFacade.Warning("holder", "keys", "Participant hat keinen aktiven Schlüssel"),
                new DashboardFacade.Warning("no-did", "keys", "x"));
        var values = UiTestFixtures.pageModel("dashboard", new DashboardFacade.Dashboard(Map.of(), warnings, List.of(view("c1", false)),
                        Map.of("holder", "did:web:wallet:holder")), "nav", "dashboard");

        var html = renderer.render("dashboard", values);

        assertThat(html).contains("<td><span class=\"did\">did:web:wallet:holder</span><span class=\"list-context-id small muted\">ID: <span class=\"mono\">holder</span></span></td>")
                .contains("<a class=\"did\" href=\"/ui/participants/view?id=holder&amp;tab=credentials\">did:web:wallet:holder</a>")
                // unknown participant: the id itself, without a second id line
                .contains("<td><span class=\"did\">no-did</span></td>");
    }

    private static Map<String, Object> checkModel(RevocationCheck.Result check, String walletState) {
        return UiTestFixtures.fragmentModel("participantId", "holder", "credentialId", "cred-1", "check", check, "walletState", walletState);
    }

    private static CredentialView view(String id, boolean withStatus) {
        var builder = VerifiableCredential.Builder.newInstance()
                .type("VerifiableCredential").type("MembershipCredential")
                .issuer(new Issuer("did:web:issuer"))
                .issuanceDate(Instant.parse("2026-01-01T00:00:00Z"))
                .credentialSubject(CredentialSubject.Builder.newInstance().id("did:web:holder").claim("k", "v").build());
        if (withStatus) {
            builder.credentialStatus(new CredentialStatus("https://issuer/list#7", "BitstringStatusListEntry",
                    Map.of("statusPurpose", "revocation", "statusListIndex", "7", "statusListCredential", "https://issuer/list")));
        }
        return new CredentialView(VerifiableCredentialResource.Builder.newHolder()
                .id(id).issuerId("did:web:issuer").holderId("did:web:holder").participantContextId("holder")
                .credential(new VerifiableCredentialContainer("raw", CredentialFormat.VC1_0_JWT, builder.build()))
                .build());
    }
}
