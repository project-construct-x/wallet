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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A login session. Holds the principal, the CSRF token and one-shot flash messages; never the API key.
 */
public class UiSession {

    private final String id;
    private final String principal;
    private final String csrfToken;
    private final byte[] keyFingerprint;
    private final Instant created;
    private final List<Flash> flashes = new ArrayList<>();
    private volatile Instant lastAccess;
    private volatile boolean showSuperUsers;

    UiSession(String id, String principal, byte[] keyFingerprint, String csrfToken, Instant created) {
        this.id = id;
        this.principal = principal;
        this.keyFingerprint = keyFingerprint == null ? null : keyFingerprint.clone();
        this.csrfToken = csrfToken;
        this.created = created;
        this.lastAccess = created;
    }

    /**
     * SHA-256 of the API key used at login (never the key itself), to end the session when the key changes.
     */
    public byte[] getKeyFingerprint() {
        return keyFingerprint == null ? null : keyFingerprint.clone();
    }

    Instant getCreated() {
        return created;
    }

    public String getId() {
        return id;
    }

    public String getPrincipal() {
        return principal;
    }

    public String getCsrfToken() {
        return csrfToken;
    }

    /**
     * Whether lists and overviews include super-user participants. Off for every new session.
     */
    public boolean isShowSuperUsers() {
        return showSuperUsers;
    }

    public void setShowSuperUsers(boolean showSuperUsers) {
        this.showSuperUsers = showSuperUsers;
    }

    Instant getLastAccess() {
        return lastAccess;
    }

    void touch(Instant now) {
        lastAccess = now;
    }

    public synchronized void flash(Flash.Level level, String message) {
        flashes.add(new Flash(level, message));
    }

    /**
     * Returns and clears the pending flash messages.
     */
    public synchronized List<Flash> drainFlashes() {
        var copy = List.copyOf(flashes);
        flashes.clear();
        return copy;
    }

    /**
     * A message shown once on the next rendered page.
     *
     * @param level   severity
     * @param message text, rendered escaped
     */
    public record Flash(Level level, String message) {

        public enum Level { SUCCESS, ERROR, INFO }

        public String cssClass() {
            return level.name().toLowerCase();
        }
    }
}
