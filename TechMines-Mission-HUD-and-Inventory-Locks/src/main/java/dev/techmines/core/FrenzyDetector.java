package dev.techmines.core;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two deliberately separate events:
 *  - Standalone: "For the next 60 seconds, any dungeon you start has 5x loot chances!" (the ONLY thing that resets the last-Frenzy time)
 *  - RunBonus:   "DUNGEON FRENZY - this run rolls rare loot at 5x!" (only flags the current run)
 */
public final class FrenzyDetector {
    public sealed interface Event permits Standalone, RunBonus {}
    public record Standalone(int durationSec, int multiplier) implements Event {}
    public record RunBonus(int multiplier) implements Event {}

    private static final String G = "[^\\p{L}\\p{N}\\s]{0,4}";
    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private static final Pattern STANDALONE = Pattern.compile(
            "^(?:" + G + "\\s*DUNGEON\\s+FRENZY\\s*" + G + "\\s*)?for the next (?<sec>\\d+)\\s*seconds?,?\\s*any dungeon you start\\b(?:\\s*has (?<mult>\\d+)\\s*x)?", F);
    private static final Pattern BONUS = Pattern.compile(
            "^" + G + "\\s*DUNGEON\\s+FRENZY\\s*" + G + "\\s*[\\u2014\\u2013\\-]+\\s*this run rolls rare loot at (?<mult>\\d+)\\s*x", F);

    private FrenzyDetector() {}

    public static Optional<Event> parse(ChatLine line) {
        Matcher m = BONUS.matcher(line.first());
        if (m.find()) return Optional.of(new RunBonus(Integer.parseInt(m.group("mult"))));
        m = STANDALONE.matcher(line.flat());
        if (m.find()) {
            String mult = m.group("mult");
            return Optional.of(new Standalone(Integer.parseInt(m.group("sec")), mult == null ? 0 : Integer.parseInt(mult)));
        }
        return Optional.empty();
    }
}
