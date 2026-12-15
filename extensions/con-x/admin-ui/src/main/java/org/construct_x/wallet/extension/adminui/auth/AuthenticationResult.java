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

package org.construct_x.wallet.extension.adminui.auth;

/**
 * Outcome of a login attempt.
 *
 * @param principal      the participant context id of the authenticated principal, or {@code null} on failure
 * @param keyFingerprint SHA-256 of the API key used, kept in the session to notice a key change; {@code null} on failure
 * @param reason         reason of a failure, for the audit log only (never shown to the user)
 */
public record AuthenticationResult(String principal, byte[] keyFingerprint, String reason) {

    public static AuthenticationResult success(String principal, byte[] keyFingerprint) {
        return new AuthenticationResult(principal, keyFingerprint, null);
    }

    public static AuthenticationResult failure(String reason) {
        return new AuthenticationResult(null, null, reason);
    }

    public boolean succeeded() {
        return principal != null;
    }
}
