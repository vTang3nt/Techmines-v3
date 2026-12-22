package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
    private final List<BlockPos> path = new ArrayList<>();
    private final Set<BlockPos> skipped = new HashSet<>();
    private int walker, ticksOnTarget, targetN, idleTicks;
    private Vec3 restPos, lastSpot;
    private BlockPos lastTarget;
    private int stuckTicks, sweepTicks, layer = -1, layerStart;
    private final Map<Integer, Integer> finished = new HashMap<>();
    private float restYaw, restPitch;
    private boolean nDown, resting;
    private static final float TURN = 45f;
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
        } else { bDown=vDown=mDown=false; }
        if (!enabled) return;
        if (menuOpen(mc)) { mc.options.keyAttack.setDown(false); return; }

        // Resting at the automine spot: check once a second for the mine refilling.
        if (resting) {
            if (++idleTicks % 20 != 0 || findTarget(mc) == null) { rest(mc); return; }
            resting = false; layer = -1; target = null; skipped.clear();
        }

        if (target == null || !needsMining(mc, target)) { target = findTarget(mc); ticksOnTarget = 0; }
        if (target == null) {
            if (restPos == null) stop(mc, "Area cleared.");
            else { resting = true; idleTicks = 0; rest(mc); }
            return;
        }
        // If the mine refills around you, dig out your head and feet first.
        BlockPos body = mc.player.blockPosition();
        BlockPos stuck = needsMining(mc, body.above()) ? body.above() : needsMining(mc, body) ? body : null;
        if (stuck != null && !stuck.equals(target)) { target = stuck; ticksOnTarget = 0; }
        // Give up on a block that takes over 10 seconds.
        if (++ticksOnTarget > 200) { skipped.add(target); target = null; mc.options.keyAttack.setDown(false); return; }

        // Walk the path one cell at a time, only into cleared space, and only when needed.
        Vec3 pos = mc.player.position();
        Vec3 goal = cell(walker);
        boolean far = Math.hypot(target.getX()+0.5-pos.x, target.getZ()+0.5-pos.z) > 2.5
                || target.getY() > goal.y+2 || target.getY() < goal.y;
        int step = Integer.signum(targetN - walker); // backwards too, after a refill
        if (pos.distanceTo(goal) < 0.05 && far && step != 0) {
            int size = path.size();
            int nextCell = walker + step;
            // Changing layer: go straight up or down instead of walking every lane in between.
            if (targetN/size != walker/size)
                nextCell = (walker/size + Integer.signum(targetN/size - walker/size))*size + size-1 - walker%size;
            BlockPos feet = BlockPos.containing(cell(nextCell));
            // Anything left in the way (even a block given up on earlier) becomes the target.
            skipped.remove(feet); skipped.remove(feet.above());
            BlockPos blocker = needsMining(mc, feet.above()) ? feet.above() : needsMining(mc, feet) ? feet : null;
            if (blocker == null) { walker = nextCell; goal = cell(walker); }
            else if (!blocker.equals(target)) { target = blocker; ticksOnTarget = 0; }
        }
        Vec3 delta = goal.subtract(pos);
        Vec3 next = delta.length() <= SPEED ? goal : pos.add(delta.normalize().scale(SPEED));
        mc.player.setNoGravity(true);
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(next.x, next.y, next.z);

        // Same place and same target for 3 seconds: sweep the view around to break free.
        if (lastSpot == null || mc.player.position().distanceTo(lastSpot) > 0.5 || !target.equals(lastTarget)) {
            lastSpot = mc.player.position(); lastTarget = target; stuckTicks = 0;
        } else if (++stuckTicks > 60) { sweepTicks = 60; stuckTicks = 0; }
        if (sweepTicks > 0) {
            sweepTicks--;
            float[] pitches = {0f, 45f, 80f, -45f, -80f};
            mc.player.setYRot(mc.player.getYRot() + 30f);
            mc.player.setXRot(pitches[(59 - sweepTicks) / 12]);
            mc.options.keyAttack.setDown(lookingInside(mc));
            return;
        }

        // Turn gradually instead of snapping.
        Vec3 to = Vec3.atCenterOf(target).subtract(mc.player.getEyePosition());
        float yaw = (float)Math.toDegrees(Math.atan2(-to.x, to.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z)));
        float dYaw = Mth.wrapDegrees(yaw - mc.player.getYRot());
        float dPitch = pitch - mc.player.getXRot();
        mc.player.setYRot(mc.player.getYRot() + Mth.clamp(dYaw, -TURN, TURN));
        mc.player.setXRot(mc.player.getXRot() + Mth.clamp(dPitch, -TURN, TURN));
        // Keep swinging through the turn, but only at blocks inside the selected area.
        mc.options.keyAttack.setDown(lookingInside(mc));
    }

    private boolean lookingInside(Minecraft mc) {
        boolean insideArea = false;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos a = hit.getBlockPos();
            insideArea = a.getX() >= minX && a.getX() <= maxX && a.getY() >= minY && a.getY() <= maxY
                    && a.getZ() >= minZ && a.getZ() <= maxZ;
        }
        return insideArea;
    }

    private void rest(Minecraft mc) {
        Vec3 delta = restPos.subtract(mc.player.position());
        boolean there = delta.length() <= SPEED;
        Vec3 next = there ? restPos : mc.player.position().add(delta.normalize().scale(SPEED));
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(next.x, next.y, next.z);
        if (there) { mc.player.setYRot(restYaw); mc.player.setXRot(restPitch); }
        mc.options.keyAttack.setDown(there);
    }

    private boolean needsMining(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock)
                && state.getDestroySpeed(mc.level, p) >= 0 && !skipped.contains(p);
    }

    private int layers() { return (maxY-minY)/2 + 1; }

    // Odd layers run the spiral backwards, so each layer starts where the last ended.
    private BlockPos column(int n) {
        int i = n % path.size();
        return path.get((n / path.size()) % 2 == 0 ? i : path.size()-1-i);
    }

    private Vec3 cell(int n) {
        BlockPos c = column(n);
        return new Vec3(c.getX()+0.5, minY + 2*(n / path.size()), c.getZ()+0.5);
    }

    // Stay on one layer until 90% of its blocks are gone, then take the closest layer with blocks.
    private BlockPos findTarget(Minecraft mc) {
        if (layer >= 0) {
            int left = count(mc, layer);
            layerStart = Math.max(layerStart, left);
            if (left > layerStart / 10) return pick(mc);
            finished.put(layer, left);
        }
        boolean fresh = layer < 0;
        layer = -1;
        double closest = Double.MAX_VALUE;
        for (int l = 0; l < layers(); l++) {
            int left = count(mc, l);
            double d = Math.abs(minY + 2*l - mc.player.getY());
            // A finished layer only counts again once it has more blocks than we left there.
            if (left > finished.getOrDefault(l, 0) && d < closest) { layer = l; layerStart = left; closest = d; }
        }
        if (layer < 0) return null;
        if (fresh) walker = layer*path.size() + nearestCell(layer, mc.player.blockPosition());
        return pick(mc);
    }

    private int count(Minecraft mc, int l) {
        int y = minY + 2*l, n = 0;
        for (BlockPos p : BlockPos.betweenClosed(minX, y, minZ, maxX, Math.min(y+1, maxY), maxZ))
            if (needsMining(mc, p)) n++;
        return n;
    }

    private BlockPos pick(Minecraft mc) {
        int y = minY + 2*layer;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(minX, y, minZ, maxX, Math.min(y+1, maxY), maxZ)) {
            double d = p.distSqr(mc.player.blockPosition().above());
            if (d < bestDist && needsMining(mc, p)) { best = p.immutable(); bestDist = d; }
        }
        if (best != null) targetN = layer*path.size() + nearestCell(layer, best);
        return best;
    }

    // Where along the route to stand to reach a block.
    private int nearestCell(int layer, BlockPos block) {
        int best = 0;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < path.size(); i++) {
            BlockPos c = column(layer*path.size() + i);
            double d = Math.hypot(c.getX()-block.getX(), c.getZ()-block.getZ());
            if (d < bestDist) { best = i; bestDist = d; }
        }
        return best;
    }

    // Snake in lanes three blocks apart, joined at the ends.
    private void buildPath() {
        path.clear();
        int z = Math.min(minZ+1, maxZ);
        boolean ahead = true;
        while (true) {
            for (int i=0; i<=maxX-minX; i++) path.add(new BlockPos(ahead ? minX+i : maxX-i, 0, z));
            if (z+1 >= maxZ) break;
            int next = Math.min(z+3, maxZ);
            int endX = ahead ? maxX : minX;
            for (int k=z+1; k<next; k++) path.add(new BlockPos(endX, 0, k));
            z = next;
            ahead = !ahead;
        }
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
        target=null; resting=false; lastSpot=null; sweepTicks=0; walker=0; layer=-1; finished.clear(); skipped.clear(); buildPath();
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
