package dev.techmines.mod;

import dev.techmines.core.TechMinesCore;
import dev.techmines.core.TextUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Captures Guild Missions inventory contents. It also requests a refresh periodically while
 * the player is not in combat, then closes only the screen that it opened itself.
 */
final class MissionReader {
    private static final Path DUMP = FabricLoader.getInstance().getConfigDir()
            .resolve("techmines").resolve("missions_dump.txt");
    private static final int REFRESH_INTERVAL_TICKS = 20 * 30;
    private static final int REQUEST_TIMEOUT_TICKS = 20 * 8;

    private String lastSignature = "";
    private int ticks;
    private int lastRequestTick = -REFRESH_INTERVAL_TICKS;
    private int requestAge;
    private boolean requestPending;
    private boolean warnedTooltip;
    private boolean warnedCommand;

    void tick(Minecraft mc, TechMinesCore core, boolean inCombat) {
        ticks++;
        if (mc.player == null) {
            requestPending = false;
            return;
        }

        List<List<String>> slots = read(mc);
        if (slots != null) {
            String sig = slots.toString();
            if (!sig.equals(lastSignature)) {
                lastSignature = sig;
                writeDump(slots);
                core.missionSync(slots);
            }
            if (requestPending) {
                requestPending = false;
                closeScreen(mc);
            }
            return;
        }

        if (requestPending && ++requestAge > REQUEST_TIMEOUT_TICKS) {
            requestPending = false;
        }

        // Do not send commands while combat is active (or when combat state could not be read).
        // The server remains authoritative and can still reject the command if its own combat
        // state differs from the client's view.
        if (!inCombat && !requestPending && currentScreen(mc) == null
                && ticks - lastRequestTick >= REFRESH_INTERVAL_TICKS) {
            if (sendMissionCommand(mc)) {
                requestPending = true;
                requestAge = 0;
                lastRequestTick = ticks;
            }
        }
    }

    private Object currentScreen(Minecraft mc) {
        Object screen = Reflect.tryCall(mc, "screen");
        if (screen == null) screen = Reflect.field(mc, "screen");
        if (screen == null && mc.gui != null) screen = Reflect.tryCall(mc.gui, "screen");
        if (screen == null && mc.gui != null) screen = Reflect.field(mc.gui, "screen");
        return screen;
    }

    private boolean sendMissionCommand(Minecraft mc) {
        Object connection = Reflect.field(mc.player, "connection");
        if (connection == null) connection = Reflect.tryCall(mc.player, "connection");
        if (connection == null) return false;
        Method send = Reflect.method(connection.getClass(), "sendCommand", 1);
        if (send == null || send.getParameterTypes()[0] != String.class) {
            if (!warnedCommand) {
                warnedCommand = true;
                TechMinesMod.LOGGER.warn("Could not find the client command sender; automatic mission refresh is disabled.");
            }
            return false;
        }
        try {
            send.invoke(connection, "mission");
            return true;
        } catch (Throwable t) {
            if (!warnedCommand) {
                warnedCommand = true;
                TechMinesMod.LOGGER.warn("Could not request automatic mission refresh: {}", t.toString());
            }
            return false;
        }
    }

    private void closeScreen(Minecraft mc) {
        try {
            if (mc.gui != null) Reflect.tryCall(mc.gui, "setScreen", (Object) null);
            else Reflect.tryCall(mc, "setScreen", (Object) null);
        } catch (Throwable ignored) { }
    }

    /** @return chest slots as [item name, lore...] or null when this is not a mission screen. */
    private List<List<String>> read(Minecraft mc) {
        Object screen = Reflect.tryCall(mc, "screen");
        if (screen == null) screen = Reflect.field(mc, "screen");
        if (screen == null && mc.gui != null) screen = Reflect.tryCall(mc.gui, "screen");
        if (screen == null && mc.gui != null) screen = Reflect.field(mc.gui, "screen");
        if (screen == null) return null;
        Object title = Reflect.tryCall(screen, "getTitle");
        if (!(title instanceof Component c)) return null;
        String t = TextUtil.foldSmallCaps(c.getString()).toLowerCase(java.util.Locale.ROOT);
        if (t.isBlank() || !t.contains("mission")) return null;
        Object menu = Reflect.tryCall(screen, "getMenu");
        Object slotsObj = menu == null ? null : Reflect.field(menu, "slots");
        if (!(slotsObj instanceof List<?> slots) || slots.isEmpty()) return null;
        int chest = Math.max(0, slots.size() - 36);
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < chest; i++) {
            Object stack = Reflect.tryCall(slots.get(i), "getItem");
            if (stack == null || Boolean.TRUE.equals(Reflect.tryCall(stack, "isEmpty"))) continue;
            List<String> lines = tooltip(mc, stack);
            if (!lines.isEmpty()) out.add(lines);
        }
        return out;
    }

    private List<String> tooltip(Minecraft mc, Object stack) {
        List<String> out = new ArrayList<>();
        try {
            Object ctx = staticField("net.minecraft.world.item.Item$TooltipContext", "EMPTY");
            Object flag = staticField("net.minecraft.world.item.TooltipFlag$Default", "NORMAL");
            Method m = Reflect.method(stack.getClass(), "getTooltipLines", 3);
            if (m != null && ctx != null && flag != null) {
                Object r = m.invoke(stack, ctx, mc.player, flag);
                if (r instanceof List<?> l)
                    for (Object o : l) if (o instanceof Component c) out.add(c.getString());
                if (!out.isEmpty()) return out;
            }
        } catch (Throwable ignored) { }
        try {
            Object name = Reflect.tryCall(stack, "getHoverName");
            if (name instanceof Component c) out.add(c.getString());
            Object type = staticField("net.minecraft.core.component.DataComponents", "LORE");
            Object lore = type == null ? null : Reflect.tryCall(stack, "get", type);
            Object lines = lore == null ? null : Reflect.tryCall(lore, "lines");
            if (lines instanceof List<?> l)
                for (Object o : l) if (o instanceof Component c) out.add(c.getString());
        } catch (Throwable t) {
            if (!warnedTooltip) {
                warnedTooltip = true;
                TechMinesMod.LOGGER.warn("Could not read item tooltips for the missions screen: {}", t.toString());
            }
        }
        return out;
    }

    private static Object staticField(String className, String field) {
        try { return Class.forName(className).getField(field).get(null); }
        catch (Throwable t) { return null; }
    }

    private static void writeDump(List<List<String>> slots) {
        try {
            Files.createDirectories(DUMP.getParent());
            StringBuilder sb = new StringBuilder("Guild Missions screen, read at "
                    + java.time.Instant.now() + System.lineSeparator());
            int i = 0;
            for (List<String> lines : slots) {
                sb.append(System.lineSeparator()).append("--- item ").append(++i)
                        .append(System.lineSeparator());
                for (String l : lines) sb.append(l).append(System.lineSeparator());
            }
            Files.writeString(DUMP, sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) { }
    }
}
