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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.logs.LogBuffer;
import org.eclipse.edc.spi.monitor.Monitor;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.construct_x.wallet.extension.adminui.web.UiSupport.model;

/**
 * Log output of the runtime since its start, from the {@link LogBuffer}. The table is refreshed by htmx polling
 * ({@code poll=1}, which does not extend the session) as long as "live" is checked.
 */
@Path("/logs")
public class LogController {

    static final int ROWS = 500;
    static final int POLL_SECONDS = 3;

    private final UiSupport ui;
    private final LogBuffer buffer;

    public LogController(UiSupport ui, LogBuffer buffer) {
        this.ui = ui;
        this.buffer = buffer;
    }

    @GET
    public Response page(@Context HttpServletRequest request, @QueryParam("level") String level, @QueryParam("q") String search) {
        return ui.page(request, "logs", () -> {
            var model = logModel(level, search, true, false);
            model.put("nav", "logs");
            return model;
        });
    }

    /**
     * Table and poller for htmx: on every filter change and, while live, every few seconds.
     */
    @GET
    @Path("lines")
    public Response lines(@Context HttpServletRequest request, @QueryParam("level") String level, @QueryParam("q") String search,
                          @QueryParam("live") String live) {
        return ui.fragment(request, "logs-lines", () -> logModel(level, search, "1".equals(live), true));
    }

    private Map<String, Object> logModel(String level, String search, boolean live, boolean oob) {
        var minimum = parseLevel(level);
        return model("entries", buffer.newest(minimum, search, ROWS), "level", minimum.name(), "q", search == null ? "" : search,
                "live", live, "oob", oob, "levels", List.of(Monitor.Level.values()), "size", buffer.size(),
                "capacity", LogBuffer.CAPACITY, "dropped", buffer.dropped(), "rows", ROWS, "pollSeconds", POLL_SECONDS);
    }

    static Monitor.Level parseLevel(String level) {
        if (level == null || level.isBlank()) {
            return Monitor.Level.INFO;
        }
        try {
            return Monitor.Level.valueOf(level.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Monitor.Level.INFO;
        }
    }
}
