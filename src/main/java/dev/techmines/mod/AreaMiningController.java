package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Consumer;

/** Bounded flight route. Mines the selected area from the top down. */
final class AreaMiningController {
    private final Consumer<String> say;
    private final Path file;
    private BlockPos first, second;
    private boolean enabled, bDown, vDown, mDown, originalNoGravity;
    private long window;
    private int minX, maxX, minY, maxY, minZ, maxZ;
    private BlockPos target;
    private static final double SPEED = 0.35;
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
        } else { bDown=vDown=mDown=false; }
        if (!enabled) return;
        if (menuOpen(mc)) { mc.options.keyAttack.setDown(false); return; }

        if (target == null || !needsMining(mc, target)) target = findTarget(mc);
        if (target == null) { stop(mc, "Area cleared."); return; }

        // Hover just above the target. Rise first, then cross, then descend.
        Vec3 pos = mc.player.position();
        Vec3 goal = new Vec3(target.getX()+0.5, target.getY()+1.05, target.getZ()+0.5);
        double flat = Math.hypot(goal.x-pos.x, goal.z-pos.z);
        Vec3 step = goal;
        if (pos.y < goal.y-0.1 && flat > 0.3) step = new Vec3(pos.x, goal.y, pos.z);
        else if (flat > 0.3) step = new Vec3(goal.x, pos.y, goal.z);
        Vec3 delta = step.subtract(pos);
        Vec3 next = delta.length() <= SPEED ? step : pos.add(delta.normalize().scale(SPEED));
        mc.player.setNoGravity(true);
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(next.x, next.y, next.z);

        Vec3 centre = Vec3.atCenterOf(target);
        boolean inReach = mc.player.getEyePosition().distanceTo(centre) <= REACH;
        if (inReach) mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, centre);
        mc.options.keyAttack.setDown(inReach);
    }

    private boolean needsMining(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock)
                && state.getDestroySpeed(mc.level, p) >= 0;
    }

    // Highest unfinished layer first, then the closest block in it.
    private BlockPos findTarget(Minecraft mc) {
        for (int y = maxY; y >= minY; y--) {
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(minX, y, minZ, maxX, y, maxZ)) {
                double d = p.distSqr(mc.player.blockPosition());
                if (d < bestDist && needsMining(mc, p)) { best = p.immutable(); bestDist = d; }
            }
            if (best != null) return best;
        }
        return null;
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
        target=null;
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
