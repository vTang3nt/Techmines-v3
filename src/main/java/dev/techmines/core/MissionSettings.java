package dev.techmines.core;

/** Guild missions options (inside missions.json). */
public class MissionSettings {
    public boolean enabled = true;
    /** Normal quests come back this long after the quest in that slot is completed. Only an estimate until the GUI is opened. */
    public int normalCooldownSec = 270;
    public int teamCooldownSec = 1200;
    /** Team quests are known to reset unreliably, so they are only shown/tracked if you turn this on. */
    public boolean trackTeam = false;
    /** Regex (matched after small-caps are folded to plain letters) for "Global mission has been reset! Check your /missions." */
    public String globalResetPattern = "global missions? (?:has|have)(?: been)? reset";
    /** Minimum gap between two KOTH credit lines for them to count as separate seconds. */
    public int kothMinGapMs = 800;
    /** Count any "+N credits" action bar line as KOTH time (the wording is not always "Near KoTH"). */
    public boolean kothAnyCreditsLine = true;
}
