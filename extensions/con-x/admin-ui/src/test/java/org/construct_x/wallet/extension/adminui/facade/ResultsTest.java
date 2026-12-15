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

import org.eclipse.edc.spi.query.Criterion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ResultsTest {

    @Test
    void where_leavesOutNullValues() {
        var query = Results.where("participantContextId", "p1", "holderId", null, "usage", "Holder");

        assertThat(query.getLimit()).isEqualTo(Integer.MAX_VALUE);
        assertThat(query.getFilterExpression()).extracting(Criterion::getOperandLeft, Criterion::getOperator, Criterion::getOperandRight)
                .containsExactly(tuple("participantContextId", "=", "p1"), tuple("usage", "=", "Holder"));
    }

    @Test
    void where_withoutPairs_isUnfiltered() {
        assertThat(Results.where().getFilterExpression()).isEmpty();
        assertThat(Results.all().getFilterExpression()).isEmpty();
    }

    @Test
    void keyAlgorithms_inDisplayOrder() {
        assertThat(HolderFacade.KEY_ALGORITHMS.keySet()).containsExactly("Ed25519", "EC-P256", "RSA-2048");
    }
}
