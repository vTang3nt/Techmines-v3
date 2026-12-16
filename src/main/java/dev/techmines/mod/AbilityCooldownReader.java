package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads ability timer labels from the live boss-bar overlay. Uses reflection because the overlay's backing map is private. */
final class AbilityCooldownReader {
    private static final Pattern TIMER = Pattern.compile("^(.+?)\\s*[-–:]\\s*(\\d+)\\s*s$", Pattern.CASE_INSENSITIVE);
    private static long lastReadMs;
    private static List<String> cached = List.of();
    private AbilityCooldownReader() {}

    static synchronized List<String> read() {
        long now = System.currentTimeMillis();
        if (now - lastReadMs < 150) return cached;
        lastReadMs = now;
        List<String> out = new ArrayList<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            Object overlay = Reflect.tryCall(mc.gui, "getBossOverlay");
            if (overlay == null) overlay = Reflect.field(mc.gui, "bossOverlay");
            if (overlay == null) return out;
            Map<?,?> map = findBossMap(overlay);
            if (map == null) return out;
            for (Object event : map.values()) {
                Object name = Reflect.tryCall(event, "getName");
                if (name == null) name = Reflect.tryCall(event, "name");
                String text = name instanceof Component c ? c.getString() : name == null ? "" : String.valueOf(name);
                text = text.replaceAll("§.", "").trim();
                Matcher m = TIMER.matcher(text);
                if (m.matches()) out.add(m.group(1).trim() + "  " + m.group(2) + "s");
            }
        } catch (Throwable ignored) { }
        cached = List.copyOf(out);
        return cached;
    }

    private static Map<?,?> findBossMap(Object overlay) {
        for (Class<?> c=overlay.getClass(); c!=null; c=c.getSuperclass()) {
            for (Field f:c.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object value=f.get(overlay);
                    if (value instanceof Map<?,?> map && !map.isEmpty()) {
                        Object first=map.values().iterator().next();
                        if (first!=null && (Reflect.method(first.getClass(),"getName",0)!=null || Reflect.method(first.getClass(),"name",0)!=null)) return map;
                    }
                } catch (Throwable ignored) { }
            }
        }
        return null;
    }
}
