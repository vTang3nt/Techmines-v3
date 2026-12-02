package dev.techmines.core;

import java.util.LinkedHashMap;
import java.util.Map;

public class MissionFile {
    public MissionSettings settings = new MissionSettings();
    public Map<String, MissionLane> lanes = new LinkedHashMap<>();
    public long lastSyncEpochMs;
    /** How many times the GUI was read, how many lanes could be compared with our own count, and how many disagreed. */
    public int syncs;
    public int compared;
    public int mismatches;
}
