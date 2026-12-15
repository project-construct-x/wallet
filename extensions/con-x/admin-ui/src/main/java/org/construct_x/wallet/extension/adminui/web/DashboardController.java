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
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.facade.DashboardFacade;

import static org.construct_x.wallet.extension.adminui.web.UiSupport.model;

/**
 * Start page: totals and warnings.
 */
@Path("/")
public class DashboardController {

    private final UiSupport ui;
    private final DashboardFacade dashboard;

    public DashboardController(UiSupport ui, DashboardFacade dashboard) {
        this.ui = ui;
        this.dashboard = dashboard;
    }

    @GET
    public Response dashboard(@Context HttpServletRequest request) {
        return ui.page(request, "dashboard", () -> model("nav", "dashboard", "dashboard", dashboard.build(ui.principal(request), ui.showSuperUsers(request))));
    }

    /**
     * Sidebar switch "Super-User anzeigen": session-scoped, off after every login.
     */
    @POST
    @Path("view/super-users")
    public Response superUsers(@Context HttpServletRequest request, @FormParam("show") String show, @FormParam("back") String back) {
        return ui.toggleSuperUsers(request, "true".equals(show), back);
    }
}
