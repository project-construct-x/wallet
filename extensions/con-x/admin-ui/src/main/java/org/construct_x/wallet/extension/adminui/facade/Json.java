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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON formatting for display. Output is always rendered escaped by the templates.
 */
public final class Json {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private Json() {
    }

    public static String pretty(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException | RuntimeException e) {
            return String.valueOf(value);
        }
    }

    /**
     * Decodes a compact JWT (header and payload, no verification) for display; returns null if it is not a JWT.
     */
    public static String decodeJwt(String raw) {
        if (raw == null) {
            return null;
        }
        var parts = raw.trim().split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            var decoder = Base64.getUrlDecoder();
            var result = new LinkedHashMap<String, Object>();
            result.put("header", MAPPER.readValue(new String(decoder.decode(parts[0]), StandardCharsets.UTF_8), Map.class));
            result.put("payload", MAPPER.readValue(new String(decoder.decode(parts[1]), StandardCharsets.UTF_8), Map.class));
            return MAPPER.writeValueAsString(result);
        } catch (IllegalArgumentException | JsonProcessingException e) {
            return null;
        }
    }
}
