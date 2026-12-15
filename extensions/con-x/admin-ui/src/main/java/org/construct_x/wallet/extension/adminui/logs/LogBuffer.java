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

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * The most recent log entries of the runtime, kept in memory for the log page. Bounded by number of entries and by
 * total text size: the oldest entries are dropped.
 * One instance per JVM ({@link #INSTANCE}), because the monitor is created by EDC before any service extension.
 */
public final class LogBuffer {

    public static final int CAPACITY = 2000;

    /**
     * Upper bound for the text of all entries (message and stack trace, in characters, about 8 MB).
     */
    public static final long MAX_CHARS = 4_000_000;

    public static final LogBuffer INSTANCE = new LogBuffer(CAPACITY, MAX_CHARS);

    private static final int MAX_TEXT = 20_000;

    /**
     * One log entry.
     *
     * @param sequence   ascending number, unique per runtime
     * @param stackTrace stack traces of the attached throwables, or null
     */
    public record Entry(long sequence, Instant time, Monitor.Level level, String message, String stackTrace) {
        long length() {
            return (message == null ? 0 : message.length()) + (stackTrace == null ? 0 : stackTrace.length());
        }
    }

    private final int capacity;
    private final long maxChars;
    private final ArrayDeque<Entry> entries;
    private long nextSequence = 1;
    private long chars;
    private long dropped;

    LogBuffer(int capacity) {
        this(capacity, Long.MAX_VALUE);
    }

    LogBuffer(int capacity, long maxChars) {
        this.capacity = capacity;
        this.maxChars = maxChars;
        this.entries = new ArrayDeque<>(capacity);
    }

    public synchronized void add(Instant time, Monitor.Level level, String message, String stackTrace) {
        var entry = new Entry(nextSequence++, time, level, truncate(message), truncate(stackTrace));
        entries.addLast(entry);
        chars += entry.length();
        while (entries.size() > capacity || (chars > maxChars && entries.size() > 1)) {
            chars -= entries.removeFirst().length();
            dropped++;
        }
    }

    /**
     * Newest entries first, at most {@code limit}, with at least the given level and containing the search text
     * (case-insensitive, in message or stack trace).
     */
    public synchronized List<Entry> newest(Monitor.Level minimum, String search, int limit) {
        var needle = search == null || search.isBlank() ? null : search.trim().toLowerCase(Locale.ROOT);
        var result = new ArrayList<Entry>();
        for (Iterator<Entry> it = entries.descendingIterator(); it.hasNext() && result.size() < limit;) {
            var entry = it.next();
            if (entry.level().ordinal() > minimum.ordinal()) {
                continue;
            }
            if (needle != null && !contains(entry.message(), needle) && !contains(entry.stackTrace(), needle)) {
                continue;
            }
            result.add(entry);
        }
        return result;
    }

    public synchronized int size() {
        return entries.size();
    }

    /**
     * Entries dropped because the buffer was full.
     */
    public synchronized long dropped() {
        return dropped;
    }

    private static boolean contains(String text, String needle) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static String truncate(String text) {
        return text == null || text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT) + " …[gekürzt]";
    }
}
