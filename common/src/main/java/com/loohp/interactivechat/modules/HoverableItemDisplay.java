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

package com.loohp.interactivechat.modules;

import com.cryptomorin.xseries.XMaterial;
import com.loohp.interactivechat.InteractiveChat;
import com.loohp.interactivechat.api.InteractiveChatAPI;
import com.loohp.interactivechat.api.InteractiveChatAPI.SharedType;
import com.loohp.interactivechat.listeners.MapViewer;
import com.loohp.interactivechat.objectholders.ICInventoryHolder;
import com.loohp.interactivechat.objectholders.LazyHoverItemStore;
import com.loohp.interactivechat.objectholders.LegacyIdKey;
import com.loohp.interactivechat.utils.CompassUtils;
import com.loohp.interactivechat.utils.ComponentCompacting;
import com.loohp.interactivechat.utils.ComponentFlattening;
import com.loohp.interactivechat.utils.FilledMapUtils;
import com.loohp.interactivechat.utils.HashUtils;
import com.loohp.interactivechat.utils.InteractiveChatComponentSerializer;
import com.loohp.interactivechat.utils.InventoryUtils;
import com.loohp.interactivechat.utils.ItemNBTUtils;
import com.loohp.interactivechat.utils.XMaterialUtils;
import com.loohp.platformscheduler.Scheduler;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.DataComponentValue;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.HoverEvent.ShowItem;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public class HoverableItemDisplay {

    // HeartSMP: the item view is built when somebody clicks, not for every receiver of every message. A message only
    // gets a click command with a key, and the hover data waits here. The hover data is what the message already
    // carries, so holding it is cheap. Bounded by ItemDisplay.Settings.Timeout (how long a view stays open anyway) and
    // by MAX_LAZY_ITEMS. Equal items share one entry, so a broadcast is stored once.
    private static final int MAX_LAZY_ITEMS = 2048;
    private static final int MAX_BASE_ITEM_RESULTS = 4096;
    private static final long DEFAULT_TIMEOUT = 300000;

    private static final LazyHoverItemStore<ShowItem> LAZY_ITEMS = new LazyHoverItemStore<>(MAX_LAZY_ITEMS, DEFAULT_TIMEOUT);
    private static final Map<String, Boolean> BASE_ITEM_RESULTS = new ConcurrentHashMap<>();

    // Whether a click event may be added. Replaced in tests, which have no NMS.
    static Predicate<ShowItem> canBuildItem = HoverableItemDisplay::hasBaseItem;

    /**
     * Called on config load. Item views are cleared there too, so old click commands expire the same way.
     */
    public static void clearLazyItems(long timeoutMillis) {
        LAZY_ITEMS.clearAndSetTimeout(timeoutMillis);
        BASE_ITEM_RESULTS.clear();
    }

    /**
     * @return whether process could change anything. Same reach as process: the component, its children and the
     * arguments of translatable components. Hover text is not searched, process does not change it either.
     */
    public static boolean containsShowItem(Component component) {
        HoverEvent<?> hoverEvent = component.hoverEvent();
        if (hoverEvent != null && hoverEvent.action().equals(HoverEvent.Action.SHOW_ITEM)) {
            return true;
        }
        if (component instanceof TranslatableComponent) {
            for (ComponentLike argument : ((TranslatableComponent) component).arguments()) {
                if (containsShowItem(argument.asComponent())) {
                    return true;
                }
            }
        }
        for (Component child : component.children()) {
            if (containsShowItem(child)) {
                return true;
            }
        }
        return false;
    }

    public static Component process(Component component, Player receiver) throws Exception {
        if (!containsShowItem(component)) {
            return component;
        }
        component = ComponentFlattening.flatten(component);
        List<Component> children = new ArrayList<>(component.children());

        for (int i = 0; i < children.size(); i++) {
            Component child = children.get(i);
            HoverEvent<?> hoverEvent = child.hoverEvent();
            if (hoverEvent != null && hoverEvent.action().equals(HoverEvent.Action.SHOW_ITEM) && child.clickEvent() == null) {
                ShowItem showItem = (ShowItem) hoverEvent.value();
                if (canBuildItem.test(showItem)) {
                    child = child.clickEvent(ClickEvent.runCommand("/interactivechat viewitem " + LAZY_ITEMS.put(showItem)));
                    children.set(i, child);
                }
            }
            if (child instanceof TranslatableComponent) {
                TranslatableComponent translatable = (TranslatableComponent) child;
                List<ComponentLike> withs = new ArrayList<>(translatable.arguments());
                for (int u = 0; u < withs.size(); u++) {
                    ComponentLike with = withs.get(u);
                    withs.set(u, process(with.asComponent(), receiver));
                }
                translatable = translatable.arguments(withs);
                children.set(i, translatable);
            }
        }

        return ComponentCompacting.optimize(component.children(children));
    }

    /**
     * Opens the view of a hover item for the player who clicked it. The clicker is the receiver of the message, so
     * item transforms (eco lore and so on) get the same player as when they ran for every receiver.
     *
     * @return false when the key is unknown or expired, or the view could not be built
     */
    public static boolean openLazyItem(Player player, String key) {
        ShowItem showItem = LAZY_ITEMS.get(key);
        if (showItem == null) {
            return false;
        }
        try {
            ItemStack item = buildItem(showItem);
            if (item == null) {
                return false;
            }
            DisplayTarget target = createItemDisplay(item.clone(), player);
            if (target.mapView) {
                ItemStack map = InteractiveChat.mapDisplay.get(target.hash);
                if (map == null) {
                    return false;
                }
                Scheduler.runTask(InteractiveChat.plugin, () -> MapViewer.showMap(player, map), player);
            } else {
                Inventory inv = InteractiveChat.itemDisplay.get(target.hash);
                if (inv == null) {
                    return false;
                }
                Scheduler.runTask(InteractiveChat.plugin, () -> player.openInventory(inv), player);
            }
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * A message only gets a click event when an item can be made from the hover. Only the base item decides that: the
     * NBT and data component steps keep the item when they fail. The answer depends on the id and count alone, so it is
     * worked out once per pair instead of for every message.
     */
    private static boolean hasBaseItem(ShowItem showItem) {
        Key key = showItem.item();
        int count = showItem.count();
        String id = key.asString() + "|" + count;
        Boolean result = BASE_ITEM_RESULTS.get(id);
        if (result == null) {
            ItemStack itemstack = null;
            try {
                itemstack = createBaseItem(key, count);
            } catch (Throwable ignored) {
            }
            result = itemstack != null;
            if (BASE_ITEM_RESULTS.size() >= MAX_BASE_ITEM_RESULTS) {
                BASE_ITEM_RESULTS.clear();
            }
            BASE_ITEM_RESULTS.put(id, result);
        }
        return result;
    }

    @SuppressWarnings("deprecation")
    private static ItemStack createBaseItem(Key key, int count) {
        ItemStack itemstack = null;
        LegacyIdKey legacyId = InteractiveChatComponentSerializer.interactiveChatKeyToLegacyId(key);
        if (legacyId == null) {
            String simpleNbt = "{id:\"" + key.asString() + "\", Count: " + count + "b}";
            try {
                itemstack = ItemNBTUtils.getItemFromNBTJson(simpleNbt);
            } catch (Throwable ignored) {
            }
        } else {
            Optional<XMaterial> optXMaterial;
            if (legacyId.hasByteId()) {
                optXMaterial = XMaterialUtils.matchXMaterial(legacyId.getByteId(), legacyId.isDamageDataValue() ? (byte) legacyId.getDamage() : 0);
                if (optXMaterial.isPresent()) {
                    itemstack = optXMaterial.get().parseItem();
                }
            } else {
                String materialId = legacyId.getStringId();
                if (materialId.contains(":")) {
                    materialId = materialId.substring(materialId.indexOf(":") + 1);
                }
                optXMaterial = XMaterial.matchXMaterial(materialId.toUpperCase());
                if (optXMaterial.isPresent()) {
                    itemstack = optXMaterial.get().parseItem();
                    itemstack.setDurability(legacyId.getDamage());
                }
            }
        }
        return itemstack;
    }

    @SuppressWarnings("deprecation")
    private static ItemStack buildItem(ShowItem showItem) {
        ItemStack itemstack = createBaseItem(showItem.item(), showItem.count());
        Map<Key, DataComponentValue> dataComponents = showItem.dataComponents();

        String longNbt = showItem.nbt() == null ? null : showItem.nbt().string();
        if (dataComponents.isEmpty()) {
            if (itemstack != null && longNbt != null) {
                try {
                    itemstack = Bukkit.getUnsafe().modifyItemStack(itemstack, longNbt);
                } catch (Throwable ignored) {
                }
            }
        } else {
            try {
                itemstack = ItemNBTUtils.getItemStackFromDataComponents(itemstack, dataComponents);
            } catch (Throwable ignored) {
            }
        }
        return itemstack;
    }

    private static DisplayTarget createItemDisplay(ItemStack item, Player player) throws Exception {
        boolean isAir = item.getType().equals(Material.AIR);
        ItemStack originalItem = item.clone();
        item = InteractiveChatAPI.transformItemStack(item, player.getUniqueId());
        if (InteractiveChat.hideLodestoneCompassPos) {
            item = CompassUtils.hideLodestoneCompassPosition(item);
        }
        String title = InteractiveChat.hoverableItemTitle;
        String sha1 = HashUtils.createSha1(title, item);
        boolean isMapView = false;
        if (InteractiveChat.itemMapPreview && FilledMapUtils.isFilledMap(item)) {
            isMapView = true;
            if (!InteractiveChat.mapDisplay.containsKey(sha1)) {
                InteractiveChatAPI.addMapToMapSharedList(sha1, item);
            }
        } else if (!InteractiveChat.itemDisplay.containsKey(sha1)) {
            if (ItemDisplay.useInventoryView(item)) {
                Inventory container = ((InventoryHolder) ((BlockStateMeta) item.getItemMeta()).getBlockState()).getInventory();
                Inventory inv = Bukkit.createInventory(ICInventoryHolder.INSTANCE, container.getSize() + 9, title);
                ItemStack empty = InteractiveChat.itemFrame1.clone();
                if (item.getType().equals(InteractiveChat.itemFrame1.getType())) {
                    empty = InteractiveChat.itemFrame2.clone();
                }
                if (empty.getItemMeta() != null) {
                    ItemMeta emptyMeta = empty.getItemMeta();
                    emptyMeta.setDisplayName(ChatColor.LIGHT_PURPLE + "");
                    empty.setItemMeta(emptyMeta);
                }
                for (int j = 0; j < 9; j++) {
                    inv.setItem(j, empty);
                }
                inv.setItem(4, isAir ? null : originalItem);
                for (int j = 0; j < container.getSize(); j++) {
                    ItemStack shulkerItem = container.getItem(j);
                    if (shulkerItem != null && !shulkerItem.getType().equals(Material.AIR)) {
                        inv.setItem(j + 9, shulkerItem == null ? null : shulkerItem.clone());
                    }
                }
                InteractiveChatAPI.addInventoryToItemShareList(SharedType.ITEM, sha1, inv);
            } else {
                if (InteractiveChat.version.isOld()) {
                    Inventory inv = Bukkit.createInventory(ICInventoryHolder.INSTANCE, 27, title);
                    ItemStack empty = InteractiveChat.itemFrame1.clone();
                    if (item.getType().equals(InteractiveChat.itemFrame1.getType())) {
                        empty = InteractiveChat.itemFrame2.clone();
                    }
                    if (empty.getItemMeta() != null) {
                        ItemMeta emptyMeta = empty.getItemMeta();
                        emptyMeta.setDisplayName(ChatColor.LIGHT_PURPLE + "");
                        empty.setItemMeta(emptyMeta);
                    }
                    for (int j = 0; j < inv.getSize(); j++) {
                        inv.setItem(j, empty);
                    }
                    inv.setItem(13, isAir ? null : originalItem);
                    InteractiveChatAPI.addInventoryToItemShareList(SharedType.ITEM, sha1, inv);
                } else {
                    Inventory inv = InventoryUtils.CAN_USE_DROPPER_TYPE ? Bukkit.createInventory(ICInventoryHolder.INSTANCE, InventoryType.DROPPER, title) : Bukkit.createInventory(ICInventoryHolder.INSTANCE, 27, title);
                    ItemStack empty = InteractiveChat.itemFrame1.clone();
                    if (item.getType().equals(InteractiveChat.itemFrame1.getType())) {
                        empty = InteractiveChat.itemFrame2.clone();
                    }
                    if (empty.getItemMeta() != null) {
                        ItemMeta emptyMeta = empty.getItemMeta();
                        emptyMeta.setDisplayName(ChatColor.LIGHT_PURPLE + "");
                        empty.setItemMeta(emptyMeta);
                    }
                    for (int j = 0; j < inv.getSize(); j++) {
                        inv.setItem(j, empty);
                    }
                    inv.setItem(inv.getSize() / 2, isAir ? null : originalItem);
                    InteractiveChatAPI.addInventoryToItemShareList(SharedType.ITEM, sha1, inv);
                }
            }
        }

        return new DisplayTarget(sha1, isMapView);
    }

    private static final class DisplayTarget {

        private final String hash;
        private final boolean mapView;

        private DisplayTarget(String hash, boolean mapView) {
            this.hash = hash;
            this.mapView = mapView;
        }

    }

}
