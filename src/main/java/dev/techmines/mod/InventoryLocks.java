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
            ScreenEvents.afterRender(screen).register((rendered, graphics, mouseX, mouseY, tickDelta) -> drawIndicators(rendered, graphics));
        });
        TechMinesMod.LOGGER.info("Inventory slot locks loaded: {}", data.slots.size());
    }

    private static boolean allowClick(Screen screen, MouseButtonEvent event) {
        Object slot = slotAt(screen, event.x(), event.y());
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
        Integer index = playerInventoryIndex(slotAt(screen, event.x(), event.y()));
        return index == null || !data.slots.contains(index);
    }

    private static boolean allowKey(Screen screen, net.minecraft.client.input.KeyEvent event) {
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler == null ? -1 : mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double my = mc.mouseHandler == null ? -1 : mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        Integer index = playerInventoryIndex(slotAt(screen, mx, my));
        if (index == null || !data.slots.contains(index) || event.isEscape()) return true;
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

    private static Object slotAt(Screen screen, double x, double y) {
        Object slot = Reflect.tryCall(screen, "getSlotAt", x, y);
        if (slot == null) slot = Reflect.tryCall(screen, "findSlot", x, y);
        if (slot == null) slot = Reflect.tryCall(screen, "getSlotUnderMouse");
        if (slot == null) slot = Reflect.tryCall(screen, "getHoveredSlot");
        if (slot == null) slot = Reflect.field(screen, "hoveredSlot");
        return slot;
    }

    /** Draw a visible marker over each protected player-inventory slot. */
    private static void drawIndicators(Screen screen, Object graphics) {
        Object menu = Reflect.field(screen, "menu");
        Object rawSlots = Reflect.field(menu, "slots");
        if (!(rawSlots instanceof Iterable<?> slots)) return;
        for (Object slot : slots) {
            Integer index = playerInventoryIndex(slot);
            if (index == null || !data.slots.contains(index)) continue;
            Object rx = Reflect.field(slot, "x");
            Object ry = Reflect.field(slot, "y");
            if (!(rx instanceof Number nx) || !(ry instanceof Number ny)) continue;
            int x = nx.intValue() + 1, y = ny.intValue() + 1;
            // Cyan corner marker and dark backing remain visible over item icons.
            Reflect.tryCall(graphics, "fill", x + 10, y + 10, x + 17, y + 17, 0xDD06131A);
            Reflect.tryCall(graphics, "fill", x + 11, y + 11, x + 16, y + 16, 0xFF55FFFF);
            Reflect.tryCall(graphics, "fill", x + 12, y + 12, x + 15, y + 15, 0xFF10202A);
            Reflect.tryCall(graphics, "fill", x + 13, y + 13, x + 14, y + 15, 0xFFFFFFFF);
        }
    }

    private static Integer playerInventoryIndex(Object slot) {
        if (slot == null) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        Object container = Reflect.tryCall(slot, "getContainer");
        if (container == null) container = Reflect.field(slot, "container");
        if (container == null) container = Reflect.field(slot, "inventory");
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
