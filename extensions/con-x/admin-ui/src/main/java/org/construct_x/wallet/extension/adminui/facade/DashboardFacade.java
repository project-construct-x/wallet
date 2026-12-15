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
import org.construct_x.wallet.extension.adminui.facade.Views.KeyView;
import org.construct_x.wallet.extension.adminui.facade.Views.ParticipantView;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Collects warnings for the dashboard (states that will hit a connector later if nobody acts) and the overview of
 * held credentials across all participants.
 */
public class DashboardFacade {

    static final Duration EXPIRY_WARNING = Duration.ofDays(14);
    static final Duration STUCK_REQUEST = Duration.ofMinutes(10);

    private final HolderFacade holders;
    private final IssuerFacade issuers;
    private final Clock clock;

    public DashboardFacade(HolderFacade holders, IssuerFacade issuers, Clock clock) {
        this.holders = holders;
        this.issuers = issuers;
        this.clock = clock;
    }

    /**
     * A dashboard warning.
     *
     * @param participant affected participant, used for the link
     * @param area        section of the participant page, e.g. {@code keys}, or {@code issuer} for the issuer view
     * @param text        message
     */
    public record Warning(String participant, String area, String text) {
    }

    /**
     * Totals, warnings and the held credentials of all (shown) participants.
     *
     * @param counts      totals by label
     * @param warnings    warnings, most important first
     * @param credentials held credentials across all participants, for the overview table
     * @param dids        DID of every participant by context id, so that lists name participants by their DID
     */
    public record Dashboard(Map<String, Integer> counts, List<Warning> warnings, List<CredentialView> credentials, Map<String, String> dids) {
    }

    /**
     * Collects counts, warnings and held credentials for the dashboard.
     *
     * @param includeSuperUsers false to leave out super-user participants and everything they own (sidebar switch)
     */
    public Dashboard build(String principal, boolean includeSuperUsers) {
        // participants loaded once; the hidden super-users are derived from the same list
        var allParticipants = holders.participants(principal);
        var hidden = HolderFacade.hiddenIds(allParticipants, includeSuperUsers);
        var participants = allParticipants.stream().filter(p -> !hidden.contains(p.id())).toList();
        var dids = holders.dids(null).stream().filter(d -> !hidden.contains(d.resource().getParticipantContextId())).toList();
        var keys = holders.keys(null).stream().filter(k -> !hidden.contains(k.resource().getParticipantContextId())).toList();
        var credentials = holders.heldCredentials(null).stream().filter(c -> !hidden.contains(c.resource().getParticipantContextId())).toList();
        var requests = holders.requests(null).stream().filter(r -> !hidden.contains(r.request().getParticipantContextId())).toList();
        var warnings = new ArrayList<Warning>();
        var now = clock.instant();

        var activeKeyOwners = keys.stream().filter(KeyView::active).map(k -> k.resource().getParticipantContextId()).collect(Collectors.toSet());
        for (ParticipantView p : participants) {
            if (p.active() && !activeKeyOwners.contains(p.id())) {
                warnings.add(new Warning(p.id(), "keys", "Participant hat keinen aktiven Schlüssel"));
            }
        }
        dids.stream().filter(d -> !d.published())
                .forEach(d -> warnings.add(new Warning(d.resource().getParticipantContextId(), "dids", "DID %s ist nicht veröffentlicht (%s)".formatted(d.did(), d.state()))));

        for (var c : credentials) {
            var expiration = c.expiration();
            if (expiration == null || c.resource().isRevoked()) {
                continue;
            }
            if (expiration.isBefore(now)) {
                warnings.add(new Warning(c.resource().getParticipantContextId(), "credentials", "Credential %s %s ist abgelaufen".formatted(String.join(",", c.types()), c.id())));
            } else if (expiration.isBefore(now.plus(EXPIRY_WARNING))) {
                warnings.add(new Warning(c.resource().getParticipantContextId(), "credentials",
                        "Credential %s %s läuft am %s ab".formatted(String.join(",", c.types()), c.id(), expiration)));
            }
        }

        for (var r : requests) {
            var request = r.request();
            if (r.failed()) {
                warnings.add(new Warning(request.getParticipantContextId(), "requests",
                        "Credential-Request bei %s fehlgeschlagen: %s".formatted(request.getIssuerDid(), request.getErrorDetail())));
            } else if (!"ISSUED".equals(r.state()) && request.getStateTimestamp() < now.minus(STUCK_REQUEST).toEpochMilli()) {
                warnings.add(new Warning(request.getParticipantContextId(), "requests",
                        "Credential-Request bei %s hängt seit über %d Minuten im Status %s".formatted(request.getIssuerDid(), STUCK_REQUEST.toMinutes(), r.state())));
            }
        }

        // issuer side of all participants: one query each for processes, definitions and attestations
        var issuerSide = issuers.overview();
        var definitions = 0;
        var failedProcesses = 0;
        for (ParticipantView p : participants) {
            for (var process : issuerSide.processesOf(p.id())) {
                if ("ERRORED".equals(process.stateAsString())) {
                    failedProcesses++;
                    warnings.add(new Warning(p.id(), "processes", "Issuance-Prozess %s fehlgeschlagen: %s".formatted(process.getId(), process.getErrorDetail())));
                }
            }
            var attestations = issuerSide.attestationsOf(p.id());
            for (var definition : issuerSide.definitionsOf(p.id())) {
                definitions++;
                IssuerFacade.credentialDefinitionWarnings(definition, attestations)
                        .forEach(w -> warnings.add(new Warning(p.id(), "definitions", "Credential Definition %s: %s".formatted(definition.getId(), w))));
            }
        }

        var counts = new java.util.LinkedHashMap<String, Integer>();
        counts.put("Participants", participants.size());
        counts.put("Credentials (gehalten)", credentials.size());
        counts.put("Credential Definitions", definitions);
        counts.put("Fehlgeschlagene Ausstellungen", failedProcesses);
        var didsById = allParticipants.stream().collect(Collectors.toMap(ParticipantView::id, ParticipantView::did, (a, b) -> a));
        return new Dashboard(counts, warnings, credentials, didsById);
    }
}
