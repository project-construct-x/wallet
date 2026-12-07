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

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Authorization-request parameters that point at an OpenID4VP presentation request.
 * The credential query itself is loaded from {@code request_uri}.
 *
 * @param clientId     {@code client_id} of the verifier
 * @param requestUri   {@code request_uri} where the presentation request is fetched
 * @param state        {@code state} returned with the presentation
 * @param responseType {@code response_type}, {@code vp_token} when set
 * @param responseMode {@code response_mode}, {@code direct_post} when set
 */
public record PresentationRequestParams(
        @JsonProperty("client_id") String clientId,
        @JsonProperty("request_uri") String requestUri,
        @JsonProperty("state") String state,
        @JsonProperty("response_type") String responseType,
        @JsonProperty("response_mode") String responseMode) {

}
