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
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.construct_x.wallet.extension.adminui.facade.Views.CredentialView;
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.CredentialUsage;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.issuerservice.spi.credentials.CredentialStatusService;
import org.eclipse.edc.issuerservice.spi.holder.HolderService;
import org.eclipse.edc.issuerservice.spi.holder.model.Holder;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionValidatorRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationSourceFactoryRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.credentialdefinition.CredentialDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.model.AttestationDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.CredentialDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.CredentialRuleDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.model.IssuanceProcess;
import org.eclipse.edc.issuerservice.spi.issuance.model.MappingDefinition;
import org.eclipse.edc.issuerservice.spi.issuance.process.IssuanceProcessService;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.construct_x.wallet.extension.adminui.facade.Results.all;
import static org.construct_x.wallet.extension.adminui.facade.Results.byField;
import static org.construct_x.wallet.extension.adminui.facade.Results.credentials;
import static org.construct_x.wallet.extension.adminui.facade.Results.requireOwner;
import static org.construct_x.wallet.extension.adminui.facade.Results.required;
import static org.construct_x.wallet.extension.adminui.facade.Results.unwrap;
import static org.construct_x.wallet.extension.adminui.facade.Results.where;

/**
 * Issuer side (Issuer Admin API scope) of one participant acting as issuer. Like the holder facade, every operation
 * checks that the resource belongs to that participant: several services (e.g. {@code deleteAttestation},
 * {@code revokeCredential}) only take an id.
 */
public class IssuerFacade {

    /**
     * Attestation types offered in the UI. {@code database} is deliberately left out for now.
     */
    public static final List<String> UI_ATTESTATION_TYPES = List.of("dev", "holder");

    /**
     * Credential formats the IssuerService can issue: EDC 0.18.2 registers credential generators only for these two
     * ({@code IssuanceServicesExtension}). The registry cannot list them, so they are kept here; check again on EDC
     * updates. The other {@code CredentialFormat} values would be accepted when saving, but issuance would fail.
     */
    public static final List<String> SUPPORTED_FORMATS = List.of("VC1_0_JWT", "VC2_0_JOSE");

    /**
     * Namespace of Construct-X credential types, pre-filled for new credential definitions.
     */
    public static final String CREDENTIAL_TYPE_PREFIX = "https://w3id.org/constructx/credentials/v0.1/";

    private final IdentityHubParticipantContextService participantContextService;
    private final HolderService holderService;
    private final AttestationDefinitionService attestationService;
    private final AttestationDefinitionValidatorRegistry attestationValidators;
    private final AttestationSourceFactoryRegistry attestationFactories;
    private final CredentialDefinitionService credentialDefinitionService;
    private final IssuanceProcessService issuanceProcessService;
    private final CredentialStatusService credentialStatusService;
    private final CredentialStore credentialStore;
    private final TransactionContext transactionContext;
    private final ObjectMapper mapper;

    public IssuerFacade(IdentityHubParticipantContextService participantContextService, HolderService holderService,
                        AttestationDefinitionService attestationService, AttestationDefinitionValidatorRegistry attestationValidators,
                        AttestationSourceFactoryRegistry attestationFactories, CredentialDefinitionService credentialDefinitionService,
                        IssuanceProcessService issuanceProcessService, CredentialStatusService credentialStatusService,
                        CredentialStore credentialStore, TransactionContext transactionContext, ObjectMapper mapper) {
        this.participantContextService = participantContextService;
        this.holderService = holderService;
        this.attestationService = attestationService;
        this.attestationValidators = attestationValidators;
        this.attestationFactories = attestationFactories;
        this.credentialDefinitionService = credentialDefinitionService;
        this.issuanceProcessService = issuanceProcessService;
        this.credentialStatusService = credentialStatusService;
        this.credentialStore = credentialStore;
        this.transactionContext = transactionContext;
        this.mapper = mapper;
    }

    public void requireIssuer(String participantId) {
        unwrap(participantContextService.getParticipantContext(required(participantId, "Issuer")), "Issuer laden");
    }

    // ---------- holders ----------

    public List<Holder> holders(String issuer) {
        return unwrap(holderService.queryHolders(byField("participantContextId", issuer)), "Holder laden").stream()
                .sorted(Comparator.comparing(Holder::getHolderId))
                .toList();
    }

    public Holder holder(String issuer, String holderId) {
        var holder = unwrap(holderService.findById(required(holderId, "Holder")), "Holder laden");
        requireOwner(issuer, holder.getParticipantContextId(), "Holder " + holderId);
        return holder;
    }

    /**
     * Creates or updates a holder. {@code propertiesJson} is a JSON object; its entries are the claims for
     * {@code holder} attestations.
     */
    public void saveHolder(String issuer, String holderId, String did, String name, String propertiesJson, boolean create) {
        requireIssuer(issuer);
        var id = required(holderId, "Holder-ID");
        var holderDid = required(did, "DID");
        if (!create && !holderDid.equals(holder(issuer, id).getDid())) {
            // issued credentials are tracked by subject DID: offboarding and revocation would miss those of the old DID
            throw new UiException("Die DID eines Holders lässt sich nicht ändern: bereits ausgestellte Credentials laufen auf die alte DID, " +
                    "Offboarding und Widerruf fänden sie nicht mehr. Für eine andere DID einen neuen Holder anlegen.");
        }
        var didProblem = HolderFacade.checkDid(holderDid);
        if (didProblem != null) {
            throw new UiException(didProblem);
        }
        var duplicate = holdersWithDid(holderDid).stream()
                .filter(h -> issuer.equals(h.getParticipantContextId()) && !h.getHolderId().equals(id))
                .findFirst();
        if (duplicate.isPresent()) {
            throw new UiException(duplicateDid(holderDid, duplicate.get()));
        }
        if (create && holderIdTaken(id)) {
            throw new UiException("Die Holder-ID '%s' ist in dieser Wallet schon vergeben.".formatted(id));
        }
        var holder = Holder.Builder.newInstance()
                .participantContextId(issuer)
                .holderId(id)
                .did(holderDid)
                .holderName(name == null || name.isBlank() ? null : name.trim())
                .properties(parseObject(propertiesJson, "Properties"))
                .build();
        unwrap(create ? holderService.createHolder(holder) : holderService.updateHolder(holder), create ? "Holder anlegen" : "Holder speichern");
    }

    /**
     * First step of creating a holder: checks the DID and prepares the suggestions for the second step.
     *
     * @param error        why the DID can't be used (step 1 again), or null
     * @param notice       a hint for step 2 (e.g. the suggested holder id is taken), or null
     * @param otherIssuers other participants of this wallet that already have a holder with this DID
     */
    public record NewHolderCheck(String error, String notice, List<String> otherIssuers) {
    }

    public NewHolderCheck checkNewHolderDid(String issuer, String did) {
        var problem = HolderFacade.checkDid(did);
        if (problem != null) {
            return new NewHolderCheck(problem, null, List.of());
        }
        var existing = holdersWithDid(did);
        var own = existing.stream().filter(h -> issuer.equals(h.getParticipantContextId())).findFirst();
        if (own.isPresent()) {
            return new NewHolderCheck(duplicateDid(did, own.get()), null, List.of());
        }
        var others = existing.stream().map(Holder::getParticipantContextId).distinct().sorted().toList();
        var notice = holderIdTaken(did) ? "Die DID ist als Holder-ID schon vergeben; bitte eine andere Holder-ID wählen." : null;
        return new NewHolderCheck(null, notice, others);
    }

    /**
     * Holders with this DID across all participants of the wallet. EDC finds the holder of a DCP request by DID only,
     * not per issuer, so the same DID at several issuers is ambiguous.
     */
    List<Holder> holdersWithDid(String did) {
        return List.copyOf(unwrap(holderService.queryHolders(byField("did", did)), "Holder laden"));
    }

    private boolean holderIdTaken(String holderId) {
        return holderService.findById(holderId).succeeded();
    }

    private static String duplicateDid(String did, Holder holder) {
        return "Für die DID '%s' gibt es bei diesem Issuer schon einen Holder (ID '%s').".formatted(did, holder.getHolderId());
    }

    public void deleteHolder(String issuer, String holderId) {
        holder(issuer, holderId);
        unwrap(holderService.deleteHolder(holderId), "Holder löschen");
    }

    /**
     * What an offboarding did.
     *
     * @param revoked            credentials revoked now
     * @param alreadyRevoked     credentials that were revoked before
     * @param notRevocable       credentials without status list entry: they stay valid until they expire
     * @param found              issued credentials found under the holder's DID
     * @param deliveredProcesses issuance processes of the holder in state DELIVERED
     */
    public record OffboardResult(int revoked, int alreadyRevoked, int notRevocable, int found, int deliveredProcesses) {
    }

    /**
     * Offboarding: revokes every revocable, not yet revoked credential issued to the holder, then deletes the holder.
     * Stops at the first failing revocation, before deleting the holder.
     * <p>
     * Issued credentials are found by their subject DID, issuance processes by holder id. If processes were delivered
     * but no credential is found under the DID (e.g. a mapping wrote another {@code credentialSubject.id}), nothing
     * is changed: deleting the holder would hide credentials that stay valid.
     */
    public OffboardResult offboardHolder(String issuer, String holderId) {
        var holder = holder(issuer, holderId);
        var credentials = issuedCredentials(issuer, holder.getDid());
        var delivered = deliveredProcesses(issuer, holder.getHolderId());
        if (credentials.isEmpty() && delivered > 0) {
            throw new UiException(("Nichts geändert: Für Holder '%s' gibt es %d zugestellte Issuance-Prozesse, unter seiner DID %s aber kein " +
                    "ausgestelltes Credential. Die Credentials laufen vermutlich auf eine andere Subject-ID (Mapping auf credentialSubject.id) " +
                    "und würden nicht widerrufen. Bitte im Tab 'Ausgestellte Credentials' prüfen und dort einzeln widerrufen.")
                    .formatted(holderId, delivered, holder.getDid()));
        }
        var revoked = 0;
        var alreadyRevoked = 0;
        var notRevocable = 0;
        for (var credential : credentials) {
            if (!credential.revocable()) {
                notRevocable++;
            } else if (credential.resource().isRevoked()) {
                alreadyRevoked++;
            } else {
                unwrap(credentialStatusService.revokeCredential(credential.id()), "Widerruf von " + credential.id());
                revoked++;
            }
        }
        unwrap(holderService.deleteHolder(holderId), "Holder löschen");
        return new OffboardResult(revoked, alreadyRevoked, notRevocable, credentials.size(), delivered);
    }

    private int deliveredProcesses(String issuer, String holderId) {
        return (int) unwrap(issuanceProcessService.search(where("participantContextId", issuer, "holderId", holderId)), "Issuance-Prozesse laden").stream()
                .filter(p -> "DELIVERED".equals(p.stateAsString()))
                .count();
    }

    // ---------- attestations ----------

    /**
     * An attestation definition with the credential definitions that reference it.
     *
     * @param definition the attestation definition
     * @param usedBy     ids of credential definitions of the same issuer that reference it
     */
    public record AttestationView(AttestationDefinition definition, List<String> usedBy) {
        public String configurationJson() {
            return definition.getConfiguration() == null ? "{}" : Json.pretty(definition.getConfiguration());
        }
    }

    public List<AttestationView> attestations(String issuer) {
        var definitions = credentialDefinitions(issuer);
        return unwrap(attestationService.queryAttestations(byField("participantContextId", issuer)), "Attestations laden").stream()
                .sorted(Comparator.comparing(AttestationDefinition::getId))
                .map(a -> new AttestationView(a, usedBy(definitions, a.getId())))
                .toList();
    }

    public AttestationView attestation(String issuer, String id) {
        var definition = unwrap(attestationService.getAttestationById(required(id, "Attestation")), "Attestation laden");
        requireOwner(issuer, definition.getParticipantContextId(), "Attestation " + id);
        return new AttestationView(definition, usedBy(credentialDefinitions(issuer), id));
    }

    /**
     * Which of the UI attestation types the runtime has registered.
     */
    public Set<String> registeredAttestationTypes() {
        return attestationFactories.registeredTypes();
    }

    public void createAttestation(String issuer, String id, String type, String configurationJson) {
        requireIssuer(issuer);
        var definition = buildAttestation(issuer, id, type, configurationJson);
        unwrap(attestationService.createAttestation(definition), "Attestation anlegen");
    }

    /**
     * Edits an attestation by deleting it and creating it again with the same id, in one transaction. The new
     * version is validated first; any failure inside the transaction throws, so the transaction rolls back and the old
     * version stays. ({@code createAttestation} only returns a failed result, which alone would let the delete commit.)
     * With the in-memory store there is no rollback; there only the up-front validation protects.
     */
    public void editAttestation(String issuer, String id, String type, String configurationJson) {
        attestation(issuer, id);
        var replacement = buildAttestation(issuer, id, type, configurationJson);
        var validation = attestationValidators.validateDefinition(replacement);
        if (validation.failed()) {
            throw new UiException("Neue Version ungültig, nichts geändert: " + validation.getFailureDetail());
        }
        transactionContext.execute(() -> {
            unwrap(attestationService.deleteAttestation(id), "Alte Version löschen");
            unwrap(attestationService.createAttestation(replacement), "Neue Version anlegen");
        });
    }

    /**
     * Deletes an attestation even if credential definitions still reference it (intentional, see concept). Returns
     * the ids of those definitions so the UI can warn.
     */
    public List<String> deleteAttestation(String issuer, String id) {
        var view = attestation(issuer, id);
        unwrap(attestationService.deleteAttestation(id), "Attestation löschen");
        return view.usedBy();
    }

    private AttestationDefinition buildAttestation(String issuer, String id, String type, String configurationJson) {
        var attestationType = required(type, "Typ");
        if (!UI_ATTESTATION_TYPES.contains(attestationType)) {
            throw new UiException("Attestation-Typ wird in der UI nicht angeboten: " + attestationType);
        }
        // holder attestations ignore their configuration (claims come from the holder's properties): store none
        var configuration = "holder".equals(attestationType) ? Map.<String, Object>of() : parseObject(configurationJson, "Konfiguration");
        return AttestationDefinition.Builder.newInstance()
                .id(required(id, "ID"))
                .participantContextId(issuer)
                .attestationType(attestationType)
                .configuration(configuration)
                .build();
    }

    private static List<String> usedBy(List<CredentialDefinition> definitions, String attestationId) {
        return definitions.stream()
                .filter(d -> d.getAttestations() != null && d.getAttestations().contains(attestationId))
                .map(CredentialDefinition::getId)
                .toList();
    }

    // ---------- credential definitions ----------

    private Map<String, AttestationDefinition> attestationsById(String issuer) {
        var byId = new LinkedHashMap<String, AttestationDefinition>();
        unwrap(attestationService.queryAttestations(byField("participantContextId", issuer)), "Attestations laden")
                .forEach(a -> byId.put(a.getId(), a));
        return byId;
    }

    /**
     * The issuer side of all participants, loaded with one query per kind (for the dashboard), grouped by
     * participant id and sorted like the per-issuer methods.
     *
     * @param processes    issuance processes per issuer, newest state change first
     * @param definitions  credential definitions per issuer, by id
     * @param attestations attestations per issuer, keyed by attestation id
     */
    public record IssuerOverview(Map<String, List<IssuanceProcess>> processes,
                                 Map<String, List<CredentialDefinition>> definitions,
                                 Map<String, Map<String, AttestationDefinition>> attestations) {

        public List<IssuanceProcess> processesOf(String issuer) {
            return processes.getOrDefault(issuer, List.of());
        }

        public List<CredentialDefinition> definitionsOf(String issuer) {
            return definitions.getOrDefault(issuer, List.of());
        }

        public Map<String, AttestationDefinition> attestationsOf(String issuer) {
            return attestations.getOrDefault(issuer, Map.of());
        }
    }

    public IssuerOverview overview() {
        var processes = unwrap(issuanceProcessService.search(all()), "Issuance-Prozesse laden").stream()
                .sorted(Comparator.comparingLong(IssuanceProcess::getStateTimestamp).reversed())
                .collect(Collectors.groupingBy(IssuanceProcess::getParticipantContextId, LinkedHashMap::new, Collectors.toList()));
        var definitions = unwrap(credentialDefinitionService.queryCredentialDefinitions(all()), "Credential Definitions laden").stream()
                .sorted(Comparator.comparing(CredentialDefinition::getId))
                .collect(Collectors.groupingBy(CredentialDefinition::getParticipantContextId, LinkedHashMap::new, Collectors.toList()));
        var attestations = new LinkedHashMap<String, Map<String, AttestationDefinition>>();
        unwrap(attestationService.queryAttestations(all()), "Attestations laden")
                .forEach(a -> attestations.computeIfAbsent(a.getParticipantContextId(), k -> new LinkedHashMap<>()).put(a.getId(), a));
        return new IssuerOverview(processes, definitions, attestations);
    }

    public List<CredentialDefinition> credentialDefinitions(String issuer) {
        return unwrap(credentialDefinitionService.queryCredentialDefinitions(byField("participantContextId", issuer)), "Credential Definitions laden").stream()
                .sorted(Comparator.comparing(CredentialDefinition::getId))
                .toList();
    }

    public CredentialDefinition credentialDefinition(String issuer, String id) {
        var definition = unwrap(credentialDefinitionService.findCredentialDefinitionById(required(id, "Credential Definition")), "Credential Definition laden");
        requireOwner(issuer, definition.getParticipantContextId(), "Credential Definition " + id);
        return definition;
    }

    /**
     * Problems of a credential definition worth a warning: a format the IssuerService cannot issue, missing attestations,
     * several {@code dev} attestations (their results are merged flat, so they overwrite each other), mappings that
     * write no subject claim besides {@code credentialSubject.id} (see {@link #subjectClaimsWarning}) and a validity of
     * 0 or less than a day (see {@link #validityWarning}).
     */
    public List<String> credentialDefinitionWarnings(String issuer, CredentialDefinition definition) {
        return credentialDefinitionWarnings(definition, attestationsById(issuer));
    }

    /**
     * Warnings for several definitions of one issuer, keyed by definition id; loads the attestations only once.
     */
    public Map<String, List<String>> credentialDefinitionWarnings(String issuer, List<CredentialDefinition> definitions) {
        var attestations = attestationsById(issuer);
        var result = new LinkedHashMap<String, List<String>>();
        definitions.forEach(d -> result.put(d.getId(), credentialDefinitionWarnings(d, attestations)));
        return result;
    }

    /**
     * Same as {@link #credentialDefinitionWarnings(String, CredentialDefinition)}, with the issuer's attestations
     * already loaded (by id).
     */
    public static List<String> credentialDefinitionWarnings(CredentialDefinition definition, Map<String, AttestationDefinition> byId) {
        var warnings = new ArrayList<String>();
        if (!SUPPORTED_FORMATS.contains(definition.getFormat())) {
            warnings.add(unsupportedFormat(definition.getFormat()) + " Ausstellungen schlagen fehl.");
        }
        var devCount = 0;
        for (var id : definition.getAttestations() == null ? List.<String>of() : definition.getAttestations()) {
            var attestation = byId.get(id);
            if (attestation == null) {
                warnings.add("Attestation '%s' fehlt: Ausstellungen schlagen fehl, und die Definition lässt sich nicht ändern, bis sie wieder existiert.".formatted(id));
            } else if ("dev".equals(attestation.getAttestationType())) {
                devCount++;
            }
        }
        if (devCount > 1) {
            warnings.add("Mehrere dev-Attestations: ihre Ergebnisse werden flach zusammengeführt und überschreiben sich gegenseitig.");
        }
        subjectClaimsWarning(definition).ifPresent(warnings::add);
        validityWarning(definition).ifPresent(warnings::add);
        return warnings;
    }

    /**
     * Warns if no mapping writes a subject claim other than {@code credentialSubject.id}: the receiving EDC wallet takes
     * the {@code id} out of the subject and refuses a subject without further claims ("CredentialSubject must contain
     * claims"), so delivery fails. A mapping to {@code credentialSubject} itself (the {@code dev} default) counts, since
     * it writes a whole object. Whether the mappings actually yield values depends on the attestations at issuance time.
     */
    public static Optional<String> subjectClaimsWarning(CredentialDefinition definition) {
        var mappings = definition.getMappings() == null ? List.<MappingDefinition>of() : definition.getMappings();
        var writesClaim = mappings.stream().map(MappingDefinition::output).filter(Objects::nonNull).map(String::trim)
                .anyMatch(output -> "credentialSubject".equals(output) ||
                        output.startsWith("credentialSubject.") && !"credentialSubject.id".equals(output));
        return writesClaim ? Optional.empty() : Optional.of("Kein Mapping schreibt einen Claim in credentialSubject außer credentialSubject.id: " +
                "die Wallet des Holders lehnt ein Credential ohne weitere Subject-Claims ab, die Zustellung schlägt fehl.");
    }

    /**
     * Pretty JSON of a definition in the shape of the Issuer Admin API, for the editor.
     */
    public String credentialDefinitionJson(CredentialDefinition definition) {
        var json = new LinkedHashMap<String, Object>();
        json.put("id", definition.getId());
        json.put("credentialType", definition.getCredentialType());
        json.put("format", definition.getFormat());
        json.put("validity", definition.getValidity());
        json.put("attestations", definition.getAttestations());
        json.put("mappings", definition.getMappings());
        json.put("rules", definition.getRules());
        json.put("jsonSchema", definition.getJsonSchema());
        json.put("jsonSchemaUrl", definition.getJsonSchemaUrl());
        json.put("additionalContext", definition.getAdditionalContext());
        return Json.pretty(json);
    }

    /**
     * JSON editor content for a new definition: the defaults of the form ({@link #newCredentialDefinitionForm()}), so
     * both ways of creating a definition start from the same values.
     */
    public String credentialDefinitionTemplate() {
        return newCredentialDefinitionForm().toJson(mapper);
    }

    /**
     * Rejects a credential type that is only the pre-filled prefix ({@link #CREDENTIAL_TYPE_PREFIX}) or another
     * namespace without a name; returns the type otherwise.
     */
    static String requireCompleteCredentialType(String type) {
        if (type.trim().endsWith("/")) {
            throw new UiException("Credential-Typ unvollständig: an den Präfix gehört noch der Name, z. B. MembershipCredential");
        }
        return type;
    }

    public String saveCredentialDefinition(String issuer, String json, boolean create, String expectedId) {
        requireIssuer(issuer);
        var definition = parseCredentialDefinition(issuer, json);
        if (!SUPPORTED_FORMATS.contains(definition.getFormat())) {
            throw new UiException(unsupportedFormat(definition.getFormat()));
        }
        requireCompleteCredentialType(definition.getCredentialType());
        if (!create) {
            if (!definition.getId().equals(expectedId)) {
                throw new UiException("Die ID kann beim Bearbeiten nicht geändert werden");
            }
            credentialDefinition(issuer, expectedId);
        }
        unwrap(create ? credentialDefinitionService.createCredentialDefinition(definition) : credentialDefinitionService.updateCredentialDefinition(definition),
                create ? "Credential Definition anlegen" : "Credential Definition speichern");
        return definition.getId();
    }

    /**
     * Form fields for a new definition: Construct-X type prefix, format, validity of 180 days, the default mappings ({@code dev} content, holder DID from an {@code id} claim) and
     * the empty JSON schema (EDC requires a schema or schema URL, but does not check it).
     */
    public static CredentialDefinitionForm newCredentialDefinitionForm() {
        return new CredentialDefinitionForm("", CREDENTIAL_TYPE_PREFIX, SUPPORTED_FORMATS.get(0), "180", List.of(),
                CredentialDefinitionForm.DEFAULT_MAPPINGS, "[]", "",
                CredentialDefinitionForm.DEFAULT_JSON_SCHEMA, "");
    }

    /**
     * Converts form fields to the JSON shape of the Issuer Admin API (for saving, or to continue in the JSON editor).
     */
    public String credentialDefinitionJson(CredentialDefinitionForm form) {
        return form.toJson(mapper);
    }

    /**
     * Converts JSON from the editor to form fields, to continue in the form.
     */
    public CredentialDefinitionForm credentialDefinitionForm(String issuer, String json) {
        return CredentialDefinitionForm.of(parseCredentialDefinition(issuer, json));
    }

    private static String unsupportedFormat(String format) {
        return "Format '%s' kann die IssuerService-Version dieser Wallet nicht ausstellen (unterstützt: %s).".formatted(format, String.join(", ", SUPPORTED_FORMATS));
    }

    public void deleteCredentialDefinition(String issuer, String id) {
        credentialDefinition(issuer, id);
        unwrap(credentialDefinitionService.deleteCredentialDefinition(id), "Credential Definition löschen");
    }

    CredentialDefinition parseCredentialDefinition(String issuer, String json) {
        JsonNode node;
        try {
            node = mapper.readTree(required(json, "JSON"));
        } catch (JsonProcessingException e) {
            throw new UiException("Ungültiges JSON: " + e.getOriginalMessage());
        }
        if (node == null || !node.isObject()) {
            throw new UiException("Erwartet wird ein JSON-Objekt");
        }
        try {
            var builder = CredentialDefinition.Builder.newInstance()
                    .id(required(text(node, "id"), "id"))
                    .participantContextId(issuer)
                    .credentialType(required(text(node, "credentialType"), "credentialType"))
                    .format(required(text(node, "format"), "format"))
                    .validity(validity(node))
                    .jsonSchema(text(node, "jsonSchema"))
                    .jsonSchemaUrl(text(node, "jsonSchemaUrl"));
            if (node.has("attestations")) {
                builder.attestations(mapper.convertValue(node.get("attestations"), new TypeReference<List<String>>() { }));
            }
            if (node.has("additionalContext") && !node.get("additionalContext").isNull()) {
                builder.additionalContext(mapper.convertValue(node.get("additionalContext"), new TypeReference<List<String>>() { }));
            }
            for (var mapping : node.path("mappings")) {
                builder.mapping(new MappingDefinition(text(mapping, "input"), text(mapping, "output"), mapping.path("required").asBoolean(false)));
            }
            for (var rule : node.path("rules")) {
                Map<String, Object> configuration = rule.has("configuration")
                        ? mapper.convertValue(rule.get("configuration"), new TypeReference<Map<String, Object>>() { }) : Map.of();
                builder.rule(new CredentialRuleDefinition(text(rule, "type"), configuration));
            }
            return builder.build();
        } catch (IllegalArgumentException | IllegalStateException | NullPointerException e) {
            throw new UiException("Credential Definition ungültig: " + e.getMessage());
        }
    }

    /**
     * {@code validity} of the editor JSON: a whole number of seconds greater than 0, as the Issuer Admin API expects
     * it. No strings, no fractions: missing or 0 would make every issued credential expire on issuance.
     */
    static long validity(JsonNode node) {
        var value = node.get("validity");
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() <= 0) {
            throw new UiException("'validity' fehlt oder ist ungültig: erwartet wird eine ganze Zahl größer 0, in Sekunden " +
                    "(z. B. 15552000 = 180 Tage). Ohne gültigen Wert wären ausgestellte Credentials sofort abgelaufen.");
        }
        return value.asLong();
    }

    /**
     * Warns if issued credentials would expire on issuance (validity 0 or less, possible via the Issuer Admin API) or
     * within less than a day: the JSON editor takes seconds while the form takes days, so 180 meant as days gives
     * three minutes. Short validities stay allowed for tests.
     */
    public static Optional<String> validityWarning(CredentialDefinition definition) {
        var seconds = definition.getValidity();
        if (seconds <= 0) {
            return Optional.of("Gültigkeit %d s: ausgestellte Credentials sind sofort abgelaufen.".formatted(seconds));
        }
        if (seconds < CredentialDefinitionForm.SECONDS_PER_DAY) {
            return Optional.of("Gültigkeit nur %s (validity = %d s); 'validity' ist in Sekunden angegeben, nicht in Tagen."
                    .formatted(shortDuration(seconds), seconds));
        }
        return Optional.empty();
    }

    private static String shortDuration(long seconds) {
        if (seconds < 60) {
            return seconds + " Sekunden";
        }
        if (seconds < 3600) {
            return (seconds / 60) + " Minuten";
        }
        return (seconds / 3600) + " Stunden";
    }

    private static String text(JsonNode node, String field) {
        var value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.isTextual() ? value.asText() : value.toString();
    }

    // ---------- issuance processes ----------

    public List<IssuanceProcess> processes(String issuer) {
        return unwrap(issuanceProcessService.search(byField("participantContextId", issuer)), "Issuance-Prozesse laden").stream()
                .sorted(Comparator.comparingLong(IssuanceProcess::getStateTimestamp).reversed())
                .toList();
    }

    public IssuanceProcess process(String issuer, String id) {
        var process = issuanceProcessService.findById(required(id, "Prozess"));
        if (process == null) {
            throw UiException.notFound("Issuance-Prozess nicht gefunden: " + id);
        }
        requireOwner(issuer, process.getParticipantContextId(), "Issuance-Prozess " + id);
        return process;
    }

    // ---------- issued credentials and revocation ----------

    /**
     * Credentials this issuer has issued (usage {@code IssuanceTracking}), optionally only those of one holder DID.
     */
    public List<CredentialView> issuedCredentials(String issuer, String holderDid) {
        return credentials(credentialStore, where("participantContextId", required(issuer, "Issuer"),
                "usage", CredentialUsage.IssuanceTracking.toString(), "holderId", holderDid));
    }

    /**
     * Status list credentials of this issuer (usage {@code StatusList}).
     */
    public List<CredentialView> statusLists(String issuer) {
        return credentials(credentialStore, where("participantContextId", required(issuer, "Issuer"), "usage", CredentialUsage.StatusList.toString()));
    }

    public CredentialView issuedCredential(String issuer, String id) {
        var credential = unwrap(credentialStatusService.getCredentialById(required(id, "Credential")), "Credential laden");
        requireOwner(issuer, credential.getParticipantContextId(), "Credential " + id);
        return new CredentialView(credential);
    }

    /**
     * Status as the status list says it, for display: "revocation" when the bit is set, "gültig" when not, a note when
     * the credential has no status list entry.
     */
    public String credentialStatus(String issuer, String id) {
        var view = issuedCredential(issuer, id);
        if (!view.revocable()) {
            return "kein Status-List-Eintrag";
        }
        var status = credentialStatusService.getCredentialStatus(id);
        if (status.failed()) {
            return "Fehler beim Lesen der Status-List: " + status.getFailureDetail();
        }
        var content = status.getContent();
        return content == null || content.isBlank() ? "gültig (Bit nicht gesetzt)" : content;
    }

    public void revoke(String issuer, String id) {
        var view = issuedCredential(issuer, id);
        if (!view.revocable()) {
            throw new UiException("Dieses Credential hat keinen Status-List-Eintrag (statusPurpose=revocation) und kann nicht widerrufen werden");
        }
        unwrap(credentialStatusService.revokeCredential(id), "Widerruf");
    }


    // ---------- helpers ----------

    private Map<String, Object> parseObject(String json, String field) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            var node = mapper.readTree(json);
            if (!node.isObject()) {
                throw new UiException("%s: erwartet wird ein JSON-Objekt".formatted(field));
            }
            return mapper.convertValue(node, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException e) {
            throw new UiException("%s: ungültiges JSON: %s".formatted(field, e.getOriginalMessage()));
        }
    }

}
