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

import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.participantcontext.spi.types.ParticipantContextState;
import org.eclipse.edc.spi.security.Vault;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;

/**
 * Checks an API key the same way the {@code x-api-key} filter of the Identity API does, but stricter: the key has the
 * form {@code base64(participantContextId).secret}; the participant must exist, be active and hold both admin scopes;
 * the key is compared in constant time against the one stored in the vault.
 * <p>
 * The upstream {@code ParticipantServicePrincipalResolver} is package-private and not injectable, and checks neither
 * the participant state nor compares in constant time, so this is a re-implementation.
 */
public class SuperUserAuthenticator {

    public static final List<String> REQUIRED_SCOPES = List.of("identity-api:admin", "issuer-admin-api:admin");

    private final IdentityHubParticipantContextService participantContextService;
    private final Vault vault;

    public SuperUserAuthenticator(IdentityHubParticipantContextService participantContextService, Vault vault) {
        this.participantContextService = participantContextService;
        this.vault = vault;
    }

    public AuthenticationResult authenticate(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return AuthenticationResult.failure("empty key");
        }
        var key = apiKey.trim();
        var tokens = key.split("\\.");
        if (tokens.length != 2) {
            return AuthenticationResult.failure("malformed key");
        }
        String principal;
        try {
            principal = new String(Base64.getDecoder().decode(tokens[0]), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return AuthenticationResult.failure("malformed key");
        }

        var participant = participantContextService.getParticipantContext(principal);
        if (participant.failed()) {
            return AuthenticationResult.failure("unknown principal");
        }
        var context = participant.getContent();
        var stored = vault.resolveSecret(context.getParticipantContextId(), context.getApiTokenAlias());
        if (stored == null || !MessageDigest.isEqual(stored.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            return AuthenticationResult.failure("wrong key for " + principal);
        }
        if (!isAdmin(context)) {
            return AuthenticationResult.failure("principal %s is not active or lacks admin scopes".formatted(principal));
        }
        return AuthenticationResult.success(context.getParticipantContextId(), fingerprint(key));
    }

    /**
     * Re-checked on every request: the principal still exists, is active, holds both admin scopes, and its API key in
     * the vault is still the one used at login. A regenerated key thus ends all UI sessions opened with the old one.
     *
     * @param keyFingerprint {@link #fingerprint} of the key used at login
     */
    public boolean isStillAuthorized(String principal, byte[] keyFingerprint) {
        if (keyFingerprint == null) {
            return false;
        }
        var participant = participantContextService.getParticipantContext(principal);
        if (participant.failed() || !isAdmin(participant.getContent())) {
            return false;
        }
        var context = participant.getContent();
        var stored = vault.resolveSecret(context.getParticipantContextId(), context.getApiTokenAlias());
        return stored != null && MessageDigest.isEqual(fingerprint(stored), keyFingerprint);
    }

    /**
     * SHA-256 of an API key: what the session keeps instead of the key itself.
     */
    static byte[] fingerprint(String key) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isAdmin(IdentityHubParticipantContext context) {
        var scopes = context.getScopes();
        return context.getStateAsEnum() == ParticipantContextState.ACTIVATED &&
                scopes != null && scopes.containsAll(REQUIRED_SCOPES);
    }
}
