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
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.construct_x.wallet.extension.adminui.AdminUiConfig;
import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.construct_x.wallet.extension.adminui.auth.SuperUserAuthenticator;
import org.construct_x.wallet.extension.adminui.session.SessionStore;
import org.construct_x.wallet.extension.adminui.session.UiSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthenticationFilterTest {

    private static final String COOKIE = "con-x-admin-test";

    private final SessionStore sessions = UiTestFixtures.sessionStore();
    private final SuperUserAuthenticator authenticator = mock();
    private final AdminUiConfig config = UiTestFixtures.config(COOKIE, "admin");
    private final AuthenticationFilter filter = new AuthenticationFilter(sessions, authenticator, config);
    private UiSession session;

    @BeforeEach
    void setUp() {
        session = sessions.create("admin", new byte[32]);
        when(authenticator.isStillAuthorized(anyString(), any())).thenReturn(true);
    }

    @Test
    void loginAndStaticFiles_arePublic() throws IOException {
        var login = request("POST", "login", null, null, Map.of());
        var css = request("GET", "static/app.css", null, null, Map.of());

        filter.filter(login);
        filter.filter(css);

        verify(login, never()).abortWith(any());
        verify(css, never()).abortWith(any());
    }

    @Test
    void withoutSession_redirectsToLogin() throws IOException {
        var request = request("GET", "", null, null, Map.of());

        filter.filter(request);

        var response = aborted(request);
        assertThat(response.getStatus()).isEqualTo(303);
        assertThat(response.getLocation().toString()).isEqualTo("/ui/login");
    }

    @Test
    void htmxRequestWithoutSession_getsHxRedirect() throws IOException {
        var request = request("GET", "participants", null, null, Map.of("HX-Request", "true"));

        filter.filter(request);

        assertThat(aborted(request).getHeaderString("HX-Redirect")).isEqualTo("/ui/login");
    }

    @Test
    void getWithSession_passesAndExposesSession() throws IOException {
        var request = request("GET", "participants", session.getId(), null, Map.of());

        filter.filter(request);

        verify(request, never()).abortWith(any());
        verify(request).setProperty(UiSupport.SESSION_ATTRIBUTE, session);
    }

    @Test
    void backgroundPoll_passesWithoutExtendingSession() throws IOException {
        var store = spy(sessions);
        var pollingFilter = new AuthenticationFilter(store, authenticator, config);
        var request = request("GET", "logs/lines?poll=1&live=1", session.getId(), null, Map.of());

        pollingFilter.filter(request);

        verify(request, never()).abortWith(any());
        verify(store).find(session.getId(), false);
    }

    @Test
    void principalNoLongerAdmin_invalidatesSession() throws IOException {
        when(authenticator.isStillAuthorized(eq("admin"), any())).thenReturn(false);
        var request = request("GET", "participants", session.getId(), null, Map.of());

        filter.filter(request);

        assertThat(aborted(request).getLocation().toString()).isEqualTo("/ui/login?expired");
        assertThat(sessions.find(session.getId())).isEmpty();
    }

    @Test
    void postWithoutCsrfToken_isForbidden() throws IOException {
        var request = request("POST", "participants/delete", session.getId(), "id=x", Map.of());

        filter.filter(request);

        assertThat(aborted(request).getStatus()).isEqualTo(403);
    }

    @Test
    void postWithWrongCsrfToken_isForbidden() throws IOException {
        var request = request("POST", "participants/delete", session.getId(), "id=x&_csrf=wrong", Map.of());

        filter.filter(request);

        assertThat(aborted(request).getStatus()).isEqualTo(403);
    }

    @Test
    void postWithFormToken_passes_andBodyIsRestored() throws IOException {
        var body = "id=a%20b&_csrf=" + session.getCsrfToken();
        var request = request("POST", "participants/delete", session.getId(), body, Map.of());
        var restored = ArgumentCaptor.forClass(InputStream.class);

        filter.filter(request);

        verify(request, never()).abortWith(any());
        verify(request).setEntityStream(restored.capture());
        assertThat(new String(restored.getValue().readAllBytes(), StandardCharsets.US_ASCII)).isEqualTo(body);
    }

    @Test
    void postWithHeaderToken_passes() throws IOException {
        var request = request("POST", "logout", session.getId(), "", Map.of(AuthenticationFilter.CSRF_HEADER, session.getCsrfToken()));

        filter.filter(request);

        verify(request, never()).abortWith(any());
    }

    @Test
    void tokenOfAnotherSession_isForbidden() throws IOException {
        var other = sessions.create("admin", new byte[32]);
        var request = request("POST", "logout", session.getId(), "_csrf=" + other.getCsrfToken(), Map.of());

        filter.filter(request);

        assertThat(aborted(request).getStatus()).isEqualTo(403);
    }

    private ContainerRequestContext request(String method, String path, String sessionId, String form, Map<String, String> headers) {
        var request = mock(ContainerRequestContext.class);
        var uriInfo = mock(UriInfo.class);
        var query = new MultivaluedHashMap<String, String>();
        var queryStart = path.indexOf('?');
        if (queryStart >= 0) {
            for (var pair : path.substring(queryStart + 1).split("&")) {
                var parts = pair.split("=", 2);
                query.add(parts[0], parts.length > 1 ? parts[1] : "");
            }
            path = path.substring(0, queryStart);
        }
        when(uriInfo.getPath()).thenReturn(path);
        when(uriInfo.getQueryParameters()).thenReturn(query);
        when(request.getUriInfo()).thenReturn(uriInfo);
        when(request.getMethod()).thenReturn(method);
        var cookies = new HashMap<String, Cookie>();
        if (sessionId != null) {
            cookies.put(COOKIE, new Cookie.Builder(COOKIE).value(sessionId).build());
        }
        when(request.getCookies()).thenReturn(cookies);
        headers.forEach((k, v) -> when(request.getHeaderString(eq(k))).thenReturn(v));
        if (form != null) {
            when(request.getMediaType()).thenReturn(MediaType.APPLICATION_FORM_URLENCODED_TYPE);
            when(request.getEntityStream()).thenReturn(new ByteArrayInputStream(form.getBytes(StandardCharsets.US_ASCII)));
        }
        return request;
    }

    private static Response aborted(ContainerRequestContext request) {
        var captor = ArgumentCaptor.forClass(Response.class);
        verify(request).abortWith(captor.capture());
        return captor.getValue();
    }
}
