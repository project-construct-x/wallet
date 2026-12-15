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
import org.eclipse.edc.spi.result.ServiceResult;
import org.eclipse.edc.spi.security.Vault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SuperUserAuthenticatorTest {

    private static final String ADMIN_KEY = "YWRtaW4.adminKey"; // base64("admin").adminKey

    private final IdentityHubParticipantContextService participants = mock();
    private final Vault vault = mock();
    private final SuperUserAuthenticator authenticator = new SuperUserAuthenticator(participants, vault);

    @BeforeEach
    void setUp() {
        when(participants.getParticipantContext(anyString())).thenReturn(ServiceResult.notFound("not found"));
    }

    @Test
    void authenticate_succeedsForActiveAdminWithCorrectKey() {
        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);

        var result = authenticator.authenticate(ADMIN_KEY);

        assertThat(result.succeeded()).isTrue();
        assertThat(result.principal()).isEqualTo("admin");
    }

    @Test
    void authenticate_trimsWhitespace() {
        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);

        assertThat(authenticator.authenticate("  " + ADMIN_KEY + "\n").succeeded()).isTrue();
    }

    @Test
    void authenticate_failsForWrongSecret() {
        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);

        assertThat(authenticator.authenticate("YWRtaW4.wrong").succeeded()).isFalse();
    }

    @Test
    void authenticate_failsForMalformedKeys() {
        assertThat(authenticator.authenticate(null).succeeded()).isFalse();
        assertThat(authenticator.authenticate("").succeeded()).isFalse();
        assertThat(authenticator.authenticate("no-dot").succeeded()).isFalse();
        assertThat(authenticator.authenticate("a.b.c").succeeded()).isFalse();
        assertThat(authenticator.authenticate("%%%.secret").succeeded()).isFalse();
    }

    @Test
    void authenticate_failsForUnknownParticipant() {
        assertThat(authenticator.authenticate(ADMIN_KEY).succeeded()).isFalse();
    }

    @Test
    void authenticate_rejectsParticipantKeyWithoutAdminScopes() {
        register("admin", ParticipantContextState.ACTIVATED, List.of("identity-api:admin"), ADMIN_KEY);

        var result = authenticator.authenticate(ADMIN_KEY);

        assertThat(result.succeeded()).isFalse();
        assertThat(result.reason()).contains("admin scopes");
    }

    @Test
    void authenticate_rejectsDeactivatedAdmin() {
        register("admin", ParticipantContextState.DEACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);

        assertThat(authenticator.authenticate(ADMIN_KEY).succeeded()).isFalse();
    }

    @Test
    void authenticate_failsWhenVaultHasNoKey() {
        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, null);

        assertThat(authenticator.authenticate(ADMIN_KEY).succeeded()).isFalse();
    }

    @Test
    void isStillAuthorized_followsStateAndScopes() {
        var fingerprint = SuperUserAuthenticator.fingerprint(ADMIN_KEY);
        assertThat(authenticator.isStillAuthorized("admin", fingerprint)).isFalse();

        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);
        assertThat(authenticator.isStillAuthorized("admin", fingerprint)).isTrue();

        register("admin", ParticipantContextState.DEACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);
        assertThat(authenticator.isStillAuthorized("admin", fingerprint)).isFalse();
    }

    @Test
    void isStillAuthorized_endsWhenKeyWasRegenerated() {
        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, ADMIN_KEY);
        var result = authenticator.authenticate(ADMIN_KEY);
        assertThat(authenticator.isStillAuthorized("admin", result.keyFingerprint())).isTrue();

        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, "YWRtaW4.newKey");
        assertThat(authenticator.isStillAuthorized("admin", result.keyFingerprint())).isFalse();

        register("admin", ParticipantContextState.ACTIVATED, SuperUserAuthenticator.REQUIRED_SCOPES, null);
        assertThat(authenticator.isStillAuthorized("admin", result.keyFingerprint())).isFalse();
        assertThat(authenticator.isStillAuthorized("admin", null)).isFalse();
    }

    private void register(String id, ParticipantContextState state, List<String> scopes, String key) {
        var context = mock(IdentityHubParticipantContext.class);
        when(context.getParticipantContextId()).thenReturn(id);
        when(context.getApiTokenAlias()).thenReturn(id + "-apikey");
        when(context.getStateAsEnum()).thenReturn(state);
        when(context.getScopes()).thenReturn(scopes);
        when(participants.getParticipantContext(id)).thenReturn(ServiceResult.success(context));
        when(vault.resolveSecret(id, id + "-apikey")).thenReturn(key);
    }
}
