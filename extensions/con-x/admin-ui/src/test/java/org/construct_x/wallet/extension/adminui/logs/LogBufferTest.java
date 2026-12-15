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

package org.construct_x.wallet.extension.adminui.logs;

import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.monitor.Monitor.Level;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LogBufferTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    @Test
    void newest_isNewestFirst_andDropsOldestBeyondCapacity() {
        var buffer = new LogBuffer(3);
        for (var index = 1; index <= 5; index++) {
            buffer.add(NOW, Level.INFO, "message " + index, null);
        }

        assertThat(buffer.newest(Level.DEBUG, null, 10)).extracting(LogBuffer.Entry::message)
                .containsExactly("message 5", "message 4", "message 3");
        assertThat(buffer.size()).isEqualTo(3);
        assertThat(buffer.dropped()).isEqualTo(2);
    }

    @Test
    void add_dropsOldestWhenTextBudgetIsExceeded() {
        var buffer = new LogBuffer(100, 25);
        buffer.add(NOW, Level.INFO, "0123456789", null);
        buffer.add(NOW, Level.INFO, "abcdefghij", null);
        buffer.add(NOW, Level.SEVERE, "boom", "0123456789");

        assertThat(buffer.newest(Level.DEBUG, null, 10)).extracting(LogBuffer.Entry::message).containsExactly("boom", "abcdefghij");
        assertThat(buffer.dropped()).isEqualTo(1);
    }

    @Test
    void newest_filtersByLevelSearchAndLimit() {
        var buffer = new LogBuffer(10);
        buffer.add(NOW, Level.DEBUG, "debug detail", null);
        buffer.add(NOW, Level.INFO, "Credential issued", null);
        buffer.add(NOW, Level.WARNING, "slow request", null);
        buffer.add(NOW, Level.SEVERE, "boom", "java.lang.IllegalStateException: Vault unreachable");

        assertThat(buffer.newest(Level.WARNING, null, 10)).extracting(LogBuffer.Entry::message).containsExactly("boom", "slow request");
        assertThat(buffer.newest(Level.DEBUG, "VAULT", 10)).extracting(LogBuffer.Entry::message).containsExactly("boom");
        assertThat(buffer.newest(Level.DEBUG, "credential", 10)).extracting(LogBuffer.Entry::message).containsExactly("Credential issued");
        assertThat(buffer.newest(Level.DEBUG, " ", 2)).hasSize(2);
    }

    @Test
    void monitor_honoursLevel_keepsStackTraces_andForwards() {
        var buffer = new LogBuffer(10);
        var console = mock(Monitor.class);
        var monitor = new BufferingMonitor(Level.INFO, buffer, console, Clock.fixed(NOW, ZoneOffset.UTC));

        monitor.debug("hidden");
        monitor.info("visible");
        monitor.severe("failed", new IllegalStateException("cause"));
        monitor.withPrefix("AdminUI").warning("prefixed");

        var entries = buffer.newest(Level.DEBUG, null, 10);
        assertThat(entries).extracting(LogBuffer.Entry::message).containsExactly("[AdminUI] prefixed", "failed", "visible");
        assertThat(entries.get(1).stackTrace()).contains("IllegalStateException: cause");
        assertThat(entries.get(1).time()).isEqualTo(NOW);
        verify(console).severe(any(java.util.function.Supplier.class), any(Throwable.class));
    }

    @Test
    void monitor_survivesFailingMessageSupplier() {
        var buffer = new LogBuffer(10);
        var monitor = new BufferingMonitor(Level.INFO, buffer, null, Clock.systemUTC());

        monitor.info(() -> {
            throw new IllegalArgumentException("bad");
        });

        assertThat(buffer.newest(Level.DEBUG, null, 10)).singleElement().extracting(LogBuffer.Entry::message).asString()
                .contains("nicht erzeugbar");
    }
}
