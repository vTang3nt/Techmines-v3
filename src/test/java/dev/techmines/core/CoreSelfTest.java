package dev.techmines.core;

import java.nio.file.*;
import java.util.*;

/** Plain-Java self test (no JUnit). Run: java dev.techmines.core.CoreSelfTest. Exits non-zero on any failure. */
public final class CoreSelfTest {
    static int passed, failed;

    static final class FakeClock implements Clock {
        long nano = 1_000_000_000_000L, epoch = 1_800_000_000_000L;
        public long nanoTime() { return nano; }
        public long epochMillis() { return epoch; }
        void advance(long ms) { nano += ms * 1_000_000L; epoch += ms; }
    }

    static void check(boolean ok, String name) {
        if (ok) passed++; else { failed++; System.out.println("FAIL: " + name); }
    }

    static final String ME = "vTangent";
    static final String START = "\u2726 DUNGEON \u2014 arctic [HARD \u2620HARDCORE] \u2014 clear each wave to open the way forward! 10:00 on the clock. One life!";
    static final String START_NORMAL = "\u2726 DUNGEON \u2014 cyber lab [EASY] \u2014 clear each wave to open the way forward! 10:00 on the clock.";
    static final String COMPLETE = "\u2726 DUNGEON COMPLETE! \u2014 arctic";
    static final String FAILED = "\u2716 DUNGEON FAILED \u2014 Everyone died!";
    static final String FRENZY = "\u2694 DUNGEON FRENZY \u2694\n\nFor the next 60 seconds, any dungeon you start has 5x loot chances! (Requires Level 205+)";
    static final String FRENZY_BONUS = "\u2694 DUNGEON FRENZY \u2694 \u2014 this run rolls rare loot at 5x!";

    static TechMinesCore mk(Path dir, FakeClock c) { return new TechMinesCore(dir, c, s -> System.out.println("  log: " + s)); }
    static List<String> chat(TechMinesCore core, String msg) { return core.onChat(msg, ChatSource.SYSTEM, ME); }
    static void rm(Path p) throws Exception {
        if (!Files.exists(p)) return;
        try (var w = Files.walk(p)) { w.sorted(Comparator.reverseOrder()).forEach(x -> x.toFile().delete()); }
    }

    public static void main(String[] a) throws Exception {
        Path dir = Files.createTempDirectory("tm");
        try {
            parsing();
            customCapsuleCommands(dir);
            spoofing(dir);
            dungeonFlow(dir);
            drops(dir);
            modulesTest(dir);
            frenzyTest(dir);
            storage(dir);
            realLog(dir);
            joinedParty(dir);
            autoFish();
            bossClear(dir);
            hudTests(dir);
            perDungeon(dir);
            orderTests(dir);
            frenzyAway(dir);
            creditsTests(dir);
            oldConfigs(dir);
            missionTests(dir);
            abilityTests(dir);
            waveAndColourTests(dir);
        } finally { rm(dir); }
        System.out.println("passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    static void parsing() {
        var s = DungeonDetector.parse(ChatLine.of(START)).orElse(null);
        check(s instanceof DungeonDetector.Start st && st.dungeon().equals("Arctic") && st.difficulty().equals("Hard") && st.hardcore(), "start hardcore parsed");
        var n = DungeonDetector.parse(ChatLine.of(START_NORMAL)).orElse(null);
        check(n instanceof DungeonDetector.Start st2 && st2.dungeon().equals("Cyber Lab") && st2.difficulty().equals("Easy") && !st2.hardcore(), "start normal parsed");
        check(DungeonDetector.parse(ChatLine.of("\u00A7a\u00A7l" + START)).isPresent(), "formatting codes stripped");
        var c = DungeonDetector.parse(ChatLine.of(COMPLETE)).orElse(null);
        check(c instanceof DungeonDetector.Complete cc && cc.dungeon().equals("Arctic"), "complete parsed");
        check(DungeonDetector.parse(ChatLine.of(FAILED)).orElse(null) instanceof DungeonDetector.Failed, "failed parsed");
        check(DungeonDetector.parse(ChatLine.of(FRENZY_BONUS)).isEmpty(), "frenzy bonus is NOT a dungeon start");
        check(DungeonDetector.parse(ChatLine.of("[\u2605374] MVP Star \u00BB " + START)).isEmpty(), "ranked chat line does not match start");

        check(FrenzyDetector.parse(ChatLine.of(FRENZY)).orElse(null) instanceof FrenzyDetector.Standalone fs && fs.durationSec() == 60 && fs.multiplier() == 5, "standalone frenzy parsed (single component)");
        check(FrenzyDetector.parse(ChatLine.of("For the next 90 seconds, any dungeon you start has 5x loot chance!")).orElse(null) instanceof FrenzyDetector.Standalone fs2 && fs2.durationSec() == 90, "standalone body-only, custom duration");
        check(FrenzyDetector.parse(ChatLine.of(FRENZY_BONUS)).orElse(null) instanceof FrenzyDetector.RunBonus, "run bonus parsed");
        check(FrenzyDetector.parse(ChatLine.of("\u2694 DUNGEON FRENZY \u2694")).isEmpty(), "header-only line does nothing");

        var cfg = new DetectionConfig(); cfg.compile(x -> {});
        String[][] cases = {
                {"RARE DROP! vTangent has looted 5-STAR CAPSULE \u2606\u2606\u2606\u2606\u2606 (1 in 50)", "5star"},
                {"RARE DROP! vTangent has looted 6-STAR CAPSULE \u2730\u2730\u2730\u2730\u2730\u2730 (1 in 100)", "6star"},
                {"rare drop! vtangent has looted cyber capsule (1 in 1,000)", "cyber"},
                {"RARE DROP! vTangent has looted HAUNTED CAPSULE", "haunted"},
                {"RARE DROP! vTangent has looted Credit Capsule (1 in 20)", "credit"},
                {"RARE DROP! vTangent has looted Evolution Capsule", "evolution"},
                {"RARE DROP! vTangent has looted GALAXY CAPSULE (1 in 5,000)", "galaxy"},
        };
        for (String[] cs : cases) {
            var d = RewardDetector.parse(ChatLine.of(cs[0]), cfg, true).orElse(null);
            check(d != null && d.kind() == RewardDetector.Kind.CAPSULE && cs[1].equals(d.typeId()) && d.player().equalsIgnoreCase(ME), "capsule type " + cs[1]);
        }
        String customId = cfg.addCustomCapsule("Gumdrop Capsule");
        cfg.compile(x -> {});
        var custom = RewardDetector.parse(ChatLine.of("RARE DROP! vTangent has looted Gumdrop Capsule (1 in 250)"), cfg, true).orElse(null);
        check(customId.equals("gumdrop_capsule") && custom != null && custom.typeId().equals(customId), "user-added capsule detection");
        var d5 = RewardDetector.parse(ChatLine.of(cases[0][0]), cfg, true).get();
        check(d5.stars() == 5 && d5.chance().equals("1 in 50"), "stars and chance extracted");
        check(RewardDetector.parse(ChatLine.of("[\u2605374] MVP Star \u00BB RARE DROP! vTangent has looted 5-STAR CAPSULE (1 in 50)"), cfg, true).isEmpty(), "ranked chat spoof of drop rejected");
    }

    static void customCapsuleCommands(Path base) throws Exception {
        var core = mk(base.resolve("custom-capsule-command"), new FakeClock());
        var added = cmd(core, "tm capsule add Gumdrop Capsule");
        check(added.toString().contains("gumdrop_capsule"), "custom capsule command adds a normalized ID");
        check(Boolean.TRUE.equals(core.hud.capsules.get("gumdrop_capsule")), "custom capsule is enabled on the HUD");
        var drop = RewardDetector.parse(ChatLine.of("RARE DROP! vTangent has looted Gumdrop Capsule (1 in 250)"), core.detection, true).orElse(null);
        check(drop != null && drop.typeId().equals("gumdrop_capsule"), "custom capsule command enables drop detection");
        check(cmd(core, "tm capsule list").toString().contains("Gumdrop Capsule"), "custom capsule appears in the list");
        check(cmd(core, "tm capsule add Gumdrop Capsule").toString().contains("already registered"), "duplicate custom capsule is rejected");
        check(cmd(core, "tm capsule remove gumdrop_capsule").toString().contains("Removed"), "custom capsule can be removed");
        check(RewardDetector.parse(ChatLine.of("RARE DROP! vTangent has looted Gumdrop Capsule"), core.detection, true).isEmpty(), "removed custom capsule no longer matches");
        core.shutdown();
    }

    static void spoofing(Path base) throws Exception {
        Path dir = base.resolve("spoof"); var clock = new FakeClock(); var core = mk(dir, clock);
        core.onChat(START, ChatSource.PLAYER, ME);
        check(core.activeRun() == null, "signed player chat never starts a run");
        chat(core, "[\u2605374] MVP Star \u00BB " + START);
        check(core.activeRun() == null, "plugin-formatted player line never starts a run");
        core.onChat(START, ChatSource.OVERLAY, ME);
        check(core.activeRun() == null, "action bar never starts a run");
        chat(core, "[\u2605374] MVP Star \u00BB " + FRENZY);
        check(core.frenzy.lastFrenzyEpochMs == 0, "spoofed frenzy ignored");
        chat(core, START);
        check(core.activeRun() != null, "real server line starts a run");
        chat(core, "[\u2605374] MVP Star \u00BB " + COMPLETE);
        chat(core, "[\u2605374] MVP Star \u00BB " + FAILED);
        check(core.activeRun() != null && core.stats.totalSuccess == 0 && core.stats.totalFailed == 0, "spoofed complete/fail ignored");
    }

    static void dungeonFlow(Path base) throws Exception {
        Path dir = base.resolve("flow"); var clock = new FakeClock(); var core = mk(dir, clock);
        chat(core, START); clock.advance(163_000);
        check(Math.abs(core.currentElapsedMs() - 163_000) < 5, "timer elapsed");
        chat(core, COMPLETE);
        check(core.stats.totalSuccess == 1 && core.stats.pbFor("Arctic", "Hard", true) == 163_000, "success + PB recorded");
        check(core.activeRun() == null && !core.timerRunning(), "timer stopped");

        chat(core, START); clock.advance(200_000); chat(core, COMPLETE);
        check(core.stats.pbFor("Arctic", "Hard", true) == 163_000, "slower run does not replace PB");
        chat(core, START); clock.advance(150_000); var out = chat(core, COMPLETE);
        check(core.stats.pbFor("Arctic", "Hard", true) == 150_000 && out.get(0).contains("NEW PB"), "faster run sets PB");
        check(core.stats.averageMs() == (163_000 + 200_000 + 150_000) / 3, "average time");

        int succBefore = core.stats.totalSuccess; long pbBefore = core.stats.overallPbMs;
        chat(core, START); clock.advance(10_000); chat(core, FAILED);
        check(core.stats.totalFailed == 1 && core.stats.totalSuccess == succBefore && core.stats.overallPbMs == pbBefore, "failed run separate, PB untouched");
        check(core.capsules.capsules.get("5star").runsSince == succBefore, "failed run did not increment runs-since");

        chat(core, COMPLETE); // no active run (mod joined mid-run)
        check(core.stats.totalSuccess == succBefore + 1 && core.stats.overallPbMs == pbBefore, "complete without start counted but no fake time/PB");

        chat(core, START); clock.advance(5_000); chat(core, START_NORMAL);
        check(core.activeRun().dungeon.equals("Cyber Lab"), "new start replaces unfinished run");
        check(core.history.runs.stream().noneMatch(r -> r.result.equals("ABORTED")), "aborted runs not in history");

        core.manualStop();
        check(core.activeRun() == null && core.stats.totalSuccess == succBefore + 1, "manual stop is not a recorded run");
        core.manualStart(); clock.advance(2_000);
        check(core.timerRunning() && core.currentElapsedMs() >= 1_999, "manual start works");
        core.resetTimer();
        check(!core.timerRunning() && core.currentElapsedMs() == 0, "reset works");
        check(Fmt.duration(3_661_000).equals("01:01:01") && Fmt.duration(65_000).equals("01:05"), "time formats");
    }

    static void drops(Path base) throws Exception {
        Path dir = base.resolve("drops"); var clock = new FakeClock(); var core = mk(dir, clock);
        for (int i = 0; i < 24; i++) { chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(70_000); }
        check(core.capsules.capsules.get("6star").runsSince == 24, "24 runs since 6-star");

        chat(core, "RARE DROP! KissMyM4 has looted 5-STAR CAPSULE \u2606\u2606\u2606\u2606\u2606 (1 in 50)");
        check(core.capsules.capsules.get("5star").total == 0, "other player's drop ignored");

        // drop just after completion (within window) -> attributed to last run, counter 0
        chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(2_000);
        var o = chat(core, "RARE DROP! vtangent has looted 6-STAR CAPSULE \u2606\u2606\u2606\u2606\u2606\u2606 (1 in 100)");
        var s6 = core.capsules.capsules.get("6star");
        check(s6.total == 1 && s6.runsSince == 0 && !o.isEmpty() && o.get(0).contains("25 runs"), "drop after completion resets to 0");
        check(core.history.runs.get(core.history.runs.size() - 1).rewards.size() == 1, "reward attached to run history");
        check(core.capsules.capsules.get("5star").runsSince == 25, "other counters unaffected");

        // drop during run (before COMPLETE) -> stays 0 after completion
        clock.advance(100_000); chat(core, START); clock.advance(50_000);
        chat(core, "RARE DROP! vTangent has looted CYBER CAPSULE (1 in 1,000)");
        chat(core, COMPLETE);
        check(core.capsules.capsules.get("cyber").runsSince == 0 && core.capsules.capsules.get("6star").runsSince == 1, "drop before completion stays at 0, others +1");

        // drop outside dungeon context is ignored
        clock.advance(300_000);
        chat(core, "RARE DROP! vTangent has looted GALAXY CAPSULE (1 in 5,000)");
        check(core.capsules.capsules.get("galaxy").total == 0, "drop outside dungeon window ignored");

        // failed run -> drop not attributed
        chat(core, START); clock.advance(5_000); chat(core, FAILED); clock.advance(1_000);
        chat(core, "RARE DROP! vTangent has looted GALAXY CAPSULE (1 in 5,000)");
        check(core.capsules.capsules.get("galaxy").total == 0, "drop after failed run ignored");

        // duplicate delivery of same message
        clock.advance(100_000); chat(core, START); clock.advance(10_000);
        chat(core, "RARE DROP! vTangent has looted HAUNTED CAPSULE"); clock.advance(200);
        chat(core, "RARE DROP! vTangent has looted HAUNTED CAPSULE");
        check(core.capsules.capsules.get("haunted").total == 1, "duplicate message counted once");

        // account switch
        var out2 = core.onChat("RARE DROP! NewAccount has looted EVOLUTION CAPSULE", ChatSource.SYSTEM, "NewAccount");
        check(core.capsules.capsules.get("evolution").total == 1 && !out2.isEmpty(), "uses current account name");
        check(core.onChat("RARE DROP! vTangent has looted EVOLUTION CAPSULE (x)", ChatSource.SYSTEM, null).isEmpty(), "unknown local user => ignore");
    }

    static void modulesTest(Path base) throws Exception {
        Path dir = base.resolve("mods"); var clock = new FakeClock(); var core = mk(dir, clock);
        for (int i = 0; i < 12; i++) { chat(core, START); clock.advance(90_000); chat(core, COMPLETE); clock.advance(65_000); }
        check(core.modules.runsSince == 12, "module runs-since counts");
        chat(core, START); clock.advance(90_000); chat(core, COMPLETE); clock.advance(1_000);
        chat(core, "vTangent has won Huge Boreal Module (2x)");
        check(core.modules.total == 1 && core.modules.runsSince == 0, "module (2x) is a strength multiplier: counts as ONE module");
        chat(core, "vTangent has won Module Bag");
        chat(core, "vTangent has won Huge Module Bags (3x)");
        chat(core, "Player123 has won Huge Boreal Module");
        chat(core, "vTangent has bought Huge Boreal Module for 5000 coins");
        chat(core, "[\u2605374] MVP Star \u00BB vTangent has won Huge Boreal Module");
        check(core.modules.total == 1, "bags / other players / trades / chat all ignored");
        chat(core, "RARE DROP! vTangent has looted Huge Boreal Module (1 in 200)");
        check(core.modules.total == 2, "RARE DROP prefix module also counted");
        chat(core, "CRAZY RARE DROP! vTangent has looted \u2727 Huge Fluxgate Module (3x) \u2727 (1 in 900)"); clock.advance(2_000);
        check(core.modules.total == 3, "decorated module name with (3x) counted once");
        core.settings.moduleDetection = false;
        chat(core, "vTangent has won Another Module"); check(core.modules.total == 3, "module detection toggle off");
    }

    static void frenzyTest(Path base) throws Exception {
        Path dir = base.resolve("frenzy"); var clock = new FakeClock(); var core = mk(dir, clock);
        check(core.sinceLastFrenzyMs() == -1 && !core.frenzyActive(), "no frenzy yet");
        chat(core, FRENZY);
        long stamp = core.frenzy.lastFrenzyEpochMs;
        check(stamp == clock.epoch && core.frenzyActive() && core.frenzyRemainingMs() == 60_000, "standalone starts frenzy");

        clock.advance(10_000);
        chat(core, START);
        chat(core, FRENZY_BONUS);
        check(core.frenzy.lastFrenzyEpochMs == stamp, "bonus message does NOT reset last-frenzy timestamp");
        check(core.frenzyRemainingMs() == 50_000, "bonus message does NOT restart countdown");
        check(core.activeRun().frenzyBoosted, "bonus flags current run");
        check(core.frenzy.totalFrenzies == 1, "bonus not counted as new frenzy");

        clock.advance(100_000);
        check(!core.frenzyActive() && core.sinceLastFrenzyMs() == 110_000, "time since keeps counting after expiry");
        chat(core, COMPLETE);

        // bonus arriving BEFORE the start line
        clock.advance(5_000); chat(core, FRENZY_BONUS); clock.advance(500); chat(core, START);
        check(core.activeRun().frenzyBoosted && core.frenzy.lastFrenzyEpochMs == stamp, "early bonus applied to next run, no reset");
        chat(core, FAILED);

        // survives restart
        clock.advance(3_600_000);
        core.shutdown();
        var core2 = mk(dir, clock);
        check(core2.frenzy.lastFrenzyEpochMs == stamp && core2.sinceLastFrenzyMs() == clock.epoch - stamp, "last-frenzy survives restart");
        clock.advance(1_000); chat(core2, FRENZY);
        check(core2.frenzy.lastFrenzyEpochMs == clock.epoch && core2.frenzy.totalFrenzies == 2, "new standalone resets timestamp");
    }

    static void storage(Path base) throws Exception {
        Path dir = base.resolve("store"); var clock = new FakeClock(); var core = mk(dir, clock);
        chat(core, START); clock.advance(120_000); chat(core, COMPLETE); clock.advance(1_000);
        chat(core, "RARE DROP! vTangent has looted 5-STAR CAPSULE \u2606\u2606\u2606\u2606\u2606 (1 in 50)");
        var core2 = mk(dir, clock);
        check(core2.stats.totalSuccess == 1 && core2.capsules.capsules.get("5star").total == 1 && core2.stats.overallPbMs == 120_000, "stats persist across restart");

        Files.writeString(dir.resolve("dungeon_statistics.json"), "{ this is not json");
        var core3 = mk(dir, clock);
        check(core3.stats.totalSuccess == 1, "corrupt stats file recovered from backup");
        try (var s = Files.list(dir)) { check(s.anyMatch(p -> p.getFileName().toString().contains(".corrupt-")), "corrupt file quarantined"); }

        core3.resetCapsules();
        check(core3.capsules.capsules.get("5star").total == 0 && core3.stats.totalSuccess == 1, "individual reset");
        core3.resetAll();
        check(core3.stats.totalSuccess == 0 && core3.frenzy.lastFrenzyEpochMs == 0, "full reset");
        Files.writeString(dir.resolve("detection.json"), "{\"version\":2,\"dropPatterns\":[\"(unclosed\",\"^(?<player>\\\\w+) has snagged (?<item>.+)$\"]}");
        var core4 = mk(dir, clock);
        chat(core4, START); chat(core4, "vTangent has snagged Cyber Capsule");
        check(core4.capsules.capsules.get("cyber").total == 1, "custom pattern added via detection.json, bad pattern skipped");
    }

    /** Replays message shapes copied from a real TechMines debug.log. */
    static void realLog(Path base) throws Exception {
        Path dir = base.resolve("real"); var clock = new FakeClock(); var core = mk(dir, clock);

        // Frenzy arrives as SEPARATE lines; the second one is cut after "start"
        chat(core, "\u2694 DUNGEON FRENZY \u2694");
        check(core.frenzy.lastFrenzyEpochMs == 0, "header-only line does not start a frenzy");
        chat(core, "For the next 60 seconds, any dungeon you start");
        check(core.frenzy.lastFrenzyEpochMs == clock.epoch && core.frenzyRemainingMs() == 60_000, "split frenzy line starts frenzy");
        long stamp = core.frenzy.lastFrenzyEpochMs;
        chat(core, "has 5x loot chances! (Requires Level 205+)");
        check(core.frenzy.totalFrenzies == 1, "trailing half is ignored");

        // run bonus line (no trailing swords) arrives BEFORE the start line, exactly as logged
        clock.advance(50_000);
        chat(core, "\u2694 DUNGEON FRENZY \u2014 this run rolls rare loot at 5x!");
        chat(core, START);
        check(core.activeRun().frenzyBoosted && core.frenzy.lastFrenzyEpochMs == stamp, "logged bonus-before-start order works, no reset");

        // CRAZY RARE DROP tier
        clock.advance(60_000);
        chat(core, "CRAZY RARE DROP! TrevDaMCKing has looted CYBER CAPSULE (1 in 1,333)");
        check(core.capsules.capsules.get("cyber").total == 0, "CRAZY RARE DROP of another player ignored");
        chat(core, "CRAZY RARE DROP! vTangent has looted CYBER CAPSULE (1 in 1,333)");
        chat(core, "CRAZY RARE DROP! vTangent has looted CREDIT CAPSULE (1 in 667)");
        check(core.capsules.capsules.get("cyber").total == 1 && core.capsules.capsules.get("credit").total == 1, "own CRAZY RARE DROP capsules counted");

        // 3-star (not in the original list) gets its own counter; non-capsule drops ignored
        chat(core, "RARE DROP! vTangent has looted 3-STAR CAPSULE \u2730\u2730\u2730 (1 in 33)");
        check(core.capsules.capsules.containsKey("3star") && core.capsules.capsules.get("3star").total == 1, "3-star capsule tracked");
        check(core.detection.displayName("3star").equals("3-Star Capsule"), "3-star display name");
        chat(core, "RARE DROP! vTangent has looted Bottled Blizzard (1 in 50)");
        chat(core, "CRAZY RARE DROP! vTangent has looted Stormglass Visor (1 in 769)");
        chat(core, "RARE DROP! vTangent has looted Oceanveil \u2756 (1 in 200)");
        check(core.modules.total == 0 && core.capsules.capsules.get("5star").total == 0, "non-capsule rare drops ignored");
        chat(core, "[\u2605464] !Terb! \u00BB [CYBER CAPSULE 1x [item/cyan_bundle@items]] selling");
        check(core.capsules.capsules.get("cyber").total == 1, "selling chat line ignored");

        // "You left the dungeon." ends the run without recording it
        int ok = core.stats.totalSuccess, bad = core.stats.totalFailed;
        chat(core, COMPLETE); clock.advance(10_000);
        chat(core, "You left the dungeon.");
        check(core.activeRun() == null && core.stats.totalSuccess == ok + 1, "leaving after completion changes nothing");
        chat(core, "\u2726 DUNGEON \u2014 arctic [NIGHTMARE] \u2014 clear each wave to open the way forward! 10:00 on the clock.");
        check(core.activeRun().difficulty.equals("Nightmare") && !core.activeRun().hardcore, "nightmare non-hardcore parsed");
        clock.advance(7_000);
        chat(core, "\u2620 vTangent died! \u221210 seconds off the dungeon timer.");
        var o = chat(core, "You left the dungeon.");
        check(core.activeRun() == null && !core.timerRunning() && core.stats.totalSuccess == ok + 1 && core.stats.totalFailed == bad && !o.isEmpty(), "leaving mid-run stops timer, records nothing");
        chat(core, "[\u2605329] someone \u00BB You left the dungeon.");

        // our own readout lines fed back through chat are ignored
        int hist = core.history.runs.size();
        chat(core, "[TechMines] Dungeon started: Arctic [Hard]");
        check(core.activeRun() == null && core.history.runs.size() == hist, "own readout lines ignored");

        // old detection.json (no version, old patterns) is upgraded
        Files.writeString(dir.resolve("detection.json"), "{\"dropPatterns\":[\"^old (?<player>\\\\w+) (?<item>.+)$\"]}");
        var core2 = mk(dir, clock);
        check(core2.detection.version == DetectionConfig.CURRENT_VERSION, "old detection.json upgraded");
        chat(core2, START);
        chat(core2, "CRAZY RARE DROP! vTangent has looted GALAXY CAPSULE (1 in 5,000)");
        check(core2.capsules.capsules.get("galaxy").total == 1, "upgraded patterns detect CRAZY RARE DROP");
    }

    /** Real case: joined a party, no start line was ever seen, own capsule dropped 5s before COMPLETE. */
    static void joinedParty(Path base) throws Exception {
        Path dir = base.resolve("party"); var clock = new FakeClock(); var core = mk(dir, clock);
        for (int i = 0; i < 3; i++) { chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(70_000); }
        chat(core, "Joined the dungeon party (2/4).");
        clock.advance(60_000);
        chat(core, "RARE DROP! vTangent has looted 6-STAR CAPSULE \u2730\u2730\u2730\u2730\u2730\u2730 (1 in 100)");
        check(core.capsules.capsules.get("6star").total == 0, "drop is held, not yet counted");
        clock.advance(10); chat(core, "+0.55 Credits for completing the dungeon.");
        clock.advance(5_000);
        var out = chat(core, COMPLETE);
        check(core.capsules.capsules.get("6star").total == 1 && core.capsules.capsules.get("6star").runsSince == 0, "held drop credited on completion");
        check(out.stream().anyMatch(l -> l.contains("DROP!")), "drop readout shown");
        check(core.capsules.capsules.get("5star").runsSince == 4, "other counters still +1");
        check(core.history.runs.get(core.history.runs.size() - 1).rewards.size() == 1, "reward attached to that run");

        // a held drop must not leak into a later, unrelated completion
        clock.advance(200_000);
        chat(core, "RARE DROP! vTangent has looted CYBER CAPSULE (1 in 1,333)");
        clock.advance(120_000);
        chat(core, COMPLETE);
        check(core.capsules.capsules.get("cyber").total == 0, "drop older than 30s is not credited");
        // held drop discarded when a new dungeon starts
        clock.advance(120_000);
        chat(core, "RARE DROP! vTangent has looted CREDIT CAPSULE (1 in 667)");
        chat(core, START); clock.advance(60_000); chat(core, FAILED);
        chat(core, COMPLETE);
        check(core.capsules.capsules.get("credit").total == 0, "held drop dropped on new start/fail");
    }

    static void autoFish() {
        var s = new Settings();
        s.autoFishMinDelayMs = 200; s.autoFishMaxDelayMs = 800; s.autoFishRecastDelayMs = 700;
        var rnd = new java.util.Random(42);
        var logic = new AutoFishLogic(s, rnd);
        long t = 5_000_000_000L; final long step = 50_000_000L;
        check(logic.tick(t, new AutoFishLogic.Inputs(true, false, false)) == AutoFishLogic.Action.NONE, "disabled does nothing");

        // enabled, nothing cast yet -> casts after recast delay, once
        logic.setEnabled(true, t, false);
        int casts = 0; boolean hook = false; boolean prompt = false; int reels = 0;
        java.util.List<Long> delays = new java.util.ArrayList<>();
        long promptStart = -1;
        for (int i = 0; i < 4000; i++) {
            t += step;
            // simulate the world: a cast creates the hook ~200ms later; prompt appears 3s after hook; lasts 1s
            var a = logic.tick(t, new AutoFishLogic.Inputs(true, hook, prompt));
            if (a == AutoFishLogic.Action.CAST) { casts++; check(!hook, "never casts while hook is out"); hookAppearsAt = t + 200_000_000L; }
            if (a == AutoFishLogic.Action.REEL) {
                reels++;
                check(prompt, "reel only while prompt is visible");
                delays.add((t - promptStart) / 1_000_000L);
                hook = false; prompt = false; hookAppearsAt = -1; promptAt = -1;
            }
            if (hookAppearsAt > 0 && t >= hookAppearsAt) { hook = true; hookAppearsAt = -1; promptAt = t + 3_000_000_000L; }
            if (hook && promptAt > 0 && t >= promptAt) { prompt = true; promptStart = t; promptAt = -1; promptEnd = t + 1_000_000_000L; }
            if (prompt && t >= promptEnd) prompt = false;
            if (reels >= 12) break;
        }
        check(reels >= 12 && casts >= 12, "full cast/reel cycle repeats (" + reels + " reels, " + casts + " casts)");
        long min = delays.stream().min(Long::compare).get(), max = delays.stream().max(Long::compare).get();
        check(min >= 200 && max <= 900, "reaction delays stay inside configured window: " + min + ".." + max);
        check(delays.stream().distinct().count() > 3, "reaction delays vary");

        // prompt vanishes before the delay -> reel cancelled
        var l2 = new AutoFishLogic(s, new java.util.Random(7));
        long n = 1_000_000_000L;
        l2.setEnabled(true, n, true);
        l2.tick(n, new AutoFishLogic.Inputs(true, true, true));
        check(l2.state() == AutoFishLogic.State.PENDING_REEL && l2.consumeBiteEvent(), "bite schedules a reel and reports it");
        check(l2.tick(n + 10_000_000L, new AutoFishLogic.Inputs(true, true, false)) == AutoFishLogic.Action.NONE && l2.state() == AutoFishLogic.State.WAIT_BITE, "prompt gone -> pending reel cancelled");
        for (int i = 0; i < 40; i++) check(l2.tick(n + 20_000_000L + i * 50_000_000L, new AutoFishLogic.Inputs(true, true, false)) == AutoFishLogic.Action.NONE, "no click without prompt");

        // menu open pauses and cancels; disabling stops everything
        var l3 = new AutoFishLogic(s, new java.util.Random(9));
        l3.setEnabled(true, n, true);
        l3.tick(n, new AutoFishLogic.Inputs(true, true, true));
        var act = l3.tick(n + 5_000_000_000L, new AutoFishLogic.Inputs(false, true, true));
        check(act == AutoFishLogic.Action.NONE && l3.state() == AutoFishLogic.State.WAIT_BITE, "menu open: no click, pending cancelled");
        l3.setEnabled(false, n, true);
        check(l3.tick(n + 9_000_000_000L, new AutoFishLogic.Inputs(true, true, true)) == AutoFishLogic.Action.NONE && !l3.isEnabled(), "disabled: no actions at all");

        // reel that does not take (hook stays) goes back to watching
        var l4 = new AutoFishLogic(s, new java.util.Random(3));
        l4.setEnabled(true, n, true);
        l4.tick(n, new AutoFishLogic.Inputs(true, true, true));
        long tt = n; AutoFishLogic.Action last = AutoFishLogic.Action.NONE;
        for (int i = 0; i < 30 && last != AutoFishLogic.Action.REEL; i++) { tt += 50_000_000L; last = l4.tick(tt, new AutoFishLogic.Inputs(true, true, true)); }
        check(last == AutoFishLogic.Action.REEL, "reel issued");
        tt += 4_000_000_000L; l4.tick(tt, new AutoFishLogic.Inputs(true, true, false));
        check(l4.state() == AutoFishLogic.State.WAIT_BITE, "hook still out after reel -> watch again");
    }
    static long hookAppearsAt = -1, promptAt = -1, promptEnd = -1;

    static final String SLAIN = "\u2726 Sakura Wisp is slain!";
    static final String CREDITS = "+0.55 Credits for completing the dungeon.";

    /** Completion = boss slain + credits line; works when leaving early, no double count with the later COMPLETE line. */
    static void bossClear(Path base) throws Exception {
        Path dir = base.resolve("boss"); var clock = new FakeClock(); var core = mk(dir, clock);
        check(DungeonDetector.parse(ChatLine.of(SLAIN)).orElse(null) instanceof DungeonDetector.Slain sl && sl.boss().equals("Sakura Wisp"), "slain line parsed");
        check(DungeonDetector.parse(ChatLine.of(CREDITS)).orElse(null) instanceof DungeonDetector.Credits, "credits line parsed");
        check(DungeonDetector.parse(ChatLine.of("+1.25 Credits for completing the dungeon")).isPresent(), "any credit amount accepted");
        check(DungeonDetector.parse(ChatLine.of("+0.55 Credits for selling an item")).isEmpty(), "other credit messages ignored");

        // sakura run from the real log: start, boss dies at 1:20, credits, player leaves 3s later, no COMPLETE line
        chat(core, "\u2726 DUNGEON \u2014 sakura [EASY \u2620HARDCORE] \u2014 clear each wave to open the way forward! 10:00 on the clock. One life!");
        clock.advance(80_000);
        chat(core, SLAIN); clock.advance(30);
        var out = chat(core, CREDITS);
        check(core.stats.totalSuccess == 1 && core.activeRun() == null && !core.timerRunning(), "slain+credits completes the run");
        check(core.stats.pbFor("Sakura", "Easy", true) == 80_000, "time is taken at the boss kill (80.0s)");
        check(out.get(0).contains("Completed") && out.get(0).contains("Sakura"), "completion readout shown");
        clock.advance(3_000);
        chat(core, "\u26A0 Teleporting will remove you from the dungeon! Do it again within 5s to confirm.");
        chat(core, "You left the dungeon.");
        check(core.stats.totalSuccess == 1 && core.stats.totalFailed == 0, "leaving after the clear changes nothing");

        // normal run: slain, credits, then the COMPLETE line ~5s later must NOT count twice
        clock.advance(60_000);
        chat(core, START); clock.advance(120_000);
        chat(core, SLAIN); chat(core, CREDITS); clock.advance(5_000);
        chat(core, COMPLETE);
        check(core.stats.totalSuccess == 2, "COMPLETE after a pair completion is not counted again");
        check(core.stats.pbFor("Arctic", "Hard", true) == 120_000, "arctic time ends at the boss kill");

        // drops that arrive between slain and credits attach to the run
        clock.advance(60_000);
        chat(core, START); clock.advance(100_000);
        chat(core, SLAIN);
        chat(core, "RARE DROP! vTangent has looted 5-STAR CAPSULE \u2606\u2606\u2606\u2606\u2606 (1 in 50)");
        chat(core, CREDITS);
        check(core.capsules.capsules.get("5star").total == 1 && core.capsules.capsules.get("5star").runsSince == 0, "drop between slain and credits counted");
        check(core.stats.totalSuccess == 3, "that run counted once");

        // fallback: no slain line, credits + COMPLETE still counts exactly once (old behaviour)
        clock.advance(60_000);
        chat(core, START); clock.advance(90_000);
        chat(core, CREDITS); clock.advance(5_000); chat(core, COMPLETE);
        check(core.stats.totalSuccess == 4, "fallback COMPLETE still counts once");

        // credits alone, or a slain line far from the credits, never completes a run
        clock.advance(60_000);
        chat(core, START); clock.advance(30_000);
        chat(core, "\u2726 Frost Sentinel is slain!"); clock.advance(100_000);
        chat(core, CREDITS);
        check(core.stats.totalSuccess == 4 && core.activeRun() != null, "minion slain long before credits: no completion");
        chat(core, "You left the dungeon.");
        check(core.activeRun() == null && core.stats.totalSuccess == 4, "leaving without a clear records nothing");

        // spoofing
        chat(core, START); clock.advance(10_000);
        chat(core, "[\u2605374] MVP Star \u00BB Sakura Wisp is slain!");
        chat(core, "[\u2605374] MVP Star \u00BB +0.55 Credits for completing the dungeon.");
        core.onChat(SLAIN, ChatSource.PLAYER, ME); core.onChat(CREDITS, ChatSource.PLAYER, ME);
        check(core.stats.totalSuccess == 4 && core.activeRun() != null, "spoofed slain/credits lines ignored");
    }

    static String text(java.util.List<HudModel.HudLine> l) {
        StringBuilder sb = new StringBuilder();
        for (var x : l) sb.append(x.label()).append(x.value()).append('\n');
        return sb.toString();
    }
    static boolean has(java.util.List<HudModel.HudLine> l, String needle) { return text(l).contains(needle); }
    static java.util.List<String> cmd(TechMinesCore core, String c) { return TmCommands.run(c, core, null); }

    static void hudTests(Path base) throws Exception {
        Path dir = base.resolve("hud"); var clock = new FakeClock(); var core = mk(dir, clock);
        for (int i = 0; i < 3; i++) { chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(70_000); }
        chat(core, START); clock.advance(20_000);
        chat(core, "For the next 60 seconds, any dungeon you start"); clock.advance(30_000);

        var lines = HudModel.build(core, HudModel.FishingInfo.OFF);
        String t = text(lines);
        check(has(lines, "Dungeon: Arctic [Hard] \u2620 Hardcore"), "dungeon line");
        check(has(lines, "Time: 00:50") || has(lines, "Time: 00:49"), "live timer line: " + t.split("\n")[1]);
        check(has(lines, "Personal Best: 01:40"), "personal best line");
        check(has(lines, "Successful Runs: 3") && has(lines, "Failed Runs: 0"), "run counters");
        check(has(lines, "6-Star Capsule: 3 runs") && has(lines, "Cyber Capsule: 3 runs"), "all capsules shown by default");
        check(has(lines, "Modules: 3 runs (0 total)") && !has(lines, "Runs Since Module") && !has(lines, "Modules Found"), "modules on ONE line");
        check(has(lines, "6-Star Capsule: 3 runs (0 total)"), "capsule shows runs since AND total by default");
        check(has(lines, "DUNGEON FRENZY ACTIVE: 00:30") && has(lines, "Last Dungeon Frenzy: 00:30"), "frenzy lines");
        check(has(lines, "Frenzy Boosted: No"), "boosted line while a run is active");
        check(has(lines, "Auto Fish: OFF"), "autofish line");
        check(has(lines, "Average Time: 01:40") && has(lines, "This Dungeon: 3 won / 0 failed"), "average and per-dungeon runs");
        check(!has(lines, "Overall Best") && !has(lines, "Frenzy: Inactive"), "off-by-default elements hidden");

        // hide/show individual elements
        cmd(core, "tm hud hide failedRuns");
        check(!has(HudModel.build(core, null), "Failed Runs"), "hide element");
        cmd(core, "tm hud hide averageTime");
        check(!has(HudModel.build(core, null), "Average Time"), "hide another element");
        cmd(core, "tm hud show averageTime");
        check(has(HudModel.build(core, null), "Average Time"), "show element");
        check(cmd(core, "tm hud show nonsense").get(0).contains("No such element"), "unknown element rejected");

        // capsule choice: only 5-star, 6-star, evolution
        cmd(core, "tm hud capsule all off");
        cmd(core, "tm hud capsule 5star on"); cmd(core, "tm hud capsule 6star on"); cmd(core, "tm hud capsule evolution on");
        lines = HudModel.build(core, null);
        check(has(lines, "5-Star Capsule") && has(lines, "6-Star Capsule") && has(lines, "Evolution Capsule"), "chosen capsules shown");
        check(!has(lines, "Cyber Capsule") && !has(lines, "Haunted") && !has(lines, "Galaxy") && !has(lines, "Credit Capsule"), "other capsules hidden");
        // hidden capsule is still tracked
        chat(core, FAILED); clock.advance(100_000); chat(core, START); clock.advance(5_000);
        chat(core, "RARE DROP! vTangent has looted CYBER CAPSULE (1 in 1,333)");
        check(core.capsules.capsules.get("cyber").total == 1 && !has(HudModel.build(core, null), "Cyber"), "hidden capsule still detected and counted");
        cmd(core, "tm hud capsule cyber on");
        check(has(HudModel.build(core, null), "Cyber Capsule: 0 runs"), "capsule shown again after choosing it");
        cmd(core, "tm hud capsule all on");
        check(has(HudModel.build(core, null), "Galaxy Capsule"), "ALL CAPSULES on shows everything");
        // first individual choice while 'all' is on hides just that one
        cmd(core, "tm hud capsule galaxy off");
        var l2 = HudModel.build(core, null);
        check(!has(l2, "Galaxy") && has(l2, "Cyber Capsule") && has(l2, "6-Star"), "hide a single capsule from 'all' mode");
        cmd(core, "tm hud rewardmode runs");
        check(has(HudModel.build(core, null), "Cyber Capsule: 0 runs") && !has(HudModel.build(core, null), "total"), "reward mode: runs only");
        cmd(core, "tm hud rewardmode total");
        check(has(HudModel.build(core, null), "Cyber Capsule: 1 total") && !has(HudModel.build(core, null), "runs"), "reward mode: total only");
        cmd(core, "tm hud rewardmode both");
        check(has(HudModel.build(core, null), "Cyber Capsule: 0 runs (1 total)") && has(HudModel.build(core, null), "Modules: 3 runs (0 total)"), "reward mode: both (capsules and modules)");
        check(cmd(core, "tm hud rewardmode lots").get(0).contains("Usage"), "bad reward mode rejected");

        // layout settings, clamped and persisted
        cmd(core, "tm hud pos 20 50"); cmd(core, "tm hud scale 9"); cmd(core, "tm hud opacity 0.7"); cmd(core, "tm hud anchor topright");
        cmd(core, "tm hud color value ff00aa"); cmd(core, "tm hud bg off"); cmd(core, "tm hud spacing 4");
        check(core.hud.x == 20 && core.hud.y == 50 && core.hud.scale == 3.0 && core.hud.opacity == 0.7 && core.hud.anchor.equals("TOP_RIGHT"), "layout commands (scale clamped to 3)");
        check(core.hud.valueColor.equals("#FF00AA") && !core.hud.showBackground && core.hud.lineSpacing == 4, "colour, background, spacing");
        check(cmd(core, "tm hud color value zzz").get(0).contains("not a colour"), "bad colour rejected");
        check(cmd(core, "tm hud anchor middle").get(0).contains("Usage"), "bad anchor rejected");
        var core2 = mk(dir, clock);
        check(core2.hud.x == 20 && core2.hud.anchor.equals("TOP_RIGHT") && core2.hud.elements.get("failedRuns") == Boolean.FALSE && !core2.hud.allCapsules, "HUD settings survive restart");

        // master off / on, reset
        cmd(core, "tm hud off");
        check(HudModel.build(core, null).isEmpty(), "HUD off draws nothing");
        cmd(core, "tm hud toggle"); check(!HudModel.build(core, null).isEmpty(), "HUD toggle back on");
        cmd(core, "tm hud reset"); check(core.hud.x == 6 && core.hud.allCapsules, "HUD reset");

        // fishing lines
        cmd(core, "tm hud show fishingCatches"); cmd(core, "tm hud show fishingSession");
        var fl = HudModel.build(core, new HudModel.FishingInfo(true, false, 12, 75_000));
        check(has(fl, "Auto Fish: ON (live)") && has(fl, "Fishing Time: 01:15") && has(fl, "Catches: 12"), "fishing lines (live)");
        check(has(HudModel.build(core, new HudModel.FishingInfo(true, true, 4, 0)), "Auto Fish: ON (test)") && has(HudModel.build(core, new HudModel.FishingInfo(true, true, 4, 0)), "Bites Seen: 4"), "fishing lines (test)");

        // other commands
        check(!cmd(core, "tm stats").isEmpty() && !cmd(core, "tm help").isEmpty(), "stats and help print");
        check(TmCommands.isTmCommand("tm hud on") && TmCommands.isTmCommand("TechMines") && !TmCommands.isTmCommand("tmx") && !TmCommands.isTmCommand("tp me"), "command recognition");
        cmd(core, "tm timer start"); check(core.timerRunning(), "/tm timer start"); cmd(core, "tm timer reset"); check(!core.timerRunning(), "/tm timer reset");
                cmd(core, "tm readout off"); check(!core.settings.chatReadout, "/tm readout off");
        int before = core.stats.totalSuccess;
        check(cmd(core, "tm reset all").get(0).contains("confirm") && core.stats.totalSuccess == before, "reset needs confirm");
        cmd(core, "tm reset all confirm"); check(core.stats.totalSuccess == 0 && core.modules.total == 0, "reset all with confirm");
        final boolean[] calls = new boolean[2];
        TmCommands.run("tm fish toggle", core, new TmCommands.FishControl() { public void toggle() { calls[0] = true; } public void setLive(boolean l) { calls[1] = l; } });
        TmCommands.run("tm fish live", core, new TmCommands.FishControl() { public void toggle() { } public void setLive(boolean l) { calls[1] = l; } });
        check(calls[0] && calls[1], "/tm fish toggle and live reach the controller");
    }

    static final String SAKURA = "\u2726 DUNGEON \u2014 sakura [EASY] \u2014 clear each wave to open the way forward! 10:00 on the clock.";
    static final String ARCTIC_NIGHTMARE = "\u2726 DUNGEON \u2014 arctic [NIGHTMARE] \u2014 clear each wave to open the way forward! 10:00 on the clock.";

    static void perDungeon(Path base) throws Exception {
        Path dir = base.resolve("perdungeon"); var clock = new FakeClock(); var core = mk(dir, clock);
        chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(70_000);
        chat(core, START); clock.advance(140_000); chat(core, COMPLETE); clock.advance(70_000);
        chat(core, SAKURA); clock.advance(80_000); chat(core, COMPLETE.replace("arctic", "sakura")); clock.advance(70_000);
        chat(core, SAKURA); clock.advance(20_000); chat(core, FAILED); clock.advance(70_000);
        chat(core, ARCTIC_NIGHTMARE); clock.advance(200_000); chat(core, COMPLETE); clock.advance(70_000);

        chat(core, SAKURA); clock.advance(5_000);
        var l = HudModel.build(core, null);
        check(has(l, "Personal Best: 01:20") && has(l, "Average Time: 01:20") && has(l, "This Dungeon: 1 won / 1 failed"), "sakura shows only sakura numbers");
        check(has(l, "Successful Runs: 4") && has(l, "Failed Runs: 1"), "global counters still cover every dungeon");
        chat(core, FAILED); clock.advance(70_000);

        chat(core, START); clock.advance(5_000);
        l = HudModel.build(core, null);
        check(has(l, "Personal Best: 01:40") && has(l, "Average Time: 02:00") && has(l, "This Dungeon: 2 won / 0 failed"), "arctic hard shows arctic hard numbers");
        cmd(core, "tm hud scope dungeon");
        l = HudModel.build(core, null);
        check(has(l, "Personal Best: 01:40") && has(l, "Average Time: 02:26") && has(l, "This Dungeon: 3 won / 0 failed"), "scope dungeon merges difficulties of the same dungeon");
        cmd(core, "tm hud scope difficulty");
        check(has(HudModel.build(core, null), "This Dungeon: 2 won / 0 failed"), "scope difficulty");
        check(core.summary().stream().anyMatch(x -> x.contains("Sakura [Easy]") && x.contains("1 won / 2 failed")), "/tm stats lists each dungeon");

        chat(core, FAILED);
        core.shutdown();
        var jp = dir.resolve("dungeon_statistics.json");
        var obj = com.google.gson.JsonParser.parseString(Files.readString(jp)).getAsJsonObject();
        obj.remove("byScope");
        Files.writeString(jp, obj.toString());
        var core2 = mk(dir, clock);
        var rs = core2.stats.byScope.get(DungeonStatistics.scopeKey("exact", "Arctic", "Hard", true));
        check(rs != null && rs.success == 2 && rs.pbMs == 100_000 && rs.avgMs() == 120_000, "per-dungeon stats rebuilt from history");
    }

    static void orderTests(Path base) throws Exception {
        Path dir = base.resolve("order"); var clock = new FakeClock(); var core = mk(dir, clock);
        chat(core, START); clock.advance(60_000); chat(core, COMPLETE);
        var l = HudModel.build(core, null);
        check(l.get(0).label().startsWith("Dungeon"), "default order starts with the dungeon line");
        var listing = cmd(core, "tm hud order");
        check(listing.stream().anyMatch(x -> x.contains("Modules")) && listing.stream().anyMatch(x -> x.contains("6-Star")), "order listing shows capsules and modules");
        cmd(core, "tm hud order move modules 1");
        check(HudModel.build(core, null).get(0).label().startsWith("Modules"), "move modules to the top");
        cmd(core, "tm hud order move 6star 2");
        l = HudModel.build(core, null);
        check(l.get(1).label().startsWith("6-Star Capsule"), "move a capsule to line 2");
        cmd(core, "tm hud order down modules");
        check(HudModel.build(core, null).get(0).label().startsWith("6-Star Capsule") && HudModel.build(core, null).get(1).label().startsWith("Modules"), "move down swaps places");
        cmd(core, "tm hud order up modules");
        check(HudModel.build(core, null).get(0).label().startsWith("Modules"), "move up");
        check(cmd(core, "tm hud order move nothing 1").get(0).contains("Unknown"), "unknown line rejected");
        var core2 = mk(dir, clock);
        check(HudModel.build(core2, null).get(0).label().startsWith("Modules"), "order survives restart");
        cmd(core, "tm hud order reset");
        check(HudModel.build(core, null).get(0).label().startsWith("Dungeon"), "order reset");
        cmd(core, "tm hud capsule all off"); cmd(core, "tm hud capsule cyber on");
        cmd(core, "tm hud order move cyber 1");
        check(HudModel.build(core, null).get(0).label().startsWith("Cyber Capsule") && !has(HudModel.build(core, null), "6-Star"), "ordering works with a chosen capsule subset");
    }

    static void frenzyAway(Path base) throws Exception {
        Path dir = base.resolve("away"); var clock = new FakeClock(); var core = mk(dir, clock);
        for (int i = 0; i < 20; i++) { core.heartbeat(true); clock.advance(1_000); }
        check(core.frenzyAwayMs() == 0, "no frenzy yet: nothing to flag");
        chat(core, "For the next 60 seconds, any dungeon you start");
        for (int i = 0; i < 60; i++) { core.heartbeat(true); clock.advance(1_000); }
        check(core.frenzyAwayMs() == 0 && !has(HudModel.build(core, null), "*"), "online the whole time: no marker");
        core.heartbeat(true); clock.advance(120_000); core.heartbeat(true);
        check(core.frenzyAwayMs() == 0, "a 2 minute gap is not 'away'");

        core.shutdown();
        clock.advance(3_600_000);
        var core2 = mk(dir, clock);
        core2.heartbeat(true);
        check(core2.frenzyAwayMs() >= 3_590_000, "an hour offline is remembered");
        var l = HudModel.build(core2, null);
        check(l.stream().anyMatch(x -> x.label().startsWith("Last Dungeon Frenzy") && x.value().endsWith("*")), "HUD marks a possibly missed frenzy with *");
        check(core2.summary().stream().anyMatch(x -> x.contains("may have been missed")), "/tm stats explains it");
        check(core2.sinceLastFrenzyMs() > 3_600_000, "the timer itself keeps counting through the time offline");

        clock.advance(1_000);
        chat(core2, "For the next 60 seconds, any dungeon you start");
        check(core2.frenzyAwayMs() == 0 && !HudModel.build(core2, null).stream().anyMatch(x -> x.label().startsWith("Last Dungeon Frenzy") && x.value().endsWith("*")), "a new Frenzy clears the marker");
    }

    static boolean near(double a, double b) { return Math.abs(a - b) < 1e-9; }

    static void creditsTests(Path base) throws Exception {
        Path dir = base.resolve("credits"); var clock = new FakeClock(); var core = mk(dir, clock);
        check(DungeonDetector.parse(ChatLine.of("+0.55 Credits for completing the dungeon.")).orElse(null) instanceof DungeonDetector.Credits c1 && near(c1.amount(), 0.55), "credits line parsed (0.55)");
        check(DungeonDetector.parse(ChatLine.of("+1.2 Credits gained for completing dungeon")).orElse(null) instanceof DungeonDetector.Credits c2 && near(c2.amount(), 1.2), "'gained for completing dungeon' wording");
        check(DungeonDetector.parse(ChatLine.of("+0.6 credits gained for completing the dungeon.")).orElse(null) instanceof DungeonDetector.Credits c3 && near(c3.amount(), 0.6), "lower case, 'the'");
        check(DungeonDetector.parse(ChatLine.of("+1,234.5 Credits for completing the dungeon")).orElse(null) instanceof DungeonDetector.Credits c4 && near(c4.amount(), 1234.5), "thousands separator");
        check(DungeonDetector.parse(ChatLine.of("+0.55 Credits for selling an item")).isEmpty(), "other credit messages ignored");
        check(Fmt.credits(0.55).equals("0.55") && Fmt.credits(12.65).equals("12.65") && Fmt.credits(0.011).equals("0.011") && Fmt.credits(3).equals("3.00") && Fmt.credits(1.1500000000000001).equals("1.15"), "credit formatting");

        // boss slain, then credits (completes the run), then COMPLETE ~5s later
        chat(core, START); clock.advance(100_000);
        chat(core, SLAIN);
        var out = chat(core, "+0.55 Credits for completing the dungeon.");
        check(core.stats.totalSuccess == 1 && near(core.stats.totalCredits, 0.55) && near(core.lastRun().credits, 0.55), "credits attached to the completed run");
        check(out.get(0).contains("+0.55 credits"), "completion readout shows credits");
        clock.advance(5_000); chat(core, COMPLETE);
        check(near(core.stats.totalCredits, 0.55) && core.stats.totalSuccess == 1, "COMPLETE line does not add credits twice");
        check(near(core.stats.byScope.get(DungeonStatistics.scopeKey("exact", "Arctic", "Hard", true)).credits, 0.55), "per-dungeon credits");

        // a different amount next time, normal order without a boss line: credits then COMPLETE
        clock.advance(60_000);
        chat(core, START); clock.advance(100_000);
        chat(core, "+0.60 Credits for completing the dungeon."); clock.advance(5_000);
        check(core.stats.totalSuccess == 1, "credits alone do not complete a run");
        chat(core, COMPLETE);
        check(core.stats.totalSuccess == 2 && near(core.stats.totalCredits, 1.15), "credits then COMPLETE: counted once, amounts add up");

        // COMPLETE first, credits second
        clock.advance(60_000);
        chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(2_000);
        chat(core, "+0.55 Credits for completing the dungeon.");
        check(core.stats.totalSuccess == 3 && near(core.stats.totalCredits, 1.70) && near(core.lastRun().credits, 0.55), "credits arriving after COMPLETE still attach");

        // stale credits are not carried into a later run; failed runs earn nothing
        clock.advance(60_000);
        chat(core, START); clock.advance(10_000);
        chat(core, "+0.55 Credits for completing the dungeon."); clock.advance(120_000);
        chat(core, COMPLETE);
        check(near(core.stats.totalCredits, 1.70), "credits older than 30s are not credited to a later completion");
        clock.advance(60_000);
        chat(core, START); clock.advance(10_000); chat(core, FAILED);
        check(near(core.stats.totalCredits, 1.70), "failed run earns no credits");

        // spoofs
        chat(core, "[\u2605374] MVP Star \u00BB +5 Credits for completing the dungeon.");
        core.onChat("+5 Credits for completing the dungeon.", ChatSource.PLAYER, ME);
        check(near(core.stats.totalCredits, 1.70), "spoofed credits lines ignored");

        // HUD
        chat(core, START); clock.advance(2_000);
        var l = HudModel.build(core, null);
        check(has(l, "Dungeon Credits: 1.70") && !has(l, "Credits (This Dungeon)"), "total credits shown, per-dungeon off by default");
        cmd(core, "tm hud show dungeonCredits");
        check(has(HudModel.build(core, null), "Credits (This Dungeon): 1.70"), "this-dungeon credits (all runs were arctic hard hardcore)");
        check(core.summary().stream().anyMatch(x -> x.contains("credits earned")) && core.summary().stream().anyMatch(x -> x.contains("+1.70 credits")), "/tm stats shows credits");

        // survives restart, and is rebuilt from history when the per-dungeon numbers are missing
        core.shutdown();
        var jp = dir.resolve("dungeon_statistics.json");
        var obj = com.google.gson.JsonParser.parseString(Files.readString(jp)).getAsJsonObject();
        obj.remove("byScope");
        Files.writeString(jp, obj.toString());
        var core2 = mk(dir, clock);
        check(near(core2.stats.totalCredits, 1.70), "total credits persisted");
        check(near(core2.stats.byScope.get(DungeonStatistics.scopeKey("exact", "Arctic", "Hard", true)).credits, 1.70), "per-dungeon credits rebuilt from history");
    }

    /** Config files written by older versions (removed settings, renamed HUD options) must still load. */
    static void oldConfigs(Path base) throws Exception {
        Path dir = base.resolve("oldcfg");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("settings.json"), "{\"debugLog\":false,\"messageStacking\":true,\"chatReadout\":true,\"somethingFromTheFuture\":1}");
        Files.writeString(dir.resolve("hud.json"), "{\"enabled\":true,\"showCapsuleTotals\":true,\"x\":33,\"elements\":{\"modulesFound\":false,\"runsSinceModule\":true,\"overallPb\":true}}");
        var clock = new FakeClock();
        var core = mk(dir, clock);
        check(!core.settings.debugLog && core.settings.chatReadout, "old settings.json loads, known values kept");
        check(core.hud.x == 33 && core.hud.enabled, "old hud.json loads, known values kept");
        check(!HudModel.build(core, null).isEmpty(), "HUD builds from an old hud.json");
        chat(core, START); clock.advance(1_000);
        check(core.activeRun() != null, "tracking works after loading old configs");
        core.saveAll();
        check(!Files.readString(dir.resolve("settings.json")).contains("messageStacking"), "removed setting is dropped on next save");

        // action bar text is logged for sampling but never acted on
        core.settings.debugLog = true;
        int ok = core.stats.totalSuccess;
        core.onChat("+0.011 credits", ChatSource.OVERLAY, ME);
        core.onChat("\u2726 DUNGEON COMPLETE! \u2014 arctic", ChatSource.OVERLAY, ME);
        chat(core, "Guild mission completed: Mine 500 Stone");
        String log = Files.readString(dir.resolve("debug.log"));
        check(log.contains("OVERLAY | +0.011 credits") && log.contains("Guild mission completed") && core.stats.totalSuccess == ok, "action bar + mission chat are logged, action bar never acts");
    }

    // ---- tooltip text copied from real screenshots of the Guild Missions screen
    static java.util.List<String> miningQ(String progress) { return java.util.List.of("MINING MISSION", "Mine 2,000 Celestite", "", "PROGRESS: " + progress, "REWARD: \u2666 24", "", "RIGHT-CLICK TO CYCLE MISSION (15M COOLDOWN)", "LEFT-CLICK TO PIN"); }
    static java.util.List<String> bossQ(String progress) { return java.util.List.of("KILLING MISSION", "Kill the Wither Overlord 3 times", "", "PROGRESS: " + progress, "REWARD: \u2666 45", "", "RIGHT-CLICK TO CYCLE MISSION (15M COOLDOWN)", "LEFT-CLICK TO PIN"); }
    static java.util.List<String> kothQ(String progress) { return java.util.List.of("MISC MISSION", "Stand near the KOTH for 1 minute", "", "PROGRESS: " + progress, "REWARD: \u2666 18", "", "RIGHT-CLICK TO CYCLE MISSION (15M COOLDOWN)", "LEFT-CLICK TO PIN"); }
    static java.util.List<String> dungeonQ(String progress) { return java.util.List.of("MISC MISSION", "Complete 1 planetx dungeon on Medium", "", "PROGRESS: " + progress, "REWARD: \u2666 100", "", "RIGHT-CLICK TO CYCLE MISSION (15M COOLDOWN)", "LEFT-CLICK TO PIN"); }
    static java.util.List<String> globalQ(String progress) { return java.util.List.of("GLOBAL MISSION", "Obtain 4 Legendary+ reforges", "", "PROGRESS: " + progress, "REWARD: \u2666 450", "", "MISSION CYCLES IN: 33m", "", "LEFT-CLICK TO PIN"); }
    static java.util.List<String> cooldown(String type, String t) { return java.util.List.of("MISSION ON COOLDOWN", "Next " + type + " mission in", t); }
    static final String PLANETX_MEDIUM = "\u2726 DUNGEON \u2014 planetx [MEDIUM] \u2014 clear each wave to open the way forward! 10:00 on the clock.";
    static final String PLANETX_EASY = "\u2726 DUNGEON \u2014 planetx [EASY] \u2014 clear each wave to open the way forward! 10:00 on the clock.";
    static final String GLOBAL_RESET = "\u0262\u029F\u1D0F\u0299\u1D00\u029F \u1D0D\u026As\u0073\u026A\u1D0F\u0274 \u029C\u1D00s \u0299\u1D07\u1D07\u0274 \u0280\u1D07s\u1D07\u1D1B! \u1D04\u029C\u1D07\u1D04\u1D0B \u028F\u1D0F\u1D1C\u0280 /missions.";

    static String lineOf(TechMinesCore core, String labelStart) {
        for (var l : HudModel.build(core, null)) if (l.label().startsWith(labelStart)) return l.label() + l.value();
        return "";
    }

    static void missionTests(Path base) throws Exception {
        // ---- parsing the exact tooltips
        var mq = (MissionParser.Quest) MissionParser.parse(miningQ("0/2,000")).get();
        check(mq.type().equals("MINING") && mq.description().equals("Mine 2,000 Celestite") && mq.progress() == 0 && mq.goal() == 2000 && mq.reward() == 24 && !mq.complete(), "mining tooltip parsed");
        var bq = (MissionParser.Quest) MissionParser.parse(bossQ("1/3")).get();
        check(bq.type().equals("KILLING") && bq.progress() == 1 && bq.goal() == 3 && bq.reward() == 45, "boss tooltip parsed");
        var gq = (MissionParser.Quest) MissionParser.parse(globalQ("COMPLETE")).get();
        check(gq.type().equals("GLOBAL") && gq.complete() && gq.cycleMs() == 33 * 60_000L && gq.reward() == 450, "global tooltip parsed (complete + 33m cycle)");
        var cd = (MissionParser.Cooldown) MissionParser.parse(cooldown("misc", "2m")).get();
        check(cd.type().equals("MISC") && cd.remainingMs() == 120_000, "cooldown item parsed");
        check(MissionParser.parse(java.util.List.of("MISSION ON COOLDOWN", "Next killing mission in 3m")).get() instanceof MissionParser.Cooldown c3 && c3.remainingMs() == 180_000, "cooldown with the time on the same line");
        check(MissionParser.parse(java.util.List.of("Guild Info", "Level 5")).isEmpty(), "non-mission items ignored");
        check(MissionParser.parse(java.util.List.of("\u1D0D\u026A\u0274\u026A\u0274\u0262 \u1D0D\u026As\u0073\u026A\u1D0F\u0274", "Mine 5 Stone", "", "\u1D18\u0280\u1D0F\u0262\u0280\u1D07s\u0073: 1/5")).get() instanceof MissionParser.Quest sq && sq.type().equals("MINING") && sq.progress() == 1, "small-caps headings also parse");
        check(MissionParser.spec("Mine 2,000 Celestite").subject().equals("Celestite") && MissionParser.spec("Mine 2,000 Celestite").goal() == 2000, "mining spec: block name taken from the text");
        check(MissionParser.spec("Kill the Wither Overlord 3 times").subject().equals("Wither Overlord"), "boss spec");
        var ks = MissionParser.spec("Stand near the KOTH for 1 minute");
        check(ks.kind().equals("KOTH") && ks.goal() == 1 && ks.unit().equals("minute"), "koth spec");
        var ds = MissionParser.spec("Complete 1 planetx dungeon on Medium");
        check(ds.kind().equals("DUNGEON") && ds.subject().equals("planetx") && ds.difficulty().equals("Medium"), "dungeon spec");
        check(MissionParser.spec("Complete 3 dungeons").kind().equals("DUNGEON"), "any-dungeon spec");
        check(MissionParser.spec("Obtain 4 Legendary+ reforges").kind().equals("REFORGE") && MissionParser.spec("Obtain 4 Legendary+ reforges").subject().equals("LEGENDARY"), "reforge mission requirement parsed");
        var miningCore = mk(base.resolve("mine-event"), new FakeClock());
        miningCore.missionSync(java.util.List.of(miningQ("0/2,000")));
        miningCore.onBlockMined("Celestite");
        check(miningCore.missions.data().lanes.get("MINING").progress == 1, "successful local block-break callback advances matching mining mission");
        miningCore.onBlockMined("Celestite");
        check(miningCore.missions.data().lanes.get("MINING").progress == 2, "two local player breaks count as two mining events");
        check(MissionTracker.rarityRank("Rare") == 3 && MissionTracker.rarityRank("Epic") == 4
                && MissionTracker.rarityRank("Legendary") == 5 && MissionTracker.rarityRank("Mythical") == 6
                && MissionTracker.rarityRank("Divine") == 7 && MissionTracker.rarityRank("Secret") == 8, "reforge rarity hierarchy");
        var reforgeCore = mk(base.resolve("reforge"), new FakeClock());
        reforgeCore.missionSync(java.util.List.of(globalQ("0/4")));
        reforgeCore.onChat("Your weapon now has RARE Charged!", ChatSource.SYSTEM, "me");
        check(reforgeCore.missions.data().lanes.get("GLOBAL").progress == 0, "Rare does not satisfy Legendary+");
        reforgeCore.onChat("Your weapon now has DIVINE Charged!", ChatSource.SYSTEM, "me");
        check(reforgeCore.missions.data().lanes.get("GLOBAL").progress == 1, "Divine satisfies Legendary+");
        reforgeCore.onBlockMined("Celestite");
        check(reforgeCore.missions.data().lanes.get("GLOBAL").progress == 1, "mining event does not affect a reforge mission");
        reforgeCore.shutdown();
        check(Files.readString(base.resolve("reforge").resolve("missions.json")).contains("\"progress\":1.0"), "reforge mission progress is saved immediately");

        // ---- sync from the GUI
        Path dir = base.resolve("missions"); var clock = new FakeClock(); var core = mk(dir, clock);
        check(core.missionSync(java.util.List.of(java.util.List.of("Guild Info"))) == 0, "a screen with no missions syncs nothing");
        core.missionSync(java.util.List.of(miningQ("0/2,000"), bossQ("0/3"), kothQ("0/1"), globalQ("COMPLETE"), java.util.List.of("Guild Info")));
        check(lineOf(core, "Mining").equals("Mining: Celestite 0/2,000"), "mining line: " + lineOf(core, "Mining"));
        check(lineOf(core, "Boss").equals("Boss: Wither Overlord 0/3"), "boss line");
        check(lineOf(core, "Misc").equals("Misc: KOTH 0/1 min"), "misc line");
        check(lineOf(core, "Global").startsWith("Global: Legendary+ reforge") && lineOf(core, "Global").contains("DONE") && lineOf(core, "Global").endsWith("33:00"), "global line with cycle timer: " + lineOf(core, "Global"));
        check(lineOf(core, "Team").isEmpty(), "team quest hidden by default");

        // ---- KOTH: one "+N credits" action bar line per second
        for (int i = 0; i < 20; i++) { clock.advance(1_000); core.onChat("\u2726 Near KoTH (+0." + (200 + i) + " credits)", ChatSource.OVERLAY, ME); }
        check(lineOf(core, "Misc").equals("Misc: KOTH 0.3/1 min"), "20 KOTH seconds = 0.3 min: " + lineOf(core, "Misc"));
        clock.advance(1_000); core.onChat("\u2726 Near KoTH (+0.5 credits)", ChatSource.OVERLAY, ME); clock.advance(200); core.onChat("\u2726 Near KoTH (+0.5 credits)", ChatSource.OVERLAY, ME);
        check(core.missions.data().lanes.get("MISC").progress < 21.5 / 60 + 1e-6 && core.missions.data().lanes.get("MISC").progress > 20.5 / 60, "two lines inside one second count once");
        core.onChat("Some other action bar text", ChatSource.OVERLAY, ME);
        for (int i = 0; i < 45; i++) { clock.advance(1_000); core.onChat("In the hill (+0.011 credits)", ChatSource.OVERLAY, ME); }   // different wording still counts
        check(lineOf(core, "Misc").startsWith("Misc: KOTH DONE \u00B7 next ~") , "koth quest completes after 60 counted seconds: " + lineOf(core, "Misc"));
        check(core.missions.data().lanes.get("MISC").status.equals("COMPLETE") && core.missions.data().lanes.get("MISC").localCompleted, "marked complete locally");
        double done = core.missions.data().lanes.get("MISC").progress;
        for (int i = 0; i < 5; i++) { clock.advance(1_000); core.onChat("+0.011 credits", ChatSource.OVERLAY, ME); }
        check(core.missions.data().lanes.get("MISC").progress == done, "no counting past completion");

        // ---- the GUI is the truth: re-sync, compare, log
        core.missionSync(java.util.List.of(cooldown("misc", "4m"), miningQ("0/2,000"), bossQ("0/3"), globalQ("COMPLETE")));
        check(lineOf(core, "Misc").startsWith("Misc: next quest ~04:0") || lineOf(core, "Misc").startsWith("Misc: next quest ~03:5"), "cooldown from the GUI: " + lineOf(core, "Misc"));
        String mlog = Files.readString(dir.resolve("missions.log"));
        check(mlog.contains("OK") && mlog.contains("MISC") && mlog.contains("completed (counted locally)"), "completion confirmed by the server is logged");
        check(core.missions.data().mismatches == 0 && core.missions.data().compared >= 1, "no mismatch recorded when local and server agree");
        clock.advance(61_000);
        core.missionSync(java.util.List.of(cooldown("misc", "3m"), miningQ("0/2,000"), bossQ("0/3"), globalQ("COMPLETE")));
        check(Files.readString(dir.resolve("missions.log")).contains("COOLDOWN MISC predicted="), "cooldown drift is logged for calibration");

        // ---- dungeon boss chat is NEVER a guild mission kill signal.
        core.onChat("\u2726 Nyxara, the Starborn Empress is slain!", ChatSource.SYSTEM, ME);
        core.onChat("\u2726 Wither Overlord is slain!", ChatSource.SYSTEM, ME);
        check(lineOf(core, "Boss").equals("Boss: Wither Overlord 0/3"), "dungeon boss-slay messages never advance guild missions");
        // Only the client-side tracker calls this after correlating a local hit, boss bar removal and matching reward.
        core.onBossKillDetected("Wither Overlord");
        core.onBossKillDetected("Wither Overlord");
        check(lineOf(core, "Boss").equals("Boss: Wither Overlord 2/3"), "confirmed local boss kills advance the named mission");
        // server says 3 (we missed one): mismatch is logged, server number wins
        core.missionSync(java.util.List.of(cooldown("misc", "2m"), miningQ("0/2,000"), bossQ("3/3"), globalQ("COMPLETE")));
        check(core.missions.data().mismatches == 1 && lineOf(core, "Boss").equals("Boss: Wither Overlord 3/3"), "mismatch counted, server number wins: " + lineOf(core, "Boss"));
        check(Files.readString(dir.resolve("missions.log")).contains("MISMATCH MINING") == false && Files.readString(dir.resolve("missions.log")).contains("MISMATCH KILLING"), "mismatch line is logged with both numbers");
        check(Files.readString(dir.resolve("missions.log")).contains("local=2 server=3 diff=-1"), "log shows local, server and diff");

        // ---- dungeon quest: the right dungeon and difficulty only
        core.missionSync(java.util.List.of(cooldown("killing", "3m"), miningQ("0/2,000"), dungeonQ("0/1"), globalQ("COMPLETE")));
        chat(core, START); clock.advance(100_000); chat(core, COMPLETE); clock.advance(70_000);
        check(lineOf(core, "Misc").contains("planetx Medium 0/1"), "arctic does not count for a planetx quest: " + lineOf(core, "Misc"));
        chat(core, PLANETX_EASY); clock.advance(100_000); chat(core, COMPLETE.replace("arctic", "planetx")); clock.advance(70_000);
        check(lineOf(core, "Misc").contains("planetx Medium 0/1"), "wrong difficulty does not count");
        chat(core, COMPLETE.replace("arctic", "planetx")); clock.advance(70_000);   // finished without ever seeing the start
        check(lineOf(core, "Misc").contains("planetx Medium 0/1") && Files.readString(dir.resolve("missions.log")).contains("UNVERIFIED"), "unknown difficulty is not guessed");
        chat(core, PLANETX_MEDIUM); clock.advance(100_000); chat(core, COMPLETE.replace("arctic", "planetx"));
        check(lineOf(core, "Misc").startsWith("Misc: planetx Medium DONE"), "planetx medium completes the quest: " + lineOf(core, "Misc"));

        // ---- global mission reset (small-caps wording from a real log line)
        check(TextUtil.foldSmallCaps(GLOBAL_RESET).startsWith("global mission has been reset"), "small caps fold to plain text");
        core.onChat("[\u2605428] CT_blitz \u00BB " + GLOBAL_RESET, ChatSource.SYSTEM, ME);
        check(lineOf(core, "Global").contains("DONE"), "a player typing the reset text does nothing");
        core.onChat(GLOBAL_RESET, ChatSource.SYSTEM, ME);
        check(lineOf(core, "Global").equals("Global: reset \u2014 open /missions"), "global reset marks the global lane stale: " + lineOf(core, "Global"));
        core.missionSync(java.util.List.of(globalQ("0/4")));
        check(lineOf(core, "Global").startsWith("Global: Legendary+ reforge") && lineOf(core, "Global").contains("0/4"), "re-sync restores it");

        // ---- team quest is opt-in
        core.missionSync(java.util.List.of(java.util.List.of("TEAM MISSION", "Mine 5,000 Stone", "", "PROGRESS: 10/5,000", "REWARD: \u2666 200")));
        check(lineOf(core, "Team").isEmpty(), "team still hidden");
        cmd(core, "tm missions team on"); cmd(core, "tm hud show missionTeam");
        check(lineOf(core, "Team").startsWith("Team: Stone 10/5,000"), "team shown when switched on");

        // ---- toggles, status, persistence
        cmd(core, "tm hud hide missionMining");
        check(lineOf(core, "Mining").isEmpty() && !lineOf(core, "Boss").isEmpty(), "per-lane HUD toggle");
        check(core.missions.status().size() >= 4 && cmd(core, "tm missions").size() >= 4, "/tm missions status");
        core.shutdown();
        var core2 = mk(dir, clock);
        check(core2.missions.data().lanes.containsKey("GLOBAL") && core2.missions.data().syncs == core.missions.data().syncs, "mission state survives restart");
        check(cmd(core2, "tm missions reset").get(0).contains("confirm") && !core2.missions.data().lanes.isEmpty(), "reset needs confirm");
        cmd(core2, "tm missions reset confirm");
        check(core2.missions.data().lanes.isEmpty(), "reset clears");
        // tracker disabled: nothing counts or syncs
        cmd(core2, "tm missions off");
        check(core2.missionSync(java.util.List.of(miningQ("0/2,000"))) == 0, "disabled tracker ignores the GUI");
    }

    static void abilityTests(Path base) throws Exception {
        Path dir = base.resolve("abilities"); var clock = new FakeClock(); var core = mk(dir, clock);
        java.util.List<String> bars = new java.util.ArrayList<>(java.util.List.of("Crescent Rend - 2s", "Lunar Judgement - 9s",
                "1.25x RESOURCE BOOSTER ACTIVE (00:56)", "KOTH ANARCHY | 5x Credits | 1:06", "CYBER 2x \u00B7 RESOURCES \u00B7 BOSS DROPS \u00B7 DUNGEON LUCK | 22h 33m"));
        core.abilityUpdate(bars);
        check(core.abilities.data().known.size() == 2 && core.abilities.data().known.containsValue("Crescent Rend") && core.abilities.data().known.containsValue("Lunar Judgement"), "only the two ability bars are learned (booster/KOTH bars ignored)");
        check(lineOf(core, "Crescent Rend").equals("Crescent Rend: 2s") && lineOf(core, "Lunar Judgement").equals("Lunar Judgement: 9s"), "cooldowns shown: " + lineOf(core, "Crescent"));
        clock.advance(1_000);
        check(lineOf(core, "Lunar Judgement").equals("Lunar Judgement: 8s"), "countdown between bar updates");
        core.abilityUpdate(java.util.List.of("Lunar Judgement - 8s"));
        check(lineOf(core, "Crescent Rend").equals("Crescent Rend: READY") && lineOf(core, "Lunar Judgement").equals("Lunar Judgement: 8s"), "a finished ability shows READY");
        core.abilityUpdate(java.util.List.of("Crescent Rend - 1m 5s"));
        check(lineOf(core, "Crescent Rend").equals("Crescent Rend: 01:05"), "long cooldowns as M:SS: " + lineOf(core, "Crescent Rend"));

        check(cmd(core, "tm abilities").stream().anyMatch(x -> x.contains("Crescent Rend")), "/tm abilities lists them");
        cmd(core, "tm hud ability hide crescent rend");
        check(lineOf(core, "Crescent Rend").isEmpty() && !lineOf(core, "Lunar Judgement").isEmpty(), "hide one ability");
        cmd(core, "tm hud ability show Crescent Rend");
        check(!lineOf(core, "Crescent Rend").isEmpty(), "show it again");
        check(cmd(core, "tm hud ability hide nothing").get(0).contains("No ability"), "unknown ability rejected");
        cmd(core, "tm hud hide abilities");
        check(lineOf(core, "Crescent Rend").isEmpty() && lineOf(core, "Lunar Judgement").isEmpty(), "master toggle hides all abilities");
        cmd(core, "tm hud show abilities");
        cmd(core, "tm hud order move crescent rend 1");
        check(HudModel.build(core, null).get(0).label().startsWith("Crescent Rend"), "an ability line can be moved");

        core.abilityUpdate(java.util.List.of());   // nothing on cooldown
        core.shutdown();
        var core2 = mk(dir, clock);
        check(core2.abilities.data().known.size() == 2, "learned abilities survive restart");
        check(lineOf(core2, "Crescent Rend").equals("Crescent Rend: READY"), "after restart they show READY until a bar appears");
    }

    static void waveAndColourTests(Path base) throws Exception {
        Path dir = base.resolve("wavecolour"); var clock = new FakeClock(); var core = mk(dir, clock);
        chat(core, "Wave cleared!");
        check(!has(HudModel.build(core, null), "Waves Cleared"), "no wave counting outside a dungeon");
        chat(core, START); clock.advance(30_000);
        check(lineOf(core, "Waves Cleared").equals("Waves Cleared: 0"), "wave line during a run");
        chat(core, "\u2714 Wave cleared \u2014 the way forward opens!");
        check(core.waveNotificationVisible() && core.waveNotificationText().equals("WAVE 1 COMPLETED"), "real server wave message activates visible notification");
        clock.advance(3_001);
        check(!core.waveNotificationVisible(), "wave notification expires after three seconds");
        chat(core, "\u2726 Wave cleared!"); clock.advance(5_000);
        chat(core, "\u2726 WAVE CLEARED \u2014 2/5"); clock.advance(5_000);
        chat(core, "[\u2605374] MVP Star \u00BB wave cleared"); clock.advance(5_000);
        core.onChat("Wave cleared!", ChatSource.PLAYER, ME);
        check(lineOf(core, "Waves Cleared").equals("Waves Cleared: 2"), "waves counted, spoofs ignored: " + lineOf(core, "Waves Cleared"));
        check(core.activeRun().waves == 2, "wave count kept on the run");
        cmd(core, "tm hud hide waves");
        check(lineOf(core, "Waves Cleared").isEmpty(), "waves line can be toggled off");
        cmd(core, "tm hud show waves");
        chat(core, COMPLETE);
        check(core.history.runs.get(core.history.runs.size() - 1).waves == 2, "waves saved in history");
        check(!has(HudModel.build(core, null), "Waves Cleared"), "wave line only while a run is active");
        chat(core, START);
        check(!DungeonDetector.parse(ChatLine.of(START)).isEmpty() && core.activeRun().waves == 0, "the start line (which says 'clear each wave') is not a wave clear");

        // ---- per-line colours
        var l0 = HudModel.build(core, null);
        check(l0.stream().allMatch(l -> l.labelRgb() == -1 && l.valueRgb() == -1), "no overrides by default");
        cmd(core, "tm hud linecolor cyber #3399ff");
        cmd(core, "tm hud linecolor 6star #FF00AA");
        cmd(core, "tm hud labelcolor timer ff8800");
        var l1 = HudModel.build(core, null);
        java.util.function.Function<String, HudModel.HudLine> find = pre -> l1.stream().filter(l -> l.label().startsWith(pre)).findFirst().orElseThrow();
        check(find.apply("Cyber Capsule").valueRgb() == 0x3399FF && find.apply("Cyber Capsule").labelRgb() == -1, "cyber value colour only");
        check(find.apply("6-Star Capsule").valueRgb() == 0xFF00AA, "another capsule gets its own colour");
        check(find.apply("5-Star Capsule").valueRgb() == -1 && find.apply("Credit Capsule").valueRgb() == -1, "other capsules untouched");
        check(find.apply("Time:").labelRgb() == 0xFF8800 && find.apply("Time:").valueRgb() == -1, "label colour for the timer");
        check(cmd(core, "tm hud linecolor cyber blue").get(0).contains("not a colour") && cmd(core, "tm hud linecolor nothing #FFFFFF").get(0).contains("Unknown line"), "bad colour / unknown line rejected");
        cmd(core, "tm hud linecolor cyber reset");
        check(HudModel.build(core, null).stream().filter(l -> l.label().startsWith("Cyber Capsule")).findFirst().get().valueRgb() == -1, "reset one line's colour");
        core.abilityUpdate(java.util.List.of("Crescent Rend - 5s"));
        cmd(core, "tm hud linecolor crescent rend #00FF00");
        check(HudModel.build(core, null).stream().filter(l -> l.label().startsWith("Crescent Rend")).findFirst().get().valueRgb() == 0x00FF00, "multi-word line names (abilities) can be coloured");
        cmd(core, "tm hud linecolor mining #123456");
        check(core.hud.valueColors.containsKey("mission:mining"), "mission lines can be coloured");
        var core2 = mk(dir, clock);
        check(core2.hud.valueColors.get("capsule:6star").equals("#FF00AA") && core2.hud.labelColors.get("timer").equals("#FF8800"), "colours survive restart");
        cmd(core, "tm hud linecolor all reset"); cmd(core, "tm hud labelcolor all reset");
        check(core.hud.valueColors.isEmpty() && core.hud.labelColors.isEmpty(), "reset all colours");
    }
}
