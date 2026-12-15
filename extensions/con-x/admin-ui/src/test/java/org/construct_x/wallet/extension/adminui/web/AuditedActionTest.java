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
import org.construct_x.wallet.extension.adminui.session.UiSession;
import org.construct_x.wallet.extension.adminui.session.UiSession.Flash;
import org.eclipse.edc.spi.monitor.Monitor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Write actions are audited with their outcome, whether they succeed or fail.
 */
class AuditedActionTest {

    private final Audit audit = mock();
    private final UiSupport ui = new UiSupport(mock(TemplateRenderer.class), UiTestFixtures.config(), UnaryOperator.identity(), audit, mock(Monitor.class));
    private final HttpServletRequest request = mock();
    private UiSession session;

    @BeforeEach
    void setUp() {
        session = UiTestFixtures.loggedIn(request);
    }

    @Test
    void audited_recordsSuccessAndReturnsResult() {
        assertThat(ui.audited(request, "x.do", "t", () -> "result")).isEqualTo("result");

        verify(audit).action("admin", "x.do", "t", true);
    }

    @Test
    void audited_recordsFailureAndRethrows() {
        Runnable failing = () -> {
            throw new UiException("kaputt");
        };

        assertThatThrownBy(() -> ui.audited(request, "x.do", "t", failing)).hasMessage("kaputt");
        verify(audit).action("admin", "x.do", "t", false);
    }

    @Test
    void act_flashesSuccessAndRedirects() {
        var response = ui.act(request, "x.do", "t", "/participants", "Erledigt", () -> { });

        verify(audit).action("admin", "x.do", "t", true);
        assertThat(response.getStatus()).isEqualTo(303);
        assertThat(response.getLocation().toString()).isEqualTo("/ui/participants");
        assertThat(session.drainFlashes()).singleElement().satisfies(f -> {
            assertThat(f.level()).isEqualTo(Flash.Level.SUCCESS);
            assertThat(f.message()).isEqualTo("Erledigt");
        });
    }

    @Test
    void act_flashesFailureAndRedirects() {
        var response = ui.act(request, "x.do", "t", "/participants", "Erledigt", () -> {
            throw new UiException("kaputt");
        });

        verify(audit).action("admin", "x.do", "t", false);
        assertThat(response.getStatus()).isEqualTo(303);
        assertThat(session.drainFlashes()).singleElement().satisfies(f -> {
            assertThat(f.level()).isEqualTo(Flash.Level.ERROR);
            assertThat(f.message()).isEqualTo("kaputt");
        });
    }
}
