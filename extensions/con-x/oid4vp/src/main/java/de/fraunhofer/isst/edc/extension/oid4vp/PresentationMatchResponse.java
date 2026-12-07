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

import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;

import java.util.List;

/**
 * Credentials that satisfy a presentation request kept in memory for the follow-up presentation call.
 *
 * @param id      handle of the stored presentation request
 * @param state   {@code state} from the presentation request
 * @param matches matching credentials, one entry per DCQL credential query
 */
public record PresentationMatchResponse(String id, String state, List<QueryMatch> matches) {

    /**
     * Stored credentials that satisfy one DCQL credential query. {@link VerifiableCredentialResource#getId()}
     * is the id sent back when presenting.
     *
     * @param credentialQueryId identifier of the DCQL credential query
     * @param credentials       holder credentials the caller can select
     */
    public record QueryMatch(String credentialQueryId, List<VerifiableCredentialResource> credentials) {

    }
}
