package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Ordered-waypoint mining test helper for an authorised test world/server. */
final class MiningTestController {
    private final Consumer<String> say;
    private final List<Vec3> waypoints = new ArrayList<>();
    private boolean enabled;
    private boolean mDown;
    private int target;
    private long window;
    private double speed = 0.28;

    MiningTestController(Consumer<String> say) { this.say = say; }

    void addWaypoint(Minecraft mc) {
        if (mc.player == null) return;
        Vec3 p = mc.player.position();
        waypoints.add(new Vec3(Math.floor(p.x) + 0.5, Math.floor(p.y) + 0.5, Math.floor(p.z) + 0.5));
        say.accept("§a[Mining Test] Waypoint " + waypoints.size() + " added at " +
                (int)p.x + ", " + (int)p.y + ", " + (int)p.z + "§r");
    }

    void clearWaypoints() {
        stop(Minecraft.getInstance(), false);
        waypoints.clear();
        target = 0;
        say.accept("§e[Mining Test] Waypoints cleared§r");
    }

    int waypointCount() { return waypoints.size(); }

    void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            stop(mc, false);
            mDown = false;
            return;
        }
        long handle = windowHandle(mc);
        if (handle != 0 && !menuOpen(mc)) {
            boolean down = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_M) == GLFW.GLFW_PRESS;
            if (down && !mDown) toggle(mc);
            mDown = down;
        } else mDown = false;

        if (!enabled) return;
        if (menuOpen(mc)) { stop(mc, true); return; }
        if (waypoints.isEmpty()) { stop(mc, false); say.accept("§c[Mining Test] Add waypoints in TechMines settings first.§r"); return; }

        Vec3 here = mc.player.position();
        Vec3 goal = waypoints.get(target);
        Vec3 offset = goal.subtract(here);
        if (offset.length() < 1.15) {
            target = (target + 1) % waypoints.size();
            goal = waypoints.get(target);
            offset = goal.subtract(here);
        }
        if (offset.lengthSqr() > 1.0e-6) {
            Vec3 velocity = offset.normalize().scale(speed);
            mc.player.setDeltaMovement(velocity);
            // 26.2 mappings no longer expose hasImpulse as a source field; set it reflectively when present.
            Reflect.setField(mc.player, "hasImpulse", true);
            Reflect.setField(mc.player, "impulse", true);
        }
        setAttack(mc, true);
    }

    private void toggle(Minecraft mc) {
        if (enabled) { stop(mc, true); return; }
        if (waypoints.isEmpty()) {
            say.accept("§c[Mining Test] Add at least one waypoint in TechMines settings first.§r");
            return;
        }
        enabled = true;
        target = 0;
        say.accept("§a[Mining Test] ON§r — following " + waypoints.size() + " waypoints in order; press M to stop.");
    }

    private void stop(Minecraft mc, boolean announce) {
        boolean was = enabled;
        enabled = false;
        setAttack(mc, false);
        if (was && announce) say.accept("§e[Mining Test] OFF§r");
    }

    private void setAttack(Minecraft mc, boolean down) {
        Object options = Reflect.field(mc, "options");
        Object key = Reflect.field(options, "keyAttack");
        if (key == null) return;
        if (Reflect.method(key.getClass(), "setDown", 1) != null) Reflect.tryCall(key, "setDown", down);
        else Reflect.tryCall(key, "set", down);
    }

    private boolean menuOpen(Minecraft mc) {
        Object screen = Reflect.tryCall(mc, "screen");
        if (screen != null) return true;
        if (Reflect.hasField(mc, "screen")) return Reflect.field(mc, "screen") != null;
        Object mouse = Reflect.field(mc, "mouseHandler");
        Object grabbed = Reflect.tryCall(mouse, "isMouseGrabbed");
        return grabbed instanceof Boolean b && !b;
    }

    private long windowHandle(Minecraft mc) {
        if (window != 0) return window;
        Object win = Reflect.tryCall(mc, "getWindow");
        if (win == null) return 0;
        for (String n : new String[]{"handle", "getWindow", "window"}) {
            Object value = Reflect.tryCall(win, n);
            if (value instanceof Long l && l != 0) { window = l; return window; }
        }
        return 0;
    }
}
