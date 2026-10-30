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

package com.loohp.interactivechat.utils;

import net.kyori.adventure.text.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * HeartSMP: a broadcast reaches every player as the same JSON, and IC turns it into the same adventure component
 * (and back into the same JSON) once per receiver. Adventure components and strings are immutable, so the results
 * can be shared. NMS components are mutable and are never cached here.
 */
public class ComponentConversionCache {

    private static final int MAX_SIZE = 1024;

    private static final Map<String, Component> DESERIALIZED = new ConcurrentHashMap<>();
    private static final Map<Component, String> SERIALIZED = new ConcurrentHashMap<>();
    private static final Map<Component, String> SERIALIZED_LEGACY = new ConcurrentHashMap<>();

    private static final LongAdder HITS = new LongAdder();
    private static final LongAdder MISSES = new LongAdder();

    public static Component deserialize(String json) {
        Component component = DESERIALIZED.get(json);
        if (component != null) {
            HITS.increment();
            return component;
        }
        MISSES.increment();
        component = InteractiveChatComponentSerializer.gson().deserialize(json);
        put(DESERIALIZED, json, component);
        return component;
    }

    public static String serialize(Component component, boolean legacyRGB) {
        Map<Component, String> cache = legacyRGB ? SERIALIZED_LEGACY : SERIALIZED;
        String json = cache.get(component);
        if (json != null) {
            HITS.increment();
            return json;
        }
        MISSES.increment();
        json = legacyRGB ? InteractiveChatComponentSerializer.legacyGson().serialize(component) : InteractiveChatComponentSerializer.gson().serialize(component);
        put(cache, component, json);
        return json;
    }

    private static <K, V> void put(Map<K, V> cache, K key, V value) {
        if (cache.size() >= MAX_SIZE) {
            cache.clear();
        }
        cache.put(key, value);
    }

    public static void clear() {
        DESERIALIZED.clear();
        SERIALIZED.clear();
        SERIALIZED_LEGACY.clear();
    }

    public static String statsAndReset() {
        long hits = HITS.sumThenReset();
        long misses = MISSES.sumThenReset();
        long total = hits + misses;
        return "conversion cache hits: " + hits + "/" + total + (total == 0 ? "" : " (" + (hits * 100 / total) + " %)");
    }

}
