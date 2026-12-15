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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.edc.issuerservice.spi.issuance.model.CredentialDefinition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Field values of the credential definition form, exactly as entered (so a failed save can show them again).
 * {@link #toJson(ObjectMapper)} turns them into the Issuer Admin API shape, which the JSON editor uses as well, so
 * both ways of editing are saved and validated by the same code.
 *
 * @param validityDays      validity in days; stored in seconds
 * @param rules             JSON array of rules
 * @param additionalContext one JSON-LD context URL per line
 */
public record CredentialDefinitionForm(String id, String credentialType, String format, String validityDays,
                                       List<String> attestations, List<Mapping> mappings, String rules,
                                       String jsonSchemaUrl, String jsonSchema, String additionalContext) {

    static final long SECONDS_PER_DAY = 86_400;
    private static final int EMPTY_MAPPING_ROWS = 2;
    static final String DEFAULT_JSON_SCHEMA = "{}";

    /**
     * The mapping {@code dev} attestations need: they deliver all claims under {@code content}. Not required, so that a
     * definition that (also) uses {@code holder} attestations, which have no {@code content} claim, does not fail on it.
     */
    public static final Mapping DEFAULT_MAPPING = new Mapping("content", "credentialSubject", false);

    /**
     * Copies a top-level {@code id} claim (e.g. from the holder's properties) to {@code credentialSubject.id}. Needed for
     * {@code VC2_0_JOSE}: EDC 0.18 writes the holder DID into neither {@code credentialSubject.id} nor {@code sub} there, and
     * the receiving wallet rejects a credential without either. Not required, so it is skipped where no {@code id} claim exists.
     */
    public static final Mapping SUBJECT_ID_MAPPING = new Mapping("id", "credentialSubject.id", false);

    /**
     * Mappings of a new definition: work for {@code dev} attestations and, together with an {@code id} property, for
     * {@code holder} attestations.
     */
    public static final List<Mapping> DEFAULT_MAPPINGS = List.of(DEFAULT_MAPPING, SUBJECT_ID_MAPPING);

    /**
     * One mapping row: claim path from the attestations (dot separated) to a path in the credential.
     */
    public record Mapping(String input, String output, boolean required) {
        boolean blank() {
            return isBlank(input) && isBlank(output);
        }
    }

    public CredentialDefinitionForm {
        attestations = attestations == null ? List.of() : List.copyOf(attestations);
        mappings = mappings == null ? List.of() : List.copyOf(mappings);
    }

    public static CredentialDefinitionForm of(CredentialDefinition definition) {
        var mappings = definition.getMappings() == null ? List.<Mapping>of()
                : definition.getMappings().stream().map(m -> new Mapping(m.input(), m.output(), m.required())).toList();
        var rules = definition.getRules() == null || definition.getRules().isEmpty() ? "[]" : Json.pretty(definition.getRules());
        var context = definition.getAdditionalContext() == null ? "" : String.join("\n", definition.getAdditionalContext());
        return new CredentialDefinitionForm(definition.getId(), definition.getCredentialType(), definition.getFormat(),
                days(definition.getValidity()), definition.getAttestations(), mappings, rules,
                Objects.toString(definition.getJsonSchemaUrl(), ""), Objects.toString(definition.getJsonSchema(), ""), context);
    }

    /**
     * Builds the form from the three parallel mapping columns of a submitted form.
     */
    public static List<Mapping> mappings(List<String> inputs, List<String> outputs, List<String> required) {
        var rows = new ArrayList<Mapping>();
        var count = Math.max(size(inputs), size(outputs));
        for (var index = 0; index < count; index++) {
            rows.add(new Mapping(trim(at(inputs, index)), trim(at(outputs, index)), "true".equals(at(required, index))));
        }
        return rows;
    }

    /**
     * Mapping rows to show: the existing ones plus a few empty rows for new entries.
     */
    public List<Mapping> mappingRows() {
        var rows = new ArrayList<>(mappings.stream().filter(m -> !m.blank()).toList());
        for (var index = 0; index < EMPTY_MAPPING_ROWS; index++) {
            rows.add(new Mapping("", "", true));
        }
        return rows;
    }

    /**
     * Whether the mappings are only the defaults ({@link #DEFAULT_MAPPINGS}; the {@code content} mapping also as
     * required, as older definitions have it), so the form may hide them while only {@code dev} attestations are selected.
     */
    public boolean hasDefaultMappingOnly() {
        var rows = mappings.stream().filter(m -> !m.blank()).toList();
        return rows.stream().anyMatch(CredentialDefinitionForm::isContentMapping) &&
                rows.stream().allMatch(m -> isContentMapping(m) || SUBJECT_ID_MAPPING.equals(m));
    }

    private static boolean isContentMapping(Mapping mapping) {
        return DEFAULT_MAPPING.input().equals(mapping.input()) && DEFAULT_MAPPING.output().equals(mapping.output());
    }

    public boolean hasAdvancedContent() {
        return !isBlank(jsonSchemaUrl) || !(isBlank(jsonSchema) || DEFAULT_JSON_SCHEMA.equals(jsonSchema.trim())) || !isBlank(additionalContext) ||
                !(isBlank(rules) || "[]".equals(rules.replaceAll("\\s", "")));
    }

    /**
     * Converts the form into the Issuer Admin API JSON shape.
     *
     * @throws UiException if a field cannot be converted
     */
    public String toJson(ObjectMapper mapper) {
        var json = new LinkedHashMap<String, Object>();
        json.put("id", trim(id));
        json.put("credentialType", trim(credentialType));
        json.put("format", trim(format));
        json.put("validity", validitySeconds());
        json.put("attestations", attestations.stream().filter(a -> !isBlank(a)).map(String::trim).distinct().toList());
        json.put("mappings", mappingsJson());
        json.put("rules", rulesJson(mapper));
        if (isBlank(jsonSchemaUrl) && isBlank(jsonSchema)) {
            throw new UiException("JSON-Schema oder JSON-Schema-URL angeben: EDC verlangt eines davon (geprüft wird es in EDC 0.18.2 nicht, {} genügt)");
        }
        json.put("jsonSchemaUrl", blankToNull(jsonSchemaUrl));
        json.put("jsonSchema", blankToNull(jsonSchema));
        var context = additionalContext == null ? List.<String>of()
                : additionalContext.lines().map(String::trim).filter(line -> !line.isEmpty()).toList();
        json.put("additionalContext", context);
        return Json.pretty(json);
    }

    private long validitySeconds() {
        if (isBlank(validityDays)) {
            throw new UiException("Gültigkeit fehlt");
        }
        BigDecimal days;
        try {
            days = new BigDecimal(validityDays.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new UiException("Gültigkeit muss eine Zahl (Tage) sein: " + validityDays);
        }
        var seconds = days.multiply(BigDecimal.valueOf(SECONDS_PER_DAY));
        if (seconds.signum() <= 0) {
            throw new UiException("Gültigkeit muss größer als 0 sein");
        }
        try {
            return seconds.setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException e) {
            throw new UiException("Gültigkeit ist zu groß: " + validityDays);
        }
    }

    private List<Map<String, Object>> mappingsJson() {
        var result = new ArrayList<Map<String, Object>>();
        for (var mapping : mappings) {
            if (mapping.blank()) {
                continue;
            }
            if (isBlank(mapping.input()) || isBlank(mapping.output())) {
                throw new UiException("Mapping unvollständig: Quelle und Ziel sind beide nötig (%s → %s)"
                        .formatted(Objects.toString(mapping.input(), ""), Objects.toString(mapping.output(), "")));
            }
            var row = new LinkedHashMap<String, Object>();
            row.put("input", mapping.input().trim());
            row.put("output", mapping.output().trim());
            row.put("required", mapping.required());
            result.add(row);
        }
        return result;
    }

    private Object rulesJson(ObjectMapper mapper) {
        if (isBlank(rules)) {
            return List.of();
        }
        try {
            var node = mapper.readTree(rules);
            if (node == null || !node.isArray()) {
                throw new UiException("Regeln müssen ein JSON-Array sein");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new UiException("Regeln sind kein gültiges JSON: " + e.getOriginalMessage());
        }
    }

    static String days(long seconds) {
        return BigDecimal.valueOf(seconds).divide(BigDecimal.valueOf(SECONDS_PER_DAY), 6, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private static int size(List<String> values) {
        return values == null ? 0 : values.size();
    }

    private static String at(List<String> values, int index) {
        return values != null && index < values.size() ? values.get(index) : null;
    }
}
