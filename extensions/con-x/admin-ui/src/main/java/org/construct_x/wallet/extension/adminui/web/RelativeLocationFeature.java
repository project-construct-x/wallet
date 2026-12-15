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

package org.construct_x.wallet.extension.adminui.web;

import jakarta.ws.rs.core.Feature;
import jakarta.ws.rs.core.FeatureContext;

/**
 * Keeps {@code Location} headers of redirects relative ({@code /ui/}). By default, Jersey turns them into absolute
 * URLs built from the request as it reaches the runtime. Behind a reverse proxy that terminates TLS, this is
 * {@code http://...}: the browser then refuses to follow the redirect after the login form ({@code form-action 'self'}
 * in the CSP), or follows it without sending the {@code SameSite=Strict} session cookie, so the login seems to do
 * nothing. A relative location keeps the scheme, host and port the browser used.
 */
public class RelativeLocationFeature implements Feature {

    /**
     * {@code org.glassfish.jersey.server.ServerProperties.LOCATION_HEADER_RELATIVE_URI_RESOLUTION_DISABLED}, spelled
     * out to avoid a compile dependency on Jersey.
     */
    static final String DISABLE_RELATIVE_LOCATION_RESOLUTION = "jersey.config.server.headers.location.relative.resolution.disabled";

    @Override
    public boolean configure(FeatureContext context) {
        context.property(DISABLE_RELATIVE_LOCATION_RESOLUTION, true);
        return true;
    }
}
