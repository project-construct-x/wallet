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

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Only the listed static files are served; anything else, including path tricks, is not found.
 */
class StaticResourceControllerTest {

    private final StaticResourceController controller = new StaticResourceController();

    @Test
    void listedFiles_areServed() throws IOException {
        for (var name : List.of("app.css", "app.js", "htmx.min.js", "construct-x-logo.jpg")) {
            var response = controller.file(name);

            assertThat(response.getStatus()).as(name).isEqualTo(200);
            assertThat((byte[]) response.getEntity()).as(name).isNotEmpty();
        }
    }

    @Test
    void otherNames_areNotFound() throws IOException {
        for (var name : List.of("../adminui/static/app.css", "..%2Fapp.css", "/app.css", "APP.CSS", "templates/layout.html")) {
            assertThat(controller.file(name).getStatus()).as(name).isEqualTo(404);
        }
    }
}
