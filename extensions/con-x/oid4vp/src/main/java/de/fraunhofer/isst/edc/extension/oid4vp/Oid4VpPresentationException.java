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

/**
 * Failure of the holder-side OpenID4VP flow, carrying the HTTP status the Identity API should return.
 */
public class Oid4VpPresentationException extends RuntimeException {

    private final int status;

    public Oid4VpPresentationException(int status, String message) {
        super(message);
        this.status = status;
    }

    public Oid4VpPresentationException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
