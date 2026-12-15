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

import org.eclipse.edc.spi.monitor.ConsoleMonitor;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.MonitorExtension;

import java.time.Clock;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Keeps the runtime's log output in the {@link LogBuffer} for the log page of the admin UI.
 * <p>
 * EDC loads all monitor extensions and writes to all of them, so the console output (console-monitor) is unchanged.
 * EDC only falls back to its console monitor if there is no monitor extension at all; so if this is the only one, it
 * writes to the console itself. Monitor extensions are created before the configuration is read, so this cannot
 * depend on {@code conx.wallet.ui.enabled}: the buffer is filled whenever the admin UI module is on the classpath (bounded to
 * {@link LogBuffer#CAPACITY} entries).
 */
public class LogBufferMonitorExtension implements MonitorExtension {

    @Override
    public Monitor getMonitor(Monitor.Level level, String... programArgs) {
        Monitor console = null;
        if (!otherMonitorExtensionPresent()) {
            console = new ConsoleMonitor(level, !Set.of(programArgs).contains("--no-color"));
        }
        return new BufferingMonitor(level, LogBuffer.INSTANCE, console, Clock.systemUTC());
    }

    private static boolean otherMonitorExtensionPresent() {
        return ServiceLoader.load(MonitorExtension.class).stream()
                .anyMatch(provider -> provider.type() != LogBufferMonitorExtension.class);
    }
}
