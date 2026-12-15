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

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeSet;

/**
 * Serves the UI's CSS, JS and logo from the classpath. Only the listed files are served. Templates link them with
 * {@link #VERSION} as query parameter, so browsers load new files after an update instead of cached ones.
 */
@Path("/static")
public class StaticResourceController {

    private static final Map<String, StaticFile> FILES = Map.of(
            "app.css", new StaticFile("adminui/static/app.css", "text/css;charset=UTF-8"),
            "app.js", new StaticFile("adminui/static/app.js", "text/javascript;charset=UTF-8"),
            "htmx.min.js", new StaticFile("adminui/static/htmx.min.js", "text/javascript;charset=UTF-8"),
            "construct-x-logo.jpg", new StaticFile("adminui/static/construct-x-logo.jpg", "image/jpeg"));

    /**
     * Short hash over all static files; changes exactly when one of them changes.
     */
    public static final String VERSION = computeVersion();

    @GET
    @Path("/{name}")
    public Response file(@PathParam("name") String name) throws IOException {
        // the request only selects an entry; the classpath location comes from the table, never from the request
        var file = FILES.get(name);
        if (file == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        try (var in = StaticResourceController.class.getClassLoader().getResourceAsStream(file.resource())) {
            if (in == null) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }
            return Response.ok(in.readAllBytes(), file.contentType()).build();
        }
    }

    private static String computeVersion() {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (var name : new TreeSet<>(FILES.keySet())) {
                try (var in = StaticResourceController.class.getClassLoader().getResourceAsStream(FILES.get(name).resource())) {
                    if (in != null) {
                        digest.update(in.readAllBytes());
                    }
                }
            }
            return HexFormat.of().formatHex(digest.digest()).substring(0, 12);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record StaticFile(String resource, String contentType) {
    }
}
