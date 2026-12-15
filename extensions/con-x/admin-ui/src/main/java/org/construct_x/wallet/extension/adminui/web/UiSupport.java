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
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.AdminUiConfig;
import org.construct_x.wallet.extension.adminui.Audit;
import org.construct_x.wallet.extension.adminui.facade.Json;
import org.construct_x.wallet.extension.adminui.facade.UiException;
import org.construct_x.wallet.extension.adminui.facade.Views;
import org.construct_x.wallet.extension.adminui.session.UiSession;
import org.construct_x.wallet.extension.adminui.session.UiSession.Flash;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialStatus;
import org.eclipse.edc.spi.monitor.Monitor;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Shared plumbing of the controllers: rendering with the common model, Post/Redirect/Get with flash messages, and
 * turning failures into messages.
 */
public class UiSupport {

    public static final String SESSION_ATTRIBUTE = "adminui.session";
    public static final MediaType HTML = MediaType.valueOf("text/html;charset=UTF-8");
    public static final String REPLACE_URL_HEADER = "HX-Replace-Url";

    private final TemplateRenderer renderer;
    private final AdminUiConfig config;
    private final UnaryOperator<String> didOfParticipant;
    private final Audit audit;
    private final Monitor monitor;
    private final Formatter formatter = new Formatter();

    public UiSupport(TemplateRenderer renderer, AdminUiConfig config) {
        this(renderer, config, UnaryOperator.identity(), new Audit(new Monitor() { }), new Monitor() { });
    }

    /**
     * Creates the shared plumbing; pages about one participant get its DID looked up for their title.
     *
     * @param didOfParticipant the DID of a participant context id (the id itself if it has none), so that pages name
     *                         a participant by its DID: that is the id the other dataspace participants know
     * @param audit            where write actions are recorded
     * @param monitor          where unexpected failures are logged with the details the page does not show
     */
    public UiSupport(TemplateRenderer renderer, AdminUiConfig config, UnaryOperator<String> didOfParticipant, Audit audit, Monitor monitor) {
        this.renderer = renderer;
        this.config = config;
        this.didOfParticipant = didOfParticipant;
        this.audit = audit;
        this.monitor = monitor;
    }

    public AdminUiConfig config() {
        return config;
    }

    public UiSession session(HttpServletRequest request) {
        var session = (UiSession) request.getAttribute(SESSION_ATTRIBUTE);
        if (session == null) {
            throw new IllegalStateException("No UI session on an authenticated route");
        }
        return session;
    }

    public String principal(HttpServletRequest request) {
        return session(request).getPrincipal();
    }

    /**
     * Sidebar switch "Super-User anzeigen" of the current session.
     */
    public boolean showSuperUsers(HttpServletRequest request) {
        return session(request).isShowSuperUsers();
    }

    /**
     * Turns the sidebar switch on or off and redirects back to {@code back}, a UI-relative path taken from the form.
     * Anything that is not a plain path under the UI (absolute URL, {@code //host}, backslashes) falls back to the
     * dashboard, so the form cannot be used as an open redirect.
     */
    public Response toggleSuperUsers(HttpServletRequest request, boolean show, String back) {
        session(request).setShowSuperUsers(show);
        var safe = back != null && back.startsWith("/") && !back.startsWith("//") && !back.contains("\\") &&
                back.chars().noneMatch(Character::isISOControl);
        return redirect(safe ? back : "/");
    }

    /**
     * Renders a page for a logged-in user. The model supplier runs here, so a {@link UiException} it throws becomes
     * an error page with the matching status.
     */
    public Response page(HttpServletRequest request, String template, Supplier<Map<String, Object>> model) {
        return pageBuilder(request, template, model, currentPath(request)).build();
    }

    /**
     * Renders a page in answer to a POST (secrets shown once, a form with its error) and gives {@code urlPath}, a
     * UI-relative GET address, as the page's address. With {@code hx-boost} htmx would otherwise put the POST address
     * into the browser history, and reload or back/forward would then send a GET there (405). The header
     * {@value #REPLACE_URL_HEADER} makes htmx record {@code urlPath} instead; reloading shows that page without the
     * one-time content.
     */
    public Response pageAt(HttpServletRequest request, String urlPath, String template, Supplier<Map<String, Object>> model) {
        return pageBuilder(request, template, model, urlPath).header(REPLACE_URL_HEADER, uiUrl(urlPath)).build();
    }

    private Response.ResponseBuilder pageBuilder(HttpServletRequest request, String template, Supplier<Map<String, Object>> model, String path) {
        var session = session(request);
        try {
            var values = new HashMap<>(model.get());
            values.put("currentPath", path);
            return Response.ok(render(template, session, values), HTML);
        } catch (RuntimeException e) {
            var failure = failure(e);
            var values = new HashMap<String, Object>();
            values.put("message", failure.displayMessage());
            values.put("status", failure.getStatus());
            values.put("currentPath", path);
            return Response.status(failure.getStatus()).type(HTML).entity(render("error", session, values));
        }
    }

    /**
     * Renders a partial template for htmx (e.g. polling). Unlike {@link #page}, flash messages stay in the session for
     * the next full page.
     */
    public Response fragment(HttpServletRequest request, String template, Supplier<Map<String, Object>> model) {
        var session = session(request);
        try {
            var values = new HashMap<>(model.get());
            values.put("csrf", session.getCsrfToken());
            values.put("fmt", formatter);
            values.put("assetVersion", StaticResourceController.VERSION);
            return Response.ok(renderer.render(template, values), HTML).build();
        } catch (RuntimeException e) {
            var failure = failure(e);
            return Response.status(failure.getStatus()).type(MediaType.TEXT_PLAIN_TYPE).entity(failure.displayMessage()).build();
        }
    }

    /**
     * Renders a page without session (login).
     */
    public Response publicPage(String template, Map<String, Object> model, int status) {
        var values = new HashMap<>(model);
        values.put("fmt", formatter);
        values.put("assetVersion", StaticResourceController.VERSION);
        values.put("hostname", config.hostname());
        return Response.status(status).type(HTML).entity(renderer.render(template, values)).build();
    }

    /**
     * Runs a write action, audits it, records a flash message and redirects (Post/Redirect/Get).
     */
    public Response act(HttpServletRequest request, String action, String target, String redirectPath, String successMessage, Runnable work) {
        try {
            audited(request, action, target, work);
            if (successMessage != null) {
                session(request).flash(Flash.Level.SUCCESS, successMessage);
            }
            return redirect(redirectPath);
        } catch (RuntimeException e) {
            return failed(request, e, redirectPath);
        }
    }

    /**
     * Runs a write action and audits it as succeeded or failed; a failure is rethrown for the caller to show.
     */
    public <T> T audited(HttpServletRequest request, String action, String target, Supplier<T> work) {
        var principal = principal(request);
        try {
            var result = work.get();
            audit.action(principal, action, target, true);
            return result;
        } catch (RuntimeException e) {
            audit.action(principal, action, target, false);
            throw e;
        }
    }

    /**
     * {@link #audited(HttpServletRequest, String, String, Supplier)} for an action without result.
     */
    public void audited(HttpServletRequest request, String action, String target, Runnable work) {
        audited(request, action, target, () -> {
            work.run();
            return null;
        });
    }

    /**
     * Records an action whose outcome is not an exception (e.g. a check that answers "failed").
     */
    public void audit(HttpServletRequest request, String action, String target, boolean success) {
        audit.action(principal(request), action, target, success);
    }

    /**
     * Shows a failure as error flash message on the page at {@code redirectPath}.
     */
    public Response failed(HttpServletRequest request, RuntimeException failure, String redirectPath) {
        session(request).flash(Flash.Level.ERROR, failure(failure).displayMessage());
        return redirect(redirectPath);
    }

    public Response redirect(String path) {
        return redirectBuilder(path).build();
    }

    public Response.ResponseBuilder redirectBuilder(String path) {
        return Response.seeOther(URI.create(uiUrl(path)));
    }

    /**
     * A UI-relative path ({@code /participants}) as absolute path under the UI context ({@code /ui/participants}).
     */
    private String uiUrl(String path) {
        return config.path().equals("/") ? path : config.path() + path;
    }

    /**
     * Builds a UI path with URL-encoded query parameters, e.g. {@code link("/participant", "id", x, "tab", "keys")}.
     */
    public static String link(String path, String... keyValues) {
        var builder = new StringBuilder(path);
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            builder.append(i == 0 ? '?' : '&')
                    .append(URLEncoder.encode(keyValues[i], StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(keyValues[i + 1] == null ? "" : keyValues[i + 1], StandardCharsets.UTF_8));
        }
        return builder.toString();
    }

    public static Map<String, Object> model(Object... keyValues) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    /**
     * Finds the user-facing failure in an exception chain; transaction contexts may wrap a {@link UiException}. Any
     * other exception is logged with a short reference, and the admin sees only that reference: messages of foreign
     * exceptions (SQL, vault, HTTP clients) can carry internal details and are not shown on the page.
     */
    public UiException failure(Throwable e) {
        for (var cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof UiException ui) {
                return ui;
            }
            if (cause instanceof UnsupportedOperationException) {
                var reference = logged("Operation not implemented by EDC", e);
                return new UiException(501, "Von EDC nicht implementiert (Referenz %s, Details im Log).".formatted(reference));
            }
        }
        var reference = logged("Unexpected failure", e);
        return new UiException(500, "Unerwarteter Fehler (Referenz %s, Details im Log).".formatted(reference));
    }

    private String logged(String what, Throwable e) {
        var reference = UUID.randomUUID().toString().substring(0, 8);
        monitor.severe("%s [ref=%s]".formatted(what, reference), e);
        return reference;
    }

    /**
     * The request path relative to the UI path, with query string: where the sidebar switch returns to.
     */
    private String currentPath(HttpServletRequest request) {
        var uri = request.getRequestURI();
        var base = config.path();
        var path = !"/".equals(base) && uri.startsWith(base) ? uri.substring(base.length()) : uri;
        if (path.isEmpty()) {
            path = "/";
        }
        return request.getQueryString() == null ? path : path + "?" + request.getQueryString();
    }

    private String render(String template, UiSession session, Map<String, Object> values) {
        // pages about one participant (pid: issuer pages, participantId: holder pages) name it by its DID
        if (values.get("pid") instanceof String pid && !pid.isBlank()) {
            values.putIfAbsent("pidDid", didOfParticipant.apply(pid));
        }
        if (values.get("participantId") instanceof String participantId && !participantId.isBlank()) {
            values.putIfAbsent("participantDid", didOfParticipant.apply(participantId));
        }
        values.put("showSuperUsers", session.isShowSuperUsers());
        values.put("principal", session.getPrincipal());
        values.put("csrf", session.getCsrfToken());
        values.put("flashes", session.drainFlashes());
        values.put("superUserId", config.superUserId());
        values.put("hostname", config.hostname());
        values.put("fmt", formatter);
        values.put("assetVersion", StaticResourceController.VERSION);
        return renderer.render(template, values);
    }

    /**
     * Formatting helpers available in templates as {@code fmt}.
     */
    public static class Formatter {
        private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneId.of("UTC"));
        private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.of("UTC"));

        public String millis(long epochMillis) {
            return epochMillis <= 0 ? "–" : DATE_TIME.format(Instant.ofEpochMilli(epochMillis));
        }

        public String instant(Instant instant) {
            return instant == null ? "–" : DATE_TIME.format(instant);
        }

        public String logTime(Instant instant) {
            return instant == null ? "–" : LOG_TIME.format(instant);
        }

        public String json(Object value) {
            return Json.pretty(value);
        }

        public String jwt(String raw) {
            return Json.decodeJwt(raw);
        }

        public Object status(CredentialStatus status, String property) {
            return Views.CredentialView.property(status, property);
        }

        public String join(List<String> values) {
            return values == null ? "" : String.join(", ", values);
        }
    }
}
