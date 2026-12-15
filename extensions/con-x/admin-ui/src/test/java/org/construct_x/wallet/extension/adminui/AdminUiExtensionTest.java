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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AdminUiExtensionTest {

    @Test
    void defaultEndpoint_withTls_omitsPort() {
        assertThat(AdminUiExtension.defaultEndpoint(true, "wallet.example.com", "13131", "/api/credentials", "/v1/participants/{participantContextId}"))
                .isEqualTo("https://wallet.example.com/api/credentials/v1/participants/{participantContextId}");
        assertThat(AdminUiExtension.defaultEndpoint(false, "consumer-wallet", "13131", "/api/credentials", "/v1/participants/{participantContextId}"))
                .isEqualTo("http://consumer-wallet:13131/api/credentials/v1/participants/{participantContextId}");
    }

    @Test
    void defaultDidPrefix_withTlsOrPort80_omitsPort() {
        assertThat(AdminUiExtension.defaultDidPrefix("consumer-wallet", false, "80")).isEqualTo("did:web:consumer-wallet:");
        assertThat(AdminUiExtension.defaultDidPrefix("wallet.example.com", true, "443")).isEqualTo("did:web:wallet.example.com:");
        assertThat(AdminUiExtension.defaultDidPrefix("wallet.example.com", true, "10100")).isEqualTo("did:web:wallet.example.com:");
        assertThat(AdminUiExtension.defaultDidPrefix("localhost", false, "10100")).isEqualTo("did:web:localhost%3A10100:");
    }
}
