package dev.techmines.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything about how the HUD looks and what it shows (hud.json). */
public class HudSettings {
    public boolean enabled = true;
    /** TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT or BOTTOM_RIGHT. x/y are the distance from that corner in GUI pixels. */
    public String anchor = "TOP_LEFT";
    public int x = 6;
    public int y = 30;
    public double scale = 1.0;
    public double opacity = 1.0;
    public boolean showBackground = true;
    public double backgroundOpacity = 0.45;
    public String backgroundColor = "#000000";
    public String textColor = "#FFFFFF";
    public String valueColor = "#55FFFF";
    public String titleColor = "#FFAA00";
    public int lineSpacing = 2;
    public int padding = 4;
    public boolean showTitle = true;
    public String title = "TECHMINES";
    /** What capsule and module counters show: "runs" (runs since last), "total" (how many you have) or "both". */
    public String rewardMode = "both";
    /** Which runs the personal best / average / run counts cover: "dungeon", "difficulty" or "exact". */
    public String scope = "exact";
    /** Saved line order (block ids). Anything not listed follows in the default order. */
    public List<String> order = new ArrayList<>();
    /** Per-line colour overrides, keyed by line id (e.g. "capsule:cyber", "timer", "mission:mining"). "#RRGGBB". */
    public Map<String, String> labelColors = new LinkedHashMap<>();
    public Map<String, String> valueColors = new LinkedHashMap<>();
    /** Ability ids the player chose to hide (abilities are learned from the boss bars). */
    public List<String> hiddenAbilities = new ArrayList<>();
    /** Master switch: when true every capsule counter is shown; when false only the ones set to true in "capsules". */
    public boolean allCapsules = true;
    public Map<String, Boolean> capsules = new LinkedHashMap<>();
    public Map<String, Boolean> elements = new LinkedHashMap<>();

    // Settings used by the central control GUI.
    public boolean waveClearedNotification = true;
    public boolean abilityCooldownHud = true;
    public int abilityX = 8;
    public int abilityY = 58;
    public double abilityScale = 1.0;
    /** Per-item colour overrides used by the Drops tab. */
    public Map<String, String> itemColors = new LinkedHashMap<>();

    public static final Map<String, Boolean> DEFAULTS = new LinkedHashMap<>();
    public static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();

    private static void d(String id, boolean on, String desc) { DEFAULTS.put(id, on); DESCRIPTIONS.put(id, desc); }

    static {
        d("dungeonName", true, "current/last dungeon name");
        d("difficulty", true, "difficulty next to the name");
        d("hardcore", true, "hardcore marker");
        d("timer", true, "dungeon timer");
        d("waves", true, "waves cleared in the current dungeon");
        d("personalBest", true, "personal best for this dungeon");
        d("averageTime", true, "average successful time for this dungeon");
        d("dungeonRuns", true, "won / failed runs for this dungeon");
        d("credits", true, "credits earned from dungeons (all dungeons)");
        d("dungeonCredits", false, "credits earned from this dungeon");
        d("successfulRuns", true, "total successful runs (all dungeons)");
        d("failedRuns", true, "total failed runs (all dungeons)");
        d("modules", true, "modules: runs since + total, one line");
        d("frenzySince", true, "time since last Dungeon Frenzy");
        d("frenzyActive", false, "Frenzy active / inactive");
        d("frenzyRemaining", true, "Frenzy time left (only while active)");
        d("frenzyBoosted", true, "whether this run is Frenzy boosted");
        d("missionMining", true, "guild mission: mining quest");
        d("missionBoss", true, "guild mission: boss (killing) quest");
        d("missionMisc", true, "guild mission: misc quest (KOTH, dungeons...)");
        d("missionTeam", false, "guild mission: team quest (also needs /tm missions team on)");
        d("missionGlobal", true, "guild mission: global mission + its cycle timer");
        d("abilities", true, "ability cooldowns (all of them; hide one with /tm hud ability hide <name>)");
        d("autoFish", true, "Auto Fish status");
        d("fishingSession", false, "time Auto Fish has been on");
        d("fishingCatches", false, "catches (or bites seen in test mode)");
    }

    public boolean isOn(String id) {
        Boolean b = elements.get(id);
        return b != null ? b : DEFAULTS.getOrDefault(id, false);
    }

    /** Case-insensitive lookup of an element id, or null. */
    public static String canonical(String id) {
        for (String k : DEFAULTS.keySet()) if (k.equalsIgnoreCase(id)) return k;
        return null;
    }
}
