package dev.techmines.core;

public class FrenzyStats {
    /** Wall-clock time of the last STANDALONE Frenzy announcement. 0 = never. */
    public long lastFrenzyEpochMs;
    public long activeUntilEpochMs;
    public int lastDurationSec;
    public int totalFrenzies;
    /** Last time the mod was running in a world (used to notice time spent away). */
    public long lastOnlineEpochMs;
    /** Time since the last Frenzy that you were NOT online for, so a Frenzy may have been missed. */
    public long awayMs;
}
