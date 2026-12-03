package dev.techmines.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Guild Missions item (its name line plus lore lines, as plain strings) and works out the quest from the text.
 * Nothing about specific blocks, bosses or dungeons is hardcoded: names come from the quest description itself.
 */
public final class MissionParser {
    public sealed interface Parsed permits Quest, Cooldown { String type(); }
    /** progress/goal are NaN-free: hasProgress=false means the tooltip had no PROGRESS line. cycleMs is -1 when absent. */
    public record Quest(String type, String description, double progress, double goal, boolean hasProgress, boolean complete, double reward, long cycleMs) implements Parsed {}
    public record Cooldown(String type, long remainingMs) implements Parsed {}
    public record Spec(String kind, String subject, String difficulty, double goal, String unit) {}

    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern TITLE = Pattern.compile("^(?<type>[A-Za-z]+)\\s+MISSION$", F);
    private static final Pattern PROGRESS = Pattern.compile("^PROGRESS:\\s*(?<v>.+)$", F);
    private static final Pattern RATIO = Pattern.compile("(?<a>[\\d][\\d,]*\\.?\\d*)\\s*/\\s*(?<b>[\\d][\\d,]*\\.?\\d*)");
    private static final Pattern REWARD = Pattern.compile("^REWARD:\\s*\\D*(?<v>\\d[\\d,]*\\.?\\d*)", F);
    private static final Pattern CYCLE = Pattern.compile("^MISSION CYCLES IN:\\s*(?<v>.+)$", F);
    private static final Pattern NEXT = Pattern.compile("^Next\\s+(?<type>\\S+)\\s+mission in\\s*(?<rest>.*)$", F);
    private static final Pattern DURATION = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*([dhms])", F);

    private static final Pattern MINE = Pattern.compile("^Mine\\s+(?<n>\\d[\\d,]*)\\s+(?<what>.+?)\\.?$", F);
    private static final Pattern KILL_THE = Pattern.compile("^Kill\\s+(?:the\\s+)?(?<what>.+?)\\s+(?<n>\\d[\\d,]*)\\s+times?\\.?$", F);
    private static final Pattern KILL_N = Pattern.compile("^Kill\\s+(?<n>\\d[\\d,]*)\\s+(?:x\\s*)?(?<what>.+?)\\.?$", F);
    private static final Pattern KOTH = Pattern.compile("stand near (?:the\\s+)?KOTH for\\s+(?<n>\\d[\\d,.]*)\\s*(?<u>hours?|minutes?|mins?|seconds?|secs?)", F);
    private static final Pattern DUNGEON_ANY = Pattern.compile("^Complete\\s+(?<n>\\d[\\d,]*)\\s+dungeons?(?:\\s+on\\s+(?<d>.+?))?\\.?$", F);
    private static final Pattern DUNGEON = Pattern.compile("^Complete\\s+(?<n>\\d[\\d,]*)\\s+(?<what>.+?)\\s+dungeons?(?:\\s+on\\s+(?<d>.+?))?\\.?$", F);
    private static final Pattern REFORGE = Pattern.compile("(?=.*\\breforg(?:e|es|ed|ing)\\b).*\\b(common|uncommon|rare|epic|legendary|mythic(?:al)?|divine|secret)\\s*\\+?(?![a-z])", F);

    private MissionParser() {}

    public static Optional<Parsed> parse(List<String> rawLines) {
        List<String> lines = new ArrayList<>();
        for (String l : rawLines) lines.add(TextUtil.collapse(TextUtil.foldSmallCaps(TextUtil.clean(l))));
        if (lines.isEmpty() || lines.get(0).isEmpty()) return Optional.empty();
        String title = lines.get(0);

        if (title.equalsIgnoreCase("MISSION ON COOLDOWN")) {
            for (int i = 1; i < lines.size(); i++) {
                Matcher m = NEXT.matcher(lines.get(i));
                if (!m.find()) continue;
                String rest = m.group("rest").trim();
                if (rest.isEmpty()) for (int j = i + 1; j < lines.size() && rest.isEmpty(); j++) rest = lines.get(j);
                long ms = duration(rest);
                return Optional.of(new Cooldown(m.group("type").toUpperCase(Locale.ROOT), ms));
            }
            return Optional.empty();
        }

        Matcher t = TITLE.matcher(title);
        if (!t.find()) return Optional.empty();
        String type = t.group("type").toUpperCase(Locale.ROOT);

        StringBuilder desc = new StringBuilder();
        int i = 1;
        for (; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.isEmpty() || PROGRESS.matcher(l).find() || REWARD.matcher(l).find()) break;
            if (desc.length() > 0) desc.append(' ');
            desc.append(l);
        }
        double progress = 0, goal = 0, reward = 0;
        boolean hasProgress = false, complete = false;
        long cycle = -1;
        for (; i < lines.size(); i++) {
            String l = lines.get(i);
            Matcher p = PROGRESS.matcher(l);
            if (p.find()) {
                String v = p.group("v");
                hasProgress = true;
                if (v.toLowerCase(Locale.ROOT).contains("complete")) complete = true;
                else {
                    Matcher r = RATIO.matcher(v);
                    if (r.find()) { progress = num(r.group("a")); goal = num(r.group("b")); }
                    else hasProgress = false;
                }
                continue;
            }
            Matcher rw = REWARD.matcher(l);
            if (rw.find()) { reward = num(rw.group("v")); continue; }
            Matcher cy = CYCLE.matcher(l);
            if (cy.find()) cycle = duration(cy.group("v"));
        }
        return Optional.of(new Quest(type, desc.toString(), progress, goal, hasProgress, complete, reward, cycle));
    }

    /** Works out what a quest asks for from its description. Unknown wording gives kind UNKNOWN (server numbers only). */
    public static Spec spec(String description) {
        String d = TextUtil.collapse(description);
        Matcher m = REFORGE.matcher(d);
        if (m.find()) return new Spec("REFORGE", m.group(1).toUpperCase(Locale.ROOT), "", 1, "");
        m = MINE.matcher(d);
        if (m.find()) return new Spec("MINE", m.group("what").trim(), "", num(m.group("n")), "");
        m = KILL_THE.matcher(d);
        if (m.find()) return new Spec("KILL", m.group("what").trim(), "", num(m.group("n")), "");
        m = KILL_N.matcher(d);
        if (m.find()) return new Spec("KILL", m.group("what").trim(), "", num(m.group("n")), "");
        m = KOTH.matcher(d);
        if (m.find()) {
            String u = m.group("u").toLowerCase(Locale.ROOT);
            String unit = u.startsWith("h") ? "hour" : u.startsWith("s") ? "second" : "minute";
            return new Spec("KOTH", "KOTH", "", num(m.group("n")), unit);
        }
        m = DUNGEON_ANY.matcher(d);
        if (m.find()) return new Spec("DUNGEON", "", m.group("d") == null ? "" : m.group("d").trim(), num(m.group("n")), "");
        m = DUNGEON.matcher(d);
        if (m.find()) return new Spec("DUNGEON", m.group("what").trim(), m.group("d") == null ? "" : m.group("d").trim(), num(m.group("n")), "");
        if (d.toLowerCase(Locale.ROOT).contains("enchant")) return new Spec("ENCHANT", "", "", 1, "");
        if (d.toLowerCase(Locale.ROOT).contains("key") && (d.toLowerCase(Locale.ROOT).contains("find") || d.toLowerCase(Locale.ROOT).contains("obtain") || d.toLowerCase(Locale.ROOT).contains("collect"))) return new Spec("KEY", "", "", 1, "");
        return new Spec("UNKNOWN", "", "", 0, "");
    }

    /** "33m", "1h 5m", "45s", "1d 2h" to milliseconds, or -1 if there is no time in the text. */
    public static long duration(String s) {
        Matcher m = DURATION.matcher(s == null ? "" : s);
        double ms = 0;
        boolean any = false;
        while (m.find()) {
            any = true;
            double v = Double.parseDouble(m.group(1));
            switch (m.group(2).toLowerCase(Locale.ROOT)) {
                case "d" -> ms += v * 86_400_000L;
                case "h" -> ms += v * 3_600_000L;
                case "m" -> ms += v * 60_000L;
                default -> ms += v * 1_000L;
            }
        }
        return any ? Math.round(ms) : -1;
    }

    static double num(String s) {
        try { return Double.parseDouble(s.replace(",", "")); } catch (Exception e) { return 0; }
    }

    /** Lower-case letters and digits only, so "Wither Overlord", "wither_overlord" and "the Wither Overlord" compare equal. */
    public static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("^the\\s+", "").replaceAll("[^a-z0-9]", "");
    }
}
