package dev.techmines.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Turns the current statistics into the lines the HUD draws. No Minecraft code, so it can be tested. */
public final class HudModel {
    public enum Kind { NORMAL, GOOD, BAD, WARN }

    /** labelRgb / valueRgb are -1 unless the player gave that line its own colour. */
    public record HudLine(String label, String value, Kind kind, int labelRgb, int valueRgb) {
        public HudLine(String label, String value, Kind kind) { this(label, value, kind, -1, -1); }
    }
    public record FishingInfo(boolean enabled, boolean testMode, int catches, long sessionMs) {
        public static final FishingInfo OFF = new FishingInfo(false, true, 0, 0);
    }

    private static final String CAPSULE = "capsule:";
    private static final String MISSION = "mission:";
    private static final String ABILITY = "ability:";
    private static final Map<String, String> MISSION_ELEMENT = new LinkedHashMap<>();
    static {
        MISSION_ELEMENT.put("MINING", "missionMining");
        MISSION_ELEMENT.put("KILLING", "missionBoss");
        MISSION_ELEMENT.put("MISC", "missionMisc");
        MISSION_ELEMENT.put("TEAM", "missionTeam");
        MISSION_ELEMENT.put("GLOBAL", "missionGlobal");
    }

    private HudModel() {}

    /** Every block id in its default order (capsules and abilities depend on what exists). */
    public static List<String> defaultOrder(TechMinesCore core) {
        List<String> l = new ArrayList<>(List.of("dungeon", "timer", "waves", "personalBest", "averageTime", "dungeonRuns", "successfulRuns", "failedRuns", "credits", "dungeonCredits"));
        LinkedHashSet<String> ids = new LinkedHashSet<>(core.detection.capsuleTypes.keySet());
        ids.addAll(core.capsules.capsules.keySet());
        for (String id : ids) l.add(CAPSULE + id);
        l.add("modules");
        for (String type : MISSION_ELEMENT.keySet()) l.add(MISSION + type.toLowerCase());
        for (String id : core.abilities.data().known.keySet()) l.add(ABILITY + id);
        l.addAll(List.of("frenzySince", "frenzyActive", "frenzyRemaining", "frenzyBoosted", "autoFish", "fishingSession", "fishingCatches"));
        return l;
    }

    /** Default order with the user's saved order applied on top. */
    public static List<String> effectiveOrder(TechMinesCore core) {
        List<String> def = defaultOrder(core);
        List<String> out = new ArrayList<>();
        for (String id : core.hud.order) if (def.contains(id) && !out.contains(id)) out.add(id);
        for (String id : def) if (!out.contains(id)) out.add(id);
        return out;
    }

    /** Resolves what the player typed ("cyber", "modules", "timer", "mining", "crescent rend", "capsule:6star") to a line id, or null. */
    public static String resolveBlock(TechMinesCore core, String input) {
        String in = input.trim();
        List<String> def = defaultOrder(core);
        for (String id : def) if (id.equalsIgnoreCase(in)) return id;
        String el = HudSettings.canonical(in);
        if (el != null) {
            if (el.equals("dungeonName") || el.equals("difficulty") || el.equals("hardcore")) return "dungeon";
            for (var e : MISSION_ELEMENT.entrySet()) if (e.getValue().equals(el)) return MISSION + e.getKey().toLowerCase();
            return el.equals("abilities") ? null : el;
        }
        String n = MissionParser.norm(in);
        for (String id : def) {
            if (id.startsWith(CAPSULE) && id.substring(CAPSULE.length()).equalsIgnoreCase(in)) return id;
            if (id.startsWith(ABILITY) && id.substring(ABILITY.length()).equals(n)) return id;
        }
        for (String type : MISSION_ELEMENT.keySet()) if (type.equalsIgnoreCase(in) || (type.equals("KILLING") && in.equalsIgnoreCase("boss"))) return MISSION + type.toLowerCase();
        return null;
    }

    public static String blockName(TechMinesCore core, String id) {
        if (id.startsWith(CAPSULE)) return core.detection.displayName(id.substring(CAPSULE.length()));
        if (id.startsWith(ABILITY)) return core.abilities.data().known.getOrDefault(id.substring(ABILITY.length()), id) + " (ability)";
        if (id.startsWith(MISSION)) {
            String t = id.substring(MISSION.length());
            return (t.equals("killing") ? "Boss" : Character.toUpperCase(t.charAt(0)) + t.substring(1)) + " mission";
        }
        String words = id.replaceAll("([a-z])([A-Z])", "$1 $2"); // personalBest -> Personal Best
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    public static List<HudLine> build(TechMinesCore core, FishingInfo fish) {
        HudSettings h = core.hud;
        List<HudLine> out = new ArrayList<>();
        if (!h.enabled) return out;
        if (fish == null) fish = FishingInfo.OFF;

        DungeonRun cur = core.activeRun();
        DungeonRun shown = cur != null ? cur : core.lastRun();
        var st = core.stats;
        String scope = h.scope == null ? "exact" : h.scope;
        DungeonStatistics.RunStats rs = st.statsFor(scope, shown);
        Map<String, HudLine> b = new LinkedHashMap<>();

        // ---- dungeon (name + difficulty + hardcore share one line)
        List<String> parts = new ArrayList<>();
        if (shown != null) {
            if (h.isOn("dungeonName") && !shown.dungeon.isEmpty()) parts.add(shown.dungeon);
            if (h.isOn("difficulty") && !shown.difficulty.isEmpty() && !shown.difficulty.equals("Unknown")) parts.add("[" + shown.difficulty + "]");
            if (h.isOn("hardcore") && shown.hardcore) parts.add("\u2620 Hardcore");
        } else if (h.isOn("dungeonName")) parts.add("\u2014");
        if (!parts.isEmpty()) b.put("dungeon", new HudLine("Dungeon: ", String.join(" ", parts), Kind.NORMAL));

        if (h.isOn("timer")) {
            long ms = core.timerRunning() ? core.currentElapsedMs() : core.lastElapsedMs();
            b.put("timer", new HudLine("Time: ", ms <= 0 && !core.timerRunning() ? "--:--" : Fmt.duration(ms), core.timerRunning() ? Kind.WARN : Kind.NORMAL));
        }
        if (h.isOn("waves") && cur != null) b.put("waves", new HudLine("Waves Cleared: ", String.valueOf(cur.waves), Kind.NORMAL));
        if (h.isOn("personalBest")) b.put("personalBest", new HudLine("Personal Best: ", Fmt.duration(rs == null ? -1 : rs.pbMs), Kind.NORMAL));
        if (h.isOn("averageTime")) b.put("averageTime", new HudLine("Average Time: ", Fmt.duration(rs == null ? -1 : rs.avgMs()), Kind.NORMAL));
        if (h.isOn("dungeonRuns")) {
            int w = rs == null ? 0 : rs.success, f = rs == null ? 0 : rs.failed;
            b.put("dungeonRuns", new HudLine("This Dungeon: ", w + " won / " + f + " failed", Kind.NORMAL));
        }
        if (h.isOn("successfulRuns")) b.put("successfulRuns", new HudLine("Successful Runs: ", String.valueOf(st.totalSuccess), Kind.GOOD));
        if (h.isOn("failedRuns")) b.put("failedRuns", new HudLine("Failed Runs: ", String.valueOf(st.totalFailed), Kind.BAD));
        if (h.isOn("credits")) b.put("credits", new HudLine("Dungeon Credits: ", Fmt.credits(st.totalCredits), Kind.NORMAL));
        if (h.isOn("dungeonCredits")) b.put("dungeonCredits", new HudLine("Credits (This Dungeon): ", Fmt.credits(rs == null ? 0 : rs.credits), Kind.NORMAL));

        // ---- capsules (display only; detection never depends on this)
        for (var e : core.capsules.capsules.entrySet()) {
            String id = e.getKey();
            if (!(h.allCapsules || h.capsules.getOrDefault(id, false))) continue;
            b.put(CAPSULE + id, new HudLine(core.detection.displayName(id) + ": ", reward(e.getValue(), h.rewardMode), Kind.NORMAL));
        }

        // ---- modules: ONE line
        if (h.isOn("modules")) b.put("modules", new HudLine("Modules: ", reward(core.modules, h.rewardMode), Kind.NORMAL));

        // ---- guild missions
        for (var ln : core.missions.lines()) {
            String el = MISSION_ELEMENT.get(ln.type());
            if (el != null && h.isOn(el)) b.put(MISSION + ln.type().toLowerCase(), new HudLine(ln.label(), ln.value(), ln.kind()));
        }

        // ---- ability cooldowns (names learned from the boss bars)
        if (h.isOn("abilities")) {
            for (var a : core.abilities.lines()) {
                if (h.hiddenAbilities.contains(a.id())) continue;
                boolean cooling = a.remainingMs() > 0;
                b.put(ABILITY + a.id(), new HudLine(a.name() + ": ", cooling ? abilityTime(a.remainingMs()) : "READY", cooling ? Kind.WARN : Kind.GOOD));
            }
        }

        // ---- frenzy
        if (h.isOn("frenzySince")) {
            long s = core.sinceLastFrenzyMs();
            String v = s < 0 ? "never" : Fmt.duration(s) + (core.frenzyAwayMs() > 5 * 60_000L ? "*" : "");
            b.put("frenzySince", new HudLine("Last Dungeon Frenzy: ", v, Kind.NORMAL));
        }
        boolean active = core.frenzyActive();
        if (h.isOn("frenzyActive")) b.put("frenzyActive", new HudLine("Frenzy: ", active ? "ACTIVE" : "Inactive", active ? Kind.GOOD : Kind.NORMAL));
        if (h.isOn("frenzyRemaining") && active) b.put("frenzyRemaining", new HudLine("DUNGEON FRENZY ACTIVE: ", Fmt.duration(core.frenzyRemainingMs()), Kind.WARN));
        if (h.isOn("frenzyBoosted") && cur != null) b.put("frenzyBoosted", new HudLine("Frenzy Boosted: ", cur.frenzyBoosted ? "Yes" : "No", cur.frenzyBoosted ? Kind.GOOD : Kind.NORMAL));

        // ---- fishing
        if (h.isOn("autoFish")) {
            String v = !fish.enabled() ? "OFF" : fish.testMode() ? "ON (test)" : "ON (live)";
            b.put("autoFish", new HudLine("Auto Fish: ", v, !fish.enabled() ? Kind.NORMAL : fish.testMode() ? Kind.WARN : Kind.GOOD));
        }
        if (h.isOn("fishingSession") && fish.enabled()) b.put("fishingSession", new HudLine("Fishing Time: ", Fmt.duration(fish.sessionMs()), Kind.NORMAL));
        if (h.isOn("fishingCatches")) b.put("fishingCatches", new HudLine(fish.testMode() ? "Bites Seen: " : "Catches: ", String.valueOf(fish.catches()), Kind.NORMAL));

        for (String id : effectiveOrder(core)) {
            HudLine l = b.get(id);
            if (l == null) continue;
            int lc = parseRgb(h.labelColors.get(id), -1), vc = parseRgb(h.valueColors.get(id), parseRgb(h.itemColors.get(id), -1));
            out.add(new HudLine(l.label(), l.value(), l.kind(), lc, vc));
        }
        return out;
    }

    /** "24 runs (3 total)", "24 runs" or "3 total", depending on the chosen mode. */
    static String reward(RewardStat r, String mode) {
        int runs = r == null ? 0 : r.runsSince, total = r == null ? 0 : r.total;
        String since = runs + (runs == 1 ? " run" : " runs");
        if ("runs".equals(mode)) return since;
        if ("total".equals(mode)) return total + " total";
        return since + " (" + total + " total)";
    }

    /** Whole seconds (rounded up) under a minute, otherwise M:SS. */
    public static String abilityTime(long ms) {
        long s = (ms + 999) / 1000;
        return s < 60 ? s + "s" : Fmt.duration(s * 1000);
    }

    /** "#RRGGBB" to 0xRRGGBB, or the default when invalid. */
    public static int parseRgb(String s, int def) {
        try {
            String t = s == null ? "" : s.trim();
            if (t.startsWith("#")) t = t.substring(1);
            if (t.length() != 6) return def;
            return Integer.parseInt(t, 16);
        } catch (Exception e) { return def; }
    }

    public static int argb(int rgb, double alpha) {
        int a = (int) Math.round(Math.max(0.04, Math.min(1.0, alpha)) * 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    public static int kindColor(Kind k, int normal) {
        return switch (k) { case GOOD -> 0x55FF55; case BAD -> 0xFF5555; case WARN -> 0xFFAA00; default -> normal; };
    }
}
