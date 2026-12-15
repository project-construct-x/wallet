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
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.AdminUiConfig;
import org.construct_x.wallet.extension.adminui.Audit;
import org.construct_x.wallet.extension.adminui.auth.AuthenticationResult;
import org.construct_x.wallet.extension.adminui.auth.LoginThrottle;
import org.construct_x.wallet.extension.adminui.auth.SuperUserAuthenticator;
import org.construct_x.wallet.extension.adminui.session.SessionStore;

import java.util.Arrays;
import java.util.Map;

/**
 * Login with the super-user API key.
 */
@Path("/login")
public class LoginController {

    private final UiSupport ui;
    private final SessionStore sessions;
    private final SuperUserAuthenticator authenticator;
    private final LoginThrottle throttle;
    private final Audit audit;
    private final AdminUiConfig config;

    public LoginController(UiSupport ui, SessionStore sessions, SuperUserAuthenticator authenticator, LoginThrottle throttle, Audit audit, AdminUiConfig config) {
        this.ui = ui;
        this.sessions = sessions;
        this.authenticator = authenticator;
        this.throttle = throttle;
        this.audit = audit;
        this.config = config;
    }

    @GET
    public Response loginPage(@QueryParam("expired") String expired, @QueryParam("loggedout") String loggedOut) {
        String info = null;
        if (expired != null) {
            info = "Die Sitzung ist abgelaufen. Bitte erneut anmelden.";
        } else if (loggedOut != null) {
            info = "Abgemeldet.";
        }
        return ui.publicPage("login", info == null ? Map.of() : Map.of("info", info), 200);
    }

    @POST
    public Response login(@FormParam("apiKey") String apiKey, @Context HttpServletRequest request) {
        var source = request.getRemoteAddr();
        // checks the waiting time and marks the attempt as running in one step: parallel requests can't all pass
        var wait = throttle.tryBegin(source);
        if (!wait.isZero()) {
            audit.loginFailed(source, "throttled");
            return ui.publicPage("login", Map.of("error", "Zu viele Anmeldeversuche. Bitte in %d s erneut versuchen.".formatted(Math.max(1, wait.toSeconds()))), 429);
        }
        AuthenticationResult result;
        try {
            result = authenticator.authenticate(apiKey);
        } catch (RuntimeException e) {
            throttle.recordFailure(source);
            throw e;
        }
        if (!result.succeeded()) {
            throttle.recordFailure(source);
            audit.loginFailed(source, result.reason());
            return ui.publicPage("login", Map.of("error", "Anmeldung fehlgeschlagen. Es sind nur Super-User-Keys mit Admin-Scopes zugelassen."), 401);
        }
        throttle.recordSuccess(source);
        var oldCookie = request.getCookies() == null ? null : Arrays.stream(request.getCookies())
                .filter(c -> config.cookieName().equals(c.getName())).findFirst().orElse(null);
        if (oldCookie != null) {
            sessions.invalidate(oldCookie.getValue());
        }
        var session = sessions.create(result.principal(), result.keyFingerprint());
        audit.loginSucceeded(result.principal(), source);
        return ui.redirectBuilder("/")
                .header("Set-Cookie", cookie(config, session.getId(), isSecure(request), false))
                .build();
    }


    static String cookie(AdminUiConfig config, String value, boolean secure, boolean delete) {
        var path = config.path();
        return "%s=%s; Path=%s; HttpOnly; SameSite=Strict%s%s".formatted(config.cookieName(), value, path,
                secure ? "; Secure" : "", delete ? "; Max-Age=0" : "");
    }

    static boolean isSecure(HttpServletRequest request) {
        return request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
    }
}
