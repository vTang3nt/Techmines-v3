package dev.techmines.core;

public final class Fmt {
    private Fmt() {}

    /** MM:SS, or HH:MM:SS once an hour is reached. Negative = unknown. */
    public static String duration(long ms) {
        if (ms < 0) return "--:--";
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60;
        s %= 60;
        return h > 0 ? String.format("%02d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    /** Credits with 2 to 3 decimals and no trailing zeros beyond that: 0.55, 12.65, 0.011. */
    public static String credits(double v) {
        java.math.BigDecimal d = java.math.BigDecimal.valueOf(Math.round(v * 1000.0) / 1000.0).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        if (d.scale() < 2) d = d.setScale(2);
        return d.toPlainString();
    }

    /** MM:SS.cc (hundredths) for completed run times. */
    public static String precise(long ms) {
        if (ms < 0) return "--:--";
        long cs = (ms % 1000) / 10;
        return duration(ms) + String.format(".%02d", cs);
    }
}
