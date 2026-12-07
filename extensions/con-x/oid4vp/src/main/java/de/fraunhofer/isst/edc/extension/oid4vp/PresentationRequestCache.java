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

package de.fraunhofer.isst.edc.extension.oid4vp;

import de.eecc.oid4vc.oid4vp.request.PublicPresentationRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory store for presentation requests. Requests are short-lived and are dropped after they are presented
 * or after {@link #LIFETIME}.
 */
public class PresentationRequestCache {

    static final Duration LIFETIME = Duration.ofMinutes(10);

    private final Clock clock;
    private final Map<String, StoredRequest> requests = new ConcurrentHashMap<>();

    public PresentationRequestCache(Clock clock) {
        this.clock = clock;
    }

    /**
     * Stores {@code request} for {@code participantContextId} and returns its handle.
     */
    public String store(String participantContextId, PublicPresentationRequest request) {
        purge();
        var id = UUID.randomUUID().toString();
        requests.put(id, new StoredRequest(participantContextId, request, clock.instant().plus(LIFETIME)));
        return id;
    }

    /**
     * Returns the request stored for this participant, or fails when it is missing, expired, or belongs to someone else.
     */
    public PublicPresentationRequest get(String participantContextId, String id) {
        purge();
        var stored = requests.get(id);
        if (stored == null || !participantContextId.equals(stored.participantContextId())) {
            throw new Oid4VpPresentationException(400, "Presentation request was not found");
        }
        return stored.request();
    }

    /**
     * Drops a request after it has been presented.
     */
    public void remove(String id) {
        requests.remove(id);
    }

    private void purge() {
        var now = clock.instant();
        requests.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
    }

    private record StoredRequest(String participantContextId, PublicPresentationRequest request, Instant expiresAt) {

    }
}
