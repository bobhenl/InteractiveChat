package com.loohp.interactivechat.utils;

import io.papermc.paper.adventure.AdventureComponent;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

public class ComponentConversionCacheTest {

    private final AtomicInteger calls = new AtomicInteger();

    private final Function<Object, String> serializer = handle -> {
        calls.incrementAndGet();
        return "{\"text\":\"" + handle.getClass().getSimpleName() + calls.get() + "\"}";
    };

    @BeforeEach
    public void setUp() {
        ComponentConversionCache.clear();
    }

    private static AdventureComponent wrap(String text) {
        return new AdventureComponent(Component.text(text));
    }

    @Test
    public void newWrapperPerReceiverIsConvertedOnce() {
        Component first = ComponentConversionCache.fromNms(wrap("hello"), "en_us", serializer);
        Component second = ComponentConversionCache.fromNms(wrap("hello"), "en_us", serializer);
        assertEquals(1, calls.get());
        assertSame(first, second);
    }

    @Test
    public void otherLocaleIsConvertedSeparately() {
        ComponentConversionCache.fromNms(wrap("hello"), "en_us", serializer);
        ComponentConversionCache.fromNms(wrap("hello"), "cs_cz", serializer);
        assertEquals(2, calls.get());
    }

    @Test
    public void otherTextIsConvertedSeparately() {
        ComponentConversionCache.fromNms(wrap("hello"), "en_us", serializer);
        ComponentConversionCache.fromNms(wrap("bye"), "en_us", serializer);
        assertEquals(2, calls.get());
    }

    @Test
    public void clearDropsConvertedWrappers() {
        ComponentConversionCache.fromNms(wrap("hello"), "en_us", serializer);
        ComponentConversionCache.clear();
        ComponentConversionCache.fromNms(wrap("hello"), "en_us", serializer);
        assertEquals(2, calls.get());
    }

    @Test
    public void otherClassWithTheSameAccessorStaysKeyedByInstance() {
        ComponentConversionCache.fromNms(new LookAlike(), "en_us", serializer);
        ComponentConversionCache.fromNms(new LookAlike(), "en_us", serializer);
        assertEquals(2, calls.get());
    }

    @Test
    public void otherHandlesStayKeyedByInstance() {
        String handle = new String("handle");
        ComponentConversionCache.fromNms(handle, "en_us", serializer);
        ComponentConversionCache.fromNms(handle, "en_us", serializer);
        assertEquals(1, calls.get());
        ComponentConversionCache.fromNms(new String("handle"), "en_us", serializer);
        assertEquals(2, calls.get());
    }

    public static final class LookAlike {

        public Component adventure$component() {
            return Component.text("same");
        }

    }

}
