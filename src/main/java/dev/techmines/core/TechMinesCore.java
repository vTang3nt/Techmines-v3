package dev.techmines.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * All TechMines logic with no Minecraft dependency. Feed it chat via onChat(); it returns short readout lines
 * (legacy colour codes) for the caller to display. Thread-safe (synchronized).
 */
public final class TechMinesCore {
    private static final long BONUS_WINDOW_NS = 5_000_000_000L;
    private static final long BONUS_LATE_NS = 20_000_000_000L;
    private static final Pattern INTEREST = Pattern.compile("dungeon|rare drop|frenzy|module|capsule|is slain|credits|mission|quest|koth|wave|has (looted|won|found|received|been reforged)|you have enchanted|you found .*key|key waiting|reforg", Pattern.CASE_INSENSITIVE);

    private final Path dir;
    private final Clock clock;
    private final Consumer<String> log;

    public Settings settings;
    public DetectionConfig detection;
    public DungeonStatistics stats;
    public HistoryFile history;
    public CapsuleStatistics capsules;
    public RewardStat modules;
    public FrenzyStats frenzy;
    public HudSettings hud;
    public MissionTracker missions;
    public AbilityTracker abilities;

    private final DungeonTimer timer = new DungeonTimer();
    private DungeonRun active;
    private DungeonRun lastSuccess;
    private long lastSuccessEndNano;
    private long lastElapsedMs;
    private long bonusSeenNano;
    private boolean bonusPending;
    private final Map<String, Long> recent = new HashMap<>();
    private static final long PENDING_NS = 30_000_000_000L;
    private record Pending(RewardDetector.Drop drop, long nano) {}
    private final List<Pending> pending = new ArrayList<>();
    private static final Pattern OVERLAY_INTEREST = Pattern.compile("credit|koth|mission|quest|hill|\\+\\s*\\d", Pattern.CASE_INSENSITIVE);
    private String lastOverlay = "";
    private int overlayLogged;
    private static final long PAIR_NS = 15_000_000_000L;
    private static final long CONFIRM_NS = 30_000_000_000L;
    private long slainNano = -1, creditsNano = -1;
    private boolean lastSuccessViaClear, lastSuccessConfirmed;
    private double pendingCredits;
    private long pendingCreditsNano;
    private static final long CREDITS_WINDOW_NS = 30_000_000_000L;
    private long lastAutoSaveNano;
    private long waveNoticeUntilNano;
    private int waveNoticeNumber;

    public TechMinesCore(Path dir, Clock clock, Consumer<String> log) {
        this.dir = dir;
        this.clock = clock;
        this.log = log;
        load();
        lastAutoSaveNano = clock.nanoTime();
    }

    // ------------------------------------------------------------------ persistence

    private Path f(String n) { return dir.resolve(n); }

    private void load() {
        settings = JsonStorage.load(f("settings.json"), Settings.class, Settings::new, log);
        detection = JsonStorage.load(f("detection.json"), DetectionConfig.class, DetectionConfig::defaults, log);
        if (detection.version < DetectionConfig.CURRENT_VERSION) {
            log.accept("detection.json is from an older version; replacing it with the new defaults");
            detection = DetectionConfig.defaults();
        }
        detection.compile(log);
        stats = JsonStorage.load(f("dungeon_statistics.json"), DungeonStatistics.class, DungeonStatistics::new, log);
        history = JsonStorage.load(f("dungeon_history.json"), HistoryFile.class, HistoryFile::new, log);
        capsules = JsonStorage.load(f("capsule_statistics.json"), CapsuleStatistics.class, CapsuleStatistics::new, log);
        modules = JsonStorage.load(f("module_statistics.json"), RewardStat.class, RewardStat::new, log);
        frenzy = JsonStorage.load(f("frenzy_statistics.json"), FrenzyStats.class, FrenzyStats::new, log);
        hud = JsonStorage.load(f("hud.json"), HudSettings.class, HudSettings::new, log);
        missions = new MissionTracker(JsonStorage.load(f("missions.json"), MissionFile.class, MissionFile::new, log), clock, this::missionLog);
        abilities = new AbilityTracker(JsonStorage.load(f("abilities.json"), AbilityFile.class, AbilityFile::new, log), clock);
        ensureCounters();
        if (stats.byScope.isEmpty() && !history.runs.isEmpty()) stats.rebuildScopes(history.runs);
        saveAll();
    }

    private void ensureCounters() {
        for (String id : detection.capsuleTypes.keySet()) capsules.capsules.computeIfAbsent(id, k -> new RewardStat());
    }

    private void saveDungeon() { JsonStorage.save(f("dungeon_statistics.json"), stats, log); JsonStorage.save(f("dungeon_history.json"), history, log); }
    private void saveRewards() { JsonStorage.save(f("capsule_statistics.json"), capsules, log); JsonStorage.save(f("module_statistics.json"), modules, log); }
    public synchronized String addCustomCapsule(String name) {
        String id = detection.addCustomCapsule(name);
        detection.compile(log);
        capsules.capsules.putIfAbsent(id, new RewardStat());
        hud.capsules.put(id, true);
        JsonStorage.save(f("detection.json"), detection, log);
        saveRewards();
        saveHud();
        return id;
    }

    public synchronized boolean removeCustomCapsule(String id) {
        if (!detection.removeCustomCapsule(id)) return false;
        detection.compile(log);
        capsules.capsules.remove(id);
        hud.capsules.remove(id);
        hud.order.remove("capsule:" + id);
        JsonStorage.save(f("detection.json"), detection, log);
        saveRewards();
        saveHud();
        return true;
    }

    public synchronized void saveSettings() { JsonStorage.save(f("settings.json"), settings, log); }
    public synchronized void saveHud() { JsonStorage.save(f("hud.json"), hud, log); }
    private void saveFrenzy() { JsonStorage.save(f("frenzy_statistics.json"), frenzy, log); }

    public synchronized void saveAll() {
        JsonStorage.save(f("settings.json"), settings, log);
        JsonStorage.save(f("detection.json"), detection, log);
        JsonStorage.save(f("hud.json"), hud, log);
        JsonStorage.save(f("missions.json"), missions.data(), log);
        JsonStorage.save(f("abilities.json"), abilities.data(), log);
        saveDungeon(); saveRewards(); saveFrenzy();
    }

    /** Call about once a second. Saves periodically as a safety net (important events already save immediately). */
    public synchronized void tick() {
        long now = clock.nanoTime();
        if ((now - lastAutoSaveNano) / 1_000_000_000L >= Math.max(5, settings.autoSaveSeconds)) {
            saveAll();
            lastAutoSaveNano = now;
        }
    }

    public synchronized void shutdown() { saveAll(); }

    // ------------------------------------------------------------------ chat pipeline

    public synchronized List<String> onChat(String raw, ChatSource source, String localUser) {
        List<String> out = new ArrayList<>();
        if (source == ChatSource.OVERLAY) {
            // The action bar is never used for dungeon/drop/frenzy detection. It only feeds the KOTH mission counter
            // ("+N credits" once a second) and is written to the debug log for sampling (changes only, capped).
            if (raw != null) {
                String t = TextUtil.collapse(TextUtil.clean(raw));
                if (!t.isEmpty()) {
                    try { missions.onOverlay(t); } catch (Exception e) { err("missions", e); }
                    if (settings.debugLog && overlayLogged < 300 && !t.equals(lastOverlay) && OVERLAY_INTEREST.matcher(t).find()) { lastOverlay = t; overlayLogged++; debug("OVERLAY | " + t); }
                }
            }
            return out;
        }
        if (raw == null) return out;
        ChatLine line = ChatLine.of(raw);
        if (line.flat().isEmpty()) return out;
        if (line.first().startsWith("[TechMines]")) return out; // our own readout lines

        boolean interesting = settings.debugLog && INTEREST.matcher(TextUtil.foldSmallCaps(line.flat())).find();
        if (interesting) debug(source + " | " + line.flat().replace("\n", " "));

        if (source == ChatSource.PLAYER) { if (interesting) debug("  -> ignored (signed player chat)"); return out; }
        if (line.flat().contains("\u00BB")) { if (interesting) debug("  -> ignored (contains chat separator)"); return out; }

        // Dedupe only AFTER untrusted sources are rejected, so a copied message can never suppress a real one.
        long now = clock.nanoTime();
        recent.values().removeIf(t -> now - t > 3_000_000_000L);
        Long seen = recent.put(line.flat(), now);
        if (seen != null && now - seen < 1_000_000_000L) { if (interesting) debug("  -> ignored (duplicate within 1s)"); return out; }

        try {
            boolean changed = missions.onReforge(line.flat());
            changed |= missions.onEnchant(line.flat());
            changed |= missions.onKeyFound(line.flat());
            if (changed) JsonStorage.save(f("missions.json"), missions.data(), log);
        } catch (Exception e) { err("missions", e); }

        try {
            if (missions.matchesGlobalReset(TextUtil.foldSmallCaps(line.flat()))) {
                missions.onGlobalReset();
                return finish(out);
            }
        } catch (Exception e) { err("missions", e); }
        try {
            var d = DungeonDetector.parse(line);
            if (d.isPresent()) { handleDungeon(d.get(), out); return finish(out); }
        } catch (Exception e) { err("dungeon", e); }
        try {
            if (active != null && waveCleared(line.first())) {
                active.waves++;
                waveNoticeNumber = active.waves;
                waveNoticeUntilNano = now + 3_000_000_000L;
                if (interesting) debug("  -> wave cleared #" + active.waves);
                return finish(out);
            }
        } catch (Exception e) { err("waves", e); }
        try {
            var fz = FrenzyDetector.parse(line);
            if (fz.isPresent()) { handleFrenzy(fz.get(), out); return finish(out); }
        } catch (Exception e) { err("frenzy", e); }
        try {
            var dr = RewardDetector.parse(line, detection, settings.moduleDetection);
            if (dr.isPresent()) handleDrop(dr.get(), localUser, out);
        } catch (Exception e) { err("reward", e); }
        return finish(out);
    }

    private Pattern wavePattern;
    private String waveSource = "";

    /** True for three seconds after a dungeon wave-completion message was received. */
    public synchronized boolean waveNotificationVisible() {
        return hud.waveClearedNotification && clock.nanoTime() < waveNoticeUntilNano;
    }

    public synchronized String waveNotificationText() {
        return "WAVE " + waveNoticeNumber + " COMPLETED";
    }

    private boolean waveCleared(String firstLine) {
        String src = settings.waveClearedPattern == null ? "" : settings.waveClearedPattern;
        if (src.isBlank() || firstLine.length() > 140) return false;
        if (!src.equals(waveSource)) {
            waveSource = src;
            try { wavePattern = Pattern.compile(src, Pattern.CASE_INSENSITIVE); } catch (Exception e) { wavePattern = null; }
        }
        return wavePattern != null && wavePattern.matcher(firstLine).find();
    }

    private List<String> finish(List<String> out) { return settings.chatReadout ? out : new ArrayList<>(); }

    // ------------------------------------------------------------------ dungeon

    private void handleDungeon(DungeonDetector.Event e, List<String> out) {
        long nowNano = clock.nanoTime();
        if (e instanceof DungeonDetector.Start s) {
            if (active != null) abort(active);
            pending.clear();
            DungeonRun r = new DungeonRun();
            r.dungeon = s.dungeon(); r.difficulty = s.difficulty(); r.hardcore = s.hardcore();
            r.startEpochMs = clock.epochMillis(); r.startNano = nowNano;
            r.frenzyBoosted = s.frenzyMentioned() || (bonusPending && nowNano - bonusSeenNano <= BONUS_WINDOW_NS);
            bonusPending = false;
            active = r;
            timer.start(nowNano);
            out.add(tag() + "Dungeon started: §f" + r.dungeon + " [" + r.difficulty + "]" + (r.hardcore ? " §c☠ Hardcore" : "")
                    + (r.frenzyBoosted ? " §d⚔ Frenzy" : ""));
        } else if (e instanceof DungeonDetector.Complete c) {
            slainNano = -1; creditsNano = -1;
            if (lastSuccess != null && lastSuccessViaClear && !lastSuccessConfirmed && nowNano - lastSuccessEndNano <= CONFIRM_NS) {
                lastSuccessConfirmed = true; // already counted when the boss died; this line only confirms it
                if (lastSuccess.dungeon.isEmpty()) lastSuccess.dungeon = c.dungeon();
            } else {
                finishSuccess(c.dungeon(), nowNano, false, out);
            }
        } else if (e instanceof DungeonDetector.Slain sl) {
            // A boss-slay announcement only completes a run that is currently active.
            // This is deliberately independent of the server's credits chat line, which may be absent.
            // Dungeon-clear chat must NEVER advance guild killing missions.
            if (active != null && timer.isRunning()) {
                finishSuccess("", nowNano, true, out);
            }
        } else if (e instanceof DungeonDetector.Credits cr) {
            creditsNano = nowNano;
            if (cr.amount() > 0) { pendingCredits = cr.amount(); pendingCreditsNano = nowNano; }
            if (slainNano >= 0 && nowNano - slainNano <= PAIR_NS) clearedByPair(slainNano, nowNano, out);
            else if (pendingCredits > 0 && lastSuccess != null && lastSuccess.credits <= 0 && nowNano - lastSuccessEndNano <= PAIR_NS) {
                // the completion was already counted (credits line arrived second): attach the credits to that run
                stats.addCredits(lastSuccess, pendingCredits);
                pendingCredits = 0;
                saveDungeon();
                out.add(tag() + "§e+" + Fmt.credits(lastSuccess.credits) + " credits§r for completing the dungeon");
            }
        } else if (e instanceof DungeonDetector.Left) {
            pending.clear();
            if (active != null) {
                DungeonRun r = takeActiveForEnd(nowNano);
                r.result = "ABORTED";
                out.add(tag() + "Left the dungeon after " + Fmt.duration(r.durationMs) + " §7(run not recorded)");
            }
        } else if (e instanceof DungeonDetector.Failed) {
            pending.clear();
            DungeonRun r = takeActiveForEnd(nowNano);
            if (r == null) { r = new DungeonRun(); r.difficulty = "Unknown"; r.startEpochMs = clock.epochMillis(); }
            r.result = "FAILED"; r.endEpochMs = clock.epochMillis(); r.endNano = nowNano;
            stats.recordFailed(r);
            addHistory(r);
            saveDungeon();
            out.add(tag() + "§cDungeon failed§r after " + Fmt.duration(r.durationMs) + " §7| failed: " + stats.totalFailed);
        }
    }

    /** Counts a successful run. endNano is when the clear happened (boss death, or the COMPLETE line). */
    private void finishSuccess(String dungeonName, long endNano, boolean viaClear, List<String> out) {
        long nowNano = clock.nanoTime();
        DungeonRun r = takeActiveForEnd(endNano);
        if (r == null) {
            r = new DungeonRun();
            r.dungeon = dungeonName; r.difficulty = "Unknown"; r.startEpochMs = clock.epochMillis();
            r.durationMs = -1;
        } else if (r.dungeon.isEmpty()) r.dungeon = dungeonName;
        r.result = "SUCCESS"; r.endEpochMs = clock.epochMillis(); r.endNano = endNano;
        var pb = stats.recordSuccess(r);
        if (viaClear) {
            // The server no longer reliably announces the credit payout in chat.
            // Award the known fixed amount exactly once for this successful boss clear.
            stats.addCredits(r, 0.55);
        } else if (pendingCredits > 0 && nowNano - pendingCreditsNano <= CREDITS_WINDOW_NS) {
            stats.addCredits(r, pendingCredits);
        }
        pendingCredits = 0;
        for (var en : capsules.capsules.entrySet()) if (!r.droppedTypes.contains("capsule:" + en.getKey())) en.getValue().runsSince++;
        if (!r.droppedTypes.contains("module")) modules.runsSince++;
        addHistory(r);
        lastSuccess = r; lastSuccessEndNano = endNano; lastSuccessViaClear = viaClear; lastSuccessConfirmed = false;
        missions.onDungeonCompleted(r.dungeon.isEmpty() ? dungeonName : r.dungeon, r.difficulty, !"Unknown".equals(r.difficulty));
        saveDungeon(); saveRewards();
        String t = r.durationMs > 0 ? Fmt.precise(r.durationMs) : "unknown time";
        String msg = tag() + "§aCompleted§r " + r.dungeon + " [" + r.difficulty + "] in §f" + t;
        if (pb.comboPb()) msg += pb.previousComboPb() > 0 ? " §6NEW PB! §7(was " + Fmt.precise(pb.previousComboPb()) + ")" : " §6(first time recorded)";
        if (r.credits > 0) msg += " §e+" + Fmt.credits(r.credits) + " credits";
        out.add(msg + " §7| runs: " + stats.totalSuccess);
        // Drops announced shortly BEFORE the completion line (or when we never saw the start, e.g. joined a party)
        for (Pending p : new ArrayList<>(pending)) if (nowNano - p.nano() <= PENDING_NS) applyDrop(r, p.drop(), out);
        pending.clear();
    }

    /** Boss slain + "+N Credits for completing the dungeon." together = the run was cleared (works even if you leave early). */
    private void clearedByPair(long firstNano, long nowNano, List<String> out) {
        slainNano = -1; creditsNano = -1;
        finishSuccess("", firstNano, true, out);
    }

    /** Stops the timer and returns the active run with its duration filled in, or null if none. */
    private DungeonRun takeActiveForEnd(long nowNano) {
        DungeonRun r = active;
        active = null;
        if (r == null) { timer.reset(); lastElapsedMs = 0; return null; }
        long ms = timer.stop(nowNano);
        r.durationMs = ms;
        lastElapsedMs = ms;
        return r;
    }

    private void abort(DungeonRun r) {
        r.result = "ABORTED";
        timer.reset();
        active = null;
    }

    private void addHistory(DungeonRun r) {
        history.runs.add(r);
        int over = history.runs.size() - Math.max(10, settings.historyLimit);
        if (over > 0) history.runs.subList(0, over).clear();
    }

    // ------------------------------------------------------------------ frenzy

    private void handleFrenzy(FrenzyDetector.Event e, List<String> out) {
        long nowNano = clock.nanoTime();
        if (e instanceof FrenzyDetector.Standalone s) {
            int dur = s.durationSec() > 0 ? s.durationSec() : settings.frenzyDefaultDurationSec;
            long now = clock.epochMillis();
            frenzy.lastFrenzyEpochMs = now;
            frenzy.activeUntilEpochMs = now + dur * 1000L;
            frenzy.lastDurationSec = dur;
            frenzy.totalFrenzies++;
            frenzy.awayMs = 0;
            saveFrenzy();
            out.add(tag() + "§dDungeon Frenzy started§r (" + dur + "s" + (s.multiplier() > 0 ? ", " + s.multiplier() + "x" : "") + ")");
        } else if (e instanceof FrenzyDetector.RunBonus b) {
            // Deliberately does NOT touch frenzy.lastFrenzyEpochMs / activeUntilEpochMs.
            if (active != null && nowNano - active.startNano <= BONUS_LATE_NS) {
                active.frenzyBoosted = true;
                out.add(tag() + "§dThis run is Frenzy boosted§r (" + b.multiplier() + "x)");
            } else {
                bonusPending = true; bonusSeenNano = nowNano;
            }
        }
    }

    // ------------------------------------------------------------------ drops

    private void handleDrop(RewardDetector.Drop d, String user, List<String> out) {
        if (user == null || user.isBlank() || !d.player().equalsIgnoreCase(user)) {
            if (settings.debugLog) debug("  -> drop ignored (recipient " + d.player() + " is not " + user + ")");
            return;
        }
        long now = clock.nanoTime();
        DungeonRun ctx = active;
        if (ctx == null && lastSuccess != null && now - lastSuccessEndNano <= detection.dropWindowSeconds * 1_000_000_000L) ctx = lastSuccess;
        if (ctx == null) {
            pending.removeIf(p -> now - p.nano() > PENDING_NS);
            pending.add(new Pending(d, now));
            if (settings.debugLog) debug("  -> drop held: no dungeon seen yet; counts if a completion follows within 30s");
            return;
        }
        applyDrop(ctx, d, out);
    }

    private void applyDrop(DungeonRun ctx, RewardDetector.Drop d, List<String> out) {
        RewardStat st; String id; String name;
        if (d.kind() == RewardDetector.Kind.CAPSULE) {
            st = capsules.capsules.computeIfAbsent(d.typeId(), k -> new RewardStat());
            id = "capsule:" + d.typeId();
            name = detection.displayName(d.typeId());
        } else {
            st = modules; id = "module"; name = d.item();
        }
        int before = st.runsSince;
        st.total += d.quantity();
        st.lastEpochMs = clock.epochMillis();
        st.lastDrop = d.item();
        if (!ctx.droppedTypes.contains(id)) { st.runsSince = 0; ctx.droppedTypes.add(id); }
        ctx.rewards.add(d.item() + (d.chance().isEmpty() ? "" : " (" + d.chance() + ")"));
        if (ctx.result.equals("SUCCESS")) saveDungeon();
        saveRewards();
        out.add(tag() + "§6§lDROP!§r §f" + name + (d.chance().isEmpty() ? "" : " §7(" + d.chance() + ")")
                + " §7— " + before + " run" + (before == 1 ? "" : "s") + " since last");
    }

    // ------------------------------------------------------------------ manual controls

    public synchronized List<String> manualStart() {
        if (active != null) abort(active);
        DungeonRun r = new DungeonRun();
        r.dungeon = "Manual"; r.difficulty = "Manual";
        r.startEpochMs = clock.epochMillis(); r.startNano = clock.nanoTime();
        active = r; timer.start(r.startNano);
        return new ArrayList<>(List.of(tag() + "Timer started (manual)"));
    }

    public synchronized List<String> manualStop() {
        if (active == null) return new ArrayList<>(List.of(tag() + "No timer running"));
        long ms = timer.stop(clock.nanoTime());
        lastElapsedMs = ms;
        abort(active);
        return new ArrayList<>(List.of(tag() + "Timer stopped at " + Fmt.precise(ms) + " (not recorded as a run)"));
    }

    public synchronized List<String> resetTimer() {
        if (active != null) abort(active);
        timer.reset(); lastElapsedMs = 0;
        return new ArrayList<>(List.of(tag() + "Timer reset"));
    }

    // ------------------------------------------------------------------ resets

    public synchronized void resetDungeonStats() { stats = new DungeonStatistics(); history = new HistoryFile(); saveDungeon(); }
    public synchronized void resetCapsules() { capsules = new CapsuleStatistics(); ensureCounters(); saveRewards(); }
    public synchronized void resetModules() { modules = new RewardStat(); saveRewards(); }
    public synchronized void resetFrenzy() { frenzy = new FrenzyStats(); saveFrenzy(); }
    public synchronized void resetAll() { resetDungeonStats(); resetCapsules(); resetModules(); resetFrenzy(); }

    // ------------------------------------------------------------------ read-only state for HUD / screens

    public synchronized boolean timerRunning() { return timer.isRunning(); }
    public synchronized long currentElapsedMs() { return timer.elapsedMs(clock.nanoTime()); }
    public synchronized long lastElapsedMs() { return lastElapsedMs; }
    public synchronized DungeonRun activeRun() { return active; }
    /** Most recent finished (successful or failed) run, or null. */
    public synchronized DungeonRun lastRun() { return history.runs.isEmpty() ? null : history.runs.get(history.runs.size() - 1); }
    public synchronized long frenzyRemainingMs() { return Math.max(0, frenzy.activeUntilEpochMs - clock.epochMillis()); }
    public synchronized boolean frenzyActive() { return frenzyRemainingMs() > 0; }
    /** Call about once a second while in a world. Notices time spent away so the Frenzy timer can flag a possibly missed Frenzy. */
    public synchronized void heartbeat(boolean inWorld) {
        if (!inWorld) return;
        long now = clock.epochMillis();
        if (frenzy.lastFrenzyEpochMs > 0 && frenzy.lastOnlineEpochMs > 0) {
            long gap = now - Math.max(frenzy.lastOnlineEpochMs, frenzy.lastFrenzyEpochMs);
            if (gap > AWAY_THRESHOLD_MS) frenzy.awayMs += gap;
        }
        frenzy.lastOnlineEpochMs = now;
    }
    private static final long AWAY_THRESHOLD_MS = 5 * 60_000L;

    /** Milliseconds of the time-since-last-Frenzy that you were away for (a Frenzy may have happened then). */
    public synchronized long frenzyAwayMs() { return frenzy.lastFrenzyEpochMs <= 0 ? 0 : frenzy.awayMs; }
    public synchronized long sinceLastFrenzyMs() { return frenzy.lastFrenzyEpochMs <= 0 ? -1 : Math.max(0, clock.epochMillis() - frenzy.lastFrenzyEpochMs); }

    public synchronized List<String> summary() {
        List<String> l = new ArrayList<>();
        l.add(tag() + "Total runs: \u00A7a" + stats.totalSuccess + "\u00A7r won / \u00A7c" + stats.totalFailed + "\u00A7r failed, \u00A7e" + Fmt.credits(stats.totalCredits) + "\u00A7r credits earned");
        // per-dungeon breakdown (exact scope), busiest first
        List<Map.Entry<String, DungeonStatistics.RunStats>> rows = new ArrayList<>();
        for (var e : stats.byScope.entrySet()) if (e.getKey().startsWith("DDH:")) rows.add(e);
        rows.sort((x, y) -> (y.getValue().success + y.getValue().failed) - (x.getValue().success + x.getValue().failed));
        int shown = 0;
        for (var e : rows) {
            if (shown++ >= 10) break;
            String[] p = e.getKey().substring(4).split("\\|");
            var v = e.getValue();
            l.add("  " + TextUtil.title(p[0]) + " [" + TextUtil.title(p.length > 1 ? p[1] : "") + "]" + (p.length > 2 && p[2].equals("hardcore") ? " \u2620" : "")
                    + ": " + v.success + " won / " + v.failed + " failed, best " + Fmt.duration(v.pbMs) + ", avg " + Fmt.duration(v.avgMs())
                    + (v.credits > 0 ? ", +" + Fmt.credits(v.credits) + " credits" : ""));
        }
        for (var e : capsules.capsules.entrySet())
            l.add("  " + detection.displayName(e.getKey()) + ": " + e.getValue().runsSince + " runs since (" + e.getValue().total + " total)");
        l.add("  Modules: " + modules.runsSince + " runs since (" + modules.total + " total)");
        String away = frenzyAwayMs() > 5 * 60_000L ? " \u00A77(you were away ~" + Fmt.duration(frenzyAwayMs()) + " of that, a Frenzy may have been missed)" : "";
        l.add("  Last Frenzy: " + (sinceLastFrenzyMs() < 0 ? "never" : Fmt.duration(sinceLastFrenzyMs()) + " ago" + away));
        return l;
    }

    // ------------------------------------------------------------------ missions / abilities (fed by the game layer)

    /** Slots of the open Guild Missions screen, each as [item name, lore lines...]. */
    public synchronized int missionSync(List<List<String>> slots) {
        int n = missions.sync(slots);
        if (n > 0) JsonStorage.save(f("missions.json"), missions.data(), log);
        return n;
    }


    /** Called by the client tracker only after a boss bar, a local hit, and a matching inventory reward agree. */
    public synchronized void onBossKillDetected(String boss) {
        if (MissionParser.norm(boss).isEmpty()) return;
        // Only the client-side correlation tracker may call this after a local hit + boss-bar removal + matching reward.
        if (missions.onBossSlain(boss)) JsonStorage.save(f("missions.json"), missions.data(), log);
    }

    /** Called only for a successful client-side block break by the local player. */
    public synchronized void onBlockMined(String blockName) {
        if (missions.onBlockMined(blockName)) JsonStorage.save(f("missions.json"), missions.data(), log);
    }

    /** Titles of all boss bars currently on screen; ability cooldowns are picked out of them. */
    public synchronized void abilityUpdate(List<String> barTitles) {
        if (abilities.update(barTitles)) JsonStorage.save(f("abilities.json"), abilities.data(), log);
    }

    private void missionLog(String s) {
        try {
            Files.createDirectories(dir);
            Path p = dir.resolve("missions.log");
            if (Files.exists(p) && Files.size(p) > 1_500_000) Files.delete(p);
            Files.writeString(p, Instant.ofEpochMilli(clock.epochMillis()) + " " + s + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    // ------------------------------------------------------------------ misc

    private static String tag() { return "§b[TechMines]§r "; }

    private void err(String what, Exception e) { log.accept("Error in " + what + " handler: " + e); debug("ERROR in " + what + ": " + e); }

    private void debug(String s) {
        if (!settings.debugLog) return;
        try {
            Files.createDirectories(dir);
            Path p = dir.resolve("debug.log");
            if (Files.exists(p) && Files.size(p) > 1_500_000) Files.delete(p);
            Files.writeString(p, Instant.ofEpochMilli(clock.epochMillis()) + " " + s + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }
}
