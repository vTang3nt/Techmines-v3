package dev.techmines.core;

import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * User-editable detection rules (detection.json). Add a new announcement wording by appending a regex to
 * dropPatterns (it must contain the named groups "player" and "item"), or a new capsule by adding an entry to capsuleTypes.
 */
public class DetectionConfig {
    public static final int CURRENT_VERSION = 2;
    /** 0 when loaded from an old file that predates versioning; defaults() stamps the current version. */
    public int version = 0;

    public List<String> dropPatterns = new ArrayList<>(List.of(
            "^[^\\p{L}\\p{N}\\s]{0,4}\\s*(?:[A-Za-z]+\\s+){0,3}RARE DROP!?\\s*(?<player>\\w{1,16})\\s+has\\s+(?:looted|found|obtained|received|won|earned|dropped)\\s+(?<item>.+)$",
            "^(?<player>\\w{1,16})\\s+has\\s+(?:looted|found|obtained|received|won|earned)\\s+(?<item>.+)$"));

    public Map<String, List<String>> capsuleTypes = new LinkedHashMap<>();
    public Map<String, String> capsuleNames = new LinkedHashMap<>();
    public boolean requireCapsuleWord = true;
    public String moduleItemPattern = "\\bmodules?\\b";
    public String moduleExcludePattern = "\\b(bags?|bought|sold|buy|buying|sell|selling|trade|trading|traded|purchased|offer|offering)\\b";
    /** How long after a successful completion a drop message is still attributed to that run. */
    public int dropWindowSeconds = 60;

    transient List<Pattern> dropCompiled = new ArrayList<>();
    transient Map<String, List<Pattern>> typeCompiled = new LinkedHashMap<>();
    transient Pattern moduleItem;
    transient Pattern moduleExclude;

    public DetectionConfig() {
        type("haunted", "Haunted Capsule", "\\bhaunted\\b");
        type("cyber", "Cyber Capsule", "\\bcyber\\b");
        type("credit", "Credit Capsule", "\\bcredits?\\b");
        type("5star", "5-Star Capsule", "\\b5\\s*-?\\s*stars?\\b");
        type("6star", "6-Star Capsule", "\\b6\\s*-?\\s*stars?\\b");
        type("evolution", "Evolution Capsule", "\\bevolution\\b");
        type("galaxy", "Galaxy Capsule", "\\bgalaxy\\b");
    }

    private void type(String id, String name, String regex) {
        capsuleTypes.put(id, new ArrayList<>(List.of(regex)));
        capsuleNames.put(id, name);
    }

    public static DetectionConfig defaults() {
        DetectionConfig c = new DetectionConfig();
        c.version = CURRENT_VERSION;
        return c;
    }


    /** Adds a user-defined capsule using an exact, case-insensitive name match. */
    public String addCustomCapsule(String name) {
        String clean = TextUtil.collapse(name == null ? "" : name).trim();
        if (clean.isEmpty()) throw new IllegalArgumentException("Capsule name cannot be empty");
        String id = clean.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (id.isEmpty()) throw new IllegalArgumentException("Capsule name needs at least one letter or number");
        if (capsuleTypes.containsKey(id)) throw new IllegalArgumentException("That capsule is already registered: " + displayName(id));
        capsuleTypes.put(id, new ArrayList<>(List.of("(?<![\\p{L}\\p{N}])" + Pattern.quote(clean) + "(?![\\p{L}\\p{N}])")));
        capsuleNames.put(id, clean);
        return id;
    }

    public boolean removeCustomCapsule(String id) {
        if (id == null || !capsuleTypes.containsKey(id)) return false;
        // Built-in capsule definitions are retained; custom IDs are marked by their exact-name pattern.
        if (List.of("haunted", "cyber", "credit", "5star", "6star", "evolution", "galaxy").contains(id)) return false;
        capsuleTypes.remove(id);
        capsuleNames.remove(id);
        typeCompiled.remove(id);
        return true;
    }

    public String displayName(String id) {
        if (!capsuleNames.containsKey(id) && id.matches("\\d+star")) return id.replace("star", "") + "-Star Capsule";
        return capsuleNames.getOrDefault(id, TextUtil.title(id) + " Capsule");
    }

    public void compile(Consumer<String> log) {
        int f = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        dropCompiled = new ArrayList<>();
        for (String p : dropPatterns) {
            try { dropCompiled.add(Pattern.compile(p, f)); }
            catch (Exception e) { log.accept("Bad drop pattern skipped: " + p + " (" + e.getMessage() + ")"); }
        }
        typeCompiled = new LinkedHashMap<>();
        for (var e : capsuleTypes.entrySet()) {
            List<Pattern> list = new ArrayList<>();
            for (String p : e.getValue()) {
                try { list.add(Pattern.compile(p, f)); }
                catch (Exception ex) { log.accept("Bad capsule pattern skipped for " + e.getKey() + ": " + p); }
            }
            typeCompiled.put(e.getKey(), list);
        }
        try { moduleItem = Pattern.compile(moduleItemPattern, f); } catch (Exception e) { moduleItem = Pattern.compile("\\bmodules?\\b", f); }
        try { moduleExclude = Pattern.compile(moduleExcludePattern, f); } catch (Exception e) { moduleExclude = Pattern.compile("\\bbags?\\b", f); }
    }
}
