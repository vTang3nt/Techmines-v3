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
 * Reads the open "Guild Missions" chest screen: for every item, its name plus tooltip lines as plain strings.
 * The core does all the interpreting. Each time the screen's content changes it is re-synced, and the raw contents
 * are saved to config/techmines/missions_dump.txt so the exact text the server sends can always be inspected.
 */
final class MissionReader {
    private static final Path DUMP = FabricLoader.getInstance().getConfigDir().resolve("techmines").resolve("missions_dump.txt");
    private String lastSignature = "";
    private int ticks;
    private boolean warnedTooltip;

    void tick(Minecraft mc, TechMinesCore core) {
        if (++ticks % 10 != 0 || mc.player == null) return;
        List<List<String>> slots = read(mc);
        if (slots == null) { lastSignature = ""; return; }
        String sig = slots.toString();
        if (sig.equals(lastSignature)) return;
        lastSignature = sig;
        writeDump(slots);
        core.missionSync(slots);
    }

    /** @return the chest slots as [name, lore...] lists, or null if the open screen is not the missions screen. */
    private List<List<String>> read(Minecraft mc) {
        // Depending on the 26.x mappings, the active screen may be exposed by Minecraft itself
        // or by its Gui instance. Try both rather than silently assuming one owner.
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
        int chest = Math.max(0, slots.size() - 36); // the last 36 slots are the player's own inventory
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < chest; i++) {
            Object stack = Reflect.tryCall(slots.get(i), "getItem");
            if (stack == null || Boolean.TRUE.equals(Reflect.tryCall(stack, "isEmpty"))) continue;
            List<String> lines = tooltip(mc, stack);
            if (!lines.isEmpty()) out.add(lines);
        }
        return out;
    }

    /** Item name first, then every lore line. Tries the real tooltip first, then the lore component directly. */
    private List<String> tooltip(Minecraft mc, Object stack) {
        List<String> out = new ArrayList<>();
        try {
            Object ctx = staticField("net.minecraft.world.item.Item$TooltipContext", "EMPTY");
            Object flag = staticField("net.minecraft.world.item.TooltipFlag$Default", "NORMAL");
            Method m = Reflect.method(stack.getClass(), "getTooltipLines", 3);
            if (m != null && ctx != null && flag != null) {
                Object r = m.invoke(stack, ctx, mc.player, flag);
                if (r instanceof List<?> l) for (Object o : l) if (o instanceof Component c) out.add(c.getString());
                if (!out.isEmpty()) return out;
            }
        } catch (Throwable ignored) { }
        try {
            Object name = Reflect.tryCall(stack, "getHoverName");
            if (name instanceof Component c) out.add(c.getString());
            Object type = staticField("net.minecraft.core.component.DataComponents", "LORE");
            Object lore = type == null ? null : Reflect.tryCall(stack, "get", type);
            Object lines = lore == null ? null : Reflect.tryCall(lore, "lines");
            if (lines instanceof List<?> l) for (Object o : l) if (o instanceof Component c) out.add(c.getString());
        } catch (Throwable t) {
            if (!warnedTooltip) { warnedTooltip = true; TechMinesMod.LOGGER.warn("Could not read item tooltips for the missions screen: {}", t.toString()); }
        }
        return out;
    }

    private static Object staticField(String className, String field) {
        try { return Class.forName(className).getField(field).get(null); } catch (Throwable t) { return null; }
    }

    private static void writeDump(List<List<String>> slots) {
        try {
            Files.createDirectories(DUMP.getParent());
            StringBuilder sb = new StringBuilder("Guild Missions screen, read at " + java.time.Instant.now() + System.lineSeparator());
            int i = 0;
            for (List<String> lines : slots) {
                sb.append(System.lineSeparator()).append("--- item ").append(++i).append(System.lineSeparator());
                for (String l : lines) sb.append(l).append(System.lineSeparator());
            }
            Files.writeString(DUMP, sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) { }
    }
}
