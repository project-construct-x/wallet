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

import jakarta.servlet.http.HttpServletRequest;
import org.construct_x.wallet.extension.adminui.Audit;
import org.construct_x.wallet.extension.adminui.UiTestFixtures;
import org.construct_x.wallet.extension.adminui.facade.UiException;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.persistence.EdcPersistenceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Failures shown to the admin: own {@link UiException} texts as they are, foreign exception messages only in the log.
 */
class UiFailureTest {

    private static final String INTERNAL = "connection to jdbc:postgresql://db-internal:5432/wallet refused";

    private final Monitor monitor = mock();
    private final UiSupport ui = new UiSupport(mock(TemplateRenderer.class), UiTestFixtures.config(), UnaryOperator.identity(), mock(Audit.class), monitor);
    private final HttpServletRequest request = mock();

    @BeforeEach
    void setUp() {
        UiTestFixtures.loggedIn(request);
    }

    @Test
    void ownMessage_isShownAsIs_evenWhenWrapped() {
        var own = new UiException(409, "Participant existiert bereits");

        var failure = ui.failure(new RuntimeException("transaction", own));

        assertThat(failure).isSameAs(own);
        assertThat(failure.displayMessage()).isEqualTo("Participant existiert bereits");
        verifyNoInteractions(monitor);
    }

    @Test
    void foreignMessage_isLoggedWithReference_andNotShown() {
        var cause = new EdcPersistenceException(INTERNAL);

        var failure = ui.failure(cause);

        assertThat(failure.getStatus()).isEqualTo(500);
        assertThat(failure.displayMessage()).doesNotContain(INTERNAL).doesNotContain("EdcPersistenceException");
        var logged = ArgumentCaptor.forClass(String.class);
        verify(monitor).severe(logged.capture(), same(cause));
        assertThat(failure.displayMessage()).contains(reference(logged.getValue()));
    }

    @Test
    void notImplemented_keeps501_andLogsDetails() {
        var wrapped = new RuntimeException(new UnsupportedOperationException(INTERNAL));

        var failure = ui.failure(wrapped);

        assertThat(failure.getStatus()).isEqualTo(501);
        assertThat(failure.displayMessage()).startsWith("Von EDC nicht implementiert").doesNotContain(INTERNAL);
        verify(monitor).severe(contains("ref="), same(wrapped));
    }

    @Test
    void fragment_answersWithReferenceOnly() {
        var response = ui.fragment(request, "any", () -> {
            throw new IllegalStateException(INTERNAL);
        });

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat((String) response.getEntity()).doesNotContain(INTERNAL).contains("Referenz");
    }

    private static String reference(String logLine) {
        return logLine.substring(logLine.indexOf("ref=") + 4, logLine.indexOf(']'));
    }
}
