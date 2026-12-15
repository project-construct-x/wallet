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

package org.construct_x.wallet.extension.adminui.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


/**
 * Slows down repeated failed logins per source address: the first {@value #FREE_ATTEMPTS} failures are free, after
 * that each further failure doubles the waiting time, up to {@link #MAX_DELAY}. A successful login resets the counter.
 * <p>
 * Each source may have only one login attempt in progress: {@link #tryBegin} checks the waiting time and marks the
 * attempt as running in one atomic step, {@link #recordFailure} or {@link #recordSuccess} end it. Without this, many
 * parallel requests would all pass the check before the first failure was counted.
 */
public class LoginThrottle {

    static final int FREE_ATTEMPTS = 3;
    static final Duration MAX_DELAY = Duration.ofMinutes(5);
    /**
     * Waiting time reported to a request that arrives while another attempt of the same source is running.
     */
    static final Duration CONCURRENT_RETRY = Duration.ofSeconds(1);
    /**
     * An attempt not ended within this time (should not happen: the controller always ends it) no longer blocks.
     */
    static final Duration STALE_ATTEMPT = Duration.ofMinutes(1);
    private static final Duration FORGET_AFTER = Duration.ofHours(1);
    private static final int MAX_ENTRIES = 10_000;

    private final Clock clock;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    /**
     * Starts a login attempt of the source, if allowed. Returns {@link Duration#ZERO} if the attempt may proceed (it
     * then counts as running until {@link #recordFailure} or {@link #recordSuccess}); otherwise how long to wait,
     * because of earlier failures or because another attempt of the source is still running.
     */
    public Duration tryBegin(String source) {
        cleanup();
        var now = clock.instant();
        var wait = new Duration[1];
        entries.compute(source, (k, old) -> {
            var entry = old == null ? new Entry(0, now, now, null) : old;
            if (entry.runningSince() != null && entry.runningSince().plus(STALE_ATTEMPT).isAfter(now)) {
                wait[0] = CONCURRENT_RETRY;
                return entry;
            }
            var remaining = Duration.between(now, entry.blockedUntil());
            if (remaining.isPositive()) {
                wait[0] = remaining;
                return entry;
            }
            wait[0] = Duration.ZERO;
            return new Entry(entry.failures(), entry.blockedUntil(), now, now);
        });
        return wait[0];
    }

    /**
     * Returns how long the source still has to wait because of earlier failures; {@link Duration#ZERO} if none.
     */
    public Duration remainingDelay(String source) {
        var entry = entries.get(source);
        if (entry == null) {
            return Duration.ZERO;
        }
        var remaining = Duration.between(clock.instant(), entry.blockedUntil());
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    /**
     * Ends the running attempt as failed and counts it.
     */
    public void recordFailure(String source) {
        cleanup();
        var now = clock.instant();
        entries.compute(source, (k, old) -> {
            var failures = old == null ? 1 : old.failures() + 1;
            return new Entry(failures, now.plus(delayFor(failures)), now, null);
        });
    }

    /**
     * Ends the running attempt as successful and resets the counter.
     */
    public void recordSuccess(String source) {
        entries.remove(source);
    }

    static Duration delayFor(int failures) {
        if (failures < FREE_ATTEMPTS) {
            return Duration.ZERO;
        }
        var exponent = Math.min(failures - FREE_ATTEMPTS, 20);
        var delay = Duration.ofSeconds(1L << exponent);
        return delay.compareTo(MAX_DELAY) > 0 ? MAX_DELAY : delay;
    }

    private void cleanup() {
        var threshold = clock.instant().minus(FORGET_AFTER);
        entries.values().removeIf(e -> e.lastActivity().isBefore(threshold));
        if (entries.size() > MAX_ENTRIES) {
            // under a flood of distinct sources, drop the oldest half instead of growing without bound
            entries.entrySet().stream()
                    .sorted(Map.Entry.comparingByValue((a, b) -> a.lastActivity().compareTo(b.lastActivity())))
                    .limit(entries.size() / 2)
                    .map(Map.Entry::getKey)
                    .toList()
                    .forEach(entries::remove);
        }
    }

    /**
     * Failures and the running attempt of one source.
     *
     * @param runningSince start of the attempt in progress, or null if none
     */
    private record Entry(int failures, Instant blockedUntil, Instant lastActivity, Instant runningSince) {
    }
}
