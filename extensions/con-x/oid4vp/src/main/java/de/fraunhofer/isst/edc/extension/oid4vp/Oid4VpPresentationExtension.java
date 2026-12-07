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

import org.eclipse.edc.api.auth.spi.AuthorizationService;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.RevocationServiceRegistry;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.generator.PresentationCreatorRegistry;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.identityhub.spi.webcontext.IdentityHubApiContext;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;

/**
 * Registers the holder-side OpenID4VP presentation endpoint on the Identity API, next to credential management.
 * The DCP presentation API on the credentials context is left unchanged.
 */
@Extension("OpenID4VP Presentation Extension")
public class Oid4VpPresentationExtension implements ServiceExtension {

    @Inject
    private WebService webService;
    @Inject
    private CredentialStore credentialStore;
    @Inject
    private PresentationCreatorRegistry presentationCreatorRegistry;
    @Inject
    private RevocationServiceRegistry revocationServiceRegistry;
    @Inject
    private AuthorizationService authorizationService;
    @Inject
    private Clock clock;

    @Override
    public String name() {
        return "OpenID4VP Presentation Extension";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var monitor = context.getMonitor().withPrefix(getClass().getSimpleName());
        var mapper = new ObjectMapper();
        var transport = new JdkOid4VpTransport();
        var reader = new PresentationRequestReader(mapper, transport);
        var selector = new DcqlCredentialSelector(credentialStore, revocationServiceRegistry, clock, monitor);
        var requests = new PresentationRequestCache(clock);
        var service = new Oid4VpPresentationService(reader, selector, presentationCreatorRegistry, requests, transport, mapper, monitor);
        webService.registerResource(IdentityHubApiContext.IDENTITY, new Oid4VpPresentationApiController(service, authorizationService));
    }
}
