package dev.techmines.core;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class DungeonStatistics {
    public int totalSuccess;
    /** Credits earned from completing dungeons (all dungeons). */
    public double totalCredits;
    public int totalFailed;
    /** Time across all runs whose duration is known (successful and failed). */
    public long totalTimeMs;
    public long successTimeMs;
    public int timedSuccess;
    public long overallPbMs = -1;
    public long hardcorePbMs = -1;
    public long normalPbMs = -1;
    public Map<String, Long> pbByDungeon = new LinkedHashMap<>();
    public Map<String, Long> pbByDifficulty = new LinkedHashMap<>();
    public Map<String, Long> pbByCombo = new LinkedHashMap<>();

    public record PbResult(boolean comboPb, long previousComboPb) {}

    /** Per-scope numbers. Scopes: "dungeon" (all difficulties), "difficulty" (dungeon + difficulty), "exact" (dungeon + difficulty + hardcore). */
    public static class RunStats {
        public int success, failed, timedSuccess;
        public long successTimeMs;
        public long pbMs = -1;
        public double credits;
        public long avgMs() { return timedSuccess == 0 ? -1 : successTimeMs / timedSuccess; }
    }
    public Map<String, RunStats> byScope = new LinkedHashMap<>();

    public static String scopeKey(String scope, String dungeon, String difficulty, boolean hardcore) {
        String d = dungeon.toLowerCase(Locale.ROOT), f = difficulty.toLowerCase(Locale.ROOT);
        return switch (scope) {
            case "dungeon" -> "D:" + d;
            case "difficulty" -> "DD:" + d + "|" + f;
            default -> "DDH:" + d + "|" + f + "|" + (hardcore ? "hardcore" : "normal");
        };
    }

    /** Stats for a run's dungeon at the given scope, or null if that dungeon has no recorded runs. */
    public RunStats statsFor(String scope, DungeonRun r) {
        if (r == null || r.dungeon.isEmpty()) return null;
        return byScope.get(scopeKey(scope, r.dungeon, r.difficulty, r.hardcore));
    }

    private void touch(DungeonRun r, boolean ok) {
        if (r.dungeon == null || r.dungeon.isBlank()) return;
        for (String scope : new String[]{"dungeon", "difficulty", "exact"}) {
            RunStats s = byScope.computeIfAbsent(scopeKey(scope, r.dungeon, r.difficulty, r.hardcore), k -> new RunStats());
            if (ok) {
                s.success++;
                if (r.durationMs > 0) {
                    s.successTimeMs += r.durationMs; s.timedSuccess++;
                    if (s.pbMs < 0 || r.durationMs < s.pbMs) s.pbMs = r.durationMs;
                }
            } else s.failed++;
        }
    }

    /** Adds credits earned by a completed run to the run, the grand total and every per-dungeon scope. */
    public void addCredits(DungeonRun r, double amount) {
        if (amount <= 0) return;
        r.credits += amount;
        totalCredits += amount;
        if (r.dungeon == null || r.dungeon.isBlank()) return;
        for (String scope : new String[]{"dungeon", "difficulty", "exact"})
            byScope.computeIfAbsent(scopeKey(scope, r.dungeon, r.difficulty, r.hardcore), k -> new RunStats()).credits += amount;
    }

    /** Rebuilds the per-dungeon numbers from saved history (used once when upgrading an older stats file). */
    public void rebuildScopes(java.util.List<DungeonRun> runs) {
        byScope.clear();
        for (DungeonRun r : runs) {
            if ("SUCCESS".equals(r.result)) {
                touch(r, true);
                if (r.credits > 0 && r.dungeon != null && !r.dungeon.isBlank())
                    for (String scope : new String[]{"dungeon", "difficulty", "exact"})
                        byScope.get(scopeKey(scope, r.dungeon, r.difficulty, r.hardcore)).credits += r.credits;
            }
            else if ("FAILED".equals(r.result)) touch(r, false);
        }
    }

    public static String comboKey(String dungeon, String difficulty, boolean hardcore) {
        return dungeon.toLowerCase(Locale.ROOT) + "|" + difficulty.toLowerCase(Locale.ROOT) + "|" + (hardcore ? "hardcore" : "normal");
    }

    public PbResult recordSuccess(DungeonRun r) {
        touch(r, true);
        totalSuccess++;
        if (r.durationMs <= 0) return new PbResult(false, -1);
        totalTimeMs += r.durationMs;
        successTimeMs += r.durationMs;
        timedSuccess++;
        if (overallPbMs < 0 || r.durationMs < overallPbMs) overallPbMs = r.durationMs;
        if (r.hardcore) { if (hardcorePbMs < 0 || r.durationMs < hardcorePbMs) hardcorePbMs = r.durationMs; }
        else { if (normalPbMs < 0 || r.durationMs < normalPbMs) normalPbMs = r.durationMs; }
        improve(pbByDungeon, r.dungeon.toLowerCase(Locale.ROOT), r.durationMs);
        improve(pbByDifficulty, r.difficulty.toLowerCase(Locale.ROOT), r.durationMs);
        String key = comboKey(r.dungeon, r.difficulty, r.hardcore);
        long prev = pbByCombo.getOrDefault(key, -1L);
        boolean better = improve(pbByCombo, key, r.durationMs);
        return new PbResult(better, prev);
    }

    public void recordFailed(DungeonRun r) {
        touch(r, false);
        totalFailed++;
        if (r.durationMs > 0) totalTimeMs += r.durationMs;
    }

    public long averageMs() { return timedSuccess == 0 ? -1 : successTimeMs / timedSuccess; }

    public long pbFor(String dungeon, String difficulty, boolean hardcore) {
        return pbByCombo.getOrDefault(comboKey(dungeon, difficulty, hardcore), -1L);
    }

    private static boolean improve(Map<String, Long> map, String key, long ms) {
        Long cur = map.get(key);
        if (cur == null || ms < cur) { map.put(key, ms); return true; }
        return false;
    }
}
