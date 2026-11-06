/*
 * This file is part of InteractiveChat4.
 *
 * Copyright (C) 2020 - 2025. LoohpJames <jamesloohp@gmail.com>
 * Copyright (C) 2020 - 2025. Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.loohp.interactivechat.objectholders;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * HeartSMP: values waiting for a click, each under a random key. Equal values share one key, so a broadcast stores
 * one entry however many players receive it. Bounded twice: an entry goes after the timeout, and the oldest entry goes
 * when the store is full. Both are enforced on every call, so no timer is needed.
 *
 * Values must be immutable and have equals/hashCode. Keys have the same form as the SHA-1 ids of other displays (40
 * hex characters) and are random, so a recent item cannot be opened by counting through ids.
 */
public class LazyHoverItemStore<T> {

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final int KEY_BYTES = 20;

    private final int maxEntries;
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();
    // Insertion order is expiry order: the timeout is the same for all and a refreshed entry moves to the end.
    private final LinkedHashMap<T, Entry<T>> byValue = new LinkedHashMap<>();
    private final Map<String, Entry<T>> byKey = new HashMap<>();
    private long timeoutMillis;

    public LazyHoverItemStore(int maxEntries, long timeoutMillis) {
        this(maxEntries, timeoutMillis, System::currentTimeMillis);
    }

    public LazyHoverItemStore(int maxEntries, long timeoutMillis, LongSupplier clock) {
        this.maxEntries = maxEntries;
        this.timeoutMillis = timeoutMillis;
        this.clock = clock;
    }

    /**
     * @return the key for this value. Storing an equal value again keeps the key and restarts the timeout, because the
     * newest message showing the item must stay clickable for the full time.
     */
    public synchronized String put(T value) {
        long now = clock.getAsLong();
        removeExpired(now);
        Entry<T> entry = byValue.remove(value);
        if (entry == null) {
            entry = new Entry<>(value, newKey());
            byKey.put(entry.key, entry);
        }
        entry.expires = now + timeoutMillis;
        byValue.put(value, entry);
        while (byValue.size() > maxEntries) {
            removeOldest();
        }
        return entry.key;
    }

    /**
     * @return the value, or null when the key is unknown or has expired.
     */
    public synchronized T get(String key) {
        removeExpired(clock.getAsLong());
        Entry<T> entry = byKey.get(key);
        return entry == null ? null : entry.value;
    }

    public synchronized int size() {
        return byValue.size();
    }

    public synchronized void clearAndSetTimeout(long timeoutMillis) {
        byValue.clear();
        byKey.clear();
        this.timeoutMillis = timeoutMillis;
    }

    private void removeExpired(long now) {
        Iterator<Entry<T>> iterator = byValue.values().iterator();
        while (iterator.hasNext()) {
            Entry<T> entry = iterator.next();
            if (now <= entry.expires) {
                return;
            }
            iterator.remove();
            byKey.remove(entry.key);
        }
    }

    private void removeOldest() {
        Iterator<Entry<T>> iterator = byValue.values().iterator();
        Entry<T> entry = iterator.next();
        iterator.remove();
        byKey.remove(entry.key);
    }

    private String newKey() {
        byte[] bytes = new byte[KEY_BYTES];
        String key;
        do {
            random.nextBytes(bytes);
            char[] chars = new char[KEY_BYTES * 2];
            for (int i = 0; i < KEY_BYTES; i++) {
                chars[i * 2] = HEX[(bytes[i] >> 4) & 0xF];
                chars[i * 2 + 1] = HEX[bytes[i] & 0xF];
            }
            key = new String(chars);
        } while (byKey.containsKey(key));
        return key;
    }

    private static final class Entry<T> {

        private final T value;
        private final String key;
        private long expires;

        private Entry(T value, String key) {
            this.value = value;
            this.key = key;
        }

    }

}
