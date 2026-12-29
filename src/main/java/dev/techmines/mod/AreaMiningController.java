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

/** Mines the selected area, nearest clusters first. */
final class AreaMiningController {
    private static final double SPEED = 0.28;     // blocks per tick, about sprinting
    private static final double REACH = 4.5;
    private static final float TURN = 18f;        // most the camera turns in one tick
    private static final int GIVE_UP = 100;       // ticks without progress before trying elsewhere
    private static final int IGNORE_FOR = 600;    // a block we gave up on is retried after 30 seconds

    private final Consumer<String> say;
    private final Path file;
    private BlockPos first, second, target, aimed;
    private int minX, maxX, minY, maxY, minZ, maxZ;
    private boolean enabled, originalFlying, bDown, vDown, mDown, nDown, uDown;
    private long window;
    private int timerMinutes;   // 0 means no limit
    private boolean iDown;
    private int timerStart;
    private int ticks, noProgress, noHit, pause;
    private double pace = 1.0;
    private Vec3 velocity = Vec3.ZERO, expected, restPos;
    private float restYaw, restPitch;
    private final Map<BlockPos, Integer> ignored = new HashMap<>(); // block -> tick when it counts again
    private final Set<Block> wanted = new HashSet<>();              // empty means mine everything

    AreaMiningController(Consumer<String> say, Path configDir) {
        this.say = say;
        file = configDir.resolve("techmines").resolve("mining-area.properties");
        load();
    }

    void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) { enabled = false; bDown=vDown=mDown=nDown=uDown=iDown=false; return; }
        keys(mc);
        if (!enabled) return;
        if (menuOpen(mc)) { mc.options.keyAttack.setDown(false); expected = null; return; }
        ticks++;
        if (timerMinutes > 0 && ticks - timerStart >= timerMinutes * 60 * 20) { // 20 ticks a second
            if (restPos != null && restPos.subtract(mc.player.position()).length() > 0.15) { rest(mc); return; }
            if (restPos != null) { mc.player.setDeltaMovement(Vec3.ZERO); turnTowards(mc, restYaw, restPitch); }
            stop(mc, "Timer finished.");
            return;
        }

        Vec3 pos = mc.player.position();
        // Lag back: wait a second, then carry on a bit slower.
        if (expected != null && Math.hypot(pos.x-expected.x, pos.z-expected.z) > 0.6) { pause = 20; pace = Math.max(0.5, pace*0.8); }
        if (pause > 0) { pause--; idle(mc); return; }
        pace = Math.min(1.0, pace + 0.002);

        // Progress means the block we were hitting, or aiming for, is gone.
        if ((aimed != null && !solid(mc, aimed)) || (target != null && !solid(mc, target))) noProgress = 0;
        else noProgress++;
        if (target != null && noProgress > GIVE_UP) {
            ignored.put(target, ticks + IGNORE_FOR);
            target = null; noProgress = 0;
        }
        ignored.values().removeIf(until -> until <= ticks);

        // Keep one target until it is gone; only then choose again.
        if (target == null || !selected(mc, target)) { target = findTarget(mc); noHit = 0; }
        if (target == null) {
            if (!ignored.isEmpty()) { ignored.clear(); return; } // try everything once more before calling it empty
            if (restPos != null) rest(mc); else stop(mc, "Area cleared.");
            return;
        }
        move(mc, pos);
        look(mc);
    }

    // 0 turns it off. Changing it while running restarts the countdown.
    void setTimer(int minutes) {
        timerMinutes = minutes;
        timerStart = ticks;
        say.accept("§a[Flight Route] Timer: " + (minutes == 0 ? "off" : minutes + " minutes") + "§r");
    }

    // Countdown text for the HUD, or null when there's nothing to show.
    String timerText() {
        if (!enabled || timerMinutes == 0) return null;
        int seconds = Math.max(0, timerMinutes * 60 - (ticks - timerStart) / 20);
        return String.format("Mining timer %d:%02d", seconds / 60, seconds % 60);
    }

    private void idle(Minecraft mc) {
        velocity = Vec3.ZERO; expected = null; aimed = null;
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.options.keyAttack.setDown(false);
    }

    private void move(Minecraft mc, Vec3 pos) {
        double dx = target.getX()+0.5-pos.x, dz = target.getZ()+0.5-pos.z;
        double flat = Math.hypot(dx, dz);
        boolean closeIn = noHit > 20;               // can't hit it from here, so get closer
        double gap = Math.max(0, flat - (closeIn ? 0.8 : 1.8));
        boolean level = !closeIn && target.getY() >= pos.y-1 && target.getY() <= pos.y+3;
        double dy = level ? 0 : Math.max(minY, target.getY()-1) - pos.y;
        if (pos.x < minX || pos.x > maxX+1 || pos.z < minZ || pos.z > maxZ+1) { gap = flat; dy = Math.max(0, dy); }

        Vec3 want = new Vec3(flat > 0 ? dx/flat*gap : 0, dy, flat > 0 ? dz/flat*gap : 0);
        if (want.length() > SPEED*pace) want = want.normalize().scale(SPEED*pace);
        velocity = velocity.add(want.subtract(velocity).scale(0.4));

        BlockPos blocker = blockedBy(mc, pos.add(velocity));
        if (blocker != null) {
            if (inArea(blocker) && selected(mc, blocker)) { target = blocker; velocity = Vec3.ZERO; }
            else { // go round or over whatever we shouldn't mine
                double step = SPEED*pace;
                Vec3[] ways = { new Vec3(velocity.x, 0, 0), new Vec3(0, 0, velocity.z), new Vec3(0, step, 0),
                        new Vec3(-velocity.z, 0, velocity.x), new Vec3(velocity.z, 0, -velocity.x) };
                velocity = Vec3.ZERO;
                for (Vec3 way : ways)
                    if (way.lengthSqr() > 1.0e-4 && blockedBy(mc, pos.add(way)) == null) { velocity = way; break; }
            }
        }

        // Walk on the base layer, use rank flight everywhere above it.
        boolean walk = !mc.player.getAbilities().mayfly || (pos.y - minY < 0.6 && target.getY() <= minY+3);
        setFlying(mc, !walk);
        mc.player.setDeltaMovement(walk ? new Vec3(velocity.x, mc.player.getDeltaMovement().y, velocity.z) : velocity);
        expected = pos.add(velocity);
    }

    private void look(Minecraft mc) {
        Vec3 to = Vec3.atCenterOf(target).subtract(mc.player.getEyePosition());
        turnTowards(mc, yawTo(to), (float)-Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z))));
        // Cast a ray with the new angle, so we only ever swing at blocks inside the area.
        aimed = null;
        if (mc.player.pick(REACH, 1.0f, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos a = hit.getBlockPos();
            if (inArea(a) && allowed(mc, a)) aimed = a.immutable();
        }
        noHit = aimed == null ? noHit+1 : 0;
        // Let go for one tick every so often if nothing is breaking, which works like a fresh click.
        mc.options.keyAttack.setDown(aimed != null && !(noProgress > 0 && noProgress % 60 == 0));
    }

    // Lots of neighbours, close by, and not far round from where we already face.
    private BlockPos findTarget(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        BlockPos best = null;
        double bestScore = 0;
        for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (!selected(mc, p)) continue;
            Vec3 to = Vec3.atCenterOf(p).subtract(eye);
            double cost = to.length() + 2 + Math.abs(Mth.wrapDegrees(yawTo(to) - mc.player.getYRot())) / 60.0;
            if (27.0 / (cost*cost) <= bestScore) continue;
            int near = 0;
            for (BlockPos q : BlockPos.betweenClosed(p.getX()-1, p.getY()-1, p.getZ()-1, p.getX()+1, p.getY()+1, p.getZ()+1))
                if (inArea(q) && selected(mc, q)) near++;
            double score = near / (cost*cost);
            if (score > bestScore) { bestScore = score; best = p.immutable(); }
        }
        return best;
    }

    // Wait at the automine spot. The automine block does its own mining, so no attack.
    private void rest(Minecraft mc) {
        mc.options.keyAttack.setDown(false);
        aimed = null; expected = null; velocity = Vec3.ZERO; noProgress = 0;
        Vec3 delta = restPos.subtract(mc.player.position());
        if (delta.length() <= 0.15) {
            mc.player.setDeltaMovement(Vec3.ZERO);
            turnTowards(mc, restYaw, restPitch);
        } else {
            if (mc.player.getAbilities().mayfly) setFlying(mc, true);
            mc.player.setDeltaMovement(delta.normalize().scale(Math.min(SPEED*pace, delta.length())));
        }
    }

    private float yawTo(Vec3 v) { return (float)Math.toDegrees(Math.atan2(-v.x, v.z)); }

    private void turnTowards(Minecraft mc, float yaw, float pitch) {
        float dYaw = Mth.wrapDegrees(yaw - mc.player.getYRot());
        float dPitch = pitch - mc.player.getXRot();
        mc.player.yRotO = mc.player.getYRot();
        mc.player.xRotO = mc.player.getXRot();
        mc.player.setYRot(mc.player.getYRot() + Mth.clamp(dYaw*0.4f, -TURN, TURN));
        mc.player.setXRot(Mth.clamp(mc.player.getXRot() + Mth.clamp(dPitch*0.4f, -TURN, TURN), -75f, 90f));
    }

    private void setFlying(Minecraft mc, boolean on) {
        var abilities = mc.player.getAbilities();
        if (abilities.flying == on) return;
        abilities.flying = on;
        mc.player.onUpdateAbilities();
    }

    private boolean inArea(BlockPos a) {
        return a.getX() >= minX && a.getX() <= maxX && a.getY() >= minY && a.getY() <= maxY
                && a.getZ() >= minZ && a.getZ() <= maxZ;
    }

    private boolean solid(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock);
    }

    // Breakable and of a type chosen with U.
    private boolean allowed(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        return solid(mc, p) && state.getDestroySpeed(mc.level, p) >= 0
                && (wanted.isEmpty() || wanted.contains(state.getBlock()));
    }

    // Allowed and not recently given up on.
    private boolean selected(Minecraft mc, BlockPos p) { return allowed(mc, p) && !ignored.containsKey(p); }

    private BlockPos blockedBy(Minecraft mc, Vec3 at) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(at.x-0.3, at.y+0.01, at.z-0.3),
                BlockPos.containing(at.x+0.3, at.y+1.79, at.z+0.3)))
            if (solid(mc, q)) return q.immutable();
        return null;
    }

    private void keys(Minecraft mc) {
        long h = windowHandle(mc);
        if (h == 0 || menuOpen(mc)) { bDown=vDown=mDown=nDown=uDown=iDown=false; return; }
        boolean i = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_I) == GLFW.GLFW_PRESS;
        if (i && !iDown) {
            setTimer(timerMinutes == 0 ? 30 : timerMinutes == 30 ? 60 : timerMinutes == 60 ? 120 : 0);
        }
        iDown=i;
        boolean b = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_B) == GLFW.GLFW_PRESS;
        boolean v = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_V) == GLFW.GLFW_PRESS;
        boolean m = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_M) == GLFW.GLFW_PRESS;
        boolean n = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_N) == GLFW.GLFW_PRESS;
        boolean u = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_U) == GLFW.GLFW_PRESS;
        if (b && !bDown) setCorner(true, mc);
        if (v && !vDown) setCorner(false, mc);
        if (m && !mDown) toggle(mc);
        if (n && !nDown) {
            restPos = mc.player.position(); restYaw = mc.player.getYRot(); restPitch = mc.player.getXRot();
            say.accept("§a[Flight Route] Automine spot saved.§r");
        }
        if (u && !uDown && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            Block type = mc.level.getBlockState(hit.getBlockPos()).getBlock();
            boolean added = wanted.add(type);
            if (!added) wanted.remove(type);
            target = null; ignored.clear();
            say.accept("§a[Flight Route] " + (added ? "Now mining " : "Removed ") + type.getName().getString()
                    + (wanted.isEmpty() ? " (mining everything)" : "") + "§r");
        }
        bDown=b; vDown=v; mDown=m; nDown=n; uDown=u;
    }

    private void setCorner(boolean a, Minecraft mc) {
        BlockPos p = mc.player.blockPosition().immutable();
        if (a) first = p; else second = p;
        if (enabled) stop(mc, "Area changed.");
        save();
        say.accept("§a[Flight Route] "+(a?"First":"Second")+" corner: "+p.toShortString()+"§r");
    }

    private void toggle(Minecraft mc) {
        if (enabled) { stop(mc, "Flight route stopped."); return; }
        if (first == null || second == null) { say.accept("§c[Flight Route] Set corners first: B then V.§r"); return; }
        minX=Math.min(first.getX(),second.getX()); maxX=Math.max(first.getX(),second.getX());
        minY=Math.min(first.getY(),second.getY()); maxY=Math.max(first.getY(),second.getY());
        minZ=Math.min(first.getZ(),second.getZ()); maxZ=Math.max(first.getZ(),second.getZ());
        if ((long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1) > 32768L) { say.accept("§c[Flight Route] Area too large (maximum 32,768 blocks).§r"); return; }
        target = null; aimed = null; ignored.clear(); velocity = Vec3.ZERO; expected = null;
        pace = 1.0; pause = 0; ticks = 0; timerStart = 0; noProgress = 0; noHit = 0;
        originalFlying = mc.player.getAbilities().flying; enabled = true;
        say.accept("§a[Flight Route] Flight started. M to stop.§r");
    }

    private void stop(Minecraft mc, String message) {
        enabled = false; target = null;
        mc.options.keyAttack.setDown(false);
        if (mc.player != null) setFlying(mc, originalFlying && mc.player.getAbilities().mayfly);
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
