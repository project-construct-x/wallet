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

import java.time.Duration;

/**
 * Runtime settings of the admin UI, resolved once at startup.
 *
 * @param port               port of the UI web context
 * @param path               path of the UI web context, e.g. {@code /ui}
 * @param sessionTimeout     inactivity timeout of a login session
 * @param cookieName         name of the session cookie, unique per runtime instance
 * @param superUserId        participant context id of the super-user
 * @param endpointBaseUrls   base URLs used to pre-fill the DID service endpoints of new participants
 * @param didPrefix          pre-filled start of the DID of a new participant, e.g. {@code did:web:consumer-wallet:}
 * @param hostname           {@code edc.hostname}, shown in the UI to tell instances apart
 */
public record AdminUiConfig(int port,
                            String path,
                            Duration sessionTimeout,
                            String cookieName,
                            String superUserId,
                            EndpointDefaults endpointBaseUrls,
                            String didPrefix,
                            String hostname) {

    /**
     * Templates for the service endpoints of a new participant. {@code {participantContextId}} is replaced on submit.
     *
     * @param credentialService URL template of the DCP credential service
     * @param issuerService     URL template of the DCP issuer service
     */
    public record EndpointDefaults(String credentialService, String issuerService) {
    }
}
