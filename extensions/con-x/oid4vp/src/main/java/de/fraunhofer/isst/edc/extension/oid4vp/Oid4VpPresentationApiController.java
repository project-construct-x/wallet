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

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.SecurityContext;
import org.eclipse.edc.api.auth.spi.AuthorizationService;
import org.eclipse.edc.api.auth.spi.RequiredScope;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.web.spi.exception.BadGatewayException;
import org.eclipse.edc.web.spi.exception.InvalidRequestException;

import java.util.function.Supplier;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static org.eclipse.edc.identityhub.spi.authorization.AuthorizationResultHandler.exceptionMapper;

/**
 * Identity API for the holder-side OpenID4VP flow. The caller first submits the authorization-request parameters
 * and receives the matching credentials, then presents the credentials it selected. DCP presentation queries remain
 * on the credentials API.
 */
@Produces(APPLICATION_JSON)
@Path("/v1/participants/{participantContextId}/presentations/oid4vp/requests")
public class Oid4VpPresentationApiController {

    private final Oid4VpPresentationService presentationService;
    private final AuthorizationService authorizationService;

    public Oid4VpPresentationApiController(Oid4VpPresentationService presentationService, AuthorizationService authorizationService) {
        this.presentationService = presentationService;
        this.authorizationService = authorizationService;
    }

    /**
     * Accepts the authorization-request parameters as a JSON object with the same names as the query string.
     */
    @POST
    @Consumes(APPLICATION_JSON)
    @RequiredScope("identity-api:credentials:read")
    public PresentationMatchResponse open(@PathParam("participantContextId") String participantContextId,
                                          PresentationRequestParams request, @Context SecurityContext securityContext) {
        authorize(participantContextId, securityContext);
        return call(() -> presentationService.open(participantContextId, request));
    }

    /**
     * Accepts the authorization-request parameters as a query string, for example
     * {@code ?client_id=...&response_type=vp_token&response_mode=direct_post&request_uri=...&state=...}.
     */
    @POST
    @Consumes({MediaType.APPLICATION_FORM_URLENCODED, MediaType.TEXT_PLAIN, MediaType.WILDCARD})
    @RequiredScope("identity-api:credentials:read")
    public PresentationMatchResponse openFromQuery(@PathParam("participantContextId") String participantContextId,
                                                   @QueryParam("client_id") String clientId,
                                                   @QueryParam("request_uri") String requestUri,
                                                   @QueryParam("state") String state,
                                                   @QueryParam("response_type") String responseType,
                                                   @QueryParam("response_mode") String responseMode,
                                                   @Context SecurityContext securityContext) {
        authorize(participantContextId, securityContext);
        var request = new PresentationRequestParams(clientId, requestUri, state, responseType, responseMode);
        return call(() -> presentationService.open(participantContextId, request));
    }

    /**
     * Signs the selected credentials for the stored presentation request and posts them to its {@code response_uri}.
     */
    @POST
    @Path("/{requestId}")
    @Consumes(APPLICATION_JSON)
    @RequiredScope("identity-api:credentials:write")
    public Oid4VpPresentationResult present(@PathParam("participantContextId") String participantContextId,
                                            @PathParam("requestId") String requestId, PresentCredentialsRequest selection,
                                            @Context SecurityContext securityContext) {
        authorize(participantContextId, securityContext);
        return call(() -> presentationService.present(participantContextId, requestId, selection));
    }

    private void authorize(String participantContextId, SecurityContext securityContext) {
        authorizationService.authorize(securityContext, participantContextId, participantContextId, IdentityHubParticipantContext.class)
                .orElseThrow(exceptionMapper(IdentityHubParticipantContext.class, participantContextId));
    }

    private <T> T call(Supplier<T> action) {
        try {
            return action.get();
        } catch (Oid4VpPresentationException e) {
            if (e.getStatus() >= 500) {
                throw new BadGatewayException(e.getMessage());
            }
            throw new InvalidRequestException(e.getMessage());
        }
    }
}
