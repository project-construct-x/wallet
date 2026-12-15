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

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class LoginThrottleTest {

    private final MutableClock clock = new MutableClock();
    private final LoginThrottle throttle = new LoginThrottle(clock);

    @Test
    void firstFailuresAreFree_thenDelayDoubles() {
        throttle.recordFailure("ip");
        throttle.recordFailure("ip");
        assertThat(throttle.remainingDelay("ip")).isZero();

        throttle.recordFailure("ip");
        assertThat(throttle.remainingDelay("ip")).isEqualTo(Duration.ofSeconds(1));
        throttle.recordFailure("ip");
        assertThat(throttle.remainingDelay("ip")).isEqualTo(Duration.ofSeconds(2));
        throttle.recordFailure("ip");
        assertThat(throttle.remainingDelay("ip")).isEqualTo(Duration.ofSeconds(4));
    }

    @Test
    void delayIsCapped() {
        assertThat(LoginThrottle.delayFor(100)).isEqualTo(LoginThrottle.MAX_DELAY);
    }

    @Test
    void delayExpiresWithTime() {
        for (int i = 0; i < 4; i++) {
            throttle.recordFailure("ip");
        }
        clock.advance(Duration.ofSeconds(3));

        assertThat(throttle.remainingDelay("ip")).isZero();
    }

    @Test
    void successResetsCounter_andSourcesAreSeparate() {
        for (int i = 0; i < 5; i++) {
            throttle.recordFailure("ip");
        }
        assertThat(throttle.remainingDelay("other")).isZero();

        throttle.recordSuccess("ip");

        assertThat(throttle.remainingDelay("ip")).isZero();
    }

    @Test
    void tryBegin_allowsOnlyOneRunningAttemptPerSource() {
        assertThat(throttle.tryBegin("ip")).isZero();
        assertThat(throttle.tryBegin("ip")).isEqualTo(LoginThrottle.CONCURRENT_RETRY);
        assertThat(throttle.tryBegin("other")).isZero();

        throttle.recordFailure("ip");
        assertThat(throttle.tryBegin("ip")).isZero();
        throttle.recordSuccess("ip");
        assertThat(throttle.tryBegin("ip")).isZero();
    }

    @Test
    void tryBegin_respectsDelayFromFailures() {
        for (int i = 0; i < 4; i++) {
            clock.advance(throttle.remainingDelay("ip"));
            assertThat(throttle.tryBegin("ip")).isZero();
            throttle.recordFailure("ip");
        }

        assertThat(throttle.tryBegin("ip")).isEqualTo(Duration.ofSeconds(2));
        clock.advance(Duration.ofSeconds(2));
        assertThat(throttle.tryBegin("ip")).isZero();
    }

    @Test
    void tryBegin_staleAttemptNoLongerBlocks() {
        assertThat(throttle.tryBegin("ip")).isZero();

        clock.advance(LoginThrottle.STALE_ATTEMPT);

        assertThat(throttle.tryBegin("ip")).isZero();
    }

    @Test
    void tryBegin_letsOnlyOneOfManyParallelRequestsThrough() throws Exception {
        var threads = 64;
        var start = new CountDownLatch(1);
        var admitted = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(threads)) {
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    if (throttle.tryBegin("ip").isZero()) {
                        admitted.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var future : futures) {
                future.get();
            }
        }

        assertThat(admitted).hasValue(1);
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-08T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
