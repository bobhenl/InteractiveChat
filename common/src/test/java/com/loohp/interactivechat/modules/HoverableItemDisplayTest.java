package com.loohp.interactivechat.modules;

import com.loohp.interactivechat.utils.ComponentConversionCache;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.HoverEvent.ShowItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No server runs here, so anything that builds an ItemStack, transforms it or hashes it throws. These tests passing
 * means sending a message does none of that.
 */
public class HoverableItemDisplayTest {

    private static final String COMPONENT_JSON = "{\"text\":\"sword\",\"hover_event\":{\"action\":\"show_item\",\"id\":\"minecraft:diamond_sword\",\"count\":1,\"components\":{\"minecraft:custom_name\":\"Excalibur\"}}}";

    private Predicate<ShowItem> original;

    @BeforeEach
    public void setUp() {
        original = HoverableItemDisplay.canBuildItem;
        HoverableItemDisplay.canBuildItem = showItem -> true;
        HoverableItemDisplay.clearLazyItems(60000);
    }

    @AfterEach
    public void tearDown() {
        HoverableItemDisplay.canBuildItem = original;
    }

    private static Component item(String text, String id) {
        return Component.text(text).hoverEvent(HoverEvent.showItem(Key.key(id), 1));
    }

    private static void collect(Component component, List<Component> into) {
        into.add(component);
        if (component instanceof TranslatableComponent) {
            ((TranslatableComponent) component).arguments().forEach(argument -> collect(argument.asComponent(), into));
        }
        component.children().forEach(child -> collect(child, into));
    }

    private static List<Component> withShowItem(Component component) {
        List<Component> all = new ArrayList<>();
        collect(component, all);
        List<Component> found = new ArrayList<>();
        for (Component part : all) {
            HoverEvent<?> hover = part.hoverEvent();
            if (hover != null && hover.action().equals(HoverEvent.Action.SHOW_ITEM)) {
                found.add(part);
            }
        }
        return found;
    }

    private static String command(Component processed) {
        List<Component> found = withShowItem(processed);
        assertEquals(1, found.size());
        return ((ClickEvent.Payload.Text) found.get(0).clickEvent().payload()).value();
    }

    @Test
    public void messageWithoutShowItemIsReturnedUntouched() throws Exception {
        Component message = Component.text("hello").append(Component.text("world").hoverEvent(HoverEvent.showText(Component.text("hi"))));
        assertSame(message, HoverableItemDisplay.process(message, null));
    }

    @Test
    public void containsShowItemFindsEveryPlaceProcessReaches() {
        assertTrue(HoverableItemDisplay.containsShowItem(item("a", "minecraft:stone")));
        assertTrue(HoverableItemDisplay.containsShowItem(Component.text("x").append(Component.text("y").append(item("a", "minecraft:stone")))));
        assertTrue(HoverableItemDisplay.containsShowItem(Component.translatable("death.attack.player.item", Component.text("x"), item("a", "minecraft:stone"))));
    }

    @Test
    public void containsShowItemIgnoresOtherHoversAndHoverText() {
        assertFalse(HoverableItemDisplay.containsShowItem(Component.text("x")));
        assertFalse(HoverableItemDisplay.containsShowItem(Component.text("x").hoverEvent(HoverEvent.showText(item("a", "minecraft:stone")))));
    }

    @Test
    public void clickIsAddedAndTheHoverStaysAsItWas() throws Exception {
        Component message = item("sword", "minecraft:diamond_sword");
        Component processed = HoverableItemDisplay.process(message, null);
        List<Component> found = withShowItem(processed);
        assertEquals(1, found.size());
        assertEquals(message.hoverEvent(), found.get(0).hoverEvent());
        assertEquals(ClickEvent.Action.RUN_COMMAND, found.get(0).clickEvent().action());
        assertTrue(command(processed).matches("/interactivechat viewitem [0-9a-f]{40}"), command(processed));
    }

    @Test
    public void itemInsideATranslatableArgumentGetsAClick() throws Exception {
        Component message = Component.translatable("death.attack.player.item", Component.text("Steve"), item("sword", "minecraft:diamond_sword"));
        assertTrue(command(HoverableItemDisplay.process(message, null)).startsWith("/interactivechat viewitem "));
    }

    @Test
    public void existingClickIsKept() throws Exception {
        Component message = item("sword", "minecraft:diamond_sword").clickEvent(ClickEvent.runCommand("/spawn"));
        assertEquals("/spawn", command(HoverableItemDisplay.process(message, null)));
    }

    @Test
    public void noClickWhenTheItemCannotBeMade() throws Exception {
        HoverableItemDisplay.canBuildItem = showItem -> false;
        List<Component> found = withShowItem(HoverableItemDisplay.process(item("sword", "minecraft:diamond_sword"), null));
        assertEquals(1, found.size());
        assertNull(found.get(0).clickEvent());
    }

    @Test
    public void everyReceiverOfABroadcastGetsTheSameKey() throws Exception {
        Component message = item("sword", "minecraft:diamond_sword");
        assertEquals(command(HoverableItemDisplay.process(message, null)), command(HoverableItemDisplay.process(message, null)));
    }

    @Test
    public void equalItemsParsedSeparatelyShareAKey() throws Exception {
        ComponentConversionCache.clear();
        Component first = ComponentConversionCache.deserialize(COMPONENT_JSON);
        ComponentConversionCache.clear();
        Component second = ComponentConversionCache.deserialize(COMPONENT_JSON);
        assertTrue(first != second);
        assertEquals(command(HoverableItemDisplay.process(first, null)), command(HoverableItemDisplay.process(second, null)));
    }

    @Test
    public void sameItemWithOtherDataComponentsGetsItsOwnKey() throws Exception {
        Component first = ComponentConversionCache.deserialize(COMPONENT_JSON);
        Component second = ComponentConversionCache.deserialize(COMPONENT_JSON.replace("Excalibur", "Butter knife"));
        assertFalse(((ShowItem) first.hoverEvent().value()).dataComponents().isEmpty());
        assertNotEquals(command(HoverableItemDisplay.process(first, null)), command(HoverableItemDisplay.process(second, null)));
    }

    @Test
    public void sameItemWithOtherNbtGetsItsOwnKey() throws Exception {
        Component first = Component.text("a").hoverEvent(HoverEvent.showItem(Key.key("minecraft:stone"), 1, BinaryTagHolder.binaryTagHolder("{a:1}")));
        Component second = Component.text("a").hoverEvent(HoverEvent.showItem(Key.key("minecraft:stone"), 1, BinaryTagHolder.binaryTagHolder("{a:2}")));
        assertNotEquals(command(HoverableItemDisplay.process(first, null)), command(HoverableItemDisplay.process(second, null)));
    }

    @Test
    public void otherCountGetsItsOwnKey() throws Exception {
        Component first = Component.text("a").hoverEvent(HoverEvent.showItem(Key.key("minecraft:stone"), 1));
        Component second = Component.text("a").hoverEvent(HoverEvent.showItem(Key.key("minecraft:stone"), 2));
        assertNotEquals(command(HoverableItemDisplay.process(first, null)), command(HoverableItemDisplay.process(second, null)));
    }

    @Test
    public void differentItemsGetDifferentKeys() throws Exception {
        assertNotEquals(command(HoverableItemDisplay.process(item("a", "minecraft:diamond_sword"), null)), command(HoverableItemDisplay.process(item("a", "minecraft:stone"), null)));
    }

    @Test
    public void reloadExpiresPendingItems() throws Exception {
        Component message = item("a", "minecraft:stone");
        String before = command(HoverableItemDisplay.process(message, null));
        HoverableItemDisplay.clearLazyItems(60000);
        assertNotEquals(before, command(HoverableItemDisplay.process(message, null)));
    }

    @Test
    public void unknownKeyDoesNotOpenAnything() {
        assertFalse(HoverableItemDisplay.openLazyItem(null, "0000000000000000000000000000000000000000"));
    }

}
