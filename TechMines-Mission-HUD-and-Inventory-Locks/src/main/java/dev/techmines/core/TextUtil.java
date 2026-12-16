package dev.techmines.core;

import java.util.Locale;

public final class TextUtil {
    private TextUtil() {}

    /** Removes legacy formatting codes, zero-width characters and odd spaces. Keeps newlines. */
    public static String clean(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("\u00A7.?", "");
        s = s.replaceAll("[\u200B-\u200F\u2060\uFEFF\u00AD]", "");
        s = s.replace('\u00A0', ' ').replace('\t', ' ').replace("\r", "");
        return s;
    }

    private static final String SMALL_CAPS = "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\u01EB\u0280\uA731\u1D1B\u1D1C\u1D20\u1D21\u028F\u1D22";
    private static final String SMALL_CAPS_TO = "abcdefghijklmnopqrstuvwyz";

    /** Turns small-capital lettering (used for some server messages) into plain lower-case letters so it can be matched. */
    public static String foldSmallCaps(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int k = SMALL_CAPS.indexOf(c);
            sb.append(k >= 0 ? SMALL_CAPS_TO.charAt(k) : c);
        }
        return sb.toString();
    }

    public static String collapse(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    public static String title(String s) {
        if (s == null || s.isBlank()) return "";
        StringBuilder sb = new StringBuilder();
        for (String w : collapse(s).split(" ")) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.substring(0, 1).toUpperCase(Locale.ROOT)).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }
}
