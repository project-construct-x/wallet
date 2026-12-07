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
 * Credentials the caller selected for a stored presentation request.
 *
 * @param credentials one or more credentials, each naming the DCQL query it answers
 */
public record PresentCredentialsRequest(List<CredentialSelection> credentials) {

    /**
     * A stored credential chosen for one DCQL credential query.
     *
     * @param credentialQueryId identifier of the DCQL credential query
     * @param id                {@code id} of the stored credential returned by the match call
     */
    public record CredentialSelection(String credentialQueryId, String id) {

    }
}
