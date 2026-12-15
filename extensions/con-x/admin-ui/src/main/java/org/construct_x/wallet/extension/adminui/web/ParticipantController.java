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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import org.construct_x.wallet.extension.adminui.facade.HolderFacade;
import org.construct_x.wallet.extension.adminui.facade.HolderFacade.NewParticipant;
import org.construct_x.wallet.extension.adminui.facade.IssuerFacade;
import org.construct_x.wallet.extension.adminui.facade.RevocationCheck;
import org.construct_x.wallet.extension.adminui.facade.Views;
import org.construct_x.wallet.extension.adminui.session.UiSession.Flash;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.construct_x.wallet.extension.adminui.web.UiSupport.link;
import static org.construct_x.wallet.extension.adminui.web.UiSupport.model;

/**
 * Holder side: participants and their STS secret, DIDs, keys, held credentials and credential requests.
 */
@Path("/participants")
public class ParticipantController {

    private static final List<String> ALGORITHMS = List.copyOf(HolderFacade.KEY_ALGORITHMS.keySet());

    static final Set<String> TABS = Set.of("overview", "dids", "keys", "credentials", "requests", "sts");

    private final UiSupport ui;
    private final HolderFacade holders;
    private final RevocationCheck revocationCheck;
    private final Clock clock;

    public ParticipantController(UiSupport ui, HolderFacade holders, RevocationCheck revocationCheck, Clock clock) {
        this.ui = ui;
        this.clock = clock;
        this.holders = holders;
        this.revocationCheck = revocationCheck;
    }

    @GET
    public Response list(@Context HttpServletRequest request) {
        return ui.page(request, "participants", () -> model("nav", "participants", "participants", holders.participants(ui.principal(request), ui.showSuperUsers(request))));
    }

    @GET
    @Path("new")
    public Response newForm(@Context HttpServletRequest request, @QueryParam("did") String did, @QueryParam("edit") String edit) {
        return ui.page(request, "participant-new", () -> {
            if (did == null) {
                return stepOneModel(ui.config().didPrefix(), null);
            }
            var trimmed = did.trim();
            var problem = HolderFacade.checkDid(trimmed);
            if (edit != null || problem != null) {
                return stepOneModel(trimmed, edit != null ? null : problem);
            }
            var owner = holders.didOwner(trimmed);
            if (owner != null) {
                return stepOneModel(trimmed, "Die DID ist schon vergeben (Participant '%s'). Bitte eine andere wählen.".formatted(owner));
            }
            var derived = HolderFacade.deriveParticipantId(trimmed);
            var id = holders.freeParticipantId(derived);
            var notice = id.equals(derived) ? null : "Die abgeleitete ID '%s' ist schon vergeben; vorgeschlagen ist stattdessen '%s'.".formatted(derived, id);
            var defaults = ui.config().endpointBaseUrls();
            var suggestion = new NewParticipant(id, trimmed, trimmed + "#key-1", trimmed + "-alias",
                    "Ed25519", defaults.credentialService(), defaults.issuerService(), true);
            var result = newFormModel(suggestion, null);
            result.put("notice", notice);
            return result;
        });
    }

    @POST
    public Response create(@Context HttpServletRequest request,
                           @FormParam("participantContextId") String participantContextId,
                           @FormParam("did") String did,
                           @FormParam("keyId") String keyId,
                           @FormParam("privateKeyAlias") String privateKeyAlias,
                           @FormParam("algorithm") String algorithm,
                           @FormParam("credentialServiceUrl") String credentialServiceUrl,
                           @FormParam("issuerServiceUrl") String issuerServiceUrl,
                           @FormParam("active") String active) {
        var problem = HolderFacade.checkDid(did == null ? null : did.trim());
        if (problem != null) {
            return ui.pageAt(request, "/participants/new", "participant-new", () -> stepOneModel(did == null ? ui.config().didPrefix() : did.trim(), problem));
        }
        var input = new NewParticipant(participantContextId, did.trim(), keyId, privateKeyAlias, algorithm, credentialServiceUrl, issuerServiceUrl, active != null);
        var formUrl = link("/participants/new", "did", did.trim());
        var idProblem = HolderFacade.checkParticipantId(participantContextId == null ? null : participantContextId.trim());
        if (idProblem != null) {
            return ui.pageAt(request, formUrl, "participant-new", () -> newFormModel(input, idProblem));
        }
        var id = HolderFacade.participantIdOf(input);
        try {
            var response = ui.audited(request, "participant.create", id, () -> holders.createParticipant(input));
            return ui.pageAt(request, tabLink(id, "sts"), "secrets", () -> model("nav", "participants", "participantId", id,
                    "title", "Participant angelegt", "apiKey", response.apiKey(), "clientId", response.clientId(), "clientSecret", response.clientSecret()));
        } catch (RuntimeException e) {
            var message = UiSupport.uiFailure(e).getMessage();
            return ui.pageAt(request, formUrl, "participant-new", () -> newFormModel(input, message));
        }
    }

    private Map<String, Object> stepOneModel(String did, String error) {
        var defaults = ui.config().endpointBaseUrls();
        var empty = new NewParticipant("", did, "", "", "Ed25519", defaults.credentialService(), defaults.issuerService(), true);
        return model("nav", "participants", "step", 1, "form", empty, "algorithms", ALGORITHMS, "error", error);
    }

    private Map<String, Object> newFormModel(NewParticipant input, String error) {
        return model("nav", "participants", "step", 2, "form", input, "algorithms", ALGORITHMS, "error", error);
    }

    @GET
    @Path("view")
    public Response view(@Context HttpServletRequest request, @QueryParam("id") String id, @DefaultValue("overview") @QueryParam("tab") String tab) {
        var activeTab = TABS.contains(tab) ? tab : "overview";
        return ui.page(request, "participant", () -> participantModel(request, id, activeTab));
    }

    private Map<String, Object> participantModel(HttpServletRequest request, String id, String activeTab) {
        var participant = holders.participant(id, ui.principal(request));
        var model = model("nav", "participants", "tab", activeTab, "p", participant, "algorithms", ALGORITHMS, "formats", IssuerFacade.SUPPORTED_FORMATS,
                "credentialTypePrefix", IssuerFacade.CREDENTIAL_TYPE_PREFIX);
        switch (activeTab) {
            case "dids" -> model.put("dids", holders.dids(id));
            case "keys" -> model.put("keys", holders.keys(id));
            case "credentials" -> model.put("credentials", holders.heldCredentials(id));
            case "requests" -> {
                model.putAll(requestModel(id));
                var hidden = holders.hiddenIds(ui.principal(request), ui.showSuperUsers(request));
                model.put("issuers", holders.dids(null).stream()
                        .filter(d -> !d.resource().getParticipantContextId().equals(id) && !hidden.contains(d.resource().getParticipantContextId()))
                        .map(d -> d.did()).toList());
            }
            case "sts" -> model.put("clientId", participant.context().getDid());
            default -> {
                model.put("dids", holders.dids(id));
                model.put("keys", holders.keys(id));
            }
        }
        return model;
    }

    /**
     * The access data tab with secrets shown once (after "Anzeigen" or after generating them). Recorded in the history
     * as the plain tab, so reloading shows it without the secret.
     */
    private Response accessPage(HttpServletRequest request, String id, Map<String, Object> extra) {
        return ui.pageAt(request, tabLink(id, "sts"), "participant", () -> {
            var model = participantModel(request, id, "sts");
            model.putAll(extra);
            return model;
        });
    }

    @GET
    @Path("credential")
    public Response credential(@Context HttpServletRequest request, @QueryParam("id") String id, @QueryParam("credential") String credentialId) {
        return ui.page(request, "credential", () -> model("nav", "participants", "participantId", id, "c", holders.credential(id, credentialId)));
    }

    // ---------- participant actions ----------

    @POST
    @Path("state")
    public Response state(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("active") boolean active) {
        return ui.act(request, active ? "participant.activate" : "participant.deactivate", id, tabLink(id, "overview"),
                active ? "Participant aktiviert" : "Participant deaktiviert", () -> holders.setActive(id, active, ui.principal(request)));
    }

    @POST
    @Path("delete")
    public Response delete(@Context HttpServletRequest request, @FormParam("id") String id) {
        try {
            ui.audited(request, "participant.delete", id, () -> holders.deleteParticipant(id, ui.principal(request)));
            ui.session(request).flash(Flash.Level.SUCCESS, "Participant %s gelöscht".formatted(id));
            return ui.redirect("/participants");
        } catch (RuntimeException e) {
            return ui.failed(request, e, tabLink(id, "overview"));
        }
    }

    @POST
    @Path("token")
    public Response token(@Context HttpServletRequest request, @FormParam("id") String id) {
        try {
            var token = ui.audited(request, "participant.token", id, () -> holders.regenerateToken(id, ui.principal(request)));
            return accessPage(request, id, Map.of("apiKey", token,
                    "notice", "Neuer API-Key erzeugt; der alte ist ungültig. Clients der Identity API brauchen den neuen Key."));
        } catch (RuntimeException e) {
            return ui.failed(request, e, tabLink(id, "sts"));
        }
    }

    // ---------- show and change access data ----------

    /**
     * Shows the API key or the STS secret once; every reveal is audited.
     */
    @POST
    @Path("access/reveal")
    public Response reveal(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("secret") String secret) {
        var apiKey = "apikey".equals(secret);
        try {
            var value = ui.audited(request, apiKey ? "secret.reveal.apikey" : "secret.reveal.sts", id,
                    () -> apiKey ? holders.revealApiKey(id, ui.principal(request)) : holders.revealStsSecret(id));
            return accessPage(request, id, Map.of(apiKey ? "apiKey" : "stsSecret", value));
        } catch (RuntimeException e) {
            return ui.failed(request, e, tabLink(id, "sts"));
        }
    }

    @POST
    @Path("sts/regenerate")
    public Response regenerateStsSecret(@Context HttpServletRequest request, @FormParam("id") String id) {
        try {
            var secret = ui.audited(request, "sts.regenerate", id, () -> holders.regenerateStsSecret(id));
            return accessPage(request, id, Map.of("stsSecret", secret,
                    "notice", "Neues STS-Secret gesetzt; das alte ist ungültig. Die Controlplane braucht den neuen Wert (siehe unten)."));
        } catch (RuntimeException e) {
            return ui.failed(request, e, tabLink(id, "sts"));
        }
    }

    @POST
    @Path("sts/set")
    public Response setStsSecret(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("secret") String secret) {
        return ui.act(request, "sts.set", id, tabLink(id, "sts"),
                "STS-Secret gesetzt; das alte ist ungültig. Die Controlplane braucht den neuen Wert (siehe unten).", () -> holders.setStsSecret(id, secret));
    }

    @POST
    @Path("scopes")
    public Response scopes(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("scopes") String scopes) {
        return ui.act(request, "participant.scopes", id, tabLink(id, "overview"), "Scopes gespeichert", () -> holders.setScopes(id, scopes, ui.principal(request)));
    }

    // ---------- DIDs ----------

    @POST
    @Path("did/publish")
    public Response publish(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("did") String did, @FormParam("publish") boolean publish) {
        return ui.act(request, publish ? "did.publish" : "did.unpublish", did, tabLink(id, "dids"),
                publish ? "DID veröffentlicht" : "DID zurückgezogen", () -> holders.publishDid(id, did, publish));
    }

    @POST
    @Path("did/endpoint")
    public Response endpoint(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("did") String did,
                             @FormParam("endpointId") String endpointId, @FormParam("type") String type, @FormParam("url") String url,
                             @FormParam("replace") boolean replace) {
        return ui.act(request, replace ? "did.endpoint.replace" : "did.endpoint.add", did + " " + endpointId, tabLink(id, "dids"),
                "Endpoint gespeichert", () -> holders.saveEndpoint(id, did, endpointId, type, url, replace));
    }

    @POST
    @Path("did/endpoint/delete")
    public Response deleteEndpoint(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("did") String did,
                                   @FormParam("endpointId") String endpointId) {
        return ui.act(request, "did.endpoint.delete", did + " " + endpointId, tabLink(id, "dids"),
                "Endpoint gelöscht", () -> holders.removeEndpoint(id, did, endpointId));
    }

    // ---------- keys ----------

    @POST
    @Path("key")
    public Response addKey(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("keyId") String keyId,
                           @FormParam("privateKeyAlias") String alias, @FormParam("algorithm") String algorithm,
                           @FormParam("active") String active, @FormParam("makeDefault") String makeDefault) {
        return ui.act(request, "key.add", id + " " + keyId, tabLink(id, "keys"), "Schlüssel angelegt",
                () -> holders.addKey(id, keyId, alias, algorithm, active != null, makeDefault != null));
    }

    @POST
    @Path("key/activate")
    public Response activateKey(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("keyPairId") String keyPairId) {
        return ui.act(request, "key.activate", keyPairId, tabLink(id, "keys"), "Schlüssel aktiviert", () -> holders.activateKey(id, keyPairId));
    }

    @POST
    @Path("key/revoke")
    public Response revokeKey(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("keyPairId") String keyPairId) {
        return ui.act(request, "key.revoke", keyPairId, tabLink(id, "keys"), "Schlüssel widerrufen", () -> holders.revokeKey(id, keyPairId));
    }

    @POST
    @Path("key/rotate")
    public Response rotateKey(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("keyPairId") String keyPairId,
                              @FormParam("newKeyId") String newKeyId, @FormParam("newPrivateKeyAlias") String newAlias,
                              @FormParam("algorithm") String algorithm, @DefaultValue("0") @FormParam("durationSeconds") long durationSeconds) {
        return ui.act(request, "key.rotate", keyPairId + " -> " + newKeyId, tabLink(id, "keys"), "Schlüssel rotiert",
                () -> holders.rotateKey(id, keyPairId, newKeyId, newAlias, algorithm, durationSeconds));
    }

    // ---------- credentials and requests ----------

    @POST
    @Path("credential/delete")
    public Response deleteCredential(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("credential") String credentialId) {
        return ui.act(request, "credential.delete", credentialId, tabLink(id, "credentials"), "Credential gelöscht",
                () -> holders.deleteCredential(id, credentialId));
    }

    /**
     * htmx: asks the issuer (fresh status list download) whether it revoked the credential. Only shows the answer; the
     * credential store is left to EDC's watchdog. Answers with the result fragment also on failure, so htmx swaps it.
     */
    @POST
    @Path("credential/revocation-check")
    public Response checkRevocation(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("credential") String credentialId) {
        return ui.fragment(request, "revocation-check", () -> {
            RevocationCheck.Result result;
            String walletState = null;
            try {
                var credential = holders.credential(id, credentialId);
                walletState = credential.state();
                result = revocationCheck.check(credential);
            } catch (RuntimeException e) {
                result = new RevocationCheck.Result(RevocationCheck.Outcome.FAILED, UiSupport.uiFailure(e).getMessage(), List.of(), clock.instant());
            }
            ui.audit(request, "credential.revocation-check", credentialId + " " + result.outcome(), result.outcome() != RevocationCheck.Outcome.FAILED);
            return model("participantId", id, "credentialId", credentialId, "check", result, "walletState", walletState);
        });
    }

    /**
     * Request table for htmx polling ({@code poll=1}, does not extend the session) while a request is pending.
     */
    @GET
    @Path("requests")
    public Response requestTable(@Context HttpServletRequest request, @QueryParam("id") String id) {
        return ui.fragment(request, "request-table", () -> {
            holders.participant(id, ui.principal(request));
            return requestModel(id);
        });
    }

    private Map<String, Object> requestModel(String id) {
        var requests = holders.requests(id);
        return model("participantId", id, "requests", requests, "live", Views.pollRequests(requests, clock.instant()),
                "stalled", Views.anyPending(requests));
    }

    @POST
    @Path("request")
    public Response requestCredential(@Context HttpServletRequest request, @FormParam("id") String id, @FormParam("issuerDid") String issuerDid,
                                      @FormParam("definitionId") String definitionId, @FormParam("credentialType") String credentialType,
                                      @FormParam("format") String format) {
        try {
            var requestId = ui.audited(request, "credential.request", id + " " + definitionId,
                    () -> holders.requestCredential(id, issuerDid, definitionId, credentialType, format));
            ui.session(request).flash(Flash.Level.SUCCESS,
                    "Credential angefordert (Request %s). Die Tabelle unten aktualisiert sich, bis der Request abgeschlossen ist.".formatted(requestId));
            return ui.redirect(tabLink(id, "requests"));
        } catch (RuntimeException e) {
            return ui.failed(request, e, tabLink(id, "requests"));
        }
    }

    static String tabLink(String id, String tab) {
        return link("/participants/view", "id", id, "tab", tab);
    }
}
