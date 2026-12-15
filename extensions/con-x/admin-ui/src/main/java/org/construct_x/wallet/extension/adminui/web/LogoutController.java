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
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.AdminUiConfig;
import org.construct_x.wallet.extension.adminui.Audit;
import org.construct_x.wallet.extension.adminui.session.SessionStore;

/**
 * Logout. Like every write action, it needs the session and its CSRF token.
 */
@Path("/logout")
public class LogoutController {

    private final UiSupport ui;
    private final SessionStore sessions;
    private final Audit audit;
    private final AdminUiConfig config;

    public LogoutController(UiSupport ui, SessionStore sessions, Audit audit, AdminUiConfig config) {
        this.ui = ui;
        this.sessions = sessions;
        this.audit = audit;
        this.config = config;
    }

    @POST
    public Response logout(@Context HttpServletRequest request) {
        var session = ui.session(request);
        sessions.invalidate(session.getId());
        audit.logout(session.getPrincipal());
        return ui.redirectBuilder("/login?loggedout")
                .header("Set-Cookie", LoginController.cookie(config, "", LoginController.isSecure(request), true))
                .build();
    }
}
