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

import de.eecc.oid4vc.oid4vp.ClientMetadata;
import de.eecc.oid4vc.oid4vp.DcqlQuery;
import de.eecc.oid4vc.oid4vp.request.PublicPresentationRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Loads the presentation request addressed by {@code request_uri}.
 */
public class PresentationRequestReader {

    private final ObjectMapper mapper;
    private final Oid4VpTransport transport;

    public PresentationRequestReader(ObjectMapper mapper, Oid4VpTransport transport) {
        this.mapper = mapper;
        this.transport = transport;
    }

    /**
     * Fetches the presentation request at {@code request_uri} and fills any parameter the fetched
     * request leaves blank from {@code params}.
     */
    public PublicPresentationRequest read(PresentationRequestParams params) {
        if (params == null || params.requestUri() == null || params.requestUri().isBlank()) {
            throw new Oid4VpPresentationException(400, "Presentation request is missing request_uri");
        }
        return merge(params, fetch(params.requestUri()));
    }

    private PublicPresentationRequest merge(PresentationRequestParams params, PublicPresentationRequest fetched) {
        return new PublicPresentationRequest(
                first(params.clientId(), fetched.clientId()),
                first(params.requestUri(), fetched.requestUri()),
                first(params.state(), fetched.state()),
                first(params.responseType(), fetched.responseType()),
                first(params.responseMode(), fetched.responseMode()),
                fetched.responseUri(),
                fetched.nonce(),
                fetched.dcqlQuery(),
                fetched.clientMetadata());
    }

    private static String first(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    private PublicPresentationRequest fetch(String requestUri) {
        var uri = Oid4VpTransport.requireHttp(requestUri);
        try {
            return fromNode(mapper.readTree(transport.get(uri)));
        } catch (IOException e) {
            throw new Oid4VpPresentationException(502, "Presentation request could not be fetched from " + requestUri, e);
        } catch (Oid4VpPresentationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new Oid4VpPresentationException(400, "Presentation request from " + requestUri + " could not be read", e);
        }
    }

    private PublicPresentationRequest fromNode(JsonNode node) {
        return new PublicPresentationRequest(
                text(node, "client_id"),
                text(node, "request_uri"),
                text(node, "state"),
                text(node, "response_type"),
                text(node, "response_mode"),
                text(node, "response_uri"),
                text(node, "nonce"),
                readNode(node.get("dcql_query"), DcqlQuery.Query.class, "dcql_query"),
                readNode(node.get("client_metadata"), ClientMetadata.class, "client_metadata"));
    }

    private <T> T readNode(JsonNode node, Class<T> type, String field) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isString()) {
            return readJson(node.asString(), type, field);
        }
        try {
            return mapper.convertValue(node, type);
        } catch (RuntimeException e) {
            throw new Oid4VpPresentationException(400, "Presentation request field '" + field + "' could not be read", e);
        }
    }

    private <T> T readJson(String json, Class<T> type, String field) {
        try {
            return mapper.readValue(json, type);
        } catch (RuntimeException e) {
            throw new Oid4VpPresentationException(400, "Presentation request field '" + field + "' could not be read", e);
        }
    }

    private static String text(JsonNode node, String field) {
        var value = node.get(field);
        if (value == null || !value.isString()) {
            return null;
        }
        var text = value.asString();
        return text == null || text.isBlank() ? null : text;
    }
}
