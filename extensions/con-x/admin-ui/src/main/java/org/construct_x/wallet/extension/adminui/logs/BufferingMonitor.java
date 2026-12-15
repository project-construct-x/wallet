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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Clock;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Writes log entries to the {@link LogBuffer}, honouring the runtime's log level, and optionally forwards them to
 * another monitor (the console, if no other monitor extension is present).
 */
class BufferingMonitor implements Monitor {

    private final Level minimum;
    private final LogBuffer buffer;
    private final Monitor delegate;
    private final Clock clock;

    BufferingMonitor(Level minimum, LogBuffer buffer, Monitor delegate, Clock clock) {
        this.minimum = minimum;
        this.buffer = buffer;
        this.delegate = delegate;
        this.clock = clock;
    }

    @Override
    public void severe(Supplier<String> supplier, Throwable... errors) {
        record(Level.SEVERE, supplier, errors);
        if (delegate != null) {
            delegate.severe(supplier, errors);
        }
    }

    @Override
    public void severe(Map<String, Object> data) {
        record(Level.SEVERE, data::toString);
        if (delegate != null) {
            delegate.severe(data);
        }
    }

    @Override
    public void warning(Supplier<String> supplier, Throwable... errors) {
        record(Level.WARNING, supplier, errors);
        if (delegate != null) {
            delegate.warning(supplier, errors);
        }
    }

    @Override
    public void info(Supplier<String> supplier, Throwable... errors) {
        record(Level.INFO, supplier, errors);
        if (delegate != null) {
            delegate.info(supplier, errors);
        }
    }

    @Override
    public void debug(Supplier<String> supplier, Throwable... errors) {
        record(Level.DEBUG, supplier, errors);
        if (delegate != null) {
            delegate.debug(supplier, errors);
        }
    }

    private void record(Level level, Supplier<String> supplier, Throwable... errors) {
        if (level.ordinal() > minimum.ordinal()) {
            return;
        }
        String message;
        try {
            message = supplier.get();
        } catch (RuntimeException e) {
            message = "(Logmeldung nicht erzeugbar: " + e + ")";
        }
        buffer.add(clock.instant(), level, message, stackTraces(errors));
    }

    private static String stackTraces(Throwable... errors) {
        if (errors == null || errors.length == 0) {
            return null;
        }
        var out = new StringWriter();
        try (var writer = new PrintWriter(out)) {
            for (var error : errors) {
                if (error != null) {
                    error.printStackTrace(writer);
                }
            }
        }
        var text = out.toString();
        return text.isEmpty() ? null : text;
    }
}
