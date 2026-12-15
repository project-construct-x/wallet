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
import org.construct_x.wallet.extension.adminui.facade.CredentialDefinitionForm;
import org.construct_x.wallet.extension.adminui.facade.HolderFacade;
import org.construct_x.wallet.extension.adminui.facade.IssuerFacade;
import org.construct_x.wallet.extension.adminui.facade.Json;
import org.construct_x.wallet.extension.adminui.session.UiSession.Flash;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.construct_x.wallet.extension.adminui.web.UiSupport.link;
import static org.construct_x.wallet.extension.adminui.web.UiSupport.model;

/**
 * Issuer side for one participant acting as issuer: holders, attestations, credential definitions, issuance
 * processes, issued credentials and revocation.
 */
@Path("/issuer")
public class IssuerController {

    static final Set<String> TABS = Set.of("holders", "attestations", "definitions", "processes", "credentials", "statuslists");

    private final UiSupport ui;
    private final IssuerFacade issuers;
    private final HolderFacade holders;

    public IssuerController(UiSupport ui, IssuerFacade issuers, HolderFacade holders) {
        this.ui = ui;
        this.issuers = issuers;
        this.holders = holders;
    }

    @GET
    public Response view(@Context HttpServletRequest request, @QueryParam("pid") String pid, @DefaultValue("holders") @QueryParam("tab") String tab) {
        if (pid == null || pid.isBlank()) {
            return ui.page(request, "issuers", () -> model("nav", "issuer", "participants", holders.participants(ui.principal(request), ui.showSuperUsers(request))));
        }
        var activeTab = TABS.contains(tab) ? tab : "holders";
        return ui.page(request, "issuer", () -> {
            issuers.requireIssuer(pid);
            var model = model("nav", "issuer", "pid", pid, "tab", activeTab);
            switch (activeTab) {
                case "attestations" -> model.put("attestations", issuers.attestations(pid));
                case "definitions" -> {
                    var definitions = issuers.credentialDefinitions(pid);
                    model.put("definitions", definitions);
                    model.put("warnings", issuers.credentialDefinitionWarnings(pid, definitions));
                }
                case "processes" -> model.put("processes", issuers.processes(pid));
                case "credentials" -> model.put("credentials", issuers.issuedCredentials(pid, null));
                case "statuslists" -> model.put("statusLists", issuers.statusLists(pid));
                default -> model.put("holders", issuers.holders(pid));
            }
            return model;
        });
    }

    // ---------- holders ----------

    @GET
    @Path("holder")
    public Response holderForm(@Context HttpServletRequest request, @QueryParam("pid") String pid, @QueryParam("id") String id,
                               @QueryParam("did") String did, @QueryParam("edit") String edit) {
        return ui.page(request, "holder", () -> {
            issuers.requireIssuer(pid);
            if (id == null || id.isBlank()) {
                return newHolderModel(pid, did, edit != null);
            }
            var holder = issuers.holder(pid, id);
            return model("nav", "issuer", "pid", pid, "create", false, "holderId", holder.getHolderId(), "did", holder.getDid(),
                    "name", holder.getHolderName(), "properties", Json.pretty(holder.getProperties() == null ? Map.of() : holder.getProperties()),
                    "issued", issuers.issuedCredentials(pid, holder.getDid()));
        });
    }

    @POST
    @Path("holder")
    public Response saveHolder(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("create") boolean create,
                               @FormParam("holderId") String holderId, @FormParam("did") String did, @FormParam("name") String name,
                               @FormParam("properties") String properties) {
        try {
            ui.audited(request, create ? "holder.create" : "holder.update", pid + " " + holderId,
                    () -> issuers.saveHolder(pid, holderId, did, name, properties, create));
            ui.session(request).flash(Flash.Level.SUCCESS, create ? "Holder angelegt" : "Holder gespeichert");
            return ui.redirect(tabLink(pid, "holders"));
        } catch (RuntimeException e) {
            var message = UiSupport.uiFailure(e).getMessage();
            var formUrl = create ? link("/issuer/holder", "pid", pid, "did", did) : link("/issuer/holder", "pid", pid, "id", holderId);
            return ui.pageAt(request, formUrl, "holder", () -> model("nav", "issuer", "pid", pid, "create", create, "step", 2, "holderId", holderId, "did", did,
                    "name", name, "properties", properties, "otherIssuers", create ? otherIssuers(pid, did) : List.of(), "error", message));
        }
    }

    private List<String> otherIssuers(String pid, String did) {
        try {
            return did == null ? List.of() : issuers.checkNewHolderDid(pid, did.trim()).otherIssuers();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * Creating a holder in two steps: first only the DID; once it is valid and not yet a holder of this issuer, holder id
     * (pre-filled with the DID) and the other fields are unlocked.
     */
    private Map<String, Object> newHolderModel(String pid, String did, boolean editDid) {
        var model = model("nav", "issuer", "pid", pid, "create", true, "step", 1, "holderId", "", "did", "did:web:", "name", "",
                "properties", "{}", "otherIssuers", List.of());
        if (did == null) {
            return model;
        }
        var trimmed = did.trim();
        model.put("did", trimmed);
        if (editDid) {
            return model;
        }
        var check = issuers.checkNewHolderDid(pid, trimmed);
        if (check.error() != null) {
            model.put("error", check.error());
            return model;
        }
        model.putAll(model("step", 2, "holderId", trimmed, "properties", Json.pretty(Map.of("id", trimmed)),
                "notice", check.notice(), "otherIssuers", check.otherIssuers()));
        return model;
    }

    @POST
    @Path("holder/delete")
    public Response deleteHolder(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("id") String id) {
        return ui.act(request, "holder.delete", pid + " " + id, tabLink(pid, "holders"), "Holder gelöscht", () -> issuers.deleteHolder(pid, id));
    }

    @POST
    @Path("holder/offboard")
    public Response offboard(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("id") String id) {
        try {
            var result = ui.audited(request, "holder.offboard", pid + " " + id, () -> issuers.offboardHolder(pid, id));
            var session = ui.session(request);
            session.flash(Flash.Level.SUCCESS, "Holder %s offboarded: %d Credentials widerrufen%s, Holder gelöscht".formatted(id, result.revoked(),
                    result.alreadyRevoked() > 0 ? " (%d waren schon widerrufen)".formatted(result.alreadyRevoked()) : ""));
            offboardHints(result).forEach(hint -> session.flash(Flash.Level.INFO, hint));
            return ui.redirect(tabLink(pid, "holders"));
        } catch (RuntimeException e) {
            return ui.failed(request, e, link("/issuer/holder", "pid", pid, "id", id));
        }
    }

    /**
     * Hints after an offboarding, so "0 widerrufen" is never mistaken for "nothing left to do".
     */
    static List<String> offboardHints(IssuerFacade.OffboardResult result) {
        var hints = new ArrayList<String>();
        if (result.notRevocable() > 0) {
            hints.add("%d Credentials ohne Status-List-Eintrag konnten nicht widerrufen werden und bleiben bis zu ihrem Ablauf gültig."
                    .formatted(result.notRevocable()));
        }
        if (result.found() < result.deliveredProcesses()) {
            hints.add(("Nur %d Credentials unter der DID gefunden, aber %d zugestellte Issuance-Prozesse: weitere Credentials laufen " +
                    "vermutlich auf eine andere Subject-ID und wurden nicht widerrufen. Bitte im Tab 'Ausgestellte Credentials' prüfen.")
                    .formatted(result.found(), result.deliveredProcesses()));
        }
        if (result.found() == 0) {
            hints.add("Für diesen Holder waren keine Credentials ausgestellt.");
        }
        return hints;
    }

    // ---------- attestations ----------

    @GET
    @Path("attestation")
    public Response attestationForm(@Context HttpServletRequest request, @QueryParam("pid") String pid, @QueryParam("id") String id) {
        return ui.page(request, "attestation", () -> {
            issuers.requireIssuer(pid);
            var model = model("nav", "issuer", "pid", pid, "types", IssuerFacade.UI_ATTESTATION_TYPES, "registered", issuers.registeredAttestationTypes());
            if (id == null || id.isBlank()) {
                model.putAll(model("create", true, "id", "", "type", "dev", "configuration", DEV_TEMPLATE, "usedBy", List.of()));
            } else {
                var view = issuers.attestation(pid, id);
                model.putAll(model("create", false, "id", id, "type", view.definition().getAttestationType(),
                        "configuration", view.configurationJson(), "usedBy", view.usedBy()));
            }
            return model;
        });
    }

    @POST
    @Path("attestation")
    public Response saveAttestation(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("create") boolean create,
                                    @FormParam("id") String id, @FormParam("type") String type, @FormParam("configuration") String configuration) {
        try {
            ui.audited(request, create ? "attestation.create" : "attestation.edit", pid + " " + id, () -> {
                if (create) {
                    issuers.createAttestation(pid, id, type, configuration);
                } else {
                    issuers.editAttestation(pid, id, type, configuration);
                }
            });
            ui.session(request).flash(Flash.Level.SUCCESS, create ? "Attestation angelegt" : "Attestation ersetzt (gilt für neu ausgestellte Credentials)");
            return ui.redirect(tabLink(pid, "attestations"));
        } catch (RuntimeException e) {
            var message = UiSupport.uiFailure(e).getMessage();
            var formUrl = create ? link("/issuer/attestation", "pid", pid) : link("/issuer/attestation", "pid", pid, "id", id);
            return ui.pageAt(request, formUrl, "attestation", () -> model("nav", "issuer", "pid", pid, "types", IssuerFacade.UI_ATTESTATION_TYPES,
                    "registered", issuers.registeredAttestationTypes(), "create", create, "id", id, "type", type,
                    "configuration", configuration, "usedBy", List.of(), "error", message));
        }
    }

    @POST
    @Path("attestation/delete")
    public Response deleteAttestation(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("id") String id) {
        try {
            var usedBy = ui.audited(request, "attestation.delete", pid + " " + id, () -> issuers.deleteAttestation(pid, id));
            var session = ui.session(request);
            session.flash(Flash.Level.SUCCESS, "Attestation %s gelöscht".formatted(id));
            if (!usedBy.isEmpty()) {
                session.flash(Flash.Level.INFO, "Weiter referenziert von %s: Ausstellungen schlagen fehl, bis wieder eine Attestation '%s' existiert."
                        .formatted(String.join(", ", usedBy), id));
            }
            return ui.redirect(tabLink(pid, "attestations"));
        } catch (RuntimeException e) {
            return ui.failed(request, e, tabLink(pid, "attestations"));
        }
    }

    // ---------- credential definitions ----------

    /**
     * One checkbox of the attestation selection in the definition form.
     *
     * @param missing referenced by the definition, but no longer existing
     */
    public record AttestationOption(String id, String type, boolean checked, boolean missing) {
    }

    @GET
    @Path("definition")
    public Response definitionForm(@Context HttpServletRequest request, @QueryParam("pid") String pid, @QueryParam("id") String id,
                                   @DefaultValue("form") @QueryParam("mode") String mode) {
        return ui.page(request, "definition", () -> {
            issuers.requireIssuer(pid);
            var json = "json".equals(mode);
            if (id == null || id.isBlank()) {
                var form = IssuerFacade.newCredentialDefinitionForm();
                return definitionModel(pid, true, "", json, form, json ? issuers.credentialDefinitionTemplate() : null, List.of(), null);
            }
            var definition = issuers.credentialDefinition(pid, id);
            var form = CredentialDefinitionForm.of(definition);
            return definitionModel(pid, false, id, json, form, json ? issuers.credentialDefinitionJson(definition) : null,
                    issuers.credentialDefinitionWarnings(pid, definition), null);
        });
    }

    /**
     * Saves the form or the JSON editor ({@code action=save}), or switches between them without saving
     * ({@code action=json} / {@code action=form}), keeping what was entered.
     */
    @POST
    @Path("definition")
    public Response saveDefinition(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("create") boolean create,
                                   @FormParam("expectedId") String expectedId, @FormParam("mode") String mode,
                                   @DefaultValue("save") @FormParam("action") String action, @FormParam("json") String json,
                                   @FormParam("id") String id, @FormParam("credentialType") String credentialType,
                                   @FormParam("format") String format, @FormParam("validityDays") String validityDays,
                                   @FormParam("attestations") List<String> attestations,
                                   @FormParam("mappingInput") List<String> mappingInputs, @FormParam("mappingOutput") List<String> mappingOutputs,
                                   @FormParam("mappingRequired") List<String> mappingRequired, @FormParam("rules") String rules,
                                   @FormParam("jsonSchemaUrl") String jsonSchemaUrl, @FormParam("jsonSchema") String jsonSchema,
                                   @FormParam("additionalContext") String additionalContext) {
        var fromJson = "json".equals(mode);
        var form = fromJson ? null : new CredentialDefinitionForm(id, credentialType, format, validityDays, attestations,
                CredentialDefinitionForm.mappings(mappingInputs, mappingOutputs, mappingRequired), rules, jsonSchemaUrl, jsonSchema, additionalContext);
        var expected = create ? "" : expectedId;

        if ("json".equals(action) && !fromJson) {
            return switchMode(request, pid, create, expected, form, json, true);
        }
        if ("form".equals(action) && fromJson) {
            return switchMode(request, pid, create, expected, form, json, false);
        }

        // audited by hand: in the JSON editor the id is only known once the definition is saved
        var auditAction = create ? "definition.create" : "definition.update";
        try {
            var payload = fromJson ? json : issuers.credentialDefinitionJson(form);
            var savedId = issuers.saveCredentialDefinition(pid, payload, create, expected);
            ui.audit(request, auditAction, pid + " " + savedId, true);
            ui.session(request).flash(Flash.Level.SUCCESS, create ? "Credential Definition angelegt" : "Credential Definition gespeichert");
            flashSavedDefinitionHints(request, pid, savedId);
            return ui.redirect(tabLink(pid, "definitions"));
        } catch (RuntimeException e) {
            ui.audit(request, auditAction, pid + " " + (create ? id : expected), false);
            var message = UiSupport.uiFailure(e).getMessage();
            return ui.pageAt(request, definitionUrl(pid, create, expected, fromJson), "definition",
                    () -> definitionModel(pid, create, expected, fromJson, form, json, List.of(), message));
        }
    }

    /**
     * Hints on a just saved definition. They are optional: if reading it back fails, the save still counts as done
     * (and is audited as such), so the failure becomes a hint instead of an error page.
     */
    void flashSavedDefinitionHints(HttpServletRequest request, String pid, String savedId) {
        var session = ui.session(request);
        try {
            var saved = issuers.credentialDefinition(pid, savedId);
            IssuerFacade.subjectClaimsWarning(saved).ifPresent(warning -> session.flash(Flash.Level.INFO, warning));
            IssuerFacade.validityWarning(saved).ifPresent(warning -> session.flash(Flash.Level.INFO, warning));
        } catch (RuntimeException e) {
            session.flash(Flash.Level.INFO, "Gespeichert, aber Hinweise konnten nicht geprüft werden: " + UiSupport.uiFailure(e).getMessage());
        }
    }

    private Response switchMode(HttpServletRequest request, String pid, boolean create, String expectedId,
                                CredentialDefinitionForm form, String json, boolean toJson) {
        try {
            if (toJson) {
                return ui.pageAt(request, definitionUrl(pid, create, expectedId, true), "definition",
                        () -> definitionModel(pid, create, expectedId, true, form, issuers.credentialDefinitionJson(form), List.of(), null));
            }
            var converted = issuers.credentialDefinitionForm(pid, json);
            return ui.pageAt(request, definitionUrl(pid, create, expectedId, false), "definition",
                    () -> definitionModel(pid, create, expectedId, false, converted, null, List.of(), null));
        } catch (RuntimeException e) {
            var message = "Wechsel nicht möglich: " + UiSupport.uiFailure(e).getMessage();
            return ui.pageAt(request, definitionUrl(pid, create, expectedId, !toJson), "definition",
                    () -> definitionModel(pid, create, expectedId, !toJson, form, json, List.of(), message));
        }
    }

    /**
     * GET address of the definition editor shown after a POST: the stored definition (or a new one) in the given mode.
     */
    static String definitionUrl(String pid, boolean create, String id, boolean json) {
        var mode = json ? "json" : "form";
        return create ? link("/issuer/definition", "pid", pid, "mode", mode) : link("/issuer/definition", "pid", pid, "id", id, "mode", mode);
    }

    private Map<String, Object> definitionModel(String pid, boolean create, String expectedId, boolean jsonMode,
                                                CredentialDefinitionForm form, String json, List<String> warnings, String error) {
        var model = model("nav", "issuer", "pid", pid, "create", create, "expectedId", expectedId,
                "mode", jsonMode ? "json" : "form", "warnings", warnings, "error", error);
        if (jsonMode) {
            model.put("json", json);
            return model;
        }
        var formats = new ArrayList<>(IssuerFacade.SUPPORTED_FORMATS);
        if (form.format() != null && !form.format().isBlank() && !formats.contains(form.format())) {
            formats.add(form.format());
        }
        var selected = form.attestations();
        var options = new ArrayList<AttestationOption>();
        for (var attestation : issuers.attestations(pid)) {
            var definition = attestation.definition();
            options.add(new AttestationOption(definition.getId(), definition.getAttestationType(), selected.contains(definition.getId()), false));
        }
        selected.stream()
                .filter(attestationId -> options.stream().noneMatch(option -> option.id().equals(attestationId)))
                .forEach(attestationId -> options.add(new AttestationOption(attestationId, "?", true, true)));
        model.put("form", form);
        model.put("formats", formats);
        model.put("supportedFormats", IssuerFacade.SUPPORTED_FORMATS);
        model.put("attestationOptions", options);
        var otherType = options.stream().anyMatch(option -> option.checked() && !option.missing() && !"dev".equals(option.type()));
        var customMapping = !form.hasDefaultMappingOnly();
        model.put("customMapping", customMapping);
        model.put("showMappings", otherType || customMapping);
        return model;
    }

    @POST
    @Path("definition/delete")
    public Response deleteDefinition(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("id") String id) {
        return ui.act(request, "definition.delete", pid + " " + id, tabLink(pid, "definitions"), "Credential Definition gelöscht",
                () -> issuers.deleteCredentialDefinition(pid, id));
    }

    // ---------- processes, issued credentials ----------

    @GET
    @Path("process")
    public Response process(@Context HttpServletRequest request, @QueryParam("pid") String pid, @QueryParam("id") String id) {
        return ui.page(request, "process", () -> model("nav", "issuer", "pid", pid, "process", issuers.process(pid, id)));
    }

    @GET
    @Path("credential")
    public Response credential(@Context HttpServletRequest request, @QueryParam("pid") String pid, @QueryParam("id") String id) {
        return ui.page(request, "issued-credential", () -> model("nav", "issuer", "pid", pid, "c", issuers.issuedCredential(pid, id),
                "status", issuers.credentialStatus(pid, id)));
    }

    @POST
    @Path("credential/revoke")
    public Response revoke(@Context HttpServletRequest request, @FormParam("pid") String pid, @FormParam("id") String id) {
        return ui.act(request, "credential.revoke", pid + " " + id, link("/issuer/credential", "pid", pid, "id", id), "Credential widerrufen",
                () -> issuers.revoke(pid, id));
    }

    static String tabLink(String pid, String tab) {
        return link("/issuer", "pid", pid, "tab", tab);
    }

    static final String DEV_TEMPLATE = """
            {
              "default": {
                "isMember": true
              },
              "blackList": []
            }""";
}
