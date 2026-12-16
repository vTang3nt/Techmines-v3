package dev.techmines.mod;

import dev.techmines.core.TechMinesCore;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Correlates a boss-bar disappearing, a recent hit on that named entity, and its reward entering inventory. */
final class BossKillTracker {
    private static final long MIN_BAR_AGE_NS = 1_500_000_000L;
    private static final long ATTACK_WINDOW_NS = 45_000_000_000L;
    private static final long REWARD_WINDOW_NS = 12_000_000_000L;
    private static final Pattern ABILITY_BAR = Pattern.compile(
            "^[\\p{L}][\\p{L}'’ ]{1,38}?\\s+[-–—]\\s+\\d+(?:\\.\\d+)?\\s*[dhms](?:\\s*\\d+(?:\\.\\d+)?\\s*[dhms])*$",
            Pattern.CASE_INSENSITIVE);

    private record SeenBoss(String title, long firstSeen) {}
    private record PendingBoss(String title, long expires, Map<String, Integer> baseline) {}

    private final Map<String, SeenBoss> active = new HashMap<>();
    private final Map<String, Long> lastAttacks = new HashMap<>();
    private final List<PendingBoss> pending = new ArrayList<>();
    private Map<String, Integer> previousInventory;

    void onAttack(String entityName) {
        String target = norm(entityName);
        if (target.isEmpty()) return;
        long now = System.nanoTime();
        for (SeenBoss boss : active.values()) {
            String title = norm(boss.title());
            if (title.equals(target) || title.contains(target) || target.contains(title)) {
                lastAttacks.put(title, now);
            }
        }
    }

    void tick(Minecraft mc, List<BossBarReader.Bar> bars, TechMinesCore core, Consumer<String> notify) {
        if (mc.player == null) {
            active.clear();
            pending.clear();
            lastAttacks.clear();
            previousInventory = null;
            return;
        }

        Map<String, Integer> inventory = inventory(mc);
        if (previousInventory == null) previousInventory = inventory;
        long now = System.nanoTime();

        if (bars != null) {
            Map<String, SeenBoss> next = new HashMap<>();
            for (BossBarReader.Bar bar : bars) {
                String title = clean(bar.title());
                if (title.isBlank() || ABILITY_BAR.matcher(title).matches()) continue;
                SeenBoss old = active.get(bar.id());
                next.put(bar.id(), old == null ? new SeenBoss(title, now) : new SeenBoss(title, old.firstSeen()));
            }

            for (Map.Entry<String, SeenBoss> entry : active.entrySet()) {
                if (next.containsKey(entry.getKey())) continue;
                SeenBoss boss = entry.getValue();
                String key = norm(boss.title());
                Long attacked = lastAttacks.get(key);
                if (now - boss.firstSeen() >= MIN_BAR_AGE_NS && attacked != null && now - attacked <= ATTACK_WINDOW_NS) {
                    pending.add(new PendingBoss(boss.title(), now + REWARD_WINDOW_NS, previousInventory));
                }
                lastAttacks.remove(key);
            }
            active.clear();
            active.putAll(next);
        }

        for (int i = pending.size() - 1; i >= 0; i--) {
            PendingBoss candidate = pending.get(i);
            if (now > candidate.expires()) {
                pending.remove(i);
                continue;
            }
            String reward = newReward(candidate, inventory);
            if (reward != null) {
                pending.remove(i);
                core.onBossKillDetected(candidate.title());
                notify.accept("§b[TechMines]§r Boss defeated: §f" + candidate.title() + " §7→ reward: §a" + titleCase(reward));
            }
        }
        previousInventory = inventory;
    }

    private static String newReward(PendingBoss boss, Map<String, Integer> current) {
        for (Map.Entry<String, Integer> entry : current.entrySet()) {
            int before = boss.baseline().getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > before && sharesName(boss.title(), entry.getKey())) return entry.getKey();
        }
        return null;
    }

    private static String titleCase(String text) {
        StringBuilder out = new StringBuilder();
        for (String word : text.split(" ")) {
            if (word.isEmpty()) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    private static boolean sharesName(String boss, String reward) {
        Set<String> bossWords = words(boss);
        Set<String> rewardWords = words(reward);
        bossWords.retainAll(rewardWords);
        return !bossWords.isEmpty();
    }

    private static Set<String> words(String text) {
        Set<String> out = new HashSet<>();
        for (String word : norm(text).split(" ")) if (word.length() >= 4) out.add(word);
        return out;
    }

    private static Map<String, Integer> inventory(Minecraft mc) {
        Map<String, Integer> counts = new HashMap<>();
        Object inv = Reflect.tryCall(mc.player, "getInventory");
        Object slots = Reflect.field(inv, "items");
        if (!(slots instanceof List<?> list)) return counts;
        for (Object stack : list) {
            if (stack == null) continue;
            Object countValue = Reflect.tryCall(stack, "getCount");
            int count = countValue instanceof Number n ? n.intValue() : 0;
            if (count <= 0) continue;
            Object name = Reflect.tryCall(stack, "getHoverName");
            if (name instanceof Component component) {
                String key = norm(component.getString());
                if (!key.isBlank()) counts.merge(key, count, Integer::sum);
            }
        }
        return counts;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("§.", "").trim();
    }

    private static String norm(String s) {
        return clean(s).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
    }
}
