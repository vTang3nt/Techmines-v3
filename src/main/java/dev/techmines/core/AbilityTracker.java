package dev.techmines.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ability cooldowns. The server shows each cooldown as a boss bar titled like "Crescent Rend - 2s".
 * Names are learned from those bars (nothing hardcoded); an ability that is not on cooldown is shown as READY.
 */
public final class AbilityTracker {
    public record AbilityLine(String id, String name, long remainingMs) {}

    private static final Pattern BAR = Pattern.compile(
            "^(?<name>[\\p{L}][\\p{L}'\\u2019 ]{1,38}?)\\s+[-\\u2013\\u2014]\\s+(?<t>\\d+(?:\\.\\d+)?\\s*[dhms](?:\\s*\\d+(?:\\.\\d+)?\\s*[dhms])*)$");

    private final AbilityFile data;
    private final Clock clock;
    private final Map<String, Long> endsAt = new HashMap<>();

    public AbilityTracker(AbilityFile data, Clock clock) { this.data = data; this.clock = clock; }

    public AbilityFile data() { return data; }

    /** @return true if a new ability name was learned (so the file should be saved). */
    public synchronized boolean update(List<String> barTitles) {
        long now = clock.epochMillis();
        boolean learned = false;
        Map<String, Boolean> present = new HashMap<>();
        for (String raw : barTitles) {
            Matcher m = BAR.matcher(TextUtil.collapse(TextUtil.clean(raw)));
            if (!m.find()) continue;
            String name = m.group("name").trim();
            long ms = MissionParser.duration(m.group("t"));
            if (ms < 0) continue;
            String id = MissionParser.norm(name);
            if (id.isEmpty()) continue;
            if (!data.known.containsKey(id)) { data.known.put(id, name); learned = true; }
            endsAt.put(id, now + ms);
            present.put(id, true);
        }
        // a bar that is no longer shown means the cooldown is over
        endsAt.keySet().removeIf(id -> !present.containsKey(id));
        return learned;
    }

    public synchronized List<AbilityLine> lines() {
        long now = clock.epochMillis();
        List<AbilityLine> out = new ArrayList<>();
        for (var e : data.known.entrySet()) {
            Long end = endsAt.get(e.getKey());
            out.add(new AbilityLine(e.getKey(), e.getValue(), end == null ? 0 : Math.max(0, end - now)));
        }
        return out;
    }

    public synchronized void reset() { data.known.clear(); endsAt.clear(); }
}
