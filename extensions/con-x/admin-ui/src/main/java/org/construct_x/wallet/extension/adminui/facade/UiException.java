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

/**
 * A failure that is shown to the admin as is. The message must not contain secrets.
 */
public class UiException extends RuntimeException {

    private final int status;

    public UiException(String message) {
        this(400, message);
    }

    public UiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public static UiException notFound(String message) {
        return new UiException(404, message);
    }

    public int getStatus() {
        return status;
    }
}
