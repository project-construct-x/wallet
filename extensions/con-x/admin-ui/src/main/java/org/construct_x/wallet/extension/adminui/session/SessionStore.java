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

package org.construct_x.wallet.extension.adminui.session;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory session store. Sessions expire after a period of inactivity, at the latest after a maximum age however
 * active they are, and are lost on restart.
 */
public class SessionStore {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Duration timeout;
    private final Duration maxAge;
    private final Clock clock;
    private final Map<String, UiSession> sessions = new ConcurrentHashMap<>();

    /**
     * Creates a store whose sessions end after {@code timeout} without activity, or {@code maxAge} after login.
     *
     * @param timeout inactivity timeout
     * @param maxAge  maximum age of a session since login, regardless of activity
     */
    public SessionStore(Duration timeout, Duration maxAge, Clock clock) {
        this.timeout = timeout;
        this.maxAge = maxAge;
        this.clock = clock;
    }

    /**
     * Creates a new session with fresh random id and CSRF token. Called on every login, so a session id never
     * survives a login (no session fixation).
     *
     * @param keyFingerprint SHA-256 of the API key used to log in, see {@link UiSession#getKeyFingerprint()}
     */
    public UiSession create(String principal, byte[] keyFingerprint) {
        removeExpired();
        var session = new UiSession(randomToken(), principal, keyFingerprint, randomToken(), clock.instant());
        sessions.put(session.getId(), session);
        return session;
    }

    /**
     * Looks up a session and extends it. Expired sessions are removed and not returned.
     */
    public Optional<UiSession> find(String id) {
        return find(id, true);
    }

    /**
     * Looks up a session; extends it only if {@code extend} is set. Background requests (live log polling) pass
     * {@code false}, so an open page does not keep an idle session alive.
     */
    public Optional<UiSession> find(String id, boolean extend) {
        if (id == null) {
            return Optional.empty();
        }
        var session = sessions.get(id);
        if (session == null) {
            return Optional.empty();
        }
        var now = clock.instant();
        if (isExpired(session, now)) {
            sessions.remove(id);
            return Optional.empty();
        }
        if (extend) {
            session.touch(now);
        }
        return Optional.of(session);
    }

    public void invalidate(String id) {
        if (id != null) {
            sessions.remove(id);
        }
    }

    public Duration getTimeout() {
        return timeout;
    }

    private void removeExpired() {
        var now = clock.instant();
        sessions.values().removeIf(s -> isExpired(s, now));
    }

    private boolean isExpired(UiSession session, Instant now) {
        return session.getLastAccess().plus(timeout).isBefore(now) || !session.getCreated().plus(maxAge).isAfter(now);
    }

    static String randomToken() {
        var bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
