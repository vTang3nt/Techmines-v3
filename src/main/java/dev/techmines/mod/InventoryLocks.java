package dev.techmines.mod;

import dev.techmines.core.JsonStorage;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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

        // Screen key events do not run during normal gameplay. Drain Q/F clicks at the
        // start of each client tick so a locked selected hotbar slot cannot be dropped
        // or swapped into the offhand outside an inventory screen.
        ClientTickEvents.START_CLIENT_TICK.register(InventoryLocks::blockWorldHotbarActions);

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            ScreenMouseEvents.allowMouseClick(screen).register(InventoryLocks::allowClick);
            ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, tickProgress) -> drawIndicators(s, graphics));
            ScreenMouseEvents.allowMouseDrag(screen).register(InventoryLocks::allowDrag);
            ScreenKeyboardEvents.allowKeyPress(screen).register(InventoryLocks::allowKey);
        });
        TechMinesMod.LOGGER.info("Inventory slot locks loaded: {}", data.slots.size());
    }

    private static void blockWorldHotbarActions(Minecraft mc) {
        if (data == null || data.slots.isEmpty() || mc.player == null || mc.options == null) return;
        // Inventory screens have their own key-event handler. Never consume the global
        // key queue while a screen is open, or Q/Ctrl+Q on unrelated slots can be lost.
        // Find the active Screen field by type so this remains compatible with mapping
        // changes where Minecraft's screen field is not exposed under the same name.
        if (hasOpenScreen(mc)) return;
        Object inventory = Reflect.tryCall(mc.player, "getInventory");
        Object selected = inventory == null ? null : Reflect.field(inventory, "selected");
        if (!(selected instanceof Number n) || !data.slots.contains(n.intValue())) return;
        drainClicks(Reflect.field(mc.options, "keyDrop"));
        drainClicks(Reflect.field(mc.options, "keySwapOffhand"));
    }


    private static boolean hasOpenScreen(Minecraft mc) {
        for (Class<?> type = mc.getClass(); type != null; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                if (!Screen.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    if (field.get(mc) != null) return true;
                } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    private static void drainClicks(Object keyMapping) {
        while (Boolean.TRUE.equals(Reflect.tryCall(keyMapping, "consumeClick"))) {
            // Consume every queued press before vanilla handles the key mappings.
        }
    }

    private static boolean allowClick(Screen screen, MouseButtonEvent event) {
        Object slot = slotAt(screen, event);
        Integer index = playerInventoryIndex(slot);
        if (index == null) {
            // Shift-clicking a chest item can auto-insert it into any player slot. While locks exist,
            // block that bulk transfer rather than allowing the game to overwrite a protected slot.
            Minecraft mc = Minecraft.getInstance();
            Object shift = mc.options == null ? null : Reflect.field(mc.options, "keyShift");
            if (slot != null && !data.slots.isEmpty() && Boolean.TRUE.equals(Reflect.tryCall(shift, "isDown"))) return false;
            return true;
        }

        if (event.button() == 2) {
            if (!data.slots.add(index)) data.slots.remove(index);
            save();
            return false; // consume middle-click so vanilla does not clone the stack
        }
        return !data.slots.contains(index);
    }

    private static boolean allowDrag(Screen screen, MouseButtonEvent event, double dx, double dy) {
        Integer index = playerInventoryIndex(slotAt(screen, event));
        return index == null || !data.slots.contains(index);
    }

    private static boolean allowKey(Screen screen, net.minecraft.client.input.KeyEvent event) {
        if (event.isEscape()) return true;
        Integer hovered = playerInventoryIndex(hoveredSlot(screen));
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return true;
        Object hotbar = Reflect.field(mc.options, "keyHotbarSlots");
        boolean dropKey = matches(mc.options, "keyDrop", event);
        if (hovered != null && data.slots.contains(hovered)) {
            if (dropKey) return false;
            // Number-key swaps can move the hovered locked stack into an otherwise unlocked hotbar slot.
            if (hotbar instanceof Object[] keys) {
                for (Object key : keys) if (Boolean.TRUE.equals(Reflect.tryCall(key, "matches", event))) return false;
            }
        }
        Object inventory = mc.player == null ? null : Reflect.tryCall(mc.player, "getInventory");
        Object selected = inventory == null ? null : Reflect.field(inventory, "selected");
        // In an inventory screen, Q targets the hovered slot when one is under the
        // cursor. Only fall back to the selected hotbar slot when no slot is hovered.
        // Otherwise a locked selected hotbar slot incorrectly prevents dropping any
        // unlocked item elsewhere in the inventory (including Ctrl+Q).
        if (hovered == null && dropKey && selected instanceof Number n && data.slots.contains(n.intValue())) return false;
        // The offhand-swap key moves the selected hotbar stack without clicking its slot.
        if (selected instanceof Number n && data.slots.contains(n.intValue())
                && matches(mc.options, "keySwapOffhand", event)) return false;
        // A number-key swap also targets the matching hotbar slot when the mouse is elsewhere.
        if (hotbar instanceof Object[] keys) {
            for (int i = 0; i < Math.min(9, keys.length); i++) {
                if (data.slots.contains(i) && Boolean.TRUE.equals(Reflect.tryCall(keys[i], "matches", event))) return false;
            }
        }
        return true;
    }

    private static boolean matches(Object owner, String field, net.minecraft.client.input.KeyEvent event) {
        Object key = Reflect.field(owner, field);
        return Boolean.TRUE.equals(Reflect.tryCall(key, "matches", event));
    }

    private static Object hoveredSlot(Screen screen) {
        // AbstractContainerScreen keeps the hovered slot as a field; it is not a method on Screen.
        Object slot = Reflect.field(screen, "hoveredSlot");
        if (slot == null) slot = Reflect.tryCall(screen, "getHoveredSlot");
        if (slot == null) slot = Reflect.tryCall(screen, "getSlotUnderMouse");
        return slot;
    }

    private static Object slotAt(Screen screen, MouseButtonEvent event) {
        Object mx = Reflect.tryCall(event, "x");
        Object my = Reflect.tryCall(event, "y");
        Object menu = Reflect.field(screen, "menu");
        Object rawSlots = Reflect.field(menu, "slots");
        Object left = Reflect.field(screen, "leftPos");
        Object top = Reflect.field(screen, "topPos");
        if (mx instanceof Number mouseX && my instanceof Number mouseY
                && left instanceof Number l && top instanceof Number t
                && rawSlots instanceof Iterable<?> slots) {
            for (Object slot : slots) {
                Object sx = Reflect.field(slot, "x");
                Object sy = Reflect.field(slot, "y");
                if (!(sx instanceof Number x) || !(sy instanceof Number y)) continue;
                double x1 = l.doubleValue() + x.doubleValue();
                double y1 = t.doubleValue() + y.doubleValue();
                if (mouseX.doubleValue() >= x1 && mouseX.doubleValue() < x1 + 16
                        && mouseY.doubleValue() >= y1 && mouseY.doubleValue() < y1 + 16) return slot;
            }
        }
        return hoveredSlot(screen);
    }

    private static void drawIndicators(Screen screen, Object graphics) {
        Object menu = Reflect.field(screen, "menu");
        Object rawSlots = Reflect.field(menu, "slots");
        Object leftPos = Reflect.field(screen, "leftPos");
        Object topPos = Reflect.field(screen, "topPos");
        int ox = leftPos instanceof Number n ? n.intValue() : 0;
        int oy = topPos instanceof Number n ? n.intValue() : 0;
        if (!(rawSlots instanceof Iterable<?> slots)) return;
        for (Object slot : slots) {
            Integer index = playerInventoryIndex(slot);
            if (index == null || !data.slots.contains(index)) continue;
            Object sx = Reflect.field(slot, "x");
            Object sy = Reflect.field(slot, "y");
            if (!(sx instanceof Number x) || !(sy instanceof Number y)) continue;
            int left = ox + x.intValue() + 11;
            int top = oy + y.intValue();
            // A bright cyan square with a dark centre is deliberately simple and visible over item icons.
            Reflect.tryCall(graphics, "fill", left, top, left + 6, top + 6, 0xFF00DFFF);
            Reflect.tryCall(graphics, "fill", left + 2, top + 2, left + 4, top + 5, 0xFF003344);
        }
    }

    private static Integer playerInventoryIndex(Object slot) {
        if (slot == null) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        Object container = Reflect.field(slot, "container");
        if (container == null) container = Reflect.tryCall(slot, "getContainer");
        Object inventory = Reflect.tryCall(mc.player, "getInventory");
        if (inventory == null) inventory = Reflect.field(mc.player, "inventory");
        if (container == null || container != inventory) return null;
        Object rawIndex = Reflect.tryCall(slot, "getContainerSlot");
        if (!(rawIndex instanceof Number)) rawIndex = Reflect.field(slot, "slot");
        if (!(rawIndex instanceof Number)) rawIndex = Reflect.field(slot, "index");
        if (!(rawIndex instanceof Number n)) return null;
        int index = n.intValue();
        return index >= 0 && index < 36 ? index : null;
    }

    private static void save() {
        JsonStorage.save(FILE, data, TechMinesMod.LOGGER::warn);
    }
}
