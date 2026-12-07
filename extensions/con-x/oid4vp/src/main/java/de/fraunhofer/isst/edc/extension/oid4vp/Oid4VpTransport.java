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

import java.io.IOException;
import java.net.URI;

/**
 * Outbound HTTP used to fetch a presentation request and to post the {@code vp_token}.
 */
public interface Oid4VpTransport {

    /**
     * Fetches the document at {@code uri}.
     */
    String get(URI uri) throws IOException;

    /**
     * Posts an {@code application/x-www-form-urlencoded} body.
     */
    Posted postForm(URI uri, String formBody) throws IOException;

    /**
     * Ensures {@code url} is an absolute http or https URI.
     */
    static URI requireHttp(String url) {
        if (url == null || url.isBlank()) {
            throw new Oid4VpPresentationException(400, "Presentation request is missing a URL");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new Oid4VpPresentationException(400, "Presentation request URL is not valid: " + url);
        }
        var scheme = uri.getScheme();
        if (uri.getHost() == null || scheme == null || !(scheme.equals("https") || scheme.equals("http"))) {
            throw new Oid4VpPresentationException(400, "Presentation request URL must be an absolute http or https URL");
        }
        return uri;
    }

    /**
     * Status and body of a direct post.
     *
     * @param status HTTP status
     * @param body   response body, possibly empty
     */
    record Posted(int status, String body) {

    }
}
