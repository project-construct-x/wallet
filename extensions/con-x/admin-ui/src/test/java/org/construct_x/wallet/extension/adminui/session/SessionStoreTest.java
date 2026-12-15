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

package org.construct_x.wallet.extension.adminui.session;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class SessionStoreTest {

    private final MutableClock clock = new MutableClock();
    private final SessionStore store = new SessionStore(Duration.ofMinutes(30), Duration.ofHours(8), clock);

    @Test
    void create_issuesFreshRandomIdsAndTokens() {
        var first = store.create("admin", new byte[32]);
        var second = store.create("admin", new byte[32]);

        assertThat(first.getId()).isNotEqualTo(second.getId()).hasSizeGreaterThanOrEqualTo(43);
        assertThat(first.getCsrfToken()).isNotEqualTo(first.getId()).isNotEqualTo(second.getCsrfToken());
        assertThat(store.find(first.getId())).contains(first);
    }

    @Test
    void find_expiresAfterInactivity_andActivityExtends() {
        var session = store.create("admin", new byte[32]);

        clock.advance(Duration.ofMinutes(20));
        assertThat(store.find(session.getId())).isPresent();
        clock.advance(Duration.ofMinutes(20));
        assertThat(store.find(session.getId())).isPresent();
        clock.advance(Duration.ofMinutes(31));
        assertThat(store.find(session.getId())).isEmpty();
    }


    @Test
    void find_withoutExtending_letsSessionExpire() {
        var session = store.create("admin", new byte[32]);

        clock.advance(Duration.ofMinutes(20));
        assertThat(store.find(session.getId(), false)).isPresent();
        clock.advance(Duration.ofMinutes(20));
        assertThat(store.find(session.getId(), false)).isEmpty();
    }

    @Test
    void find_expiresAfterMaxAge_evenWhenActive() {
        var session = store.create("admin", new byte[32]);

        for (var i = 0; i < 31; i++) {
            clock.advance(Duration.ofMinutes(15));
            assertThat(store.find(session.getId())).isPresent();
        }
        clock.advance(Duration.ofMinutes(15));
        assertThat(store.find(session.getId())).isEmpty();
    }

    @Test
    void session_keepsCopyOfKeyFingerprint() {
        var fingerprint = new byte[]{1, 2, 3};
        var session = store.create("admin", fingerprint);
        fingerprint[0] = 9;

        assertThat(session.getKeyFingerprint()).containsExactly(1, 2, 3);
    }

    @Test
    void invalidate_removesSession() {
        var session = store.create("admin", new byte[32]);

        store.invalidate(session.getId());

        assertThat(store.find(session.getId())).isEmpty();
        assertThat(store.find(null)).isEmpty();
    }

    @Test
    void flashes_areDrainedOnce() {
        var session = store.create("admin", new byte[32]);
        session.flash(UiSession.Flash.Level.SUCCESS, "done");

        assertThat(session.drainFlashes()).extracting(UiSession.Flash::message).containsExactly("done");
        assertThat(session.drainFlashes()).isEmpty();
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
