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

import org.eclipse.edc.iam.did.spi.document.DidDocument;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialStatus;
import org.eclipse.edc.identityhub.spi.credential.request.model.HolderCredentialRequest;
import org.eclipse.edc.identityhub.spi.did.model.DidResource;
import org.eclipse.edc.identityhub.spi.keypair.model.KeyPairResource;
import org.eclipse.edc.identityhub.spi.keypair.model.KeyPairState;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Read models handed to the templates.
 */
public final class Views {

    private Views() {
    }

    /**
     * A participant with UI flags.
     *
     * @param context   the participant context
     * @param isProtected true for super-users: no deactivate, delete, token regeneration or scope change
     */
    public record ParticipantView(IdentityHubParticipantContext context, boolean isProtected) {
        public String id() {
            return context.getParticipantContextId();
        }

        /**
         * The DID, which names the participant in the UI; the id if it has none.
         */
        public String did() {
            var did = context.getDid();
            return did == null || did.isBlank() ? id() : did;
        }

        public String state() {
            return context.getStateAsEnum().name();
        }

        public boolean active() {
            return "ACTIVATED".equals(state());
        }
    }

    /**
     * A DID with its publication state.
     *
     * @param resource the stored DID resource
     */
    public record DidView(DidResource resource) {
        public String did() {
            return resource.getDid();
        }

        public String state() {
            return resource.getStateAsEnum().name();
        }

        public boolean published() {
            return "PUBLISHED".equals(state());
        }

        public DidDocument document() {
            return resource.getDocument();
        }
    }

    /**
     * A key pair.
     *
     * @param resource the stored key pair resource
     */
    public record KeyView(KeyPairResource resource) {
        public String state() {
            return KeyPairState.from(resource.getState()).name();
        }

        public boolean active() {
            return resource.getState() == KeyPairState.ACTIVATED.code();
        }

        public boolean revoked() {
            return resource.getState() == KeyPairState.REVOKED.code();
        }
    }

    /**
     * A stored credential, held or issued.
     *
     * @param resource the stored credential resource
     */
    public record CredentialView(VerifiableCredentialResource resource) {
        public String id() {
            return resource.getId();
        }

        public String state() {
            return resource.getStateAsEnum() == null ? "?" : resource.getStateAsEnum().name();
        }

        public List<String> types() {
            var credential = resource.getVerifiableCredential().credential();
            return credential == null || credential.getType() == null ? List.of() :
                    credential.getType().stream().filter(t -> !"VerifiableCredential".equals(t)).toList();
        }

        public String issuer() {
            var credential = resource.getVerifiableCredential().credential();
            return credential == null || credential.getIssuer() == null ? null : credential.getIssuer().id();
        }

        public String subject() {
            var credential = resource.getVerifiableCredential().credential();
            if (credential == null || credential.getCredentialSubject() == null || credential.getCredentialSubject().isEmpty()) {
                return null;
            }
            return credential.getCredentialSubject().get(0).getId();
        }

        public Instant expiration() {
            var credential = resource.getVerifiableCredential().credential();
            if (credential == null) {
                return null;
            }
            return Optional.ofNullable(credential.getExpirationDate()).orElse(credential.getValidUntil());
        }

        public String format() {
            return resource.getVerifiableCredential().format() == null ? null : resource.getVerifiableCredential().format().name();
        }

        public List<CredentialStatus> statusEntries() {
            var credential = resource.getVerifiableCredential().credential();
            return credential == null || credential.getCredentialStatus() == null ? List.of() : credential.getCredentialStatus();
        }

        /**
         * Only credentials with a status list entry of purpose "revocation" can be revoked.
         */
        public boolean revocable() {
            return statusEntries().stream().anyMatch(s -> "revocation".equalsIgnoreCase(String.valueOf(property(s, "statusPurpose"))));
        }

        /**
         * Reads a status entry property by its short name, whether stored compacted or as IRI.
         */
        public static Object property(CredentialStatus status, String name) {
            for (Map.Entry<String, Object> e : status.additionalProperties().entrySet()) {
                if (e.getKey().equals(name) || e.getKey().endsWith("/" + name) || e.getKey().endsWith("#" + name)) {
                    return e.getValue();
                }
            }
            return null;
        }
    }

    /**
     * A credential request of a holder.
     *
     * @param request the stored request
     */
    public record RequestView(HolderCredentialRequest request) {
        public String state() {
            return request.stateAsString();
        }

        public boolean failed() {
            return "ERROR".equals(state());
        }

        /**
         * Not finished yet: the wallet still waits for the issuer (CREATED, REQUESTING, REQUESTED).
         */
        public boolean pending() {
            return PENDING_REQUEST_STATES.contains(state());
        }
    }

    /**
     * How long after its last state change a pending request keeps the request table polling. A failed delivery is not
     * reported back to the holder, so such a request would stay REQUESTED forever.
     */
    public static final Duration REQUEST_POLL_WINDOW = Duration.ofMinutes(2);

    private static final Set<String> PENDING_REQUEST_STATES = Set.of("CREATED", "REQUESTING", "REQUESTED");

    /**
     * Whether the request table should poll: some request is pending and changed its state within
     * {@link #REQUEST_POLL_WINDOW}.
     */
    public static boolean pollRequests(List<RequestView> requests, Instant now) {
        var since = now.minus(REQUEST_POLL_WINDOW).toEpochMilli();
        return requests.stream().anyMatch(r -> r.pending() && r.request().getStateTimestamp() >= since);
    }

    /**
     * Whether some request is pending at all (shown as a hint once polling has stopped).
     */
    public static boolean anyPending(List<RequestView> requests) {
        return requests.stream().anyMatch(RequestView::pending);
    }
}
