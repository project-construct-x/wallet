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

import org.construct_x.wallet.extension.adminui.facade.IssuerFacade.OffboardResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OffboardHintsTest {

    @Test
    void noHints_whenEverythingWasRevoked() {
        assertThat(IssuerController.offboardHints(new OffboardResult(2, 1, 0, 3, 2))).isEmpty();
    }

    @Test
    void hints_forNotRevocableMissingAndNothingIssued() {
        assertThat(IssuerController.offboardHints(new OffboardResult(0, 0, 2, 2, 1))).singleElement().asString()
                .contains("2 Credentials ohne Status-List-Eintrag");
        assertThat(IssuerController.offboardHints(new OffboardResult(1, 0, 0, 1, 3))).singleElement().asString()
                .contains("Nur 1 Credentials").contains("3 zugestellte");
        assertThat(IssuerController.offboardHints(new OffboardResult(0, 0, 0, 0, 0))).singleElement().asString()
                .contains("keine Credentials ausgestellt");
    }
}
