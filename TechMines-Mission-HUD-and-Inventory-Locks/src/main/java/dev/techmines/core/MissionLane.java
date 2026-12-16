package dev.techmines.core;

/** One mission slot: MINING, KILLING (bosses), MISC, TEAM or GLOBAL. */
public class MissionLane {
    public String type = "";
    /** ACTIVE, COMPLETE, COOLDOWN or STALE (needs the GUI opened again). */
    public String status = "STALE";
    public String description = "";
    /** MINE, KILL, KOTH, DUNGEON or UNKNOWN, worked out from the quest text. */
    public String kind = "UNKNOWN";
    /** Block, boss or dungeon name taken from the quest text. */
    public String subject = "";
    public String difficulty = "";
    public String unit = "";
    public double progress;
    public double goal;
    public double reward;
    /** COOLDOWN lanes: when the next quest should appear (estimate, the GUI only shows whole minutes). */
    public long cooldownEndsEpochMs;
    /** GLOBAL lane: when the global mission cycles. */
    public long cycleEndsEpochMs;
    public long syncedEpochMs;
    /** True when the completion came from our own counting (the GUI has not confirmed it yet). */
    public boolean localCompleted;
}
