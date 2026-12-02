package dev.techmines.mod;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Reads the live boss-bar entries, including their displayed title and health/progress value. */
final class BossBarReader {
    record Bar(String id, String title, float progress) {}

    private static final Path LOG = FabricLoader.getInstance().getConfigDir().resolve("techmines").resolve("abilities.log");
    private Object cached, owner;
    private boolean logged;

    /** @return current bars, or null when the overlay could not be read. */
    List<Bar> bars(Minecraft mc) {
        Object gui = mc.gui;
        if (gui == null) return null;
        Object overlay = cached != null && owner == gui ? cached : find(gui);
        if (overlay == null) return null;
        cached = overlay;
        owner = gui;
        Map<?, ?> events = events(overlay);
        if (events == null) return null;
        List<Bar> out = new ArrayList<>();
        for (Map.Entry<?, ?> entry : events.entrySet()) {
            Object event = entry.getValue();
            Object name = Reflect.tryCall(event, "getName");
            if (!(name instanceof Component component)) continue;
            Object value = Reflect.tryCall(event, "getProgress");
            float progress = value instanceof Number n ? n.floatValue() : -1.0f;
            out.add(new Bar(String.valueOf(entry.getKey()), component.getString(), progress));
        }
        return out;
    }

    List<String> titles(Minecraft mc) {
        List<Bar> bars = bars(mc);
        if (bars == null) return null;
        List<String> titles = new ArrayList<>();
        for (Bar bar : bars) titles.add(bar.title());
        return titles;
    }

    private static Map<?, ?> events(Object overlay) {
        Object e = Reflect.field(overlay, "events");
        if (e instanceof Map<?, ?> m) return m;
        for (Class<?> k = overlay.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (!Map.class.isAssignableFrom(f.getType())) continue;
                try { f.setAccessible(true); if (f.get(overlay) instanceof Map<?, ?> m) return m; } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private Object find(Object gui) {
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Object[]> queue = new ArrayDeque<>();
        List<Object> visited = new ArrayList<>();
        queue.add(new Object[]{gui, 0});
        seen.put(gui, true);
        while (!queue.isEmpty()) {
            Object[] item = queue.poll();
            Object o = item[0];
            int depth = (Integer) item[1];
            visited.add(o);
            if (o.getClass().getSimpleName().toLowerCase().contains("boss") && events(o) != null) return o;
            for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    Object v;
                    try { f.setAccessible(true); v = f.get(o); } catch (Throwable t) { continue; }
                    if (v == null) continue;
                    if (v.getClass().getSimpleName().toLowerCase().contains("boss") && events(v) != null) return v;
                    if (depth < 3 && v.getClass().getName().startsWith("net.minecraft.client") && seen.put(v, true) == null) queue.add(new Object[]{v, depth + 1});
                }
            }
        }
        if (!logged) {
            logged = true;
            StringBuilder sb = new StringBuilder("Boss bar overlay not found. Searched:");
            for (int i = 0; i < Math.min(10, visited.size()); i++) {
                sb.append(System.lineSeparator()).append("  ").append(visited.get(i).getClass().getName()).append(" fields:");
                for (Field f : visited.get(i).getClass().getDeclaredFields()) sb.append(' ').append(f.getName()).append(':').append(f.getType().getSimpleName());
            }
            try {
                Files.createDirectories(LOG.getParent());
                Files.writeString(LOG, sb + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception ignored) { }
        }
        return null;
    }
}
