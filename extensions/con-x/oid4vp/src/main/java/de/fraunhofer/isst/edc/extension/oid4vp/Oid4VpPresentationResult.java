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

import java.util.List;

/**
 * Outcome of posting a presentation to the verifier named by the presentation request.
 *
 * @param state        the {@code state} value from the presentation request, when one was sent
 * @param redirectUri  {@code redirect_uri} returned by the verifier, when the direct post response contains one
 * @param presented    credentials included in the {@code vp_token}, one entry per DCQL credential query
 */
public record Oid4VpPresentationResult(String state, String redirectUri, List<PresentedCredential> presented) {

    /**
     * One DCQL credential query and the stored credential that satisfied it.
     *
     * @param credentialQueryId identifier of the DCQL credential query
     * @param credentialId      id of the credential resource included in the presentation
     */
    public record PresentedCredential(String credentialQueryId, String credentialId) {

    }
}
