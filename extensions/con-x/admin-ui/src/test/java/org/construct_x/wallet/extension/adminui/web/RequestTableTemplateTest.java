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
import org.construct_x.wallet.extension.adminui.facade.Views;
import org.construct_x.wallet.extension.adminui.facade.Views.RequestView;
import org.eclipse.edc.identityhub.spi.credential.request.model.HolderCredentialRequest;
import org.eclipse.edc.identityhub.spi.credential.request.model.HolderRequestState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Polling of the credential request table: when it polls, and the rendered htmx attributes.
 */
class RequestTableTemplateTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

    private final TemplateRenderer renderer = new TemplateRenderer("/ui");

    @Test
    void pollRequests_whilePendingAndRecentlyChanged() {
        assertThat(Views.pollRequests(List.of(request(HolderRequestState.REQUESTED, NOW.minusSeconds(30))), NOW)).isTrue();
        assertThat(Views.pollRequests(List.of(request(HolderRequestState.CREATED, NOW)), NOW)).isTrue();
    }

    @Test
    void pollRequests_notForFinishedOrStaleRequests() {
        assertThat(Views.pollRequests(List.of(), NOW)).isFalse();
        assertThat(Views.pollRequests(List.of(request(HolderRequestState.ISSUED, NOW), request(HolderRequestState.ERROR, NOW)), NOW)).isFalse();
        assertThat(Views.pollRequests(List.of(request(HolderRequestState.REQUESTED, NOW.minusSeconds(121))), NOW)).isFalse();
        assertThat(Views.anyPending(List.of(request(HolderRequestState.REQUESTED, NOW.minusSeconds(121))))).isTrue();
    }

    @Test
    void fragment_live_pollsWithBackgroundParameterAndReplacesItself() {
        var html = renderer.render("request-table", model(true, false, request(HolderRequestState.REQUESTED, NOW)));

        assertThat(html).contains("id=\"request-table\"")
                .contains("hx-get=\"/ui/participants/requests?id=user-consumer&amp;poll=1\"")
                .contains("hx-trigger=\"every 2s\"")
                .contains("hx-swap=\"outerHTML\"")
                .contains("REQUESTED");
    }

    @Test
    void fragment_notLive_hasNoPollingButHintForStalledRequest() {
        var html = renderer.render("request-table", model(false, true, request(HolderRequestState.REQUESTED, NOW.minusSeconds(600))));

        assertThat(html).contains("id=\"request-table\"").doesNotContain("hx-get").doesNotContain("hx-trigger")
                .contains("kein Credential zugestellt");
    }

    private static Map<String, Object> model(boolean live, boolean stalled, RequestView... requests) {
        return UiTestFixtures.fragmentModel("participantId", "user-consumer", "requests", List.of(requests), "live", live, "stalled", stalled);
    }

    private static RequestView request(HolderRequestState state, Instant changed) {
        return new RequestView(HolderCredentialRequest.Builder.newInstance().id("r-" + state).issuerDid("did:web:issuer")
                .participantContextId("user-consumer").requestedCredential("def-1", "T", "VC2_0_JOSE")
                .state(state.code()).stateTimestamp(changed.toEpochMilli()).build());
    }
}
