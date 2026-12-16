package dev.techmines.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DungeonRun {
    public String id = java.util.UUID.randomUUID().toString();
    public String dungeon = "";
    public String difficulty = "";
    public boolean hardcore;
    public long startEpochMs;
    public long endEpochMs;
    /** -1 when the start was never seen (e.g. mod loaded mid-run). */
    public long durationMs = -1;
    /** RUNNING, SUCCESS, FAILED, ABORTED */
    public String result = "RUNNING";
    public boolean frenzyBoosted;
    /** Number of "wave cleared" lines seen during this run. */
    public int waves;
    /** Credits the server paid for completing this run ("+0.55 Credits for completing the dungeon."). */
    public double credits;
    public List<String> rewards = new ArrayList<>();

    transient Set<String> droppedTypes = new HashSet<>();
    transient long startNano;
    transient long endNano;

    public DungeonRun() {}
}
