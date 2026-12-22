package dev.techmines.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Consumer;

/** Camera-only, bounded serpentine route preview. Does not move the player or break blocks. */
final class AreaMiningController {
    private final Consumer<String> say;
    private final Path file;
    private BlockPos first, second;
    private boolean enabled, bDown, vDown, mDown;
    private long window;
    private int tick, x, z, y, minX, maxX, minY, maxY, minZ, maxZ;
    private boolean forward = true;
    private int layerStep = 3;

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
            if (m && !mDown) toggle();
            bDown=b; vDown=v; mDown=m;
        } else { bDown=vDown=mDown=false; }
        if (!enabled || menuOpen(mc)) return;
        if (++tick % 5 != 0) return;
        aimAt(mc, new BlockPos(x, y, z));
        advance();
    }

    private void setCorner(boolean a, Minecraft mc) {
        BlockPos p=mc.player.blockPosition().immutable();
        if (a) first=p; else second=p;
        enabled=false; save();
        say.accept("§a[Mining Route] "+(a?"First":"Second")+" corner: "+p.toShortString()+"§r");
        if(first!=null && second!=null) say.accept("§7[Mining Route] Bounds saved. Press M for camera route preview.§r");
    }

    private void toggle() {
        if(enabled){enabled=false;say.accept("§e[Mining Route] Preview stopped.§r");return;}
        if(first==null || second==null){say.accept("§c[Mining Route] Set corners first: B then V.§r");return;}
        minX=Math.min(first.getX(),second.getX()); maxX=Math.max(first.getX(),second.getX());
        minY=Math.min(first.getY(),second.getY()); maxY=Math.max(first.getY(),second.getY());
        minZ=Math.min(first.getZ(),second.getZ()); maxZ=Math.max(first.getZ(),second.getZ());
        long volume=(long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1);
        if(volume>32768L){say.accept("§c[Mining Route] Area too large (maximum 32,768 blocks).§r");return;}
        layerStep=3; x=minX; y=minY; z=minZ; forward=true; tick=0; enabled=true;
        say.accept("§a[Mining Route] Camera-only serpentine preview started. M to stop.§r");
    }

    // Sweep the X/Z footprint in alternating rows, then rise by three Y layers.
    private void advance() {
        if(forward) { if(x<maxX) x++; else { if(z<maxZ){z++;forward=false;} else nextLayer(); } }
        else { if(x>minX) x--; else { if(z<maxZ){z++;forward=true;} else nextLayer(); } }
    }
    private void nextLayer() {
        if(y+layerStep<=maxY){y+=layerStep;z=minZ;x=forward?maxX:minX;forward=!forward;}
        else { y=minY; z=minZ; x=minX; forward=true; say.accept("§b[Mining Route] Full area preview complete; restarting.§r"); }
    }

    private void aimAt(Minecraft mc, BlockPos p) {
        Vec3 point=Vec3.atCenterOf(p);
        Object anchor=null;
        try {
            Class<?> c=Class.forName("net.minecraft.commands.arguments.EntityAnchorArgument$Anchor");
            Object[] values=c.getEnumConstants();
            if(values!=null) for(Object v:values) if(v.toString().equalsIgnoreCase("eyes")){anchor=v;break;}
        } catch(Throwable ignored) { }
        if(anchor!=null) Reflect.tryCall(mc.player,"lookAt",anchor,point);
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
            try(var out=Files.newOutputStream(file)){p.store(out,"TechMines camera route bounds");}
        }catch(IOException e){say.accept("§c[Mining Route] Could not save area.§r");}
    }
    private void load(){if(!Files.isRegularFile(file))return;try(var in=Files.newInputStream(file)){Properties p=new Properties();p.load(in);first=parse(p.getProperty("first"));second=parse(p.getProperty("second"));}catch(Exception e){say.accept("§c[Mining Route] Saved area could not be loaded.§r");}}
    private BlockPos parse(String s){if(s==null)return null;String[] a=s.split(",");if(a.length!=3)return null;return new BlockPos(Integer.parseInt(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]));}
}
