package dev.techmines.mod;

import dev.techmines.core.JsonStorage;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Slot-based protection for the player's own inventory. */
final class InventoryLocks {
    private static final class Data {
        Set<Integer> slots = new HashSet<>();
    }

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("techmines/locked-slots.json");
    private static Data data;
    private static boolean initialized;

    private InventoryLocks() {}

    static void init() {
        if (initialized) return;
        initialized = true;
        data = JsonStorage.load(FILE, Data.class, Data::new, TechMinesMod.LOGGER::warn);
        if (data.slots == null) data.slots = new HashSet<>();

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            ScreenMouseEvents.allowMouseClick(screen).register(InventoryLocks::allowClick);
            ScreenMouseEvents.allowMouseDrag(screen).register(InventoryLocks::allowDrag);
            ScreenKeyboardEvents.allowKeyPress(screen).register(InventoryLocks::allowKey);
        });
        TechMinesMod.LOGGER.info("Inventory slot locks loaded: {}", data.slots.size());
    }

    private static boolean allowClick(Screen screen, MouseButtonEvent event) {
        Object slot = hoveredSlot(screen);
        Integer index = playerInventoryIndex(slot);
        if (index == null) return true;

        if (event.button() == 2) {
            if (!data.slots.add(index)) data.slots.remove(index);
            save();
            return false; // consume middle-click so vanilla does not clone the stack
        }
        return !data.slots.contains(index);
    }

    private static boolean allowDrag(Screen screen, MouseButtonEvent event, double dx, double dy) {
        Integer index = playerInventoryIndex(hoveredSlot(screen));
        return index == null || !data.slots.contains(index);
    }

    private static boolean allowKey(Screen screen, net.minecraft.client.input.KeyEvent event) {
        Integer index = playerInventoryIndex(hoveredSlot(screen));
        if (index == null || !data.slots.contains(index) || event.isEscape()) return true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return true;
        if (matches(mc.options, "keyDrop", event)) return false;
        Object hotbar = Reflect.field(mc.options, "keyHotbarSlots");
        if (hotbar instanceof Object[] keys) {
            for (Object key : keys) if (Boolean.TRUE.equals(Reflect.tryCall(key, "matches", event))) return false;
        }
        return true;
    }

    private static boolean matches(Object owner, String field, net.minecraft.client.input.KeyEvent event) {
        Object key = Reflect.field(owner, field);
        return Boolean.TRUE.equals(Reflect.tryCall(key, "matches", event));
    }

    private static Object hoveredSlot(Screen screen) {
        Object slot = Reflect.tryCall(screen, "getHoveredSlot");
        return slot != null ? slot : Reflect.tryCall(screen, "getSlotUnderMouse");
    }

    private static Integer playerInventoryIndex(Object slot) {
        if (slot == null) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        Object container = Reflect.field(slot, "container");
        Object inventory = Reflect.tryCall(mc.player, "getInventory");
        if (inventory == null) inventory = Reflect.field(mc.player, "inventory");
        if (container == null || container != inventory) return null;
        Object rawIndex = Reflect.tryCall(slot, "getContainerSlot");
        if (!(rawIndex instanceof Number)) rawIndex = Reflect.field(slot, "slot");
        if (!(rawIndex instanceof Number n)) return null;
        int index = n.intValue();
        return index >= 0 && index < 36 ? index : null;
    }

    private static void save() {
        JsonStorage.save(FILE, data, TechMinesMod.LOGGER::warn);
    }
}
