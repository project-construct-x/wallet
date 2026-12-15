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

package org.construct_x.wallet.extension.adminui;

import jakarta.servlet.http.HttpServletRequest;
import org.construct_x.wallet.extension.adminui.session.SessionStore;
import org.construct_x.wallet.extension.adminui.session.UiSession;
import org.construct_x.wallet.extension.adminui.web.UiSupport;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.when;

/**
 * Shared test setup: configuration, a logged-in session on a mocked request, and template models.
 */
public final class UiTestFixtures {

    private UiTestFixtures() {
    }

    /**
     * UI at {@code /ui} on port 15160, cookie {@code c}, super-user {@code super-user}.
     */
    public static AdminUiConfig config() {
        return config("c", "super-user");
    }

    public static AdminUiConfig config(String cookieName, String superUserId) {
        return new AdminUiConfig(15160, "/ui", Duration.ofMinutes(30), cookieName, superUserId,
                new AdminUiConfig.EndpointDefaults("c", "i"), "did:web:localhost:", "localhost");
    }

    public static SessionStore sessionStore() {
        return new SessionStore(Duration.ofMinutes(30), Duration.ofHours(8), Clock.systemUTC());
    }

    /**
     * Logs {@code admin} in on the (mocked) request, as the authentication filter would, and returns the session.
     */
    public static UiSession loggedIn(HttpServletRequest request) {
        var session = sessionStore().create("admin", new byte[32]);
        when(request.getAttribute(UiSupport.SESSION_ATTRIBUTE)).thenReturn(session);
        return session;
    }

    /**
     * Model of a full page as {@link UiSupport} renders it for {@code admin}, plus the given key/value pairs.
     */
    public static Map<String, Object> pageModel(Object... keyValues) {
        var values = fragmentModel("principal", "admin", "hostname", "localhost", "flashes", List.of(), "assetVersion", "1",
                "currentPath", "/", "showSuperUsers", false);
        values.putAll(UiSupport.model(keyValues));
        return values;
    }

    /**
     * Model of an htmx fragment (CSRF token and formatter), plus the given key/value pairs.
     */
    public static Map<String, Object> fragmentModel(Object... keyValues) {
        var values = UiSupport.model("csrf", "token", "fmt", new UiSupport.Formatter());
        values.putAll(UiSupport.model(keyValues));
        return values;
    }
}
