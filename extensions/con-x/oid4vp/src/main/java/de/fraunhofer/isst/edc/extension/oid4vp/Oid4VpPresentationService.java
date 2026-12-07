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

import de.eecc.oid4vc.oid4vp.Constants;
import de.eecc.oid4vc.oid4vp.DcqlQuery;
import de.eecc.oid4vc.oid4vp.VpTokenResponse;
import de.eecc.oid4vc.oid4vp.request.PublicPresentationRequest;
import de.eecc.oid4vc.oid4vp.verifier.VerifierResponseErrors;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialFormat;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.generator.PresentationCreatorRegistry;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.eclipse.edc.jwt.spi.JwtRegisteredClaimNames;
import org.eclipse.edc.spi.monitor.Monitor;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Holder-side OpenID4VP: match a DCQL query against stored credentials, then sign the credentials the caller selects.
 *
 * <p>The presentation request is fetched from {@code request_uri} and kept in memory. The caller picks credential
 * references from the match result and the signed presentation is posted to {@code response_uri}. DCP presentation
 * queries stay on the credentials API.
 */
public class Oid4VpPresentationService {

    private final PresentationRequestReader reader;
    private final DcqlCredentialSelector selector;
    private final PresentationCreatorRegistry presentationCreatorRegistry;
    private final PresentationRequestCache requests;
    private final Oid4VpTransport transport;
    private final ObjectMapper mapper;
    private final Monitor monitor;

    public Oid4VpPresentationService(PresentationRequestReader reader, DcqlCredentialSelector selector,
                                     PresentationCreatorRegistry presentationCreatorRegistry, PresentationRequestCache requests,
                                     Oid4VpTransport transport, ObjectMapper mapper, Monitor monitor) {
        this.reader = reader;
        this.selector = selector;
        this.presentationCreatorRegistry = presentationCreatorRegistry;
        this.requests = requests;
        this.transport = transport;
        this.mapper = mapper;
        this.monitor = monitor;
    }

    /**
     * Fetches the presentation request, stores it, and returns the credentials that match each DCQL query.
     */
    public PresentationMatchResponse open(String participantContextId, PresentationRequestParams params) {
        var request = reader.read(params);
        validate(request);
        var id = requests.store(participantContextId, request);
        var matches = new ArrayList<PresentationMatchResponse.QueryMatch>();
        for (var query : presentableQueries(request)) {
            var found = selector.findMatching(participantContextId, query);
            monitor.info("OID4VP credential matching: " + found.size() + " credentials found for query " + query.id());
            matches.add(new PresentationMatchResponse.QueryMatch(query.id(), List.copyOf(found)));
        }
        return new PresentationMatchResponse(id, request.state(), List.copyOf(matches));
    }

    /**
     * Signs the selected credentials for a stored presentation request and posts the {@code vp_token}.
     *
     * @return the request {@code state}, the verifier {@code redirect_uri} when one was returned, and the
     *         credential used for each query
     */
    public Oid4VpPresentationResult present(String participantContextId, String requestId, PresentCredentialsRequest selection) {
        var request = requests.get(participantContextId, requestId);
        var selected = selections(selection);
        var queries = presentableQueries(request);
        var queryIds = queries.stream().map(DcqlQuery.CredentialQuery::id).collect(Collectors.toSet());
        for (var queryId : selected.keySet()) {
            if (!queryIds.contains(queryId)) {
                throw new Oid4VpPresentationException(400, "DCQL query '%s' is not part of the presentation request".formatted(queryId));
            }
        }
        var presented = new ArrayList<Oid4VpPresentationResult.PresentedCredential>();
        var presentations = new LinkedHashMap<String, List<Object>>();
        for (var query : queries) {
            var chosen = selected.get(query.id());
            if (chosen == null || chosen.isEmpty()) {
                throw new Oid4VpPresentationException(400, "Select a credential for DCQL query '%s'".formatted(query.id()));
            }
            var matches = selector.findMatching(participantContextId, query).stream()
                    .collect(Collectors.toMap(VerifiableCredentialResource::getId, credential -> credential, (left, right) -> left));
            var values = new ArrayList<Object>();
            for (var credentialId : chosen) {
                var credential = matches.get(credentialId);
                if (credential == null) {
                    throw new Oid4VpPresentationException(400,
                            "Credential '%s' does not match DCQL query '%s'".formatted(credentialId, query.id()));
                }
                values.add(presentationValue(sign(participantContextId, credential.getVerifiableCredential().format(), credential, request)));
                presented.add(new Oid4VpPresentationResult.PresentedCredential(query.id(), credential.getId()));
            }
            presentations.put(query.id(), List.copyOf(values));
        }
        var redirectUri = deliverPresentation(request, new VpTokenResponse.VpToken(presentations));
        requests.remove(requestId);
        return new Oid4VpPresentationResult(request.state(), redirectUri, List.copyOf(presented));
    }

    private Map<String, List<String>> selections(PresentCredentialsRequest selection) {
        if (selection == null || selection.credentials() == null || selection.credentials().isEmpty()) {
            throw new Oid4VpPresentationException(400, "Select at least one credential");
        }
        var byQuery = new LinkedHashMap<String, List<String>>();
        for (var chosen : selection.credentials()) {
            if (chosen == null || chosen.credentialQueryId() == null || chosen.credentialQueryId().isBlank() || chosen.id() == null || chosen.id().isBlank()) {
                throw new Oid4VpPresentationException(400, "Each selected credential needs a query id and a credential id");
            }
            byQuery.computeIfAbsent(chosen.credentialQueryId(), key -> new ArrayList<>());
            var ids = byQuery.get(chosen.credentialQueryId());
            if (!ids.contains(chosen.id())) {
                ids.add(chosen.id());
            }
        }
        return byQuery;
    }

    private void validate(PublicPresentationRequest request) {
        if (request.clientId() == null || request.clientId().isBlank()) {
            throw new Oid4VpPresentationException(400, "Presentation request is missing client_id");
        }
        if (request.nonce() == null || request.nonce().isBlank()) {
            throw new Oid4VpPresentationException(400, "Presentation request is missing nonce");
        }
        if (request.responseUri() == null || request.responseUri().isBlank()) {
            throw new Oid4VpPresentationException(400, "Presentation request is missing response_uri");
        }
        Oid4VpTransport.requireHttp(request.responseUri());
        if (request.responseMode() != null && !Constants.RESPONSE_MODE_DIRECT_POST.equals(request.responseMode())) {
            throw new Oid4VpPresentationException(400, "Only the direct_post response mode is supported");
        }
        if (request.responseType() != null && !Constants.RESPONSE_TYPE_VP_TOKEN.equals(request.responseType())) {
            throw new Oid4VpPresentationException(400, "Only the vp_token response type is supported");
        }
        if (request.dcqlQuery() == null || request.dcqlQuery().credentials() == null || request.dcqlQuery().credentials().isEmpty()) {
            throw new Oid4VpPresentationException(400, "Presentation request does not contain a DCQL query");
        }
        for (var query : request.dcqlQuery().credentials()) {
            if (query.id() == null || query.id().isBlank()) {
                throw new Oid4VpPresentationException(400, "A DCQL credential query is missing its id");
            }
        }
        presentableQueries(request);
    }

    /**
     * Credential queries that share an id are format alternatives. A JWT presentation is used when one is offered.
     * A query that can only be satisfied with a Data Integrity proof is rejected.
     */
    private List<DcqlQuery.CredentialQuery> presentableQueries(PublicPresentationRequest request) {
        var byId = new LinkedHashMap<String, List<DcqlQuery.CredentialQuery>>();
        for (var query : request.dcqlQuery().credentials()) {
            byId.computeIfAbsent(query.id(), key -> new ArrayList<>()).add(query);
        }
        var chosen = new ArrayList<DcqlQuery.CredentialQuery>();
        for (var entry : byId.entrySet()) {
            var jwt = entry.getValue().stream()
                    .filter(query -> Constants.VP_FORMAT_JWT_VC_JSON.equals(query.format()))
                    .findFirst();
            if (jwt.isPresent()) {
                if (entry.getValue().size() > 1) {
                    monitor.info("Using jwt_vc_json for credential query " + entry.getKey());
                }
                chosen.add(jwt.get());
                continue;
            }
            if (entry.getValue().stream().anyMatch(query -> Constants.VP_FORMAT_LDP_VC.equals(query.format()))) {
                throw new Oid4VpPresentationException(400,
                        "Credential query '%s' requires a Data Integrity proof, which is not supported".formatted(entry.getKey()));
            }
            throw new Oid4VpPresentationException(400,
                    "Credential query '%s' uses unsupported format '%s'".formatted(entry.getKey(), entry.getValue().getFirst().format()));
        }
        return chosen;
    }

    private Object sign(String participantContextId, CredentialFormat format, VerifiableCredentialResource credential,
                        PublicPresentationRequest request) {
        Map<String, Object> claims = Map.of(
                JwtRegisteredClaimNames.AUDIENCE, request.clientId(),
                "nonce", request.nonce());
        try {
            return presentationCreatorRegistry.createPresentation(participantContextId,
                    List.of(credential.getVerifiableCredential()), format, claims);
        } catch (RuntimeException e) {
            throw new Oid4VpPresentationException(500,
                    "Could not sign a presentation for query matching credential '%s'".formatted(credential.getId()), e);
        }
    }

    private Object presentationValue(Object presentation) {
        if (presentation instanceof String) {
            return presentation;
        }
        var rendered = String.valueOf(presentation);
        if (rendered.startsWith("{") || rendered.startsWith("[")) {
            try {
                return mapper.readValue(rendered, Object.class);
            } catch (RuntimeException e) {
                throw new Oid4VpPresentationException(500, "Signed presentation could not be serialized", e);
            }
        }
        return presentation;
    }

    /**
     * Posts the signed presentation to {@code response_uri} as {@code application/x-www-form-urlencoded}.
     * The {@code vp_token} object is keyed by DCQL credential query id.
     *
     * @return {@code redirect_uri} from the verifier response, or {@code null}
     */
    private String deliverPresentation(PublicPresentationRequest request, VpTokenResponse.VpToken vpToken) {
        var responseUri = request.responseUri();
        String vpTokenJson;
        try {
            vpTokenJson = mapper.writeValueAsString(vpToken);
        } catch (RuntimeException e) {
            throw new Oid4VpPresentationException(500, "vp_token could not be serialized", e);
        }
        var form = new StringBuilder();
        form.append("vp_token=").append(URLEncoder.encode(vpTokenJson, StandardCharsets.UTF_8));
        if (request.state() != null && !request.state().isBlank()) {
            form.append("&state=").append(URLEncoder.encode(request.state(), StandardCharsets.UTF_8));
        }
        monitor.info("Delivering presentation to response_uri: " + responseUri);
        Oid4VpTransport.Posted posted;
        try {
            posted = transport.postForm(Oid4VpTransport.requireHttp(responseUri), form.toString());
        } catch (IOException e) {
            throw new Oid4VpPresentationException(502, deliveryFailure(responseUri, null), e);
        }
        if (posted.status() < 200 || posted.status() >= 300) {
            throw new Oid4VpPresentationException(502, deliveryFailure(responseUri, posted.body()));
        }
        var redirectUri = redirectUri(posted.body());
        monitor.info("Presentation delivered to " + responseUri + (redirectUri != null ? " (redirect_uri returned)" : ""));
        return redirectUri;
    }

    /** Verifier error text when present, otherwise the delivery failure. */
    private String deliveryFailure(String responseUri, String body) {
        var message = verifierMessage(body);
        return message != null ? message : "Failed to deliver presentation to response_uri: " + responseUri;
    }

    /** {@code redirect_uri} from an OID4VP direct_post success body, or {@code null}. */
    private String redirectUri(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            var redirect = mapper.readValue(body, VpTokenResponse.DirectPostResponse.class).redirectUri();
            if (redirect != null && !redirect.isBlank()) {
                return redirect;
            }
        } catch (RuntimeException e) {
            monitor.debug("Could not read redirect_uri from verifier response body");
        }
        return null;
    }

    /** First verifier error message in a JSON body, or {@code null}. */
    private String verifierMessage(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return VerifierResponseErrors.extractMessage(mapper.readTree(body));
        } catch (RuntimeException e) {
            monitor.debug("Could not read message from verifier response body");
        }
        return null;
    }
}
