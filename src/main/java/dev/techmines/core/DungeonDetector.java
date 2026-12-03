package dev.techmines.core;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises the server's dungeon start / complete / failed announcements.
 * Every pattern is anchored to the START of the first line, so a player's chat line
 * (which always begins with a rank/level prefix) can never match.
 */
public final class DungeonDetector {
    public sealed interface Event permits Start, Complete, Failed, Left, Slain, Credits {}
    public record Start(String dungeon, String difficulty, boolean hardcore, boolean frenzyMentioned) implements Event {}
    public record Complete(String dungeon) implements Event {}
    public record Failed() implements Event {}
    public record Left() implements Event {}
    public record Slain(String boss) implements Event {}
    public record Credits(double amount) implements Event {}

    /** Up to 4 leading symbol characters (the decorative glyph), never letters or digits. */
    private static final String G = "[^\\p{L}\\p{N}\\s]{0,4}";
    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String DASH = "[\\u2014\\u2013\\-]+";

    private static final Pattern START = Pattern.compile(
            "^" + G + "\\s*DUNGEON\\s*" + DASH + "\\s*(?<name>[^\\[\\]]+?)\\s*\\[(?<tags>[^\\]]*)\\]", F);
    private static final Pattern COMPLETE = Pattern.compile(
            "^" + G + "\\s*DUNGEON\\s+COMPLETE\\s*!?\\s*(?:" + DASH + "\\s*(?<name>.*?))?\\s*$", F);
    private static final Pattern FAILED = Pattern.compile("^" + G + "\\s*DUNGEON\\s+FAILED\\b", F);

    private static final Pattern LEFT = Pattern.compile("^you left the dungeon\\b", F);

    private static final Pattern SLAIN = Pattern.compile("^" + G + "\\s*(?<name>[^!]{2,40}?)\\s+is slain\\s*!?\\s*$", F);
    private static final Pattern CREDITS = Pattern.compile("^\\+?\\s*(?<amt>\\d[\\d.,]*)\\s*credits?\\s+(?:gained\\s+)?for completing (?:the\\s+)?dungeon\\.?\\s*$", F);

    private static double parseAmount(String s) {
        try { return Double.parseDouble(s.replace(",", "")); } catch (Exception e) { return 0; }
    }

    private DungeonDetector() {}

    public static Optional<Event> parse(ChatLine line) {
        String s = line.first();
        if (s.isEmpty()) return Optional.empty();

        Matcher m = START.matcher(s);
        if (m.find()) {
            String tags = m.group("tags");
            boolean hc = tags.toLowerCase().contains("hardcore");
            String diff = tags.replaceAll("(?i)hardcore", " ").replaceAll("[^\\p{L}\\p{N} ]", " ");
            diff = TextUtil.title(diff);
            if (diff.isEmpty()) diff = "Unknown";
            String name = TextUtil.title(m.group("name"));
            boolean frenzy = s.toLowerCase().contains("frenzy");
            return Optional.of(new Start(name, diff, hc, frenzy));
        }
        m = COMPLETE.matcher(s);
        if (m.find()) {
            String n = m.group("name");
            if (n != null) n = n.replaceAll("\\[.*", "");
            return Optional.of(new Complete(n == null ? "" : TextUtil.title(n)));
        }
        if (FAILED.matcher(s).find()) return Optional.of(new Failed());
        if (LEFT.matcher(s).find()) return Optional.of(new Left());
        m = CREDITS.matcher(s);
        if (m.find()) return Optional.of(new Credits(parseAmount(m.group("amt"))));
        m = SLAIN.matcher(s);
        if (m.find()) return Optional.of(new Slain(m.group("name").trim()));
        return Optional.empty();
    }
}
