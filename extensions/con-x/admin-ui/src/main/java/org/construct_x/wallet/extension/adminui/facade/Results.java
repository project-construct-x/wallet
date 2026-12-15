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

import org.construct_x.wallet.extension.adminui.facade.Views.CredentialView;
import org.eclipse.edc.identityhub.spi.verifiablecredentials.store.CredentialStore;
import org.eclipse.edc.spi.query.Criterion;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.spi.result.ServiceFailure;
import org.eclipse.edc.spi.result.ServiceResult;

import java.util.Comparator;
import java.util.List;

/**
 * Helpers to turn service results into values or {@link UiException}s.
 */
final class Results {

    private Results() {
    }

    static <T> T unwrap(ServiceResult<T> result, String action) {
        if (result.succeeded()) {
            return result.getContent();
        }
        var status = result.reason() == ServiceFailure.Reason.NOT_FOUND ? 404 : 400;
        throw new UiException(status, "%s fehlgeschlagen: %s".formatted(action, result.getFailureDetail()));
    }

    static QuerySpec byField(String field, Object value) {
        return QuerySpec.Builder.newInstance().filter(new Criterion(field, "=", value)).limit(Integer.MAX_VALUE).build();
    }

    static QuerySpec all() {
        return where();
    }

    /**
     * A query without limit for {@code field = value} pairs, e.g. {@code where("participantContextId", id, "usage", u)}.
     * A pair whose value is {@code null} is left out ("any"), unlike {@link #byField}.
     */
    static QuerySpec where(Object... fieldValuePairs) {
        var builder = QuerySpec.Builder.newInstance().limit(Integer.MAX_VALUE);
        for (var i = 0; i + 1 < fieldValuePairs.length; i += 2) {
            if (fieldValuePairs[i + 1] != null) {
                builder.filter(new Criterion((String) fieldValuePairs[i], "=", fieldValuePairs[i + 1]));
            }
        }
        return builder.build();
    }

    /**
     * Stored credentials matching the query, sorted by participant and id.
     */
    static List<CredentialView> credentials(CredentialStore store, QuerySpec query) {
        var result = store.query(query);
        if (result.failed()) {
            throw new UiException("Credentials laden fehlgeschlagen: " + result.getFailureDetail());
        }
        return result.getContent().stream()
                .map(CredentialView::new)
                .sorted(Comparator.comparing((CredentialView c) -> c.resource().getParticipantContextId()).thenComparing(CredentialView::id))
                .toList();
    }

    static void requireOwner(String expectedParticipant, String actualParticipant, String what) {
        if (expectedParticipant == null || !expectedParticipant.equals(actualParticipant)) {
            throw UiException.notFound("%s gehört nicht zum Participant '%s'".formatted(what, expectedParticipant));
        }
    }

    static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new UiException("Feld '%s' darf nicht leer sein".formatted(field));
        }
        return value.trim();
    }
}
