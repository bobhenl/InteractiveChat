package com.loohp.interactivechat.objectholders;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LazyHoverItemStoreTest {

    private final AtomicLong clock = new AtomicLong(1000);

    private LazyHoverItemStore<String> store(int maxEntries, long timeout) {
        return new LazyHoverItemStore<>(maxEntries, timeout, clock::get);
    }

    @Test
    public void equalValuesShareOneKeyAndOneEntry() {
        LazyHoverItemStore<String> store = store(10, 100);
        String key = store.put(new String("diamond"));
        assertEquals(key, store.put(new String("diamond")));
        assertEquals(1, store.size());
        assertEquals("diamond", store.get(key));
    }

    @Test
    public void differentValuesGetDifferentKeys() {
        LazyHoverItemStore<String> store = store(10, 100);
        String first = store.put("a");
        String second = store.put("b");
        assertNotEquals(first, second);
        assertEquals("a", store.get(first));
        assertEquals("b", store.get(second));
    }

    @Test
    public void keysAreRandomAndShapedLikeOtherDisplayIds() {
        LazyHoverItemStore<String> store = store(1000, 100);
        Set<String> prefixes = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String key = store.put("value" + i);
            assertTrue(key.matches("[0-9a-f]{40}"), key);
            prefixes.add(key.substring(0, 8));
        }
        assertEquals(200, prefixes.size());
    }

    @Test
    public void entryExpiresAfterTheTimeoutAndNotBefore() {
        LazyHoverItemStore<String> store = store(10, 100);
        String key = store.put("a");
        clock.addAndGet(100);
        assertEquals("a", store.get(key));
        clock.addAndGet(1);
        assertNull(store.get(key));
        assertEquals(0, store.size());
    }

    @Test
    public void sendingTheValueAgainRestartsTheTimeout() {
        LazyHoverItemStore<String> store = store(10, 100);
        String key = store.put("a");
        store.put("b");
        clock.addAndGet(80);
        assertEquals(key, store.put("a"));
        clock.addAndGet(80);
        assertEquals("a", store.get(key));
        assertEquals(1, store.size());
    }

    @Test
    public void expiredEntriesGoOnPutWithoutAnyGet() {
        LazyHoverItemStore<String> store = store(10, 100);
        store.put("a");
        store.put("b");
        clock.addAndGet(101);
        store.put("c");
        assertEquals(1, store.size());
    }

    @Test
    public void oldestEntryGoesWhenFull() {
        LazyHoverItemStore<String> store = store(2, 100);
        String a = store.put("a");
        String b = store.put("b");
        String c = store.put("c");
        assertEquals(2, store.size());
        assertNull(store.get(a));
        assertEquals("b", store.get(b));
        assertEquals("c", store.get(c));
    }

    @Test
    public void clearDropsKeysAndAppliesTheNewTimeout() {
        LazyHoverItemStore<String> store = store(10, 100);
        String key = store.put("a");
        store.clearAndSetTimeout(10);
        assertNull(store.get(key));
        assertEquals(0, store.size());
        String next = store.put("a");
        assertNotEquals(key, next);
        clock.addAndGet(11);
        assertNull(store.get(next));
    }

    @Test
    public void unknownKeyIsNull() {
        assertNull(store(10, 100).get("0000000000000000000000000000000000000000"));
    }

}
