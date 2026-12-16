package dev.techmines.core;

import java.util.ArrayList;
import java.util.List;

/**
 * A cleaned chat message. {@code first} is the first non-empty line, {@code flat} is every line joined by a space.
 * Prefix-style checks (dungeon start/complete/fail) use {@code first} so extra lines can never change the result.
 */
public record ChatLine(List<String> lines, String flat, String first) {
    public static ChatLine of(String raw) {
        List<String> lines = new ArrayList<>();
        for (String l : TextUtil.clean(raw).split("\n")) {
            String c = TextUtil.collapse(l);
            if (!c.isEmpty()) lines.add(c);
        }
        return new ChatLine(lines, String.join(" ", lines), lines.isEmpty() ? "" : lines.get(0));
    }
}
