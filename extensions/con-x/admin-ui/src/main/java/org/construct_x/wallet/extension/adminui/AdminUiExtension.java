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

package org.construct_x.wallet.extension.adminui;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.construct_x.wallet.extension.adminui.auth.LoginThrottle;
import org.construct_x.wallet.extension.adminui.auth.SuperUserAuthenticator;
import org.construct_x.wallet.extension.adminui.facade.DashboardFacade;
import org.construct_x.wallet.extension.adminui.facade.HolderFacade;
import org.construct_x.wallet.extension.adminui.facade.IssuerFacade;
import org.construct_x.wallet.extension.adminui.facade.RevocationCheck;
import org.construct_x.wallet.extension.adminui.logs.LogBuffer;
import org.construct_x.wallet.extension.adminui.session.SessionStore;
import org.construct_x.wallet.extension.adminui.web.AuthenticationFilter;
import org.construct_x.wallet.extension.adminui.web.DashboardController;
import org.construct_x.wallet.extension.adminui.web.IssuerController;
import org.construct_x.wallet.extension.adminui.web.LogController;
import org.construct_x.wallet.extension.adminui.web.LoginController;
import org.construct_x.wallet.extension.adminui.web.LogoutController;
import org.construct_x.wallet.extension.adminui.web.ParticipantController;
import org.construct_x.wallet.extension.adminui.web.RelativeLocationFeature;
import org.construct_x.wallet.extension.adminui.web.SecurityHeadersFilter;
import org.construct_x.wallet.extension.adminui.web.StaticResourceController;
import org.construct_x.wallet.extension.adminui.web.TemplateRenderer;
import org.construct_x.wallet.extension.adminui.web.UiSupport;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.iam.did.spi.resolution.DidPublicKeyResolver;
import org.eclipse.edc.iam.verifiablecredentials.revocation.bitstring.BitstringStatusListRevocationService;
import org.eclipse.edc.iam.verifiablecredentials.revocation.statuslist2021.StatusList2021RevocationService;
import org.eclipse.edc.iam.verifiablecredentials.spi.RevocationListService;
import org.eclipse.edc.identityhub.spi.credential.request.store.HolderCredentialRequestStore;
import org.eclipse.edc.identityhub.spi.did.DidDocumentService;
import org.eclipse.edc.identityhub.spi.keypair.KeyPairService;
import org.eclipse.edc.identityhub.spi.participantcontext.IdentityHubParticipantContextService;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.CredentialRequestManager;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.issuerservice.spi.credentials.CredentialStatusService;
import org.eclipse.edc.issuerservice.spi.holder.HolderService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationDefinitionValidatorRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.attestation.AttestationSourceFactoryRegistry;
import org.eclipse.edc.issuerservice.spi.issuance.credentialdefinition.CredentialDefinitionService;
import org.eclipse.edc.issuerservice.spi.issuance.process.IssuanceProcessService;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.spi.types.TypeManager;
import org.eclipse.edc.token.spi.TokenValidationService;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Admin UI for the Construct-X wallet: server-rendered pages (Thymeleaf + htmx) in an own web context, calling the
 * wallet services in-process. Disabled unless {@code conx.wallet.ui.enabled=true}; when disabled, no port is registered.
 */
@Extension(AdminUiExtension.NAME)
public class AdminUiExtension implements ServiceExtension {

    public static final String NAME = "Construct-X Admin UI";
    public static final String CONTEXT_ALIAS = "ui";
    private static final String REVOCATION_MIMETYPE = "edc.iam.credential.revocation.mimetype";
    private static final String JWT_FAILURE_HINT = "EDC liest Status-Listen nur dann als unsigniertes JSON, wenn " + REVOCATION_MIMETYPE +
            " genau application/json ist (hier: %s); sonst erwartet es ein JWT. Construct-X-Issuer liefern unsignierte Listen.";

    @Setting(key = "conx.wallet.ui.enabled", description = "Enables the admin UI. Without it, no UI port is opened.", defaultValue = "false")
    private boolean enabled;
    @Setting(key = "web.http." + CONTEXT_ALIAS + ".port", description = "Port of the admin UI", defaultValue = "15160")
    private int port;
    @Setting(key = "web.http." + CONTEXT_ALIAS + ".path", description = "Path of the admin UI", defaultValue = "/ui")
    private String path;
    @Setting(key = "conx.wallet.ui.session.timeout", description = "Inactivity timeout of a UI session in seconds", defaultValue = "1800")
    private long sessionTimeoutSeconds;
    @Setting(key = "conx.wallet.ui.session.max-age", description = "Maximum age of a UI session in seconds since login, regardless of activity", defaultValue = "28800")
    private long sessionMaxAgeSeconds;
    @Setting(key = "conx.wallet.ui.session.cookie.name", description = "Session cookie name. Default: con-x-admin-<hash of runtime id and port>", required = false)
    private String cookieName;
    @Setting(key = "conx.wallet.ui.endpoint.credentials", description = "URL template for the CredentialService endpoint of new participants", required = false)
    private String credentialServiceTemplate;
    @Setting(key = "conx.wallet.ui.endpoint.issuance", description = "URL template for the IssuerService endpoint of new participants", required = false)
    private String issuerServiceTemplate;

    @Setting(key = "conx.wallet.ui.did.prefix", description = "Pre-filled start of the DID of new participants. Default: did:web:<edc.hostname>[%3A<did port>]:", required = false)
    private String didPrefix;

    @Inject
    private PortMappingRegistry portMappingRegistry;
    @Inject
    private WebService webService;
    @Inject
    private Monitor monitor;
    @Inject
    private Vault vault;
    @Inject
    private TypeManager typeManager;
    @Inject
    private TransactionContext transactionContext;

    @Inject
    private IdentityHubParticipantContextService participantContextService;
    @Inject
    private DidDocumentService didDocumentService;
    @Inject
    private KeyPairService keyPairService;
    @Inject
    private CredentialStore credentialStore;
    @Inject
    private CredentialRequestManager credentialRequestManager;
    @Inject
    private HolderCredentialRequestStore holderCredentialRequestStore;

    @Inject
    private HolderService holderService;
    @Inject
    private AttestationDefinitionService attestationDefinitionService;
    @Inject
    private AttestationDefinitionValidatorRegistry attestationValidatorRegistry;
    @Inject
    private AttestationSourceFactoryRegistry attestationSourceFactoryRegistry;
    @Inject
    private CredentialDefinitionService credentialDefinitionService;
    @Inject
    private IssuanceProcessService issuanceProcessService;
    @Inject
    private CredentialStatusService credentialStatusService;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private TokenValidationService tokenValidationService;
    @Inject
    private DidPublicKeyResolver didPublicKeyResolver;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        if (!enabled) {
            monitor.debug("Admin UI is disabled (conx.wallet.ui.enabled=false)");
            return;
        }
        var uiMonitor = monitor.withPrefix("AdminUI");
        var config = buildConfig(context);
        portMappingRegistry.register(new PortMapping(CONTEXT_ALIAS, config.port(), config.path()));

        var clock = Clock.systemUTC();
        var mapper = typeManager.getMapper();
        var sessions = new SessionStore(config.sessionTimeout(), Duration.ofSeconds(sessionMaxAgeSeconds), clock);
        var authenticator = new SuperUserAuthenticator(participantContextService, vault);
        var throttle = new LoginThrottle(clock);
        var renderer = new TemplateRenderer(config.path());
        var audit = new Audit(uiMonitor);
        var holderFacade = new HolderFacade(participantContextService, didDocumentService, keyPairService, credentialStore,
                credentialRequestManager, holderCredentialRequestStore, vault, config);
        var ui = new UiSupport(renderer, config, holderFacade::didOf, audit, uiMonitor);
        var issuerFacade = new IssuerFacade(participantContextService, holderService, attestationDefinitionService, attestationValidatorRegistry, attestationSourceFactoryRegistry,
                credentialDefinitionService, issuanceProcessService, credentialStatusService, credentialStore, transactionContext, mapper);
        var dashboardFacade = new DashboardFacade(holderFacade, issuerFacade, clock);
        var revocationContentTypes = context.getSetting(REVOCATION_MIMETYPE, "*/*");
        var revocationCheck = new RevocationCheck(freshRevocationListServices(revocationContentTypes, mapper), clock,
                "application/json".equals(revocationContentTypes) ? null : JWT_FAILURE_HINT.formatted(revocationContentTypes));

        webService.registerResource(CONTEXT_ALIAS, new AuthenticationFilter(sessions, authenticator, config));
        webService.registerResource(CONTEXT_ALIAS, new SecurityHeadersFilter());
        webService.registerResource(CONTEXT_ALIAS, new RelativeLocationFeature());
        webService.registerResource(CONTEXT_ALIAS, new StaticResourceController());
        webService.registerResource(CONTEXT_ALIAS, new LoginController(ui, sessions, authenticator, throttle, audit, config));
        webService.registerResource(CONTEXT_ALIAS, new LogoutController(ui, sessions, audit, config));
        webService.registerResource(CONTEXT_ALIAS, new DashboardController(ui, dashboardFacade));
        webService.registerResource(CONTEXT_ALIAS, new ParticipantController(ui, holderFacade, revocationCheck, clock));
        webService.registerResource(CONTEXT_ALIAS, new IssuerController(ui, issuerFacade, holderFacade));
        webService.registerResource(CONTEXT_ALIAS, new LogController(ui, LogBuffer.INSTANCE));

        uiMonitor.info("Admin UI enabled on port %d, path %s".formatted(config.port(), config.path()));
    }

    /**
     * Same revocation list services as EDC's RevocationServiceRegistryExtension (same accepted content types), but new
     * instances per call, so the admin's check never answers from the status list cache. Used only on explicit request.
     */
    private Supplier<Map<String, RevocationListService>> freshRevocationListServices(String acceptedContentTypes, ObjectMapper mapper) {
        var contentTypes = List.of(acceptedContentTypes.split(","));
        return () -> Map.of(
                "StatusList2021Entry", new StatusList2021RevocationService(mapper, 0, contentTypes, httpClient, tokenValidationService, didPublicKeyResolver),
                "BitstringStatusListEntry", new BitstringStatusListRevocationService(mapper, 0, contentTypes, httpClient, tokenValidationService, didPublicKeyResolver));
    }

    private AdminUiConfig buildConfig(ServiceExtensionContext context) {
        var normalizedPath = path.startsWith("/") ? path : "/" + path;
        if (normalizedPath.length() > 1 && normalizedPath.endsWith("/")) {
            normalizedPath = normalizedPath.substring(0, normalizedPath.length() - 1);
        }
        var name = cookieName != null && !cookieName.isBlank() ? cookieName : "con-x-admin-" + shortHash(context.getRuntimeId() + ":" + port);
        var superUserId = context.getSetting("edc.ih.api.superuser.id", "super-user");

        var hostname = context.getSetting("edc.hostname", "localhost");
        var https = Boolean.parseBoolean(context.getSetting("edc.iam.did.web.use.https", "true"));
        var credentials = credentialServiceTemplate != null ? credentialServiceTemplate :
                defaultEndpoint(https, hostname, context.getSetting("web.http.credentials.port", "13131"),
                        context.getSetting("web.http.credentials.path", "/api/credentials"), "/v1/participants/{participantContextId}");
        var issuance = issuerServiceTemplate != null ? issuerServiceTemplate :
                defaultEndpoint(https, hostname, context.getSetting("web.http.issuance.port", "13132"),
                        context.getSetting("web.http.issuance.path", "/api/issuance"), "/v1beta/participants/{participantContextId}");

        var prefix = didPrefix != null && !didPrefix.isBlank() ? didPrefix.trim() :
                defaultDidPrefix(hostname, https, context.getSetting("web.http.did.port", "10100"));

        return new AdminUiConfig(port, normalizedPath, Duration.ofSeconds(sessionTimeoutSeconds), name, superUserId,
                new AdminUiConfig.EndpointDefaults(credentials, issuance), prefix, hostname);
    }

    /**
     * Pre-filled service endpoint URL. With TLS the wallet is assumed to sit behind an ingress on the default port 443,
     * so the internal port is left out; without TLS the URL points to the API port directly.
     */
    static String defaultEndpoint(boolean https, String hostname, String port, String path, String suffix) {
        return https ? "https://%s%s%s".formatted(hostname, path, suffix) : "http://%s:%s%s%s".formatted(hostname, port, path, suffix);
    }

    /**
     * The did:web prefix under which this wallet serves DID documents. With TLS an ingress on port 443 is assumed, so no
     * port; without TLS the DID port (encoded as {@code %3A}) unless it is 80. Behind a reverse proxy with another public
     * host, set {@code conx.wallet.ui.did.prefix}.
     */
    static String defaultDidPrefix(String hostname, boolean https, String didPort) {
        var omitPort = https || didPort == null || didPort.isBlank() || "80".equals(didPort.trim());
        var host = omitPort ? hostname : hostname + "%3A" + didPort.trim();
        return "did:web:" + host + ":";
    }

    private static String shortHash(String value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
