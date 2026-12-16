package dev.techmines.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The /tm chat commands. Pure text in, text out, so they are testable. Returns lines to show the player. */
public final class TmCommands {
    public interface FishControl { void toggle(); void setLive(boolean live); }

    private static final String T = "\u00A7b[TechMines]\u00A7r ";
    private static final Set<String> ANCHORS = Set.of("TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT");

    private TmCommands() {}

    public static boolean isTmCommand(String line) {
        String l = line.trim().toLowerCase(Locale.ROOT);
        return l.equals("tm") || l.startsWith("tm ") || l.equals("techmines") || l.startsWith("techmines ");
    }

    public static List<String> run(String line, TechMinesCore core, FishControl fish) {
        List<String> out = new ArrayList<>();
        String[] a = line.trim().split("\\s+");
        if (a.length < 2 || a[1].equalsIgnoreCase("help")) return help();
        switch (a[1].toLowerCase(Locale.ROOT)) {
            case "stats", "status" -> out.addAll(core.summary());
            case "hud" -> hud(a, core, out);
            case "timer" -> {
                String s = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
                switch (s) {
                    case "start" -> out.addAll(core.manualStart());
                    case "stop" -> out.addAll(core.manualStop());
                    case "reset" -> out.addAll(core.resetTimer());
                    default -> out.add(T + "Usage: /tm timer start|stop|reset");
                }
            }
            case "fish" -> {
                String s = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "toggle";
                if (fish == null) out.add(T + "Auto Fish is not available.");
                else switch (s) {
                    case "toggle", "on", "off" -> fish.toggle();
                    case "live" -> fish.setLive(true);
                    case "test" -> fish.setLive(false);
                    default -> out.add(T + "Usage: /tm fish toggle|live|test   (keys: G = on/off, H = test/live)");
                }
            }
            case "reset" -> reset(a, core, out);
            case "abilities" -> abilityCmd(a, 2, core, out);
            case "capsule" -> customCapsule(a, core, out);
            case "missions", "mission" -> missions(a, core, out);
            case "readout" -> toggleFlag(a, 2, v -> { core.settings.chatReadout = v; core.saveSettings(); }, core.settings.chatReadout, "Chat readout", out);
            case "debug" -> toggleFlag(a, 2, v -> { core.settings.debugLog = v; core.saveSettings(); }, core.settings.debugLog, "Debug log", out);
            default -> { out.add(T + "Unknown command. Try \u00A7e/tm help"); }
        }
        return out;
    }

    // ------------------------------------------------------------------ hud

    private static void hud(String[] a, TechMinesCore core, List<String> out) {
        HudSettings h = core.hud;
        if (a.length < 3) { out.addAll(help()); return; }
        String sub = a[2].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "on", "off", "toggle" -> {
                h.enabled = sub.equals("toggle") ? !h.enabled : sub.equals("on");
                out.add(T + "HUD " + (h.enabled ? "\u00A7aON" : "\u00A7cOFF"));
            }
            case "elements" -> {
                out.add(T + "HUD elements (\u00A7a on\u00A7r / \u00A7c off\u00A7r):");
                for (var e : HudSettings.DESCRIPTIONS.entrySet())
                    out.add("  " + (h.isOn(e.getKey()) ? "\u00A7a" : "\u00A7c") + e.getKey() + "\u00A77 - " + e.getValue());
                out.add("  Capsules: " + (h.allCapsules ? "\u00A7aall" : "\u00A7echosen only") + "\u00A77 (use /tm hud capsule <id|all> on|off)");
            }
            case "show", "hide", "toggleel" -> setElement(a, core, out, sub);
            case "capsule", "capsules" -> capsule(a, core, out);
            case "pos" -> {
                Integer x = a.length > 3 ? parseInt(a[3]) : null, y = a.length > 4 ? parseInt(a[4]) : null;
                if (x == null || y == null) { out.add(T + "Usage: /tm hud pos <x> <y>   (pixels from the anchor corner)"); return; }
                h.x = Math.max(0, Math.min(4000, x)); h.y = Math.max(0, Math.min(4000, y));
                out.add(T + "HUD position " + h.x + ", " + h.y);
            }
            case "anchor" -> {
                String v = a.length > 3 ? a[3].toUpperCase(Locale.ROOT).replace('-', '_') : "";
                if (v.equals("TOPLEFT")) v = "TOP_LEFT"; if (v.equals("TOPRIGHT")) v = "TOP_RIGHT";
                if (v.equals("BOTTOMLEFT")) v = "BOTTOM_LEFT"; if (v.equals("BOTTOMRIGHT")) v = "BOTTOM_RIGHT";
                if (!ANCHORS.contains(v)) { out.add(T + "Usage: /tm hud anchor topleft|topright|bottomleft|bottomright"); return; }
                h.anchor = v; out.add(T + "HUD anchored " + v.toLowerCase(Locale.ROOT).replace('_', ' '));
            }
            case "scale" -> {
                Double v = a.length > 3 ? parseDouble(a[3]) : null;
                if (v == null) { out.add(T + "Usage: /tm hud scale <0.5 - 3>"); return; }
                h.scale = Math.max(0.5, Math.min(3.0, v)); out.add(T + "HUD scale " + h.scale);
            }
            case "opacity" -> {
                Double v = a.length > 3 ? parseDouble(a[3]) : null;
                if (v == null) { out.add(T + "Usage: /tm hud opacity <0.1 - 1>"); return; }
                h.opacity = Math.max(0.1, Math.min(1.0, v)); out.add(T + "HUD opacity " + h.opacity);
            }
            case "bgopacity" -> {
                Double v = a.length > 3 ? parseDouble(a[3]) : null;
                if (v == null) { out.add(T + "Usage: /tm hud bgopacity <0 - 1>"); return; }
                h.backgroundOpacity = Math.max(0.0, Math.min(1.0, v)); out.add(T + "Background opacity " + h.backgroundOpacity);
            }
            case "bg", "background" -> {
                String v = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "";
                h.showBackground = v.isEmpty() ? !h.showBackground : isOn(v);
                out.add(T + "Background " + (h.showBackground ? "\u00A7aON" : "\u00A7cOFF"));
            }
            case "title" -> {
                String v = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "";
                h.showTitle = v.isEmpty() ? !h.showTitle : isOn(v);
                out.add(T + "Title " + (h.showTitle ? "\u00A7aON" : "\u00A7cOFF"));
            }
            case "rewardmode", "capsulemode" -> {
                String v = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "";
                if (!List.of("runs", "total", "both").contains(v)) { out.add(T + "Usage: /tm hud rewardmode runs|total|both   (runs = since last drop, total = how many you have)"); return; }
                h.rewardMode = v;
                out.add(T + "Capsules and modules now show: " + (v.equals("runs") ? "runs since last" : v.equals("total") ? "total received" : "both"));
            }
            case "scope" -> {
                String v = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "";
                if (!List.of("dungeon", "difficulty", "exact").contains(v)) { out.add(T + "Usage: /tm hud scope dungeon|difficulty|exact"); return; }
                h.scope = v;
                out.add(T + "Best time, average and run counts now cover: " + (v.equals("dungeon") ? "the whole dungeon (all difficulties)" : v.equals("difficulty") ? "the dungeon + difficulty" : "the dungeon + difficulty + hardcore"));
            }
            case "order" -> { order(a, core, out); }
            case "linecolor", "linecolour", "labelcolor", "labelcolour" -> lineColor(a, core, out, sub.startsWith("label"));
            case "ability" -> abilityCmd(a, 3, core, out);
            case "spacing" -> {
                Integer v = a.length > 3 ? parseInt(a[3]) : null;
                if (v == null) { out.add(T + "Usage: /tm hud spacing <0 - 20>"); return; }
                h.lineSpacing = Math.max(0, Math.min(20, v)); out.add(T + "Line spacing " + h.lineSpacing);
            }
            case "color", "colour" -> {
                if (a.length < 5) { out.add(T + "Usage: /tm hud color text|value|title|background #RRGGBB"); return; }
                String hex = a[4].startsWith("#") ? a[4] : "#" + a[4];
                if (HudModel.parseRgb(hex, -1) < 0) { out.add(T + "That is not a colour. Use six hex digits, e.g. #55FFFF"); return; }
                hex = hex.toUpperCase(Locale.ROOT);
                switch (a[3].toLowerCase(Locale.ROOT)) {
                    case "text" -> h.textColor = hex;
                    case "value" -> h.valueColor = hex;
                    case "title" -> h.titleColor = hex;
                    case "background", "bg" -> h.backgroundColor = hex;
                    default -> { out.add(T + "Colour of: text, value, title or background"); return; }
                }
                out.add(T + a[3] + " colour " + hex);
            }
            case "reset" -> { core.hud = new HudSettings(); out.add(T + "HUD reset to defaults"); }
            default -> out.add(T + "Unknown HUD option. Try \u00A7e/tm help");
        }
        core.saveHud();
    }

    /** /tm hud linecolor <line> <#hex|reset>   (value colour)   and   /tm hud labelcolor <line> <#hex|reset>   (label colour). */
    private static void lineColor(String[] a, TechMinesCore core, List<String> out, boolean label) {
        String cmd = label ? "labelcolor" : "linecolor";
        if (a.length < 5) { out.add(T + "Usage: /tm hud " + cmd + " <line> <#RRGGBB|reset>   e.g. /tm hud " + cmd + " cyber #3399FF   (see /tm hud order for line names)"); return; }
        String name = String.join(" ", java.util.Arrays.copyOfRange(a, 3, a.length - 1));
        String color = a[a.length - 1];
        var map = label ? core.hud.labelColors : core.hud.valueColors;
        if (name.equalsIgnoreCase("all")) {
            if (!color.equalsIgnoreCase("reset")) { out.add(T + "Use 'all' only with reset: /tm hud " + cmd + " all reset"); return; }
            map.clear(); out.add(T + "All " + (label ? "label" : "value") + " colours reset"); return;
        }
        String id = HudModel.resolveBlock(core, name);
        if (id == null) { out.add(T + "Unknown line '" + name + "'. See \u00A7e/tm hud order"); return; }
        if (color.equalsIgnoreCase("reset")) { map.remove(id); out.add(T + HudModel.blockName(core, id) + " " + (label ? "label" : "value") + " colour reset"); return; }
        String hex = color.startsWith("#") ? color : "#" + color;
        if (HudModel.parseRgb(hex, -1) < 0) { out.add(T + "That is not a colour. Use six hex digits, e.g. #3399FF"); return; }
        map.put(id, hex.toUpperCase(Locale.ROOT));
        out.add(T + HudModel.blockName(core, id) + " " + (label ? "label" : "value") + " colour " + hex.toUpperCase(Locale.ROOT));
    }

    private static void abilityCmd(String[] a, int idx, TechMinesCore core, List<String> out) {
        String op = a.length > idx ? a[idx].toLowerCase(Locale.ROOT) : "list";
        var known = core.abilities.data().known;
        if (op.equals("list")) {
            if (known.isEmpty()) { out.add(T + "No abilities learned yet. They are picked up from the boss bars the first time each one goes on cooldown."); return; }
            out.add(T + "Abilities:");
            for (var e : known.entrySet())
                out.add("  " + (core.hud.hiddenAbilities.contains(e.getKey()) ? "\u00A7c" : "\u00A7a") + e.getValue() + "\u00A77" + (core.hud.hiddenAbilities.contains(e.getKey()) ? " (hidden)" : ""));
            out.add("  \u00A77Hide/show one: /tm hud ability hide|show <name>   all at once: /tm hud hide abilities");
            return;
        }
        if (!op.equals("hide") && !op.equals("show")) { out.add(T + "Usage: /tm hud ability list|hide <name>|show <name>"); return; }
        if (a.length <= idx + 1) { out.add(T + "Usage: /tm hud ability " + op + " <name>"); return; }
        String id = MissionParser.norm(String.join(" ", java.util.Arrays.copyOfRange(a, idx + 1, a.length)));
        if (!known.containsKey(id)) { out.add(T + "No ability by that name yet. Known: " + String.join(", ", known.values())); return; }
        if (op.equals("hide")) { if (!core.hud.hiddenAbilities.contains(id)) core.hud.hiddenAbilities.add(id); }
        else core.hud.hiddenAbilities.remove(id);
        out.add(T + known.get(id) + (op.equals("hide") ? " \u00A7cHIDDEN" : " \u00A7aSHOWN"));
        core.saveHud();
    }

    private static void missions(String[] a, TechMinesCore core, List<String> out) {
        String op = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "status";
        var s = core.missions.settings();
        switch (op) {
            case "status" -> out.addAll(core.missions.status());
            case "team" -> {
                String v = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "";
                s.trackTeam = v.isEmpty() ? !s.trackTeam : isOn(v);
                core.saveAll();
                out.add(T + "Team quest tracking " + (s.trackTeam ? "\u00A7aON" : "\u00A7cOFF") + " \u00A77(team quests reset unreliably, the GUI is always the truth)");
            }
            case "on", "off", "enable" -> {
                s.enabled = !op.equals("off");
                core.saveAll();
                out.add(T + "Missions tracker " + (s.enabled ? "\u00A7aON" : "\u00A7cOFF"));
            }
            case "reset" -> {
                if (a.length > 3 && a[3].equalsIgnoreCase("confirm")) { core.missions.reset(); core.saveAll(); out.add(T + "Missions data cleared. Open /missions to sync again."); }
                else out.add(T + "This clears what the mod knows about your missions (the server keeps the real ones). Run: /tm missions reset confirm");
            }
            case "log" -> out.add(T + "Every sync, count and mismatch is written to config/techmines/missions.log");
            case "dump" -> out.add(T + "The contents of the Guild Missions screen are saved automatically each time you open it: config/techmines/missions_dump.txt");
            default -> out.add(T + "Usage: /tm missions [status|team on|off|on|off|reset confirm|log]");
        }
    }

    private static void order(String[] a, TechMinesCore core, List<String> out) {
        List<String> eff = HudModel.effectiveOrder(core);
        String op = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "";
        if (op.isEmpty() || op.equals("list")) {
            out.add(T + "HUD line order (top to bottom):");
            for (int i = 0; i < eff.size(); i++) out.add("  " + (i + 1) + ". " + HudModel.blockName(core, eff.get(i)) + "\u00A77 (" + eff.get(i).replace("capsule:", "") + ")");
            out.add("  \u00A77Change it: /tm hud order move <name> <position>, up <name>, down <name>, reset");
            return;
        }
        if (op.equals("reset")) { core.hud.order.clear(); out.add(T + "HUD order reset"); return; }
        if (a.length < 5) { out.add(T + "Usage: /tm hud order move <name> <position> | up <name> | down <name> | reset"); return; }
        // names can have spaces (e.g. "crescent rend"); for "move" the last word is the position
        int nameEnd = op.equals("move") ? a.length - 1 : a.length;
        if (nameEnd <= 4) { out.add(T + "Usage: /tm hud order move <name> <position>"); return; }
        String id = HudModel.resolveBlock(core, String.join(" ", java.util.Arrays.copyOfRange(a, 4, nameEnd)));
        if (id == null) { out.add(T + "Unknown line. See \u00A7e/tm hud order"); return; }
        int idx = eff.indexOf(id);
        int target;
        switch (op) {
            case "up" -> target = idx - 1;
            case "down" -> target = idx + 1;
            case "move" -> {
                Integer p = parseInt(a[a.length - 1]);
                if (p == null) { out.add(T + "Usage: /tm hud order move <name> <position>"); return; }
                target = p - 1;
            }
            default -> { out.add(T + "Usage: /tm hud order move <name> <position> | up <name> | down <name> | reset"); return; }
        }
        target = Math.max(0, Math.min(eff.size() - 1, target));
        eff.remove(idx);
        eff.add(target, id);
        core.hud.order = new ArrayList<>(eff);
        out.add(T + HudModel.blockName(core, id) + " is now line " + (target + 1));
    }

    private static void setElement(String[] a, TechMinesCore core, List<String> out, String sub) {
        if (a.length < 4) { out.add(T + "Usage: /tm hud " + sub + " <element>   (see /tm hud elements)"); return; }
        String id = HudSettings.canonical(a[3]);
        if (id == null) { out.add(T + "No such element. See \u00A7e/tm hud elements"); return; }
        boolean now = sub.equals("show") ? true : sub.equals("hide") ? false : !core.hud.isOn(id);
        core.hud.elements.put(id, now);
        out.add(T + id + " " + (now ? "\u00A7aSHOWN" : "\u00A7cHIDDEN"));
    }

    private static void capsule(String[] a, TechMinesCore core, List<String> out) {
        HudSettings h = core.hud;
        if (a.length < 4) { out.add(T + "Usage: /tm hud capsule <id|all> on|off   ids: " + String.join(", ", core.capsules.capsules.keySet())); return; }
        String id = a[3].toLowerCase(Locale.ROOT);
        String v = a.length > 4 ? a[4].toLowerCase(Locale.ROOT) : "";
        if (id.equals("all")) {
            boolean on = v.isEmpty() ? !h.allCapsules : isOn(v);
            h.allCapsules = on;
            h.capsules.clear();
            for (String k : core.capsules.capsules.keySet()) h.capsules.put(k, false);
            out.add(T + "ALL CAPSULES " + (on ? "\u00A7aON" : "\u00A7cOFF \u00A77- now add the ones you want, e.g. /tm hud capsule 6star on"));
            return;
        }
        if (!core.capsules.capsules.containsKey(id)) { out.add(T + "Unknown capsule. ids: " + String.join(", ", core.capsules.capsules.keySet())); return; }
        if (h.allCapsules) { // first individual choice: leave "all" mode, keeping everything visible except what is changed
            h.allCapsules = false;
            h.capsules.clear();
            for (String k : core.capsules.capsules.keySet()) h.capsules.put(k, true);
        }
        boolean on = v.isEmpty() ? !h.capsules.getOrDefault(id, false) : isOn(v);
        h.capsules.put(id, on);
        out.add(T + core.detection.displayName(id) + " " + (on ? "\u00A7aSHOWN" : "\u00A7cHIDDEN") + " \u00A77(still tracked either way)");
    }


    /** Add user-defined capsule names without editing detection.json or Java source. */
    private static void customCapsule(String[] a, TechMinesCore core, List<String> out) {
        if (a.length < 3) {
            out.add(T + "Usage: /tm capsule add <name> | list | remove <id>");
            out.add(T + "Example: /tm capsule add Gumdrop Capsule");
            return;
        }
        String op = a[2].toLowerCase(Locale.ROOT);
        if (op.equals("list")) {
            if (core.detection.capsuleNames.isEmpty()) out.add(T + "No capsule types configured.");
            else for (var e : core.detection.capsuleNames.entrySet()) out.add(T + e.getValue() + "  [" + e.getKey() + "]");
            return;
        }
        if (op.equals("add")) {
            if (a.length < 4) { out.add(T + "Usage: /tm capsule add <name>"); return; }
            String name = String.join(" ", java.util.Arrays.copyOfRange(a, 3, a.length)).trim();
            if (name.length() < 2 || name.length() > 48 || !name.toLowerCase(Locale.ROOT).contains("capsule")) {
                out.add(T + "Use the full capsule name, e.g. /tm capsule add Gumdrop Capsule"); return;
            }
            String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
            String id = base;
            int suffix = 2;
            while (core.detection.capsuleTypes.containsKey(id)) id = base + "_" + suffix++;
            String words = java.util.regex.Pattern.quote(name.replaceAll("\\s+", " "));
            core.detection.capsuleTypes.put(id, new ArrayList<>(List.of("\\b" + words + "\\b")));
            core.detection.capsuleNames.put(id, name);
            core.detection.compile(ignored -> {});
            core.capsules.capsules.putIfAbsent(id, new RewardStat());
            core.hud.capsules.put(id, true);
            core.hud.allCapsules = false;
            core.saveAll();
            out.add(T + "Added " + name + " to dungeon drop tracking and HUD.");
            return;
        }
        if (op.equals("remove")) {
            if (a.length < 4) { out.add(T + "Usage: /tm capsule remove <id>  (see /tm capsule list)"); return; }
            String id = a[3].toLowerCase(Locale.ROOT);
            if (!core.detection.capsuleTypes.containsKey(id)) { out.add(T + "Unknown capsule ID. Use /tm capsule list"); return; }
            core.detection.capsuleTypes.remove(id);
            core.detection.capsuleNames.remove(id);
            core.capsules.capsules.remove(id);
            core.hud.capsules.remove(id);
            core.detection.compile(ignored -> {});
            core.saveAll();
            out.add(T + "Removed capsule type " + id + ". Historical run records are unchanged.");
            return;
        }
        out.add(T + "Usage: /tm capsule add <name> | list | remove <id>");
    }

    // ------------------------------------------------------------------ reset / flags

    private static void reset(String[] a, TechMinesCore core, List<String> out) {
        String what = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
        boolean confirmed = a.length > 3 && a[3].equalsIgnoreCase("confirm");
        if (!List.of("dungeon", "capsules", "modules", "frenzy", "all").contains(what)) {
            out.add(T + "Usage: /tm reset dungeon|capsules|modules|frenzy|all confirm"); return;
        }
        if (!confirmed) { out.add(T + "\u00A7cThis permanently deletes those statistics.\u00A7r Run it again with 'confirm' on the end: /tm reset " + what + " confirm"); return; }
        switch (what) {
            case "dungeon" -> core.resetDungeonStats();
            case "capsules" -> core.resetCapsules();
            case "modules" -> core.resetModules();
            case "frenzy" -> core.resetFrenzy();
            default -> core.resetAll();
        }
        out.add(T + "Reset " + what + ".");
    }

    private interface Setter { void set(boolean v); }

    private static void toggleFlag(String[] a, int idx, Setter s, boolean current, String name, List<String> out) {
        String v = a.length > idx ? a[idx].toLowerCase(Locale.ROOT) : "";
        boolean now = v.isEmpty() ? !current : isOn(v);
        s.set(now);
        out.add(T + name + " " + (now ? "\u00A7aON" : "\u00A7cOFF"));
    }

    private static boolean isOn(String v) { return v.equals("on") || v.equals("true") || v.equals("yes") || v.equals("1") || v.equals("show"); }
    private static Integer parseInt(String s) { try { return Integer.parseInt(s); } catch (Exception e) { return null; } }
    private static Double parseDouble(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return null; } }

    public static List<String> help() {
        List<String> l = new ArrayList<>();
        l.add(T + "Commands (you can also type /techmines):");
        l.add("  \u00A7e/tm stats\u00A77 - show your totals");
        l.add("  \u00A7e/tm hud on|off\u00A77 - HUD (key J too)   \u00A7e/tm hud elements\u00A77 - list what can be shown");
        l.add("  \u00A7e/tm hud show|hide <element>\u00A77   \u00A7e/tm hud capsule <id|all> on|off");
        l.add("  \u00A7e/tm capsule add <name>\u00A77 - add a custom capsule to drop tracking");
        l.add("  \u00A7e/tm hud pos <x> <y>\u00A77  \u00A7e/tm hud anchor topleft|topright|bottomleft|bottomright");
        l.add("  \u00A7e/tm hud scale <n>\u00A77  \u00A7e/tm hud opacity <n>\u00A77  \u00A7e/tm hud bg on|off\u00A77  \u00A7e/tm hud bgopacity <n>");
        l.add("  \u00A7e/tm hud color text|value|title|background #RRGGBB\u00A77  \u00A7e/tm hud spacing <n>\u00A77  \u00A7e/tm hud reset");
        l.add("  \u00A7e/tm hud rewardmode runs|total|both\u00A77 - what capsule and module lines show");
        l.add("  \u00A7e/tm hud scope dungeon|difficulty|exact\u00A77 - what best time / average / run counts cover");
        l.add("  \u00A7e/tm hud linecolor <line> <#hex|reset>\u00A77 - colour of one line's value, e.g. \u00A7e/tm hud linecolor cyber #3399FF");
        l.add("  \u00A7e/tm hud labelcolor <line> <#hex|reset>\u00A77 - colour of one line's label   (\u00A7e/tm hud linecolor all reset\u00A77 clears)");
        l.add("  \u00A7e/tm abilities\u00A77 - list learned abilities; \u00A7e/tm hud ability hide|show <name>");
        l.add("  \u00A7e/tm missions\u00A77 - mission status; \u00A7e/tm missions team on|off\u00A77, \u00A7e/tm missions reset confirm");
        l.add("  \u00A7e/tm hud order\u00A77 - list lines; \u00A7e/tm hud order move <name> <pos>\u00A77, up, down, reset");
        l.add("  \u00A7e/tm timer start|stop|reset\u00A77   \u00A7e/tm fish toggle|live|test");
        l.add("  \u00A7e/tm readout on|off\u00A77  \u00A7e/tm debug on|off");
        l.add("  \u00A7e/tm reset dungeon|capsules|modules|frenzy|all confirm");
        return l;
    }
}
