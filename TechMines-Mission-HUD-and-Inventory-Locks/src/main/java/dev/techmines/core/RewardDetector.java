package dev.techmines.core;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses "<player> has looted <item>" style announcements into capsule or module drops. Recipient is returned, never assumed. */
public final class RewardDetector {
    public enum Kind { CAPSULE, MODULE }
    public record Drop(String player, String item, Kind kind, String typeId, int stars, String chance, int quantity) {}

    private static final Pattern CHANCE = Pattern.compile("\\(\\s*(1\\s*in\\s*[\\d,.]+)\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STAR_GLYPHS = Pattern.compile("[\\u2605\\u2606\\u2730\\u272F\\u272E\\u272D\\u2729]+");
    private static final Pattern STARS = Pattern.compile("(\\d)\\s*-?\\s*star", Pattern.CASE_INSENSITIVE);
    // "(3x)" / "(1.5x)" after a module name is its strength multiplier, NOT a quantity, so only an explicit "x2" counts.
    private static final Pattern QTY = Pattern.compile("\\bx\\s*(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CAPSULE_WORD = Pattern.compile("\\bcapsules?\\b", Pattern.CASE_INSENSITIVE);

    private RewardDetector() {}

    public static Optional<Drop> parse(ChatLine line, DetectionConfig cfg, boolean moduleEnabled) {
        String flat = line.flat();
        if (flat.contains("\u00BB")) return Optional.empty(); // chat separator => this is somebody's chat line

        String player = null, item = null;
        for (Pattern p : cfg.dropCompiled) {
            Matcher m = p.matcher(flat);
            if (m.find()) {
                try { player = m.group("player"); item = m.group("item"); } catch (IllegalArgumentException e) { continue; }
                if (player != null && item != null) break;
            }
        }
        if (player == null || item == null) return Optional.empty();

        String chance = "";
        Matcher cm = CHANCE.matcher(item);
        if (cm.find()) chance = "1 in " + cm.group(1).replaceAll("(?i)1\\s*in\\s*", "").trim();

        int qty = 1;
        Matcher qm = QTY.matcher(item);
        if (qm.find()) qty = Math.max(1, Integer.parseInt(qm.group(1)));

        String clean = CHANCE.matcher(item).replaceAll(" ");
        clean = STAR_GLYPHS.matcher(clean).replaceAll(" ");
        clean = TextUtil.collapse(clean);

        boolean hasCapsule = CAPSULE_WORD.matcher(clean).find();
        if (hasCapsule || !cfg.requireCapsuleWord) {
            for (var e : cfg.typeCompiled.entrySet()) {
                for (Pattern tp : e.getValue()) {
                    if (tp.matcher(clean).find()) {
                        Matcher sm = STARS.matcher(clean);
                        int stars = sm.find() ? Integer.parseInt(sm.group(1)) : 0;
                        return Optional.of(new Drop(player, clean, Kind.CAPSULE, e.getKey(), stars, chance, qty));
                    }
                }
            }
        }
        if (hasCapsule) {
            Matcher sm = STARS.matcher(clean);
            if (sm.find()) return Optional.of(new Drop(player, clean, Kind.CAPSULE, sm.group(1) + "star", Integer.parseInt(sm.group(1)), chance, qty));
        }
        if (moduleEnabled && !hasCapsule
                && cfg.moduleItem.matcher(clean).find()
                && !cfg.moduleExclude.matcher(flat).find()) {
            return Optional.of(new Drop(player, clean, Kind.MODULE, null, 0, chance, qty));
        }
        return Optional.empty();
    }
}
