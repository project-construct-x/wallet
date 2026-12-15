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

import org.eclipse.edc.spi.monitor.Monitor;

/**
 * Audit trail of the admin UI, written to the monitor. Never pass secrets (API keys, client secrets, session ids).
 */
public class Audit {

    private final Monitor monitor;

    public Audit(Monitor monitor) {
        this.monitor = monitor;
    }

    public void loginSucceeded(String principal, String source) {
        monitor.info("AUDIT login principal=%s source=%s".formatted(clean(principal), clean(source)));
    }

    public void loginFailed(String source, String reason) {
        monitor.warning("AUDIT login-failed source=%s reason=%s".formatted(clean(source), clean(reason)));
    }

    public void logout(String principal) {
        monitor.info("AUDIT logout principal=%s".formatted(clean(principal)));
    }

    /**
     * Records a write action.
     *
     * @param principal the logged-in principal
     * @param action    short action name, e.g. {@code participant.delete}
     * @param target    the affected resource, e.g. a participant id
     * @param success   whether the action succeeded
     */
    public void action(String principal, String action, String target, boolean success) {
        var message = "AUDIT action=%s target=%s principal=%s result=%s".formatted(clean(action), clean(target), clean(principal), success ? "ok" : "failed");
        if (success) {
            monitor.info(message);
        } else {
            monitor.warning(message);
        }
    }

    private static String clean(String value) {
        if (value == null) {
            return "-";
        }
        var stripped = value.replaceAll("[\\r\\n\\t]", "_");
        return stripped.length() > 200 ? stripped.substring(0, 200) + "..." : stripped;
    }
}
