package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Properties;
import java.util.function.Consumer;

/** Predictable, coordinate-bounded automated mining test controller. */
final class AreaMiningController {
    private final Consumer<String> say;
    private final Path file;
    private BlockPos first;
    private BlockPos second;
    private BlockPos target;
    private boolean enabled;
    private boolean bDown, vDown, mDown;
    private long window;
    private int ticks;

    AreaMiningController(Consumer<String> say, Path configDir) {
        this.say = say;
        this.file = configDir.resolve("techmines").resolve("mining-area.properties");
        load();
    }

    void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) { stop(mc, false); bDown=vDown=mDown=false; return; }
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
        if (menuOpen(mc)) { stop(mc, true); return; }
        if (first == null || second == null) { stop(mc, true); say.accept("§c[Mining Test] Set both corners first: B then V.§r"); return; }
        if (++ticks % 4 == 0) say.accept("§7[Mining Test] scanning bounded area; target=" + (target == null ? "none" : target.toShortString()) + "§r");
        if (target == null || isAir(mc, target)) target = findNext(mc);
        if (target == null) { stop(mc, true); say.accept("§e[Mining Test] No eligible blocks remain in the selected area.§r"); return; }
        aimAt(mc, target);
        Object gameMode = Reflect.field(mc, "gameMode");
        Direction face = faceToward(mc.player.position(), Vec3.atCenterOf(target));
        if (gameMode != null) {
            if (ticks % 20 == 1) Reflect.tryCall(gameMode, "startDestroyBlock", target, face);
            Reflect.tryCall(gameMode, "continueDestroyBlock", target, face);
        }
    }

    private void setCorner(boolean isFirst, Minecraft mc) {
        BlockPos p = mc.player.blockPosition();
        if (isFirst) first=p.immutable(); else second=p.immutable();
        target=null; save();
        say.accept("§a[Mining Test] " + (isFirst ? "First" : "Second") + " corner set to " + p.toShortString() + "§r");
        if (first != null && second != null) say.accept("§7Area dimensions: " + (Math.abs(first.getX()-second.getX())+1) + " × " + (Math.abs(first.getY()-second.getY())+1) + " × " + (Math.abs(first.getZ()-second.getZ())+1) + "§r");
    }

    private BlockPos findNext(Minecraft mc) {
        int minX=Math.min(first.getX(),second.getX()), maxX=Math.max(first.getX(),second.getX());
        int minY=Math.min(first.getY(),second.getY()), maxY=Math.max(first.getY(),second.getY());
        int minZ=Math.min(first.getZ(),second.getZ()), maxZ=Math.max(first.getZ(),second.getZ());
        // Keep scans bounded to avoid accidentally selecting an enormous volume.
        if ((long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1) > 32768L) {
            say.accept("§c[Mining Test] Area is too large (maximum 32,768 blocks).§r"); stop(mc,true); return null;
        }
        BlockPos origin=mc.player.blockPosition();
        BlockPos best=null; double bestDistance=Double.MAX_VALUE;
        for(int x=minX;x<=maxX;x++) for(int y=minY;y<=maxY;y++) for(int z=minZ;z<=maxZ;z++) {
            BlockPos p=new BlockPos(x,y,z);
            if (isAir(mc,p)) continue;
            Object state=Reflect.tryCall(mc.level,"getBlockState",p);
            Object fluid=Reflect.tryCall(state,"getFluidState");
            Object empty=Reflect.tryCall(fluid,"isEmpty");
            if (empty instanceof Boolean b && !b) continue;
            Object hardness=Reflect.tryCall(state,"getDestroySpeed",mc.level,p);
            if (hardness instanceof Number n && n.doubleValue()<0) continue;
            double dx=(origin.getX()+0.5)-(x+0.5);
            double dy=(origin.getY()+0.5)-(y+0.5);
            double dz=(origin.getZ()+0.5)-(z+0.5);
            double d=dx*dx+dy*dy+dz*dz;
            if(d<bestDistance){bestDistance=d;best=p;}
        }
        if(best!=null) say.accept("§b[Mining Test] Target selected: " + best.toShortString() + "§r");
        return best;
    }

    private boolean isAir(Minecraft mc, BlockPos p) {
        Object state=Reflect.tryCall(mc.level,"getBlockState",p);
        Object air=Reflect.tryCall(state,"isAir");
        return !(air instanceof Boolean b) || b;
    }

    private void aimAt(Minecraft mc, BlockPos p) {
        Vec3 point=Vec3.atCenterOf(p);
        Object anchor=null;
        try {
            Class<?> c=Class.forName("net.minecraft.commands.arguments.EntityAnchorArgument$Anchor");
            Object[] values=c.getEnumConstants();
            if(values!=null && values.length>0) anchor=values[0];
            if(values!=null) for(Object v:values) if(v.toString().equalsIgnoreCase("eyes")) anchor=v;
        } catch(Throwable ignored) { }
        if(anchor!=null) Reflect.tryCall(mc.player,"lookAt",anchor,point);
    }

    private Direction faceToward(Vec3 from, Vec3 to) {
        Vec3 d=to.subtract(from);
        double ax=Math.abs(d.x), ay=Math.abs(d.y), az=Math.abs(d.z);
        if(ax>=ay && ax>=az) return d.x>=0?Direction.WEST:Direction.EAST;
        if(ay>=az) return d.y>=0?Direction.DOWN:Direction.UP;
        return d.z>=0?Direction.NORTH:Direction.SOUTH;
    }

    private void toggle(Minecraft mc) {
        if(enabled){stop(mc,true);return;}
        if(first==null || second==null){say.accept("§c[Mining Test] Set corners first: B = corner 1, V = corner 2.§r");return;}
        enabled=true; target=null; ticks=0;
        say.accept("§a[Mining Test] AUTOMATED AREA MINING ON§r — M to stop. B/V set area corners.");
    }

    private void stop(Minecraft mc, boolean announce) {
        boolean was=enabled; enabled=false; target=null;
        Object gm=Reflect.field(mc,"gameMode");
        if(gm!=null) Reflect.tryCall(gm,"stopDestroyBlock");
        if(was && announce) say.accept("§e[Mining Test] OFF§r");
    }

    private boolean menuOpen(Minecraft mc) {
        Object s=Reflect.tryCall(mc,"screen");
        if(s!=null) return true;
        if(Reflect.hasField(mc,"screen")) return Reflect.field(mc,"screen")!=null;
        Object mouse=Reflect.field(mc,"mouseHandler"); Object grabbed=Reflect.tryCall(mouse,"isMouseGrabbed");
        return grabbed instanceof Boolean b && !b;
    }

    private long windowHandle(Minecraft mc) {
        if(window!=0)return window;
        Object win=Reflect.tryCall(mc,"getWindow");
        for(String n:new String[]{"handle","getWindow","window"}) { Object v=Reflect.tryCall(win,n); if(v instanceof Long l && l!=0){window=l;return l;} }
        return 0;
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent()); Properties p=new Properties();
            if(first!=null){p.setProperty("first",first.getX()+","+first.getY()+","+first.getZ());}
            if(second!=null){p.setProperty("second",second.getX()+","+second.getY()+","+second.getZ());}
            try(var out=Files.newOutputStream(file)){p.store(out,"TechMines mining test area");}
        } catch(IOException e){say.accept("§c[Mining Test] Could not save area: "+e.getMessage()+"§r");}
    }

    private void load() {
        if(!Files.isRegularFile(file))return;
        try(var in=Files.newInputStream(file)){Properties p=new Properties();p.load(in);first=parse(p.getProperty("first"));second=parse(p.getProperty("second"));}
        catch(Exception e){say.accept("§c[Mining Test] Saved area could not be loaded.§r");}
    }
    private BlockPos parse(String s){if(s==null)return null;String[] a=s.split(",");if(a.length!=3)return null;return new BlockPos(Integer.parseInt(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]));}
}
