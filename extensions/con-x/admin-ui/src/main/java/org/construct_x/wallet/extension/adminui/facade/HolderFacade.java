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

import org.construct_x.wallet.extension.adminui.AdminUiConfig;
import org.construct_x.wallet.extension.adminui.auth.SuperUserAuthenticator;
import org.construct_x.wallet.extension.adminui.facade.Views.CredentialView;
import org.construct_x.wallet.extension.adminui.facade.Views.DidView;
import org.construct_x.wallet.extension.adminui.facade.Views.KeyView;
import org.construct_x.wallet.extension.adminui.facade.Views.ParticipantView;
import org.construct_x.wallet.extension.adminui.facade.Views.RequestView;
import org.eclipse.edc.iam.did.spi.document.Service;
import org.eclipse.edc.identityhub.spi.credential.request.model.RequestedCredential;
import org.eclipse.edc.identityhub.spi.credential.request.store.HolderCredentialRequestStore;
import org.eclipse.edc.identityhub.spi.did.DidDocumentService;
import org.eclipse.edc.identityhub.spi.keypair.KeyPairService;
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.participantcontext.model.CreateParticipantContextResponse;
import org.eclipse.edc.identityhub.spi.participantcontext.model.IdentityHubParticipantContext;
import org.eclipse.edc.identityhub.spi.participantcontext.model.KeyDescriptor;
import org.eclipse.edc.identityhub.spi.participantcontext.model.ParticipantManifest;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.CredentialRequestManager;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.CredentialUsage;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.spi.security.Vault;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.construct_x.wallet.extension.adminui.facade.Results.all;
import static org.construct_x.wallet.extension.adminui.facade.Results.byField;
import static org.construct_x.wallet.extension.adminui.facade.Results.credentials;
import static org.construct_x.wallet.extension.adminui.facade.Results.requireOwner;
import static org.construct_x.wallet.extension.adminui.facade.Results.required;
import static org.construct_x.wallet.extension.adminui.facade.Results.unwrap;
import static org.construct_x.wallet.extension.adminui.facade.Results.where;

/**
 * Holder side (Identity API scope): participants, STS secret, DIDs, keys, held credentials and credential requests.
 * Every operation on a resource first checks that the resource belongs to the given participant, because the UI
 * bypasses the API authorization.
 */
public class HolderFacade {

    static final int MIN_SECRET_LENGTH = 16;
    /**
     * Upper bound for how long a rotated key stays valid: 10 years, far below a millisecond overflow.
     */
    static final long MAX_ROTATION_SECONDS = 10L * 365 * 24 * 3600;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static final String PARTICIPANT_PLACEHOLDER = "{participantContextId}";

    /**
     * Key algorithms offered in the UI, in display order, mapped to EDC key generator parameters.
     */
    public static final Map<String, Map<String, Object>> KEY_ALGORITHMS;

    static {
        var algorithms = new LinkedHashMap<String, Map<String, Object>>();
        algorithms.put("Ed25519", Map.of("algorithm", "EdDSA", "curve", "Ed25519"));
        algorithms.put("EC-P256", Map.of("algorithm", "EC", "curve", "secp256r1"));
        algorithms.put("RSA-2048", Map.of("algorithm", "RSA", "length", 2048));
        KEY_ALGORITHMS = Collections.unmodifiableMap(algorithms);
    }

    private static final Pattern PARTICIPANT_ID = Pattern.compile("[A-Za-z0-9._-]+");

    private final IdentityHubParticipantContextService participantContextService;
    private final DidDocumentService didDocumentService;
    private final KeyPairService keyPairService;
    private final CredentialStore credentialStore;
    private final CredentialRequestManager credentialRequestManager;
    private final HolderCredentialRequestStore requestStore;
    private final Vault vault;
    private final AdminUiConfig config;

    public HolderFacade(IdentityHubParticipantContextService participantContextService, DidDocumentService didDocumentService,
                        KeyPairService keyPairService, CredentialStore credentialStore, CredentialRequestManager credentialRequestManager,
                        HolderCredentialRequestStore requestStore, Vault vault, AdminUiConfig config) {
        this.participantContextService = participantContextService;
        this.didDocumentService = didDocumentService;
        this.keyPairService = keyPairService;
        this.credentialStore = credentialStore;
        this.credentialRequestManager = credentialRequestManager;
        this.requestStore = requestStore;
        this.vault = vault;
        this.config = config;
    }

    // ---------- participants ----------

    public List<ParticipantView> participants(String principal) {
        return unwrap(participantContextService.query(all()), "Participants laden").stream()
                .sorted(Comparator.comparing(IdentityHubParticipantContext::getParticipantContextId))
                .map(pc -> new ParticipantView(pc, isProtected(pc, principal)))
                .toList();
    }

    /**
     * Participants, without super-users unless {@code includeSuperUsers} (sidebar switch "Super-User anzeigen").
     */
    public List<ParticipantView> participants(String principal, boolean includeSuperUsers) {
        return participants(principal).stream().filter(p -> includeSuperUsers || !p.isProtected()).toList();
    }

    /**
     * IDs of the participants to leave out of lists, together with everything they own: none while the sidebar switch
     * "Super-User anzeigen" is on, otherwise the protected ones (the configured super-user, the logged-in principal and
     * every participant holding the admin scopes).
     */
    public Set<String> hiddenIds(String principal, boolean showSuperUsers) {
        return showSuperUsers ? Set.of() : hiddenIds(participants(principal), false);
    }

    /**
     * {@link #hiddenIds(String, boolean)} for participants already loaded.
     */
    public static Set<String> hiddenIds(List<ParticipantView> participants, boolean showSuperUsers) {
        return showSuperUsers ? Set.of()
                : participants.stream().filter(ParticipantView::isProtected).map(ParticipantView::id).collect(Collectors.toSet());
    }

    public ParticipantView participant(String id, String principal) {
        var pc = participantContext(id);
        return new ParticipantView(pc, isProtected(pc, principal));
    }

    /**
     * Form input for a new participant.
     *
     * @param participantContextId id; derived from the DID when blank
     * @param did                  the participant's DID
     * @param keyId                key id; default {@code <did>#key-1}
     * @param privateKeyAlias      vault alias of the private key; default {@code <did>-alias}
     * @param algorithm            one of {@link #KEY_ALGORITHMS}
     * @param credentialServiceUrl CredentialService endpoint, may contain {@value #PARTICIPANT_PLACEHOLDER}
     * @param issuerServiceUrl     IssuerService endpoint, may contain {@value #PARTICIPANT_PLACEHOLDER}; blank to omit
     * @param active               activate immediately
     */
    public record NewParticipant(String participantContextId, String did, String keyId, String privateKeyAlias, String algorithm,
                                 String credentialServiceUrl, String issuerServiceUrl, boolean active) {
    }

    /**
     * The participant context id a new participant gets: the entered one, or derived from the DID when blank.
     */
    public static String participantIdOf(NewParticipant input) {
        return blankToDefault(input.participantContextId(), deriveParticipantId(required(input.did(), "DID")));
    }

    public CreateParticipantContextResponse createParticipant(NewParticipant input) {
        var did = required(input.did(), "DID");
        var id = participantIdOf(input);
        var idProblem = checkParticipantId(id);
        if (idProblem != null) {
            throw new UiException(idProblem);
        }
        if (participantExists(id)) {
            throw new UiException("Die Participant-Context-ID '%s' ist schon vergeben.".formatted(id));
        }
        var owner = didOwner(did);
        if (owner != null) {
            throw new UiException("Die DID '%s' ist schon vergeben (Participant '%s').".formatted(did, owner));
        }
        var keyId = blankToDefault(input.keyId(), did + "#key-1");
        var alias = blankToDefault(input.privateKeyAlias(), did + "-alias");
        var manifest = ParticipantManifest.Builder.newInstance()
                .participantContextId(id)
                .did(did)
                .active(input.active())
                .key(KeyDescriptor.Builder.newInstance().keyId(keyId).privateKeyAlias(alias).keyGeneratorParams(keyGeneratorParams(input.algorithm())).build());
        if (input.credentialServiceUrl() != null && !input.credentialServiceUrl().isBlank()) {
            manifest.serviceEndpoint(new Service(did + "#credential-service", "CredentialService", input.credentialServiceUrl().trim().replace(PARTICIPANT_PLACEHOLDER, id)));
        }
        if (input.issuerServiceUrl() != null && !input.issuerServiceUrl().isBlank()) {
            manifest.serviceEndpoint(new Service(did + "#issuer-service", "IssuerService", input.issuerServiceUrl().trim().replace(PARTICIPANT_PLACEHOLDER, id)));
        }
        return unwrap(participantContextService.createParticipantContext(manifest.build()), "Participant anlegen");
    }

    /**
     * Checks the form of a did:web DID entered for a new participant.
     *
     * @return an error message, or {@code null} if the DID is usable
     */
    public static String checkDid(String did) {
        if (did == null || did.isBlank()) {
            return "Bitte eine DID eingeben.";
        }
        if (!did.startsWith("did:web:")) {
            return "Die DID muss mit did:web: beginnen.";
        }
        if (did.chars().anyMatch(Character::isWhitespace)) {
            return "Die DID darf keine Leerzeichen enthalten.";
        }
        var parts = did.split(":", -1);
        if (parts.length < 3 || Arrays.stream(parts, 2, parts.length).anyMatch(String::isEmpty)) {
            return "Die DID ist unvollständig: nach did:web: folgen der Host und optional Pfadteile, getrennt durch \":\", ohne leeres Ende.";
        }
        return null;
    }

    /**
     * Same derivation as the Bruno collection: {@code did:web:host:user:consumer} becomes {@code user-consumer}.
     */
    public static String deriveParticipantId(String did) {
        var parts = did.split(":");
        var id = parts.length > 3 ? String.join("-", Arrays.copyOfRange(parts, 3, parts.length)) : parts[parts.length - 1];
        // e.g. a host with encoded port (localhost%3A8080): keep only characters that are safe in URLs and vault aliases
        return id.replaceAll("[^A-Za-z0-9._-]+", "-");
    }

    /**
     * Checks a participant context id. It appears unencoded in the DID service endpoint URLs and in vault aliases
     * ({@code <id>-apikey}, {@code <id>-sts-client-secret}), so only a safe character set is allowed.
     *
     * @return an error message, or {@code null} if the id is usable
     */
    public static String checkParticipantId(String id) {
        if (id == null || id.isBlank()) {
            return "Bitte eine Participant-Context-ID eingeben.";
        }
        if (!PARTICIPANT_ID.matcher(id).matches()) {
            return "Die Participant-Context-ID darf nur Buchstaben, Ziffern, '-', '_' und '.' enthalten (sie steht unverändert in URLs und Vault-Aliasen).";
        }
        return null;
    }

    /**
     * The DID of a participant, for display; the id itself if the participant is unknown or has no DID.
     */
    public String didOf(String id) {
        if (id == null || id.isBlank()) {
            return id;
        }
        var participant = participantContextService.getParticipantContext(id);
        var did = participant.succeeded() ? participant.getContent().getDid() : null;
        return did == null || did.isBlank() ? id : did;
    }

    public boolean participantExists(String id) {
        return participantContextService.getParticipantContext(id).succeeded();
    }

    /**
     * Returns the participant that owns the DID, or {@code null} if the DID is not taken.
     */
    public String didOwner(String did) {
        var resource = didDocumentService.findById(did);
        return resource == null ? null : resource.getParticipantContextId();
    }

    /**
     * Returns {@code base} if it is free, otherwise the first free {@code base-2}, {@code base-3}, ...
     */
    public String freeParticipantId(String base) {
        if (!participantExists(base)) {
            return base;
        }
        for (var i = 2; i < 1000; i++) {
            var candidate = base + "-" + i;
            if (!participantExists(candidate)) {
                return candidate;
            }
        }
        return base;
    }

    public void setActive(String id, boolean active, String principal) {
        var participant = participant(id, principal);
        if (!active && participant.isProtected()) {
            throw new UiException("Super-User können nicht deaktiviert werden");
        }
        unwrap(participantContextService.updateParticipant(id, active ? IdentityHubParticipantContext::activate : IdentityHubParticipantContext::deactivate),
                active ? "Aktivieren" : "Deaktivieren");
    }

    public void deleteParticipant(String id, String principal) {
        if (participant(id, principal).isProtected()) {
            throw new UiException("Super-User können nicht gelöscht werden");
        }
        unwrap(participantContextService.deleteParticipantContext(id), "Löschen");
    }

    public String regenerateToken(String id, String principal) {
        if (participant(id, principal).isProtected()) {
            throw new UiException("Der API-Key eines Super-Users kann hier nicht neu erzeugt werden (Aussperrgefahr)");
        }
        return unwrap(participantContextService.regenerateApiToken(id), "API-Key erzeugen");
    }

    /**
     * Replaces the scopes of an ordinary participant. Admin scopes are never added here: with both, the participant
     * becomes a super-user, which the UI then protects from any change, so they could not be removed again. Admin
     * scopes it already has (set via the Identity API) may stay or be removed.
     */
    public void setScopes(String id, String scopes, String principal) {
        var participant = participant(id, principal);
        if (participant.isProtected()) {
            throw new UiException("Die Scopes eines Super-Users können hier nicht geändert werden (Aussperrgefahr)");
        }
        var list = scopes == null ? List.<String>of() : Arrays.stream(scopes.split("[\\s,]+")).filter(s -> !s.isBlank()).distinct().toList();
        var current = participant.context().getScopes() == null ? List.<String>of() : participant.context().getScopes();
        var added = list.stream().filter(SuperUserAuthenticator.REQUIRED_SCOPES::contains).filter(s -> !current.contains(s)).toList();
        if (!added.isEmpty()) {
            throw new UiException(("Admin-Scopes (%s) vergibt die UI nicht: Mit beiden wird der Participant zum Super-User, den die UI danach " +
                    "nicht mehr ändern kann, auch nicht zurück. Bei Bedarf über die Identity API vergeben.").formatted(String.join(", ", added)));
        }
        unwrap(participantContextService.updateParticipant(id, pc -> pc.setScopes(list)), "Scopes ändern");
    }

    private boolean isProtected(IdentityHubParticipantContext pc, String principal) {
        var id = pc.getParticipantContextId();
        var scopes = pc.getScopes();
        return id.equals(config.superUserId()) || id.equals(principal) ||
                scopes != null && scopes.containsAll(SuperUserAuthenticator.REQUIRED_SCOPES);
    }

    // ---------- show and change access data ----------

    /**
     * The participant's API key for the Identity API, read from the vault. Not for super-users (same protection as
     * {@link #regenerateToken}).
     */
    public String revealApiKey(String id, String principal) {
        var participant = participant(id, principal);
        if (participant.isProtected()) {
            throw new UiException("Der API-Key eines Super-Users wird hier nicht angezeigt");
        }
        var pc = participant.context();
        var key = vault.resolveSecret(pc.getParticipantContextId(), pc.getApiTokenAlias());
        if (key == null) {
            throw new UiException("Für diesen Participant ist kein API-Key im Vault hinterlegt");
        }
        return key;
    }

    /**
     * The participant's STS client secret, read from the vault.
     */
    public String revealStsSecret(String id) {
        var secret = stsSecret(id);
        if (secret == null) {
            throw new UiException("Für diesen Participant ist kein STS-Client-Secret im Vault hinterlegt");
        }
        return secret;
    }

    /**
     * Replaces the STS client secret by a random one and returns it. The STS reads the secret from the vault on every
     * token request, so it takes effect immediately; connectors need the new value.
     */
    public String regenerateStsSecret(String id) {
        var bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        var secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        storeStsSecret(id, secret);
        return secret;
    }

    /**
     * Sets the STS client secret to a given value (at least {@value #MIN_SECRET_LENGTH} characters, no surrounding
     * whitespace).
     */
    public void setStsSecret(String id, String secret) {
        if (secret == null || secret.isBlank()) {
            throw new UiException("Secret fehlt");
        }
        if (!secret.equals(secret.trim())) {
            throw new UiException("Das Secret darf nicht mit Leerzeichen beginnen oder enden");
        }
        if (secret.length() < MIN_SECRET_LENGTH) {
            throw new UiException("Das Secret muss mindestens %d Zeichen lang sein".formatted(MIN_SECRET_LENGTH));
        }
        storeStsSecret(id, secret);
    }

    private void storeStsSecret(String id, String secret) {
        var pc = participantContext(id);
        var result = vault.storeSecret(pc.getParticipantContextId(), pc.clientSecretAlias(), secret);
        if (result.failed()) {
            throw new UiException("Secret speichern fehlgeschlagen: " + result.getFailureDetail());
        }
    }

    private String stsSecret(String id) {
        var pc = participantContext(id);
        return vault.resolveSecret(pc.getParticipantContextId(), pc.clientSecretAlias());
    }

    // ---------- DIDs ----------

    public List<DidView> dids(String participantId) {
        return unwrap(didDocumentService.queryDocuments(where("participantContextId", participantId)), "DIDs laden").stream()
                .map(doc -> didDocumentService.findById(doc.getId()))
                .filter(r -> r != null)
                .map(DidView::new)
                .sorted(Comparator.comparing(DidView::did))
                .toList();
    }

    public void publishDid(String participantId, String did, boolean publish) {
        ownDid(participantId, did);
        unwrap(publish ? didDocumentService.publish(did) : didDocumentService.unpublish(did), publish ? "Veröffentlichen" : "Zurückziehen");
    }

    /**
     * Adds or replaces a service endpoint of a DID document.
     */
    public void saveEndpoint(String participantId, String did, String endpointId, String type, String url, boolean replace) {
        ownDid(participantId, did);
        var service = new Service(required(endpointId, "Endpoint-ID"), required(type, "Typ"), required(url, "URL"));
        unwrap(replace ? didDocumentService.replaceService(did, service) : didDocumentService.addService(did, service), "Endpoint speichern");
    }

    public void removeEndpoint(String participantId, String did, String endpointId) {
        ownDid(participantId, did);
        unwrap(didDocumentService.removeService(did, required(endpointId, "Endpoint-ID")), "Endpoint löschen");
    }

    private void ownDid(String participantId, String did) {
        var resource = didDocumentService.findById(required(did, "DID"));
        if (resource == null) {
            throw UiException.notFound("DID nicht gefunden: " + did);
        }
        requireOwner(participantId, resource.getParticipantContextId(), "DID " + did);
    }

    // ---------- keys ----------

    public List<KeyView> keys(String participantId) {
        return unwrap(keyPairService.query(where("participantContextId", participantId)), "Schlüssel laden").stream()
                .map(KeyView::new)
                .sorted(Comparator.comparing((KeyView k) -> k.resource().getParticipantContextId()).thenComparing(k -> k.resource().getKeyId()))
                .toList();
    }

    public void addKey(String participantId, String keyId, String privateKeyAlias, String algorithm, boolean active, boolean makeDefault) {
        participantContext(participantId);
        unwrap(keyPairService.addKeyPair(participantId, descriptor(keyId, privateKeyAlias, algorithm, active), makeDefault), "Schlüssel anlegen");
    }

    public void activateKey(String participantId, String keyPairId) {
        ownKey(participantId, keyPairId);
        unwrap(keyPairService.activate(keyPairId), "Schlüssel aktivieren");
    }

    public void revokeKey(String participantId, String keyPairId) {
        ownKey(participantId, keyPairId);
        unwrap(keyPairService.revokeKey(keyPairId, null), "Schlüssel widerrufen");
    }

    /**
     * Rotates a key: the old key stays valid for verification for {@code durationSeconds}, the new one is created and
     * activated.
     */
    public void rotateKey(String participantId, String keyPairId, String newKeyId, String newAlias, String algorithm, long durationSeconds) {
        if (durationSeconds < 0 || durationSeconds > MAX_ROTATION_SECONDS) {
            throw new UiException("Restgültigkeit des alten Schlüssels muss zwischen 0 und %d Sekunden (10 Jahre) liegen: %d"
                    .formatted(MAX_ROTATION_SECONDS, durationSeconds));
        }
        ownKey(participantId, keyPairId);
        unwrap(keyPairService.rotateKeyPair(keyPairId, descriptor(newKeyId, newAlias, algorithm, true), durationSeconds * 1000), "Schlüssel rotieren");
    }

    private KeyDescriptor descriptor(String keyId, String alias, String algorithm, boolean active) {
        return KeyDescriptor.Builder.newInstance()
                .keyId(required(keyId, "Key-ID"))
                .privateKeyAlias(required(alias, "Private-Key-Alias"))
                .keyGeneratorParams(keyGeneratorParams(algorithm))
                .active(active)
                .build();
    }

    private static Map<String, Object> keyGeneratorParams(String algorithm) {
        var params = KEY_ALGORITHMS.get(algorithm);
        if (params == null) {
            throw new UiException("Unbekannter Schlüsseltyp: " + algorithm);
        }
        return params;
    }

    private void ownKey(String participantId, String keyPairId) {
        var keys = unwrap(keyPairService.query(byField("id", required(keyPairId, "Schlüssel"))), "Schlüssel laden");
        if (keys.isEmpty()) {
            throw UiException.notFound("Schlüssel nicht gefunden: " + keyPairId);
        }
        requireOwner(participantId, keys.iterator().next().getParticipantContextId(), "Schlüssel " + keyPairId);
    }

    // ---------- held credentials ----------

    /**
     * Credentials a participant holds (usage {@code Holder}); all participants when {@code participantId} is null.
     */
    public List<CredentialView> heldCredentials(String participantId) {
        return credentials(credentialStore, where("usage", CredentialUsage.Holder.toString(), "participantContextId", participantId));
    }

    public CredentialView credential(String participantId, String credentialId) {
        var result = credentialStore.findById(required(credentialId, "Credential"));
        if (result.failed()) {
            throw UiException.notFound("Credential nicht gefunden: " + credentialId);
        }
        requireOwner(participantId, result.getContent().getParticipantContextId(), "Credential " + credentialId);
        return new CredentialView(result.getContent());
    }

    public void deleteCredential(String participantId, String credentialId) {
        credential(participantId, credentialId);
        var result = credentialStore.deleteById(credentialId);
        if (result.failed()) {
            throw new UiException("Löschen fehlgeschlagen: " + result.getFailureDetail());
        }
    }

    // ---------- credential requests ----------

    public List<RequestView> requests(String participantId) {
        return requestStore.query(where("participantContextId", participantId)).stream()
                .map(RequestView::new)
                .sorted(Comparator.comparingLong((RequestView r) -> r.request().getStateTimestamp()).reversed())
                .toList();
    }

    /**
     * Starts a DCP credential request at an issuer; returns the request id.
     */
    public String requestCredential(String participantId, String issuerDid, String definitionId, String credentialType, String format) {
        participantContext(participantId);
        var type = IssuerFacade.requireCompleteCredentialType(required(credentialType, "Credential-Typ"));
        var requested = new RequestedCredential(required(definitionId, "Credential-Definition-ID"), type, required(format, "Format"));
        return unwrap(credentialRequestManager.initiateRequest(participantId, required(issuerDid, "Issuer-DID"), UUID.randomUUID().toString(), List.of(requested)),
                "Credential anfordern");
    }

    private IdentityHubParticipantContext participantContext(String id) {
        return unwrap(participantContextService.getParticipantContext(required(id, "Participant")), "Participant laden");
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
