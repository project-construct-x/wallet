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

import de.eecc.oid4vc.oid4vp.VpTokenResponse;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialFormat;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.CredentialSubject;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.Issuer;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.RevocationServiceRegistry;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredential;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.VerifiableCredentialContainer;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.generator.PresentationCreatorRegistry;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VcStatus;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.model.VerifiableCredentialResource;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.spi.monitor.Monitor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.edc.jwt.spi.JwtRegisteredClaimNames.AUDIENCE;
import static org.eclipse.edc.spi.result.StoreResult.success;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Oid4VpPresentationServiceTest {

    private static final String PARTICIPANT = "participant";
    private static final String REQUEST_URI = "https://verifier.example/request/abc";
    private static final String CLIENT_ID = "redirect_uri:https://verifier.example/api/auth/oid4vp/response";
    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

    private CredentialStore store;
    private PresentationCreatorRegistry registry;
    private Oid4VpTransport transport;
    private PresentationRequestCache requests;
    private Oid4VpPresentationService service;

    @BeforeEach
    void setUp() {
        store = mock(CredentialStore.class);
        registry = mock(PresentationCreatorRegistry.class);
        transport = mock(Oid4VpTransport.class);
        var monitor = mock(Monitor.class);
        var revocation = mock(RevocationServiceRegistry.class);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var reader = new PresentationRequestReader(new tools.jackson.databind.ObjectMapper(), transport);
        var selector = new DcqlCredentialSelector(store, revocation, clock, monitor);
        requests = new PresentationRequestCache(clock);
        service = new Oid4VpPresentationService(reader, selector, registry, requests, transport, new tools.jackson.databind.ObjectMapper(), monitor);
    }

    @Test
    void returnsMatchingCredentialsThenPostsTheSelection() throws Exception {
        var stored = credential();
        when(store.query(any())).thenReturn(success(List.of(stored)));
        when(transport.get(URI.create(REQUEST_URI))).thenReturn(requestJson());
        when(registry.createPresentation(eq(PARTICIPANT), any(), eq(CredentialFormat.VC1_0_JWT), anyMap())).thenReturn("signed.vp.jwt");
        var posted = new AtomicReference<String>();
        when(transport.postForm(eq(URI.create("https://verifier.example/response")), any())).thenAnswer(invocation -> {
            posted.set(invocation.getArgument(1));
            return new Oid4VpTransport.Posted(200, "{\"redirect_uri\":\"https://verifier.example/done\"}");
        });

        var opened = service.open(PARTICIPANT, params());

        assertThat(opened.state()).isEqualTo("state-1");
        assertThat(opened.matches()).hasSize(1);
        assertThat(opened.matches().getFirst().credentials()).containsExactly(stored);

        var result = service.present(PARTICIPANT, opened.id(),
                new PresentCredentialsRequest(List.of(new PresentCredentialsRequest.CredentialSelection("membership", "cred-1"))));

        assertThat(result.state()).isEqualTo("state-1");
        assertThat(result.redirectUri()).isEqualTo("https://verifier.example/done");
        assertThat(result.presented()).containsExactly(new Oid4VpPresentationResult.PresentedCredential("membership", "cred-1"));
        var form = posted.get();
        assertThat(form).contains("state=" + URLEncoder.encode("state-1", StandardCharsets.UTF_8));
        var vpToken = URLDecoder.decode(form.substring("vp_token=".length(), form.indexOf("&state=")), StandardCharsets.UTF_8);
        var parsed = new tools.jackson.databind.ObjectMapper().readValue(vpToken, VpTokenResponse.VpToken.class);
        assertThat(parsed.presentations()).containsEntry("membership", List.of("signed.vp.jwt"));
        verify(registry).createPresentation(eq(PARTICIPANT), any(), eq(CredentialFormat.VC1_0_JWT),
                eq(Map.of(AUDIENCE, CLIENT_ID, "nonce", "nonce-1")));
        assertThatThrownBy(() -> service.present(PARTICIPANT, opened.id(),
                new PresentCredentialsRequest(List.of(new PresentCredentialsRequest.CredentialSelection("membership", "cred-1")))))
                .isInstanceOf(Oid4VpPresentationException.class)
                .hasMessage("Presentation request was not found");
    }

    @Test
    void readsRequestByReference() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/request", exchange -> {
            var bytes = requestJson().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(bytes);
            }
        });
        server.start();
        try {
            var reader = new PresentationRequestReader(new tools.jackson.databind.ObjectMapper(), new JdkOid4VpTransport());
            var requestUri = "http://127.0.0.1:" + server.getAddress().getPort() + "/request";
            var request = reader.read(new PresentationRequestParams(CLIENT_ID, requestUri, "state-1", "vp_token", "direct_post"));
            assertThat(request.clientId()).isEqualTo(CLIENT_ID);
            assertThat(request.nonce()).isEqualTo("nonce-1");
            assertThat(request.dcqlQuery().credentials()).hasSize(1);
            assertThat(request.dcqlQuery().credentials().getFirst().id()).isEqualTo("membership");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void showsTheVerifierErrorWhenDeliveryFails() throws Exception {
        when(store.query(any())).thenReturn(success(List.of(credential())));
        when(transport.get(URI.create(REQUEST_URI))).thenReturn(requestJson());
        when(registry.createPresentation(eq(PARTICIPANT), any(), eq(CredentialFormat.VC1_0_JWT), anyMap())).thenReturn("signed.vp.jwt");
        when(transport.postForm(eq(URI.create("https://verifier.example/response")), any()))
                .thenReturn(new Oid4VpTransport.Posted(401, "{\"error\":{\"name\":\"GS1-010 missing credentialStatus\"}}"));

        var opened = service.open(PARTICIPANT, params());

        assertThatThrownBy(() -> service.present(PARTICIPANT, opened.id(), selection("cred-1")))
                .isInstanceOf(Oid4VpPresentationException.class)
                .hasMessage("GS1-010 missing credentialStatus");
    }

    @Test
    void keepsTheDeliveryFailureWhenTheVerifierSendsNoMessage() throws Exception {
        when(store.query(any())).thenReturn(success(List.of(credential())));
        when(transport.get(URI.create(REQUEST_URI))).thenReturn(requestJson());
        when(registry.createPresentation(eq(PARTICIPANT), any(), eq(CredentialFormat.VC1_0_JWT), anyMap())).thenReturn("signed.vp.jwt");
        when(transport.postForm(eq(URI.create("https://verifier.example/response")), any()))
                .thenReturn(new Oid4VpTransport.Posted(401, "not-json"));

        var opened = service.open(PARTICIPANT, params());

        assertThatThrownBy(() -> service.present(PARTICIPANT, opened.id(), selection("cred-1")))
                .isInstanceOf(Oid4VpPresentationException.class)
                .hasMessage("Failed to deliver presentation to response_uri: https://verifier.example/response");
    }

    @Test
    void signsTheJwtAlternativeOfTheGs1Request() throws Exception {
        var stored = gs1Credential();
        when(store.query(any())).thenReturn(success(List.of(stored)));
        when(transport.get(URI.create("https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/request/MtnN6ARNzUvAm1YgVsw7m2m-nadUTqv6")))
                .thenReturn(gs1Request());
        when(registry.createPresentation(eq(PARTICIPANT), any(), eq(CredentialFormat.VC1_0_JWT), anyMap())).thenReturn("signed.vp.jwt");
        var posted = new AtomicReference<String>();
        when(transport.postForm(eq(URI.create("https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/response")), any())).thenAnswer(invocation -> {
            posted.set(invocation.getArgument(1));
            return new Oid4VpTransport.Posted(200, "");
        });
        var params = new PresentationRequestParams(
                "redirect_uri:https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/response",
                "https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/request/MtnN6ARNzUvAm1YgVsw7m2m-nadUTqv6",
                "kxIO3qgPUpfUI3RY9-jRabVc_UXlcnFu",
                "vp_token",
                "direct_post");

        var opened = service.open(PARTICIPANT, params);
        var result = service.present(PARTICIPANT, opened.id(),
                new PresentCredentialsRequest(List.of(new PresentCredentialsRequest.CredentialSelection("gs1_license", "cred-1"))));

        assertThat(opened.matches()).extracting(PresentationMatchResponse.QueryMatch::credentialQueryId).containsExactly("gs1_license");
        assertThat(opened.matches().getFirst().credentials()).containsExactly(stored);
        assertThat(result.state()).isEqualTo("kxIO3qgPUpfUI3RY9-jRabVc_UXlcnFu");
        var form = posted.get();
        var vpToken = URLDecoder.decode(form.substring("vp_token=".length(), form.indexOf("&state=")), StandardCharsets.UTF_8);
        var parsed = new tools.jackson.databind.ObjectMapper().readValue(vpToken, VpTokenResponse.VpToken.class);
        assertThat(parsed.presentations()).containsEntry("gs1_license", List.of("signed.vp.jwt"));
        verify(registry).createPresentation(eq(PARTICIPANT), any(), eq(CredentialFormat.VC1_0_JWT),
                eq(Map.of(AUDIENCE, "redirect_uri:https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/response",
                        "nonce", "XquAicTTGQtrSWWSQ0TONuTpNnWuJ9Xj")));
    }

    @Test
    void usesTheJwtAlternativeWhenDataIntegrityIsAlsoOffered() throws IOException {
        when(store.query(any())).thenReturn(success(List.of()));
        when(transport.get(URI.create(REQUEST_URI))).thenReturn("""
                {
                  "nonce": "nonce-1",
                  "response_uri": "https://verifier.example/response",
                  "dcql_query": {
                    "credentials": [
                      {
                        "id": "gs1_license",
                        "format": "ldp_vc",
                        "meta": { "type_values": [["VerifiableCredential", "GS1PrefixLicenseCredential"]] }
                      },
                      {
                        "id": "gs1_license",
                        "format": "jwt_vc_json",
                        "meta": { "type_values": [["VerifiableCredential", "GS1PrefixLicenseCredential"]] }
                      }
                    ]
                  }
                }
                """);

        var opened = service.open(PARTICIPANT, params());

        assertThat(opened.matches()).extracting(PresentationMatchResponse.QueryMatch::credentialQueryId)
                .containsExactly("gs1_license");
    }

    @Test
    void rejectsQueryThatOnlyOffersDataIntegrityProof() throws IOException {
        when(transport.get(URI.create(REQUEST_URI))).thenReturn("""
                {
                  "nonce": "nonce-1",
                  "response_uri": "https://verifier.example/response",
                  "dcql_query": {
                    "credentials": [{
                      "id": "gs1_license",
                      "format": "ldp_vc",
                      "meta": { "type_values": [["VerifiableCredential", "GS1PrefixLicenseCredential"]] }
                    }]
                  }
                }
                """);

        assertThatThrownBy(() -> service.open(PARTICIPANT, params()))
                .isInstanceOf(Oid4VpPresentationException.class)
                .hasMessage("Credential query 'gs1_license' requires a Data Integrity proof, which is not supported");
    }

    @Test
    void listsNoCredentialWhenNothingMatches() throws IOException {
        when(store.query(any())).thenReturn(success(List.of()));
        when(transport.get(URI.create(REQUEST_URI))).thenReturn(requestJson());

        var opened = service.open(PARTICIPANT, params());

        assertThat(opened.matches().getFirst().credentials()).isEmpty();
        assertThatThrownBy(() -> service.present(PARTICIPANT, opened.id(), selection("cred-1")))
                .isInstanceOf(Oid4VpPresentationException.class)
                .hasMessageContaining("membership");
    }

    @Test
    void dropsAnExpiredPresentationRequest() throws IOException {
        var clock = new AdjustableClock(NOW);
        requests = new PresentationRequestCache(clock);
        var monitor = mock(Monitor.class);
        var reader = new PresentationRequestReader(new tools.jackson.databind.ObjectMapper(), transport);
        var selector = new DcqlCredentialSelector(store, mock(RevocationServiceRegistry.class), clock, monitor);
        service = new Oid4VpPresentationService(reader, selector, registry, requests, transport, new tools.jackson.databind.ObjectMapper(), monitor);
        when(store.query(any())).thenReturn(success(List.of(credential())));
        when(transport.get(URI.create(REQUEST_URI))).thenReturn(requestJson());

        var opened = service.open(PARTICIPANT, params());
        clock.advance(PresentationRequestCache.LIFETIME.plusSeconds(1));

        assertThatThrownBy(() -> service.present(PARTICIPANT, opened.id(), selection("cred-1")))
                .isInstanceOf(Oid4VpPresentationException.class)
                .hasMessage("Presentation request was not found");
    }

    private static PresentationRequestParams params() {
        return new PresentationRequestParams(CLIENT_ID, REQUEST_URI, "state-1", "vp_token", "direct_post");
    }

    private static PresentCredentialsRequest selection(String credentialId) {
        return new PresentCredentialsRequest(List.of(new PresentCredentialsRequest.CredentialSelection("membership", credentialId)));
    }

    private static String requestJson() {
        return """
                {
                  "nonce": "nonce-1",
                  "response_uri": "https://verifier.example/response",
                  "dcql_query": {
                    "credentials": [{
                      "id": "membership",
                      "format": "jwt_vc_json",
                      "meta": { "type_values": [["VerifiableCredential", "MembershipCredential"]] }
                    }]
                  }
                }
                """;
    }

    private static String gs1Request() {
        return """
                {
                  "client_id": "redirect_uri:https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/response",
                  "client_metadata": {
                    "vp_formats_supported": {
                      "jwt_vc_json": { "alg_values": ["ES256"] },
                      "ldp_vc": {
                        "cryptosuite_values": ["ecdsa-rdfc-2019"],
                        "proof_type_values": ["DataIntegrityProof"]
                      }
                    }
                  },
                  "dcql_query": {
                    "credentials": [
                      {
                        "id": "gs1_license",
                        "format": "ldp_vc",
                        "meta": { "type_values": [["VerifiableCredential", "GS1CompanyPrefixLicenseCredential"], ["VerifiableCredential", "GS1PrefixLicenseCredential"]] },
                        "claims": [
                          { "id": "licenseValue", "path": ["credentialSubject", "licenseValue"], "values": [] },
                          { "id": "organizationName", "path": ["credentialSubject", "organization", "gs1:organizationName"], "values": [] },
                          { "id": "partyGLN", "path": ["credentialSubject", "organization", "gs1:partyGLN"], "values": [] }
                        ],
                        "require_cryptographic_holder_binding": true
                      },
                      {
                        "id": "gs1_license",
                        "format": "jwt_vc_json",
                        "meta": { "type_values": [["VerifiableCredential", "GS1CompanyPrefixLicenseCredential"], ["VerifiableCredential", "GS1PrefixLicenseCredential"]] },
                        "claims": [
                          { "id": "licenseValue", "path": ["credentialSubject", "licenseValue"], "values": [] },
                          { "id": "organizationName", "path": ["credentialSubject", "organization", "gs1:organizationName"], "values": [] },
                          { "id": "partyGLN", "path": ["credentialSubject", "organization", "gs1:partyGLN"], "values": [] }
                        ],
                        "require_cryptographic_holder_binding": true
                      }
                    ]
                  },
                  "nonce": "XquAicTTGQtrSWWSQ0TONuTpNnWuJ9Xj",
                  "response_mode": "direct_post",
                  "response_type": "vp_token",
                  "response_uri": "https://utopiazon-dev.prod-k8s.eecc.de/api/auth/oid4vp/response",
                  "state": "kxIO3qgPUpfUI3RY9-jRabVc_UXlcnFu"
                }
                """;
    }

    private static VerifiableCredentialResource gs1Credential() {
        var verifiableCredential = VerifiableCredential.Builder.newInstance()
                .id("https://example.com/cred-1")
                .types(List.of("VerifiableCredential", "GS1PrefixLicenseCredential"))
                .issuer(new Issuer("did:web:issuer"))
                .issuanceDate(NOW.minusSeconds(60))
                .expirationDate(NOW.plusSeconds(3600))
                .credentialSubject(CredentialSubject.Builder.newInstance()
                        .id("did:web:holder")
                        .claim("licenseValue", "4012345")
                        .claim("organization", Map.of("gs1:organizationName", "Example", "gs1:partyGLN", "4012345000016"))
                        .build())
                .build();
        return VerifiableCredentialResource.Builder.newHolder()
                .id("cred-1")
                .participantContextId(PARTICIPANT)
                .holderId("did:web:holder")
                .issuerId("did:web:issuer")
                .state(VcStatus.ISSUED)
                .credential(new VerifiableCredentialContainer("raw-jwt", CredentialFormat.VC1_0_JWT, verifiableCredential))
                .build();
    }

    private static VerifiableCredentialResource credential() {
        var verifiableCredential = VerifiableCredential.Builder.newInstance()
                .id("https://example.com/cred-1")
                .types(List.of("VerifiableCredential", "MembershipCredential"))
                .issuer(new Issuer("did:web:issuer"))
                .issuanceDate(NOW.minusSeconds(60))
                .expirationDate(NOW.plusSeconds(3600))
                .credentialSubject(CredentialSubject.Builder.newInstance().id("did:web:holder").claim("present", true).build())
                .build();
        return VerifiableCredentialResource.Builder.newHolder()
                .id("cred-1")
                .participantContextId(PARTICIPANT)
                .holderId("did:web:holder")
                .issuerId("did:web:issuer")
                .state(VcStatus.ISSUED)
                .credential(new VerifiableCredentialContainer("raw-jwt", CredentialFormat.VC1_0_JWT, verifiableCredential))
                .build();
    }

    private static final class AdjustableClock extends Clock {

        private Instant instant;

        private AdjustableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(java.time.Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
