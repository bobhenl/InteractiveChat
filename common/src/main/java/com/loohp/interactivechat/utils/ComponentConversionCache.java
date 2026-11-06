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

import com.loohp.interactivechat.nms.NMS;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;

/**
 * HeartSMP: a broadcast reaches every player as the same JSON, and IC turns it into the same adventure component
 * (and back into the same JSON) once per receiver. Adventure components and strings are immutable, so the results
 * can be shared. NMS components are mutable, so they are only used as a short-lived key (see fromNms), never as a
 * cached value.
 */
public class ComponentConversionCache {

    private static final int MAX_SIZE = 1024;

    private static final Map<String, Component> DESERIALIZED = new ConcurrentHashMap<>();
    private static final Map<Component, String> SERIALIZED = new ConcurrentHashMap<>();
    private static final Map<Component, String> SERIALIZED_LEGACY = new ConcurrentHashMap<>();

    // A broadcast hands the same NMS component instance to every receiver's packet, and serializing it (localized
    // codec, then JSON) is the expensive half of reading a message. Keyed by instance and locale, and only trusted for
    // a second, so a plugin that changes a component it already sent cannot get the old text back later.
    private static final long NMS_MILLIS = 1000;
    private static final Map<NmsKey, TimedComponent> FROM_NMS = new ConcurrentHashMap<>();

    private static final String PAPER_WRAPPER_CLASS = "io.papermc.paper.adventure.AdventureComponent";
    private static final String PAPER_WRAPPER_ACCESSOR = "adventure$component";
    private static final Map<AdventureKey, Component> FROM_ADVENTURE = new ConcurrentHashMap<>();
    private static volatile Class<?> paperWrapperClass = null;
    private static volatile Method paperWrapperAccessor = null;

    private static final LongAdder HITS = new LongAdder();
    private static final LongAdder MISSES = new LongAdder();

    public static Component fromNms(Object handle, Player player) {
        return fromNms(handle, player == null ? "" : player.getLocale(), nms -> NMS.getInstance().serializeChatComponent(nms, player));
    }

    static Component fromNms(Object handle, String locale, Function<Object, String> serializer) {
        // Paper wraps every Player#sendMessage in a new AdventureComponent, so a plugin's broadcast has a different
        // handle for every receiver and the instance cache below never hits. Inside is an immutable adventure
        // component, which can be compared by value and needs no time limit: the only other input to the JSON is the
        // locale (the NMS serializers use the player for nothing else). The wrapper's own equals is not used, it would
        // run the conversion this avoids.
        Object adventure = unwrapPaperComponent(handle);
        if (adventure != null) {
            AdventureKey key = new AdventureKey(adventure, locale);
            Component cached = FROM_ADVENTURE.get(key);
            if (cached != null) {
                HITS.increment();
                return cached;
            }
            Component component = deserialize(serializer.apply(handle));
            put(FROM_ADVENTURE, key, component);
            return component;
        }
        NmsKey key = new NmsKey(handle, locale);
        long now = System.currentTimeMillis();
        TimedComponent cached = FROM_NMS.get(key);
        if (cached != null && now - cached.time < NMS_MILLIS) {
            HITS.increment();
            return cached.component;
        }
        Component component = deserialize(serializer.apply(handle));
        put(FROM_NMS, key, new TimedComponent(component, now));
        return component;
    }

    /**
     * @return the adventure component inside Paper's wrapper, or null when the handle is anything else or the running
     * server has no such accessor (the caller then falls back to the instance cache).
     */
    private static Object unwrapPaperComponent(Object handle) {
        if (handle == null) {
            return null;
        }
        Class<?> type = handle.getClass();
        if (type != paperWrapperClass) {
            if (!type.getName().equals(PAPER_WRAPPER_CLASS)) {
                return null;
            }
            Method accessor = null;
            try {
                accessor = type.getMethod(PAPER_WRAPPER_ACCESSOR);
                accessor.setAccessible(true);
            } catch (Throwable ignored) {
            }
            paperWrapperAccessor = accessor;
            paperWrapperClass = type;
        }
        Method accessor = paperWrapperAccessor;
        if (accessor == null) {
            return null;
        }
        try {
            return accessor.invoke(handle);
        } catch (Throwable e) {
            return null;
        }
    }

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
        FROM_NMS.clear();
        FROM_ADVENTURE.clear();
    }

    public static String statsAndReset() {
        long hits = HITS.sumThenReset();
        long misses = MISSES.sumThenReset();
        long total = hits + misses;
        return "conversion cache hits: " + hits + "/" + total + (total == 0 ? "" : " (" + (hits * 100 / total) + " %)");
    }

    /**
     * Map key that compares by instance.
     */
    public static final class IdentityKey {

        private final Object object;

        public IdentityKey(Object object) {
            this.object = object;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof IdentityKey && ((IdentityKey) other).object == object;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(object);
        }

    }

    private static final class NmsKey {

        private final Object handle;
        private final String locale;

        private NmsKey(Object handle, String locale) {
            this.handle = handle;
            this.locale = locale;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof NmsKey)) {
                return false;
            }
            NmsKey key = (NmsKey) other;
            return key.handle == handle && key.locale.equals(locale);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(handle) * 31 + locale.hashCode();
        }

    }

    private static final class AdventureKey {

        private final Object adventure;
        private final String locale;

        private AdventureKey(Object adventure, String locale) {
            this.adventure = adventure;
            this.locale = locale;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof AdventureKey)) {
                return false;
            }
            AdventureKey key = (AdventureKey) other;
            return key.locale.equals(locale) && key.adventure.equals(adventure);
        }

        @Override
        public int hashCode() {
            return adventure.hashCode() * 31 + locale.hashCode();
        }

    }

    private static final class TimedComponent {

        private final Component component;
        private final long time;

        private TimedComponent(Component component, long time) {
            this.component = component;
            this.time = time;
        }

    }

}
