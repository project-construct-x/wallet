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

import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.context.IExpressionContext;
import org.thymeleaf.linkbuilder.StandardLinkBuilder;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the Thymeleaf templates from the classpath. Template names are always constants in code, never user input.
 */
public class TemplateRenderer {

    private final TemplateEngine engine;

    public TemplateRenderer(String basePath) {
        var resolver = new ClassLoaderTemplateResolver(TemplateRenderer.class.getClassLoader());
        resolver.setPrefix("adminui/templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);
        engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setLinkBuilder(new BasePathLinkBuilder(basePath));
    }

    public String render(String template, Map<String, Object> model) {
        return engine.process(template, new Context(Locale.GERMAN, model));
    }

    /**
     * Resolves context-relative links like {@code @{/participant(id=${p.id})}} against the UI path, with URL
     * encoding of parameters, without a servlet-based web context.
     */
    private static final class BasePathLinkBuilder extends StandardLinkBuilder {
        private final String basePath;

        BasePathLinkBuilder(String basePath) {
            this.basePath = "/".equals(basePath) ? "" : basePath;
        }

        @Override
        protected String computeContextPath(IExpressionContext context, String base, Map<String, Object> parameters) {
            return basePath;
        }
    }
}
