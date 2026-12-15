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

package org.construct_x.wallet.extension.adminui.facade;

import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.eclipse.edc.identityhub.spi.credential.request.store.HolderCredentialRequestStore;
import org.eclipse.edc.identityhub.spi.did.DidDocumentService;
import org.eclipse.edc.identityhub.spi.did.model.DidResource;
import org.eclipse.edc.identityhub.spi.keypair.KeyPairService;
import org.eclipse.edc.identityhub.spi.keypair.model.KeyPairResource;
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.CredentialRequestManager;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.participantcontext.spi.types.ParticipantContextState;
import org.eclipse.edc.spi.result.ServiceResult;
import org.eclipse.edc.spi.security.Vault;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HolderFacadeTest {

    private final IdentityHubParticipantContextService participants = mock();
    private final DidDocumentService dids = mock();
    private final KeyPairService keys = mock();
    private final Vault vault = mock();
    private final HolderFacade facade = new HolderFacade(participants, dids, keys, mock(CredentialStore.class),
            mock(CredentialRequestManager.class), mock(HolderCredentialRequestStore.class), vault, UiTestFixtures.config());

    @Test
    void deriveParticipantId_likeBruno() {
        assertThat(HolderFacade.deriveParticipantId("did:web:consumer-wallet:user:consumer")).isEqualTo("user-consumer");
        assertThat(HolderFacade.deriveParticipantId("did:web:localhost%3A8080:issuer")).isEqualTo("issuer");
        assertThat(HolderFacade.deriveParticipantId("did:web:example.com")).isEqualTo("example.com");
    }

    @Test
    void checkDid_acceptsCompleteDidWebOnly() {
        assertThat(HolderFacade.checkDid("did:web:consumer-wallet:user:consumer")).isNull();
        assertThat(HolderFacade.checkDid("did:web:localhost%3A8080")).isNull();
        assertThat(HolderFacade.checkDid("did:web:consumer-wallet:")).contains("unvollständig");
        assertThat(HolderFacade.checkDid("did:web:")).contains("unvollständig");
        assertThat(HolderFacade.checkDid("did:web:a::b")).contains("unvollständig");
        assertThat(HolderFacade.checkDid("did:key:z6Mk")).contains("did:web:");
        assertThat(HolderFacade.checkDid("did:web:a b")).contains("Leerzeichen");
        assertThat(HolderFacade.checkDid(" ")).isNotNull();
    }

    @Test
    void checkParticipantId_allowsSafeCharactersOnly() {
        assertThat(HolderFacade.checkParticipantId("user-alpha_1.x")).isNull();
        assertThat(HolderFacade.checkParticipantId("user/alpha")).isNotNull();
        assertThat(HolderFacade.checkParticipantId("user alpha")).isNotNull();
        assertThat(HolderFacade.checkParticipantId("a?b")).isNotNull();
        assertThat(HolderFacade.checkParticipantId("")).isNotNull();
    }

    @Test
    void deriveParticipantId_replacesUnsafeCharacters() {
        assertThat(HolderFacade.deriveParticipantId("did:web:localhost%3A8080")).isEqualTo("localhost-3A8080");
    }

    @Test
    void freeParticipantId_appendsCounter() {
        participant("user-alpha", List.of());
        participant("user-alpha-2", List.of());
        when(participants.getParticipantContext("user-alpha-3")).thenReturn(ServiceResult.notFound("no"));
        when(participants.getParticipantContext("other")).thenReturn(ServiceResult.notFound("no"));

        assertThat(facade.freeParticipantId("user-alpha")).isEqualTo("user-alpha-3");
        assertThat(facade.freeParticipantId("other")).isEqualTo("other");
    }

    @Test
    void createParticipant_rejectsTakenIdAndDid() {
        participant("user-alpha", List.of());
        when(participants.getParticipantContext("new")).thenReturn(ServiceResult.notFound("no"));
        var did = mock(DidResource.class);
        when(did.getParticipantContextId()).thenReturn("user-alpha");
        when(dids.findById("did:web:w:user:alpha")).thenReturn(did);

        assertThatThrownBy(() -> facade.createParticipant(newParticipant("user-alpha", "did:web:w:user:other")))
                .isInstanceOf(UiException.class).hasMessageContaining("schon vergeben");
        assertThatThrownBy(() -> facade.createParticipant(newParticipant("new", "did:web:w:user:alpha")))
                .isInstanceOf(UiException.class).hasMessageContaining("Participant 'user-alpha'");
        assertThatThrownBy(() -> facade.createParticipant(newParticipant("bad/id", "did:web:w:user:x")))
                .isInstanceOf(UiException.class).hasMessageContaining("Buchstaben");
        verify(participants, never()).createParticipantContext(any());
    }

    private static HolderFacade.NewParticipant newParticipant(String id, String did) {
        return new HolderFacade.NewParticipant(id, did, "", "", "Ed25519", "", "", true);
    }

    @Test
    void superUsers_areProtected() {
        participant("super-user", List.of());
        participant("other-admin", List.of("identity-api:admin", "issuer-admin-api:admin"));
        participant("me", List.of());
        participant("plain", List.of());

        assertThat(facade.participant("super-user", "me").isProtected()).isTrue();
        assertThat(facade.participant("other-admin", "me").isProtected()).isTrue();
        assertThat(facade.participant("me", "me").isProtected()).isTrue();
        assertThat(facade.participant("plain", "me").isProtected()).isFalse();
    }

    @Test
    void participants_hideSuperUsersUnlessRequested() {
        var all = List.of(participant("super-user", List.of()),
                participant("other-admin", List.of("identity-api:admin", "issuer-admin-api:admin")),
                participant("me", List.of()),
                participant("plain", List.of()));
        when(participants.query(any())).thenReturn(ServiceResult.success(all));

        assertThat(facade.participants("me", false)).extracting(Views.ParticipantView::id).containsExactly("plain");
        assertThat(facade.participants("me", true)).hasSize(4);
        assertThat(facade.hiddenIds("me", false)).containsExactlyInAnyOrder("super-user", "other-admin", "me");
        assertThat(facade.hiddenIds("me", true)).isEmpty();
    }

    @Test
    void protectedParticipant_cannotBeDeletedDeactivatedOrRekeyed() {
        participant("super-user", List.of());

        assertThatThrownBy(() -> facade.deleteParticipant("super-user", "me")).isInstanceOf(UiException.class);
        assertThatThrownBy(() -> facade.setActive("super-user", false, "me")).isInstanceOf(UiException.class);
        assertThatThrownBy(() -> facade.regenerateToken("super-user", "me")).isInstanceOf(UiException.class);
        assertThatThrownBy(() -> facade.setScopes("super-user", "x", "me")).isInstanceOf(UiException.class);
        verify(participants, never()).deleteParticipantContext(anyString());
        verify(participants, never()).regenerateApiToken(anyString());
    }

    @Test
    void rotateKey_rejectsNegativeOrHugeDuration() {
        for (var duration : new long[]{-1, HolderFacade.MAX_ROTATION_SECONDS + 1, Long.MAX_VALUE}) {
            assertThatThrownBy(() -> facade.rotateKey("mine", "key-1", "key-2", "alias-2", "Ed25519", duration))
                    .as("%d", duration).isInstanceOf(UiException.class).hasMessageContaining("Restgültigkeit");
        }
        verify(keys, never()).rotateKeyPair(anyString(), any(), anyLong());
    }

    @Test
    void keyOfAnotherParticipant_isNotRevoked() {
        var key = mock(KeyPairResource.class);
        when(key.getParticipantContextId()).thenReturn("other");
        when(keys.query(any())).thenReturn(ServiceResult.success(List.of(key)));

        assertThatThrownBy(() -> facade.revokeKey("mine", "key-1")).isInstanceOf(UiException.class);
        verify(keys, never()).revokeKey(anyString(), any());
    }

    @Test
    void didOfAnotherParticipant_isNotPublished() {
        var did = mock(DidResource.class);
        when(did.getParticipantContextId()).thenReturn("other");
        when(dids.findById("did:web:x")).thenReturn(did);

        assertThatThrownBy(() -> facade.publishDid("mine", "did:web:x", true)).isInstanceOf(UiException.class);
        verify(dids, never()).publish(anyString());
    }

    @Test
    void requestCredential_rejectsBareTypePrefix() {
        var holder = participant("holder", List.of());
        when(participants.getParticipantContext("holder")).thenReturn(ServiceResult.success(holder));

        assertThatThrownBy(() -> facade.requestCredential("holder", "did:web:issuer", "def-1", IssuerFacade.CREDENTIAL_TYPE_PREFIX, "VC1_0_JWT"))
                .isInstanceOf(UiException.class).hasMessageContaining("Credential-Typ unvollständig");
    }

    @Test
    void revealApiKey_readsVault_butNotForSuperUser() {
        var pc = participant("consumer", List.of());
        when(pc.getApiTokenAlias()).thenReturn("consumer-apikey");
        when(vault.resolveSecret("consumer", "consumer-apikey")).thenReturn("Y29uc3VtZXI.key");
        assertThat(facade.revealApiKey("consumer", "admin")).isEqualTo("Y29uc3VtZXI.key");

        participant("super-user", List.of());
        assertThatThrownBy(() -> facade.revealApiKey("super-user", "admin")).isInstanceOf(UiException.class);
        verify(vault, never()).resolveSecret(any(), org.mockito.ArgumentMatchers.eq("super-user-apikey"));
    }

    @Test
    void revealStsSecret_failsWithoutSecret() {
        var pc = participant("consumer", List.of());
        when(pc.clientSecretAlias()).thenReturn("consumer-sts-client-secret");
        when(vault.resolveSecret("consumer", "consumer-sts-client-secret")).thenReturn(null);
        assertThatThrownBy(() -> facade.revealStsSecret("consumer")).isInstanceOf(UiException.class).hasMessageContaining("kein STS-Client-Secret");
    }

    @Test
    void regenerateStsSecret_storesRandomSecretUnderClientSecretAlias() {
        var pc = participant("consumer", List.of());
        when(pc.clientSecretAlias()).thenReturn("consumer-sts-client-secret");
        when(vault.storeSecret(anyString(), anyString(), anyString())).thenReturn(org.eclipse.edc.spi.result.Result.success());

        var first = facade.regenerateStsSecret("consumer");
        var second = facade.regenerateStsSecret("consumer");

        assertThat(first).hasSize(43).isNotEqualTo(second);
        verify(vault).storeSecret("consumer", "consumer-sts-client-secret", first);
    }

    @Test
    void setStsSecret_validatesValue() {
        var pc = participant("consumer", List.of());
        when(pc.clientSecretAlias()).thenReturn("consumer-sts-client-secret");
        when(vault.storeSecret(anyString(), anyString(), anyString())).thenReturn(org.eclipse.edc.spi.result.Result.success());

        assertThatThrownBy(() -> facade.setStsSecret("consumer", "short")).isInstanceOf(UiException.class).hasMessageContaining("16");
        assertThatThrownBy(() -> facade.setStsSecret("consumer", " padded-secret-value ")).isInstanceOf(UiException.class);
        verify(vault, never()).storeSecret(anyString(), anyString(), anyString());

        facade.setStsSecret("consumer", "a-long-enough-secret");
        verify(vault).storeSecret("consumer", "consumer-sts-client-secret", "a-long-enough-secret");
    }

    @Test
    void setScopes_neverAddsAdminScopes() {
        participant("plain", List.of("read"));

        assertThatThrownBy(() -> facade.setScopes("plain", "read identity-api:admin", "me"))
                .isInstanceOf(UiException.class).hasMessageContaining("identity-api:admin");
        assertThatThrownBy(() -> facade.setScopes("plain", "issuer-admin-api:admin,identity-api:admin", "me"))
                .isInstanceOf(UiException.class);
        verify(participants, never()).updateParticipant(anyString(), any());
    }

    @Test
    void setScopes_keepsOrRemovesExistingAdminScope() {
        participant("half-admin", List.of("identity-api:admin", "read"));
        when(participants.updateParticipant(anyString(), any())).thenReturn(ServiceResult.success());

        facade.setScopes("half-admin", "identity-api:admin write", "me");
        facade.setScopes("half-admin", "write", "me");

        verify(participants, times(2)).updateParticipant(eq("half-admin"), any());
    }

    private IdentityHubParticipantContext participant(String id, List<String> scopes) {
        var pc = mock(IdentityHubParticipantContext.class);
        when(pc.getParticipantContextId()).thenReturn(id);
        when(pc.getScopes()).thenReturn(scopes);
        when(pc.getStateAsEnum()).thenReturn(ParticipantContextState.ACTIVATED);
        when(participants.getParticipantContext(id)).thenReturn(ServiceResult.success(pc));
        return pc;
    }
}
