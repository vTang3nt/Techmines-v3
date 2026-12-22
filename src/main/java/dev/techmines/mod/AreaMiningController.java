package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Properties;
import java.util.function.Consumer;

/** Bounded flight route. Mines the selected area from the bottom up. */
final class AreaMiningController {
    private final Consumer<String> say;
    private final Path file;
    private BlockPos first, second;
    private boolean enabled, bDown, vDown, mDown, originalNoGravity;
    private long window;
    private int minX, maxX, minY, maxY, minZ, maxZ;
    private BlockPos target;
    private Vec3 velocity = Vec3.ZERO, expected;
    private double pace = 1.0;
    private int pause;
    private final Set<BlockPos> dead = new HashSet<>();          // would not break
    private final Map<BlockPos, Integer> broken = new HashMap<>(); // catches blocks that reappear
    private final Set<Block> wanted = new HashSet<>();           // empty means mine everything
    private boolean kDown;
    private final Set<BlockPos> skipped = new HashSet<>();
    private int ticksOnTarget, idleTicks;
    private Vec3 restPos, lastSpot;
    private int stuckTicks, lastCount, missTicks, layer = -1, layerStart;
    private final Map<Integer, Integer> finished = new HashMap<>();
    private float restYaw, restPitch;
    private boolean nDown, resting;
    private static final float TURN = 18f;
    private static final int BAND = 4; // blocks cleared from each standing level
    private static final double SPEED = 0.28;
    private static final double REACH = 4.5;

    AreaMiningController(Consumer<String> say, Path configDir) {
        this.say = say;
        file = configDir.resolve("techmines").resolve("mining-area.properties");
        load();
    }

    void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) { enabled = false; bDown=vDown=mDown=false; return; }
        long h = windowHandle(mc);
        if (h != 0 && !menuOpen(mc)) {
            boolean b = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_B) == GLFW.GLFW_PRESS;
            boolean v = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_V) == GLFW.GLFW_PRESS;
            boolean m = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_M) == GLFW.GLFW_PRESS;
            if (b && !bDown) setCorner(true, mc);
            if (v && !vDown) setCorner(false, mc);
            if (m && !mDown) toggle(mc);
            bDown=b; vDown=v; mDown=m;
            boolean n = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_N) == GLFW.GLFW_PRESS;
            if (n && !nDown) {
                restPos = mc.player.position(); restYaw = mc.player.getYRot(); restPitch = mc.player.getXRot();
                say.accept("§a[Flight Route] Automine spot saved.§r");
            }
            nDown=n;
            boolean k = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_U) == GLFW.GLFW_PRESS;
            if (k && !kDown && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                Block type = mc.level.getBlockState(hit.getBlockPos()).getBlock();
                boolean added = wanted.add(type);
                if (!added) wanted.remove(type);
                say.accept("§a[Flight Route] " + (added ? "Now mining " : "Removed ") + type.getName().getString()
                        + (wanted.isEmpty() ? " (mining everything)" : "") + "§r");
            }
            kDown=k;
        } else { bDown=vDown=mDown=false; }
        if (!enabled) return;
        if (menuOpen(mc)) { mc.options.keyAttack.setDown(false); expected = null; return; }

        // Resting at the automine spot: check once a second for the mine refilling.
        if (resting) {
            if (++idleTicks % 20 != 0 || findTarget(mc) == null) { rest(mc); return; }
            resting = false; layer = -1; target = null; skipped.clear(); dead.clear(); broken.clear();
        }

        if (target == null || !needsMining(mc, target)) {
            // A block that keeps coming back is protected: leave it alone.
            if (target != null && broken.merge(target, 1, Integer::sum) >= 3) dead.add(target);
            target = findTarget(mc); ticksOnTarget = 0;
        }
        if (target == null) {
            if (restPos == null) stop(mc, "Area cleared.");
            else { resting = true; idleTicks = 0; rest(mc); }
            return;
        }
        // If the mine refills around you, dig out your head and feet first.
        BlockPos body = mc.player.blockPosition();
        BlockPos stuck = needsMining(mc, body.above()) ? body.above() : needsMining(mc, body) ? body : null;
        if (stuck != null && inArea(stuck) && selected(mc, stuck) && !stuck.equals(target)) { target = stuck; ticksOnTarget = 0; }
        // Give up on a block that takes over 10 seconds.
        if (++ticksOnTarget > 100) { skipped.add(target); dead.add(target); target = null; mc.options.keyAttack.setDown(false); return; }

        // Glide toward the target and hold position once it is comfortably in reach.
        Vec3 pos = mc.player.position();
        // Lag back: we ended up well away from where we aimed. Wait a second, then go slower.
        if (expected != null && Math.hypot(pos.x-expected.x, pos.z-expected.z) > 0.6) {
            pause = 20; pace = Math.max(0.5, pace*0.8);
        }
        if (pause > 0) {
            pause--; velocity = Vec3.ZERO; expected = null;
            mc.player.setDeltaMovement(Vec3.ZERO);
            mc.options.keyAttack.setDown(false);
            return;
        }
        pace = Math.min(1.0, pace + 0.002);
        double dx = target.getX()+0.5-pos.x, dz = target.getZ()+0.5-pos.z;
        double flat = Math.hypot(dx, dz);
        // Not hitting anything for a second: stop holding back and move right in.
        missTicks = lookingInside(mc) ? 0 : missTicks+1;
        boolean closeIn = missTicks > 20;
        // Debug: if it hasn't hit anything for 3 seconds, say what it's trying to do.
        if (missTicks > 0 && missTicks % 60 == 0) {
            BlockPos inWay = blockedBy(mc, pos.add(velocity));
            say.accept("§7[Debug] you " + mc.player.blockPosition().toShortString()
                    + " | target " + target.toShortString()
                    + " " + mc.level.getBlockState(target).getBlock().getName().getString()
                    + " | in way " + (inWay == null ? "nothing" : inWay.toShortString())
                    + " | speed " + Math.round(pace*100) + "%§r");
        }
        double move = Math.max(0, flat - (closeIn ? 1.0 : 2.0)); // never right underneath
        double dy = (closeIn ? Math.max(minY, target.getY()-1) : minY + BAND*layer) - pos.y;
        // Outside the area (or above it): come back over the top before descending.
        boolean outside = pos.x < minX || pos.x > maxX+1 || pos.z < minZ || pos.z > maxZ+1;
        if (outside) { move = flat; dy = Math.max(0, dy); }
        Vec3 want = new Vec3(flat > 0 ? dx/flat*move : 0, dy, flat > 0 ? dz/flat*move : 0); // no early slowdown: sprint until in reach
        if (want.length() > SPEED*pace) want = want.normalize().scale(SPEED*pace);
        velocity = velocity.add(want.subtract(velocity).scale(0.4)); // ease in and out
        Vec3 next = pos.add(velocity);
        // Never fly into a block: mine it first.
        // If the way is blocked: mine it when it's in the area, otherwise slide or rise around it.
        BlockPos blocker = blockedBy(mc, next);
        if (blocker != null && inArea(blocker) && selected(mc, blocker)) {
            skipped.remove(blocker);
            velocity = Vec3.ZERO; next = pos;
            if (!blocker.equals(target)) { target = blocker; ticksOnTarget = 0; }
        } else if (blocker != null) {
            Vec3[] ways = { new Vec3(velocity.x, 0, 0), new Vec3(0, 0, velocity.z), new Vec3(0, SPEED*pace, 0) };
            velocity = Vec3.ZERO;
            for (Vec3 way : ways)
                if (way.lengthSqr() > 1.0e-4 && blockedBy(mc, pos.add(way)) == null) { velocity = way; break; }
            next = pos.add(velocity);
        }

        // Move by velocity so the game interpolates between ticks (setPos looked like micro steps).
        if (layer == 0 && pos.y - minY < 0.6) {
            mc.player.getAbilities().flying = false;
            mc.player.setNoGravity(originalNoGravity);
            mc.player.setDeltaMovement(velocity.x, mc.player.getDeltaMovement().y, velocity.z);
            expected = new Vec3(next.x, pos.y, next.z);
        } else {
            mc.player.setNoGravity(true);
            mc.player.setDeltaMovement(velocity);
            expected = next;
        }

        // Every 2 seconds: if nothing was mined and we haven't moved, search for a different block.
        if (++stuckTicks >= 40) {
            int left = count(mc, layer);
            if (left < lastCount) skipped.clear(); // progress, so earlier misses are worth retrying
            else if (lastSpot != null && mc.player.position().distanceTo(lastSpot) < 0.5) {
                skipped.add(target); target = null; velocity = Vec3.ZERO;
            }
            lastCount = left; lastSpot = mc.player.position(); stuckTicks = 0;
            if (target == null) return;
        }

        Vec3 to = Vec3.atCenterOf(target).subtract(mc.player.getEyePosition());
        turnTowards(mc, yawTo(to), (float)-Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z))));
        mc.options.keyAttack.setDown(lookingInside(mc));
    }

    private float yawTo(Vec3 v) { return (float)Math.toDegrees(Math.atan2(-v.x, v.z)); }

    // Turns a fraction of the way each tick, with a cap, so the camera never snaps.
    private void turnTowards(Minecraft mc, float yaw, float pitch) {
        float dYaw = Mth.wrapDegrees(yaw - mc.player.getYRot());
        float dPitch = pitch - mc.player.getXRot();
        // Remember the old angle so the camera blends between ticks instead of jumping.
        mc.player.yRotO = mc.player.getYRot();
        mc.player.xRotO = mc.player.getXRot();
        mc.player.setYRot(mc.player.getYRot() + Mth.clamp(dYaw*0.4f, -TURN, TURN));
        mc.player.setXRot(Mth.clamp(mc.player.getXRot() + Mth.clamp(dPitch*0.4f, -TURN, TURN), -70f, 90f));
    }

    private boolean lookingInside(Minecraft mc) {
        boolean insideArea = false;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos a = hit.getBlockPos();
            insideArea = a.getX() >= minX && a.getX() <= maxX && a.getY() >= minY && a.getY() <= maxY
                    && a.getZ() >= minZ && a.getZ() <= maxZ;
        }
        // With a U filter on, only swing at chosen types (or whatever is blocking the current target).
        return insideArea && (wanted.isEmpty() || ((BlockHitResult)mc.hitResult).getBlockPos().equals(target)
                || selected(mc, ((BlockHitResult)mc.hitResult).getBlockPos()));
    }

    private void rest(Minecraft mc) {
        Vec3 delta = restPos.subtract(mc.player.position());
        boolean there = delta.length() <= 0.15;
        mc.player.setNoGravity(there ? originalNoGravity : true);
        mc.player.setDeltaMovement(there ? Vec3.ZERO
                : delta.normalize().scale(Math.min(SPEED*pace, delta.length())));
        expected = null;
        velocity = Vec3.ZERO;
        if (there) turnTowards(mc, restYaw, restPitch);
        mc.options.keyAttack.setDown(there);
    }

    private boolean inArea(BlockPos a) {
        return a.getX() >= minX && a.getX() <= maxX && a.getY() >= minY && a.getY() <= maxY
                && a.getZ() >= minZ && a.getZ() <= maxZ;
    }

    private boolean solid(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock);
    }

    // First block the player's body would overlap at that position.
    private BlockPos blockedBy(Minecraft mc, Vec3 at) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(at.x-0.3, at.y+0.01, at.z-0.3),
                BlockPos.containing(at.x+0.3, at.y+1.79, at.z+0.3)))
            if (solid(mc, q)) return q.immutable();
        return null;
    }

    // A block the U filter allows.
    private boolean selected(Minecraft mc, BlockPos p) {
        return needsMining(mc, p) && (wanted.isEmpty() || wanted.contains(mc.level.getBlockState(p).getBlock()));
    }

    private boolean needsMining(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock)
                && state.getDestroySpeed(mc.level, p) >= 0 && !skipped.contains(p) && !dead.contains(p);
    }

    private int layers() { return (maxY-minY)/BAND + 1; }

    // Stay on one layer until 90% of its blocks are gone, then take the closest layer with blocks.
    private BlockPos findTarget(Minecraft mc) {
        if (layer >= 0) {
            int left = count(mc, layer);
            layerStart = Math.max(layerStart, left);
            if (left > layerStart / 10) return pick(mc);
            finished.put(layer, left);
        }
        layer = -1;
        double closest = Double.MAX_VALUE;
        for (int l = 0; l < layers(); l++) {
            int left = count(mc, l);
            double d = Math.abs(minY + BAND*l - mc.player.getY());
            // A finished layer only counts again once it has more blocks than we left there.
            if (left > finished.getOrDefault(l, 0) && d < closest) { layer = l; layerStart = left; closest = d; }
        }
        return layer < 0 ? null : pick(mc);
    }

    private int count(Minecraft mc, int l) {
        int y = minY + BAND*l, n = 0;
        for (BlockPos p : BlockPos.betweenClosed(minX, y, minZ, maxX, Math.min(y+BAND-1, maxY), maxZ))
            if (selected(mc, p)) n++;
        return n;
    }

    private BlockPos pick(Minecraft mc) {
        int y = minY + BAND*layer;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(minX, y, minZ, maxX, Math.min(y+BAND-1, maxY), maxZ)) {
            Vec3 to = Vec3.atCenterOf(p).subtract(mc.player.getEyePosition());
            double turn = Math.abs(Mth.wrapDegrees(yawTo(to) - mc.player.getYRot()));
            double d = to.length() + turn / 45.0;
            if (d < bestDist && selected(mc, p)) { best = p.immutable(); bestDist = d; }
        }
        return best;
    }

    private void setCorner(boolean a, Minecraft mc) {
        BlockPos p=mc.player.blockPosition().immutable();
        if (a) first=p; else second=p;
        if (enabled) stop(mc, "Area changed.");
        save();
        say.accept("§a[Flight Route] "+(a?"First":"Second")+" corner: "+p.toShortString()+"§r");
        if(first!=null && second!=null) say.accept("§7[Flight Route] Bounds saved. Press M to start flight.§r");
    }

    private void toggle(Minecraft mc) {
        if(enabled){stop(mc,"Flight route stopped.");return;}
        if(first==null || second==null){say.accept("§c[Flight Route] Set corners first: B then V.§r");return;}
        minX=Math.min(first.getX(),second.getX()); maxX=Math.max(first.getX(),second.getX());
        minY=Math.min(first.getY(),second.getY()); maxY=Math.max(first.getY(),second.getY());
        minZ=Math.min(first.getZ(),second.getZ()); maxZ=Math.max(first.getZ(),second.getZ());
        long volume=(long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1);
        if(volume>32768L){say.accept("§c[Flight Route] Area too large (maximum 32,768 blocks).§r");return;}
        target=null; resting=false; lastSpot=null; stuckTicks=0; lastCount=0; missTicks=0; layer=-1; finished.clear(); skipped.clear(); velocity=Vec3.ZERO; dead.clear(); broken.clear(); expected=null; pace=1.0; pause=0;
        originalNoGravity=mc.player.isNoGravity(); enabled=true;
        say.accept("§a[Flight Route] Flight started. M to stop.§r");
    }

    private void stop(Minecraft mc, String message) {
        enabled=false; target=null;
        Minecraft.getInstance().options.keyAttack.setDown(false);
        if(mc.player!=null) mc.player.setNoGravity(originalNoGravity);
        say.accept("§e[Flight Route] "+message+"§r");
    }

    private boolean menuOpen(Minecraft mc) {
        Object s=Reflect.tryCall(mc,"screen");
        if(s!=null)return true;
        if(Reflect.hasField(mc,"screen"))return Reflect.field(mc,"screen")!=null;
        Object mouse=Reflect.field(mc,"mouseHandler"); Object grabbed=Reflect.tryCall(mouse,"isMouseGrabbed");
        return grabbed instanceof Boolean b && !b;
    }
    private long windowHandle(Minecraft mc) {
        if(window!=0)return window;
        Object win=Reflect.tryCall(mc,"getWindow");
        for(String n:new String[]{"handle","getWindow","window"}){Object v=Reflect.tryCall(win,n);if(v instanceof Long l&&l!=0){window=l;return l;}}
        return 0;
    }
    private void save(){
        try{Files.createDirectories(file.getParent());Properties p=new Properties();
            if(first!=null)p.setProperty("first",first.getX()+","+first.getY()+","+first.getZ());
            if(second!=null)p.setProperty("second",second.getX()+","+second.getY()+","+second.getZ());
            try(var out=Files.newOutputStream(file)){p.store(out,"TechMines flight route bounds");}
        }catch(IOException e){say.accept("§c[Flight Route] Could not save area.§r");}
    }
    private void load(){if(!Files.isRegularFile(file))return;try(var in=Files.newInputStream(file)){Properties p=new Properties();p.load(in);first=parse(p.getProperty("first"));second=parse(p.getProperty("second"));}catch(Exception e){say.accept("§c[Flight Route] Saved area could not be loaded.§r");}}
    private BlockPos parse(String s){if(s==null)return null;String[] a=s.split(",");if(a.length!=3)return null;return new BlockPos(Integer.parseInt(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]));}
}
