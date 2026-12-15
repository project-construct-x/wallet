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

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.AdminUiConfig;
import org.construct_x.wallet.extension.adminui.auth.SuperUserAuthenticator;
import org.construct_x.wallet.extension.adminui.session.SessionStore;
import org.construct_x.wallet.extension.adminui.session.UiSession;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

/**
 * Guards every UI route except the login page and static files: requires a valid session whose principal is still
 * an active admin, and a matching CSRF token on every state-changing request (form field {@code _csrf} or header
 * {@code X-CSRF-Token}). SameSite cookies do not separate instances on different localhost ports, so the token is
 * the actual CSRF protection.
 */
public class AuthenticationFilter implements ContainerRequestFilter {

    static final String CSRF_FIELD = "_csrf";
    static final String BACKGROUND_PARAM = "poll";
    static final String CSRF_HEADER = "X-CSRF-Token";
    static final int MAX_FORM_BYTES = 2 * 1024 * 1024;
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final SessionStore sessions;
    private final SuperUserAuthenticator authenticator;
    private final AdminUiConfig config;

    public AuthenticationFilter(SessionStore sessions, SuperUserAuthenticator authenticator, AdminUiConfig config) {
        this.sessions = sessions;
        this.authenticator = authenticator;
        this.config = config;
    }

    @Override
    public void filter(ContainerRequestContext request) throws IOException {
        var path = request.getUriInfo().getPath();
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.startsWith("static/") || path.equals("login")) {
            return;
        }

        var cookie = request.getCookies().get(config.cookieName());
        // background polls (poll=1) must not extend the session, otherwise an open log page never times out
        var background = "1".equals(request.getUriInfo().getQueryParameters().getFirst(BACKGROUND_PARAM));
        var session = sessions.find(cookie == null ? null : cookie.getValue(), !background);
        if (session.isEmpty()) {
            request.abortWith(toLogin(request, cookie != null));
            return;
        }
        if (!authenticator.isStillAuthorized(session.get().getPrincipal(), session.get().getKeyFingerprint())) {
            sessions.invalidate(session.get().getId());
            request.abortWith(toLogin(request, true));
            return;
        }
        if (!SAFE_METHODS.contains(request.getMethod()) && !hasValidCsrfToken(request, session.get())) {
            request.abortWith(Response.status(Response.Status.FORBIDDEN).type(MediaType.TEXT_PLAIN_TYPE)
                    .entity("CSRF-Token fehlt oder ist ungültig. Bitte Seite neu laden.").build());
            return;
        }
        request.setProperty(UiSupport.SESSION_ATTRIBUTE, session.get());
    }

    private Response toLogin(ContainerRequestContext request, boolean expired) {
        var target = (config.path().equals("/") ? "" : config.path()) + "/login" + (expired ? "?expired" : "");
        if (request.getHeaderString("HX-Request") != null) {
            return Response.ok().header("HX-Redirect", target).build();
        }
        return Response.seeOther(URI.create(target)).build();
    }

    private boolean hasValidCsrfToken(ContainerRequestContext request, UiSession session) throws IOException {
        var token = request.getHeaderString(CSRF_HEADER);
        if (token == null && request.getMediaType() != null &&
                request.getMediaType().isCompatible(MediaType.APPLICATION_FORM_URLENCODED_TYPE)) {
            token = readFormField(request, CSRF_FIELD);
        }
        return token != null && MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), session.getCsrfToken().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads a field from a urlencoded body and puts the body back, so resource methods can still bind it.
     */
    static String readFormField(ContainerRequestContext request, String field) throws IOException {
        var body = request.getEntityStream().readNBytes(MAX_FORM_BYTES + 1);
        if (body.length > MAX_FORM_BYTES) {
            return null;
        }
        request.setEntityStream(new ByteArrayInputStream(body));
        for (var pair : new String(body, StandardCharsets.US_ASCII).split("&")) {
            var separator = pair.indexOf('=');
            var name = separator < 0 ? pair : pair.substring(0, separator);
            if (URLDecoder.decode(name, StandardCharsets.UTF_8).equals(field)) {
                return separator < 0 ? "" : URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }
}
