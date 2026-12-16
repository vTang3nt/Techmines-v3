package dev.techmines.mod;

import dev.techmines.core.AutoFishLogic;
import dev.techmines.core.Settings;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import org.lwjgl.glfw.GLFW;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Game-side Auto Fish. Reads the world (your bobber, text near it), asks AutoFishLogic what to do, and performs
 * ordinary right-clicks. It never touches your inventory and never drops anything.
 * OFF at every start. Test mode (default) only reports what it sees and never clicks.
 */
final class FishingController {
    private final Consumer<String> say;
    private final Path debugFile = FabricLoader.getInstance().getConfigDir().resolve("techmines").resolve("fishing_debug.log");
    private AutoFishLogic logic;
    private boolean enabled;
    private boolean testMode = true;
    private boolean modeInitialised;
    private Object lastLevel;
    private boolean gDown, hDown;
    private long window;
    private long lastScanLog;
    private String lastDescription = "";
    private int debugLines;
    private boolean warnedClick, warnedScan;
    private int catches;
    private long sessionStartMs;
    private boolean reqToggle;
    private int reqMode; // 1 = test, 2 = live
    private String patternSource = "";
    private Pattern pattern;

    FishingController(Consumer<String> say) { this.say = say; }

    boolean isEnabled() { return enabled; }

    dev.techmines.core.HudModel.FishingInfo info() {
        return new dev.techmines.core.HudModel.FishingInfo(enabled, testMode, catches, enabled ? System.currentTimeMillis() - sessionStartMs : 0);
    }

    /** Used by /tm fish ... : the request is applied on the next game tick, exactly like pressing the key. */
    void requestToggle() { reqToggle = true; }
    void requestMode(boolean live) { reqMode = live ? 2 : 1; }

    void tick(Minecraft mc, Settings s) {
        if (!modeInitialised) { testMode = s.autoFishTestMode; modeInitialised = true; }
        Object player = mc.player;
        Object level = mc.level;
        if (player == null || level == null) {
            if (enabled) stop(null);
            lastLevel = null;
            return;
        }
        if (lastLevel != null && lastLevel != level && enabled) stop("the world/dimension changed");
        lastLevel = level;

        pollKeys(mc, s, player);
        if (reqToggle) { reqToggle = false; toggle(s, player); }
        if (reqMode != 0) { setMode(reqMode == 2); reqMode = 0; }
        if (!enabled) return;

        if (s.autoFishRequireRod && !holdingRod(player)) { stop("you are not holding a fishing rod"); return; }

        Object hook = Reflect.field(player, "fishing");
        boolean canAct = !menuOpen(mc);
        boolean prompt = hook instanceof Entity h && scan(mc, level, h, s);
        long now = System.nanoTime();
        AutoFishLogic.Action a = logic.tick(now, new AutoFishLogic.Inputs(canAct, hook != null, prompt));

        if (logic.consumeBiteEvent() && testMode) {
            catches++;
            say.accept("\u00A7e[Auto Fish]\u00A7r BITE seen \u2014 test mode, would click in " + logic.lastDelayMs() + " ms");
        }
        if (a == AutoFishLogic.Action.NONE || testMode) return;
        if (a == AutoFishLogic.Action.REEL) catches++;
        if (!click(mc, player)) {
            if (!warnedClick) { warnedClick = true; say.accept("\u00A7c[Auto Fish] could not send a right-click (game API changed). Turned off."); }
            stop(null);
        }
    }

    // ------------------------------------------------------------------ keys / state

    private void pollKeys(Minecraft mc, Settings s, Object player) {
        if (menuOpen(mc)) return;
        long w = windowHandle(mc);
        if (w == 0) return;
        boolean g = GLFW.glfwGetKey(w, s.autoFishKey) == GLFW.GLFW_PRESS;
        if (g && !gDown) toggle(s, player);
        gDown = g;
        boolean h = GLFW.glfwGetKey(w, s.autoFishTestKey) == GLFW.GLFW_PRESS;
        if (h && !hDown) setMode(testMode);
        hDown = h;
    }

    private void setMode(boolean live) {
        testMode = !live;
        say.accept("\u00A7e[Auto Fish]\u00A7r " + (testMode ? "TEST MODE on (watch only, no clicks)" : "\u00A7cLIVE\u00A7r \u2014 it will click for you"));
    }

    private void toggle(Settings s, Object player) {
        if (enabled) { stop("you turned it off"); return; }
        logic = new AutoFishLogic(s, new Random());
        enabled = true;
        catches = 0;
        sessionStartMs = System.currentTimeMillis();
        warnedClick = false;
        logic.setEnabled(true, System.nanoTime(), Reflect.field(player, "fishing") != null);
        say.accept("\u00A7a[Auto Fish] ON\u00A7r" + (testMode ? " \u2014 TEST MODE (watching only). Press the test key to go live." : " \u2014 \u00A7cLIVE"));
    }

    private void stop(String reason) {
        boolean was = enabled;
        enabled = false;
        if (logic != null) logic.setEnabled(false, System.nanoTime(), false);
        if (was && reason != null) say.accept("\u00A7e[Auto Fish] OFF\u00A7r \u2014 " + reason);
    }

    /** True while any menu/inventory/chat screen is open. Written to survive Minecraft renaming its screen accessor. */
    private boolean menuOpen(Minecraft mc) {
        Object[] owners = {mc, mc.gui};
        for (Object owner : owners) {
            if (owner == null) continue;
            for (String n : new String[]{"screen", "getScreen"}) {
                if (Reflect.method(owner.getClass(), n, 0) != null) return Reflect.tryCall(owner, n) != null;
            }
            if (Reflect.hasField(owner, "screen")) return Reflect.field(owner, "screen") != null;
        }
        // Fallback: the game only holds the mouse when no screen is open.
        Object mh = Reflect.field(mc, "mouseHandler");
        Object grabbed = Reflect.tryCall(mh, "isMouseGrabbed");
        return grabbed instanceof Boolean b && !b;
    }

    private long windowHandle(Minecraft mc) {
        if (window != 0) return window;
        Object win = Reflect.tryCall(mc, "getWindow");
        if (win == null) return 0;
        for (String n : new String[]{"handle", "getWindow", "window"}) {
            Object r = Reflect.tryCall(win, n);
            if (r instanceof Long l && l != 0) { window = l; break; }
        }
        return window;
    }

    private boolean holdingRod(Object player) {
        try {
            Object stack = Reflect.call(player, "getMainHandItem");
            Object item = Reflect.call(stack, "getItem");
            return String.valueOf(Reflect.call(item, "getDescriptionId")).contains("fishing_rod");
        } catch (Throwable t) {
            return true; // cannot check on this version: do not block
        }
    }

    // ------------------------------------------------------------------ world reading

    private boolean scan(Minecraft mc, Object level, Entity hook, Settings s) {
        if (!s.fishPromptPattern.equals(patternSource)) {
            patternSource = s.fishPromptPattern;
            try { pattern = Pattern.compile(patternSource, Pattern.CASE_INSENSITIVE); }
            catch (Exception e) { pattern = Pattern.compile("\\bbite\\b", Pattern.CASE_INSENSITIVE); }
        }
        Object entities = Reflect.tryCall(level, "entitiesForRendering");
        if (!(entities instanceof Iterable<?> iterable)) {
            if (!warnedScan) { warnedScan = true; say.accept("\u00A7c[Auto Fish] cannot list nearby entities on this version."); }
            return false;
        }
        double r2 = s.fishPromptRadius * s.fishPromptRadius;
        boolean found = false;
        List<String> nearby = new ArrayList<>();
        for (Object o : iterable) {
            if (!(o instanceof Entity e) || e == hook || o == mc.player) continue;
            double d2 = hook.distanceToSqr(e);
            if (d2 > 36.0) continue;
            List<String> texts = textsOf(e);
            if (s.fishingDebug) nearby.add(e.getClass().getSimpleName() + " d=" + Math.round(Math.sqrt(d2) * 10) / 10.0 + " " + texts);
            if (d2 <= r2) for (String t : texts) if (pattern.matcher(t).find()) found = true;
        }
        if (s.fishingDebug) debug(nearby, found);
        return found;
    }

    private static List<String> textsOf(Entity e) {
        List<String> out = new ArrayList<>();
        try {
            Component cn = e.getCustomName();
            if (cn != null) out.add(cn.getString());
            Component n = e.getName();
            if (n != null) out.add(n.getString());
            Object values = Reflect.tryCall(e.getEntityData(), "getNonDefaultValues");
            if (values instanceof Iterable<?> it) {
                for (Object dv : it) {
                    Object v = Reflect.tryCall(dv, "value");
                    if (v instanceof Component c) out.add(c.getString());
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private void debug(List<String> nearby, boolean found) {
        long now = System.currentTimeMillis();
        String desc = (found ? "PROMPT " : "") + String.join(" | ", nearby);
        if (desc.equals(lastDescription) || now - lastScanLog < 400 || debugLines > 600) return;
        lastScanLog = now;
        lastDescription = desc;
        debugLines++;
        try {
            Files.createDirectories(debugFile.getParent());
            Files.writeString(debugFile, java.time.Instant.ofEpochMilli(now) + " " + desc + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ clicking

    /** A normal right-click with the main hand, exactly like pressing the use button. */
    private boolean click(Minecraft mc, Object player) {
        try {
            Object gm = Reflect.field(mc, "gameMode");
            if (gm == null) return false;
            for (var m : gm.getClass().getMethods()) {
                if (m.getName().equals("useItem") && m.getParameterCount() == 2 && m.getParameterTypes()[1] == InteractionHand.class) {
                    m.invoke(gm, player, InteractionHand.MAIN_HAND);
                    Reflect.tryCall(player, "swing", InteractionHand.MAIN_HAND);
                    return true;
                }
            }
        } catch (Throwable t) {
            TechMinesMod.LOGGER.warn("Auto Fish click failed: {}", t.toString());
        }
        return false;
    }
}
