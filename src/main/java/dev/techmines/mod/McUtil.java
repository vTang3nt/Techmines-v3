package dev.techmines.mod;

import net.minecraft.client.Minecraft;

/** Small helpers for reading game state without depending on names that change between versions. */
final class McUtil {
    private static long window;
    private McUtil() {}

    /** True while any menu/inventory/chat screen is open. */
    static boolean menuOpen(Minecraft mc) {
        Object[] owners = {mc, mc.gui};
        for (Object owner : owners) {
            if (owner == null) continue;
            for (String n : new String[]{"screen", "getScreen"}) {
                if (Reflect.method(owner.getClass(), n, 0) != null) return Reflect.tryCall(owner, n) != null;
            }
            if (Reflect.hasField(owner, "screen")) return Reflect.field(owner, "screen") != null;
        }
        Object mh = Reflect.field(mc, "mouseHandler");
        Object grabbed = Reflect.tryCall(mh, "isMouseGrabbed");
        return grabbed instanceof Boolean b && !b;
    }

    static long windowHandle(Minecraft mc) {
        if (window != 0) return window;
        Object win = Reflect.tryCall(mc, "getWindow");
        if (win == null) return 0;
        for (String n : new String[]{"handle", "getWindow", "window"}) {
            Object r = Reflect.tryCall(win, n);
            if (r instanceof Long l && l != 0) { window = l; break; }
        }
        return window;
    }

    /** GUI-scaled screen size {width, height}, or a safe default. */
    static int[] guiSize(Minecraft mc) {
        Object win = Reflect.tryCall(mc, "getWindow");
        Object w = null, h = null;
        for (String n : new String[]{"getGuiScaledWidth", "guiScaledWidth"}) { w = Reflect.tryCall(win, n); if (w != null) break; }
        for (String n : new String[]{"getGuiScaledHeight", "guiScaledHeight"}) { h = Reflect.tryCall(win, n); if (h != null) break; }
        return new int[]{w instanceof Integer i ? i : 427, h instanceof Integer j ? j : 240};
    }

    /** True when F1 (hide GUI) is active. */
    static boolean guiHidden(Minecraft mc) {
        Object opts = Reflect.field(mc, "options");
        Object hide = opts == null ? null : Reflect.field(opts, "hideGui");
        return hide instanceof Boolean b && b;
    }
}
