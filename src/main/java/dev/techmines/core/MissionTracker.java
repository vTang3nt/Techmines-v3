package dev.techmines.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Guild missions. The server is the source of truth: every time the Guild Missions screen is read, lanes are re-synced
 * (quest, progress, cooldowns, global cycle). Between reads, events are counted locally against the last-seen ACTIVE quests only.
 * Every re-sync compares our local count with the server's number and logs any difference to missions.log.
 */
public final class MissionTracker {
    public static final String[] TYPE_ORDER = {"MINING", "KILLING", "MISC", "TEAM", "GLOBAL"};
    private static final Pattern CREDITS_LINE = Pattern.compile("\\+\\s*[\\d][\\d.,]*\\s*credits?", Pattern.CASE_INSENSITIVE);
    private static final Pattern OWN_REFORGE_OLD = Pattern.compile("(?i)your\\s+weapon\\s+now\\s+has\\s+(COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHICAL?|DIVINE|SECRET)\\b.*");
    private static final Pattern OWN_REFORGE_NEW = Pattern.compile("(?i)your\\s+.+?\\s+has\\s+been\\s+reforged\\s+to\\s+.*?\\b(COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHICAL?|DIVINE|SECRET)\\b.*");
    private static final Pattern OWN_ENCHANT = Pattern.compile("(?i)^(?:\\[!\\]\\s*)?you\\s+have\\s+enchanted\\s+.+?\\s+with\\s+.+$");
    private static final Pattern OWN_KEY = Pattern.compile("(?i)^you\\s+found\\s+(?:an?\\s+)?(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHICAL?|DIVINE|SECRET)\\s+KEY\\s+while\\s+mining\\b.*$");

    private final MissionFile data;
    private final Clock clock;
    private final Consumer<String> mlog;
    private long lastKothNano = Long.MIN_VALUE;
    private Pattern globalReset;
    private String globalResetSource = "";

    public MissionTracker(MissionFile data, Clock clock, Consumer<String> missionLog) {
        this.data = data;
        this.clock = clock;
        this.mlog = missionLog;
    }

    public MissionFile data() { return data; }
    public MissionSettings settings() { return data.settings; }

    // ------------------------------------------------------------------ GUI sync (the source of truth)

    /** @return how many lanes were recognised in the slots (0 means this was not a missions screen, or it is still loading). */
    public synchronized int sync(List<List<String>> slots) {
        if (!data.settings.enabled) return 0;
        long now = clock.epochMillis();
        Map<String, MissionParser.Parsed> found = new LinkedHashMap<>();
        for (List<String> lines : slots) {
            Optional<MissionParser.Parsed> p = MissionParser.parse(lines);
            if (p.isPresent()) found.put(p.get().type(), p.get());
            else if (!lines.isEmpty() && TextUtil.foldSmallCaps(lines.get(0)).toLowerCase(Locale.ROOT).contains("mission")) mlog.accept("UNPARSED slot: " + lines);
        }
        if (found.isEmpty()) return 0;
        data.syncs++;
        for (MissionParser.Parsed p : found.values()) {
            if (p instanceof MissionParser.Quest q) applyQuest(q, now);
            else if (p instanceof MissionParser.Cooldown c) applyCooldown(c, now);
        }
        data.lastSyncEpochMs = now;
        return found.size();
    }

    private MissionLane lane(String type) {
        return data.lanes.computeIfAbsent(type, k -> { MissionLane l = new MissionLane(); l.type = k; return l; });
    }

    private void applyQuest(MissionParser.Quest q, long now) {
        MissionLane lane = lane(q.type());
        MissionParser.Spec spec = MissionParser.spec(q.description());
        boolean had = (lane.status.equals("ACTIVE") || lane.status.equals("COMPLETE")) && lane.syncedEpochMs > 0;
        boolean same = had && lane.description.equals(q.description());
        double goal = q.hasProgress() && q.goal() > 0 ? q.goal() : (spec.goal() > 0 ? spec.goal() : lane.goal);
        double server = q.complete() ? goal : q.progress();

        if (same) {
            double local = "minute".equals(spec.unit()) || "hour".equals(spec.unit()) ? Math.floor(lane.progress + 1e-6) : lane.progress;
            double diff = local - server;
            data.compared++;
            if (Math.abs(diff) > 1e-6) data.mismatches++;
            mlog.accept((Math.abs(diff) > 1e-6 ? "MISMATCH " : "OK       ") + q.type() + " \"" + q.description() + "\" local=" + fmt(local)
                    + " server=" + fmt(server) + " diff=" + fmt(diff) + (lane.localCompleted ? " (we had marked it complete)" : ""));
            // keep our fractional seconds when the whole-unit number agrees with the server
            lane.progress = Math.abs(diff) <= 1e-6 && !q.complete() ? lane.progress : server;
        } else {
            mlog.accept("NEW      " + q.type() + " \"" + q.description() + "\" server=" + fmt(server) + "/" + fmt(goal) + " kind=" + spec.kind()
                    + (had && lane.status.equals("ACTIVE") ? " (replaced \"" + lane.description + "\" at local " + fmt(lane.progress) + ")" : ""));
            lane.progress = server;
        }
        lane.description = q.description();
        lane.kind = spec.kind();
        lane.subject = spec.subject();
        lane.difficulty = spec.difficulty();
        lane.unit = spec.unit();
        lane.goal = goal;
        lane.reward = q.reward();
        lane.status = q.complete() ? "COMPLETE" : "ACTIVE";
        lane.localCompleted = false;
        lane.cooldownEndsEpochMs = 0;
        lane.syncedEpochMs = now;
        if (q.cycleMs() >= 0) lane.cycleEndsEpochMs = now + q.cycleMs();
    }

    private void applyCooldown(MissionParser.Cooldown c, long now) {
        MissionLane lane = lane(c.type());
        long shown = Math.max(0, c.remainingMs());
        if (lane.status.equals("COOLDOWN") && lane.cooldownEndsEpochMs > 0) {
            long predicted = lane.cooldownEndsEpochMs - now;
            mlog.accept("COOLDOWN " + c.type() + " predicted=" + (predicted / 1000) + "s shown=" + (shown / 1000) + "s drift=" + ((predicted - shown) / 1000) + "s");
        } else if (lane.status.equals("ACTIVE") && lane.goal > 0 && lane.progress < lane.goal - 1e-6) {
            data.compared++; data.mismatches++;
            mlog.accept("MISMATCH " + c.type() + " quest \"" + lane.description + "\" finished on the server but our count was " + fmt(lane.progress) + "/" + fmt(lane.goal));
        } else if (lane.status.equals("COMPLETE") || lane.status.equals("ACTIVE")) {
            data.compared++;
            mlog.accept("OK       " + c.type() + " \"" + lane.description + "\" completed (" + (lane.localCompleted ? "counted locally" : "seen complete") + "), cooldown " + (shown / 1000) + "s");
        }
        lane.status = "COOLDOWN";
        lane.description = ""; lane.kind = "UNKNOWN"; lane.subject = ""; lane.difficulty = ""; lane.unit = "";
        lane.progress = 0; lane.goal = 0; lane.reward = 0; lane.localCompleted = false;
        lane.cooldownEndsEpochMs = now + shown;
        lane.syncedEpochMs = now;
    }

    // ------------------------------------------------------------------ local events (only against last-seen ACTIVE quests)

    /** One "+N credits" action bar line = one second near KOTH. */
    public synchronized void onOverlay(String text) {
        if (!data.settings.enabled || text == null) return;
        boolean credits = CREDITS_LINE.matcher(text).find();
        if (!credits && data.settings.kothAnyCreditsLine) return;
        if (!credits) return;
        long now = clock.nanoTime();
        if (lastKothNano != Long.MIN_VALUE && now - lastKothNano < data.settings.kothMinGapMs * 1_000_000L) return;
        lastKothNano = now;
        bump(l -> l.kind.equals("KOTH"), l -> l.unit.equals("second") ? 1.0 : l.unit.equals("hour") ? 1.0 / 3600 : 1.0 / 60, "KOTH second");
    }

    /** Counts only the local player's explicit reforge confirmation, never global announcements about other players. */
    public synchronized boolean onReforge(String chatLine) {
        if (!data.settings.enabled || chatLine == null) return false;
        String clean = TextUtil.collapse(TextUtil.foldSmallCaps(TextUtil.clean(chatLine)));
        var m = OWN_REFORGE_OLD.matcher(clean);
        if (!m.find()) m = OWN_REFORGE_NEW.matcher(clean);
        if (!m.find(0)) {
            // The newer server confirmation proves this was our reforge, but often names only the modifier
            // (e.g. Fierce), not the item's rarity. Do not falsely satisfy an Epic+/Legendary+ mission.
            if (clean.matches("(?i)your\\s+.+?\\s+has\\s+been\\s+reforged\\s+to\\s+.+"))
                mlog.accept("UNVERIFIED own reforge detected, but chat did not state item rarity: " + clean);
            return false;
        }
        int obtained = rarityRank(m.group(1));
        if (obtained <= 0) return false;
        return bump(l -> l.kind.equals("REFORGE") && obtained >= rarityRank(l.subject), l -> 1.0,
                "own reforge " + m.group(1).toUpperCase(Locale.ROOT));
    }

    /** Counts only the server's personal enchant confirmation, never another player's success message. */
    public synchronized boolean onEnchant(String chatLine) {
        if (!data.settings.enabled || chatLine == null) return false;
        String clean = TextUtil.collapse(TextUtil.foldSmallCaps(TextUtil.clean(chatLine)));
        if (!OWN_ENCHANT.matcher(clean).matches()) return false;
        return bump(l -> l.kind.equals("ENCHANT"),
                l -> 1.0, "own enchant");
    }

    /** Counts the explicit personal key-found message. The optional crates-waiting reminder is deliberately ignored. */
    public synchronized boolean onKeyFound(String chatLine) {
        if (!data.settings.enabled || chatLine == null) return false;
        String clean = TextUtil.collapse(TextUtil.foldSmallCaps(TextUtil.clean(chatLine)));
        if (!OWN_KEY.matcher(clean).matches()) return false;
        return bump(l -> l.kind.equals("KEY"),
                l -> 1.0, "own key found while mining");
    }

    /** Ordered rarity tiers. A requirement with '+' accepts that tier and every tier above it. */
    public static int rarityRank(String rarity) {
        if (rarity == null) return 0;
        return switch (rarity.toLowerCase(Locale.ROOT).replace("ical", "ic")) {
            case "common" -> 1; case "uncommon" -> 2; case "rare" -> 3; case "epic" -> 4;
            case "legendary" -> 5; case "mythic" -> 6; case "divine" -> 7; case "secret" -> 8;
            default -> 0;
        };
    }

    public synchronized boolean onBossSlain(String boss) {
        String b = MissionParser.norm(boss);
        if (b.isEmpty()) return false;
        return bump(l -> l.kind.equals("KILL") && nameMatch(l.subject, b), l -> 1.0, "boss " + boss);
    }

    /** @param difficultyKnown false when the run's difficulty was never seen (e.g. joined a party), so it cannot be verified. */
    public synchronized void onDungeonCompleted(String dungeon, String difficulty, boolean difficultyKnown) {
        String d = MissionParser.norm(dungeon);
        String diff = MissionParser.norm(difficulty);
        for (MissionLane l : new ArrayList<>(data.lanes.values())) {
            if (!l.kind.equals("DUNGEON") || !l.status.equals("ACTIVE") || l.localCompleted) continue;
            String wantD = MissionParser.norm(l.subject), wantDiff = MissionParser.norm(l.difficulty);
            if (!wantD.isEmpty() && !wantD.equals(d)) { mlog.accept("SKIP     " + l.type + " wants dungeon '" + l.subject + "', completed '" + dungeon + "'"); continue; }
            if (!wantDiff.isEmpty() && !difficultyKnown) { mlog.accept("UNVERIFIED " + l.type + " wants difficulty '" + l.difficulty + "' but this run's difficulty is unknown; waiting for the GUI"); continue; }
            if (!wantDiff.isEmpty() && !wantDiff.equals(diff)) { mlog.accept("SKIP     " + l.type + " wants difficulty '" + l.difficulty + "', completed '" + difficulty + "'"); continue; }
            addProgress(l, 1.0, "dungeon " + dungeon + " " + difficulty);
        }
    }

    /** Counts one successfully broken block initiated by the local player. */
    public synchronized boolean onBlockMined(String blockName) {
        String b = MissionParser.norm(blockName);
        if (b.isEmpty()) return false;
        return bump(l -> l.kind.equals("MINE") && MissionParser.norm(l.subject).equals(b), l -> 1.0, "mined " + blockName);
    }

    public synchronized boolean matchesGlobalReset(String chatLine) {
        String src = data.settings.globalResetPattern == null ? "" : data.settings.globalResetPattern;
        if (src.isBlank()) return false;
        if (!src.equals(globalResetSource)) {
            globalResetSource = src;
            try { globalReset = Pattern.compile(src, Pattern.CASE_INSENSITIVE); } catch (Exception e) { globalReset = null; }
        }
        return globalReset != null && globalReset.matcher(chatLine).find();
    }

    /** The global mission cycled: the old numbers are no longer valid until the GUI is opened again. */
    public synchronized void onGlobalReset() {
        MissionLane g = data.lanes.get("GLOBAL");
        if (g == null) return;
        mlog.accept("RESET    GLOBAL mission cycled (chat message); marking stale until the GUI is opened");
        g.status = "STALE"; g.description = ""; g.progress = 0; g.goal = 0; g.cycleEndsEpochMs = 0; g.kind = "UNKNOWN";
    }

    private boolean bump(Predicate<MissionLane> match, java.util.function.ToDoubleFunction<MissionLane> amount, String what) {
        boolean changed = false;
        for (MissionLane l : new ArrayList<>(data.lanes.values())) {
            if (!l.status.equals("ACTIVE") || l.localCompleted) continue;
            if (l.type.equals("TEAM") && !data.settings.trackTeam) continue;
            if (match.test(l)) {
                addProgress(l, amount.applyAsDouble(l), what);
                mlog.accept("COUNT    " + l.type + " \"" + l.description + "\" progress=" + fmt(l.progress) + "/" + fmt(l.goal) + " (" + what + ")");
                changed = true;
            }
        }
        return changed;
    }

    private void addProgress(MissionLane l, double amount, String what) {
        if (l.type.equals("TEAM") && !data.settings.trackTeam) return;
        l.progress = Math.min(l.goal > 0 ? l.goal : Double.MAX_VALUE, l.progress + amount);
        if (l.goal > 0 && l.progress >= l.goal - 1e-6) {
            l.progress = l.goal;
            l.status = "COMPLETE";
            l.localCompleted = true;
            long cd = l.type.equals("GLOBAL") ? 0 : (l.type.equals("TEAM") ? data.settings.teamCooldownSec : data.settings.normalCooldownSec) * 1000L;
            l.cooldownEndsEpochMs = cd > 0 ? clock.epochMillis() + cd : 0;
            mlog.accept("COMPLETE " + l.type + " \"" + l.description + "\" reached locally (" + what + "), estimated next quest in " + (cd / 1000) + "s");
        }
    }

    private static boolean nameMatch(String subject, String normalisedOther) {
        String a = MissionParser.norm(subject);
        if (a.isEmpty() || normalisedOther.isEmpty()) return false;
        if (a.equals(normalisedOther)) return true;
        return a.length() >= 4 && normalisedOther.length() >= 4 && (a.contains(normalisedOther) || normalisedOther.contains(a));
    }

    // ------------------------------------------------------------------ views

    public record LaneLine(String type, String label, String value, HudModel.Kind kind) {}

    /** One display line per lane that has been seen, in fixed order. Team is hidden unless trackTeam is on. */
    public synchronized List<LaneLine> lines() {
        long now = clock.epochMillis();
        List<LaneLine> out = new ArrayList<>();
        for (String type : TYPE_ORDER) {
            MissionLane l = data.lanes.get(type);
            if (l == null) continue;
            if (type.equals("TEAM") && !data.settings.trackTeam) continue;
            out.add(line(l, now));
        }
        return out;
    }

    private LaneLine line(MissionLane l, long now) {
        String label = switch (l.type) {
            case "MINING" -> "Mining: "; case "KILLING" -> "Boss: "; case "MISC" -> "Misc: "; case "TEAM" -> "Team: "; case "GLOBAL" -> "Global: ";
            default -> TextUtil.title(l.type) + ": ";
        };
        switch (l.status) {
            case "COOLDOWN" -> {
                long left = l.cooldownEndsEpochMs - now;
                return new LaneLine(l.type, label, left > 0 ? "next quest ~" + Fmt.duration(left) : "ready \u2014 open /missions", HudModel.Kind.WARN);
            }
            case "ACTIVE", "COMPLETE" -> {
                boolean done = l.status.equals("COMPLETE");
                String v = shortName(l) + " " + (done ? "DONE" : fmt(l.progress) + "/" + fmt(l.goal) + ("minute".equals(l.unit) ? " min" : ""));
                if (l.type.equals("GLOBAL") && l.cycleEndsEpochMs > 0) {
                    long left = l.cycleEndsEpochMs - now;
                    v += left > 0 ? " \u00B7 " + Fmt.duration(left) : " \u00B7 cycling";
                } else if (done && l.cooldownEndsEpochMs > 0) {
                    long left = l.cooldownEndsEpochMs - now;
                    v += left > 0 ? " \u00B7 next ~" + Fmt.duration(left) : " \u00B7 next ready";
                }
                return new LaneLine(l.type, label, v, done ? HudModel.Kind.GOOD : HudModel.Kind.NORMAL);
            }
            default -> { return new LaneLine(l.type, label, "reset \u2014 open /missions", HudModel.Kind.BAD); }
        }
    }

    private static String shortName(MissionLane l) {
        return switch (l.kind) {
            case "MINE", "KILL" -> l.subject;
            case "REFORGE" -> l.subject + "+ reforge";
            case "KOTH" -> "KOTH";
            case "DUNGEON" -> (l.subject.isEmpty() ? "dungeon" : l.subject) + (l.difficulty.isEmpty() ? "" : " " + l.difficulty);
            default -> l.description.length() > 24 ? l.description.substring(0, 23) + "\u2026" : l.description;
        };
    }

    public synchronized List<String> status() {
        List<String> out = new ArrayList<>();
        String t = "\u00A7b[TechMines]\u00A7r ";
        long now = clock.epochMillis();
        if (data.lanes.isEmpty()) { out.add(t + "No missions seen yet. Open /missions once."); return out; }
        out.add(t + "Missions (last read " + (data.lastSyncEpochMs <= 0 ? "never" : Fmt.duration(now - data.lastSyncEpochMs) + " ago") + "):");
        for (String type : TYPE_ORDER) {
            MissionLane l = data.lanes.get(type);
            if (l == null) continue;
            LaneLine ln = line(l, now);
            out.add("  " + ln.label() + ln.value() + (l.status.equals("ACTIVE") && !l.description.isEmpty() ? " \u00A77(" + l.description + ")" : ""));
        }
        out.add("  Accuracy: " + data.mismatches + " mismatch" + (data.mismatches == 1 ? "" : "es") + " in " + data.compared + " comparisons over " + data.syncs + " reads (see missions.log)");
        return out;
    }

    public synchronized void reset() {
        data.lanes.clear(); data.lastSyncEpochMs = 0; data.syncs = 0; data.compared = 0; data.mismatches = 0;
    }

    private static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-6) return String.format(Locale.ROOT, "%,d", Math.round(v));
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
