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

/** Bounded flight route for singleplayer and one approved server. It never interacts with or breaks blocks. */
final class AreaMiningController {
    private final Consumer<String> say;
    private final Path file;
    private BlockPos first, second;
    private boolean enabled, bDown, vDown, mDown, originalNoGravity;
    private long window;
    private int x, z, y, minX, maxX, minY, maxY, minZ, maxZ;
    private boolean forward = true;
    private int layerStep = 3;
    private Vec3 waypoint;
    private static final double SPEED = 0.16;
    private static final double ARRIVE_DISTANCE = 0.22;
    // Change this to the server's address, exactly as it appears in your server list.
    private static final String ALLOWED_SERVER = "play.example.net";

    AreaMiningController(Consumer<String> say, Path configDir) {
        this.say = say;
        file = configDir.resolve("techmines").resolve("mining-area.properties");
        load();
    }

    private boolean allowedHere(Minecraft mc) {
        Object local = Reflect.tryCall(mc, "hasSingleplayerServer");
        if (local instanceof Boolean sp && sp) return true;
        var server = mc.getCurrentServer();
        return server != null && server.ip.equalsIgnoreCase(ALLOWED_SERVER);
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
        if (!enabled || menuOpen(mc)) return;

        // Gate: only runs in singleplayer or on the approved server.
        if (!allowedHere(mc)) { stop(mc, "Flight route isn't enabled for this server."); return; }

        Vec3 target = waypoint;
        if (target == null) { waypoint = target = pointFor(x, y, z); }
        Vec3 pos = mc.player.position();
        Vec3 delta = target.subtract(pos);
        if (delta.length() <= ARRIVE_DISTANCE) {
            advance();
            waypoint = pointFor(x, y, z);
            target = waypoint;
            delta = target.subtract(pos);
        }
        Vec3 direction = delta.lengthSqr() < 1.0e-8 ? Vec3.ZERO : delta.normalize();
        Vec3 next = pos.add(direction.scale(Math.min(SPEED, delta.length())));
        mc.player.setNoGravity(true);
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(next.x, next.y, next.z);
        aimAt(mc, boxCentre());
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
        if (!allowedHere(mc)) { say.accept("§c[Flight Route] Not enabled for this server.§r"); return; }
        if(first==null || second==null){say.accept("§c[Flight Route] Set corners first: B then V.§r");return;}
        minX=Math.min(first.getX(),second.getX()); maxX=Math.max(first.getX(),second.getX());
        minY=Math.min(first.getY(),second.getY()); maxY=Math.max(first.getY(),second.getY());
        minZ=Math.min(first.getZ(),second.getZ()); maxZ=Math.max(first.getZ(),second.getZ());
        long volume=(long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1);
        if(volume>32768L){say.accept("§c[Flight Route] Area too large (maximum 32,768 blocks).§r");return;}
        layerStep=3; x=minX; y=minY; z=minZ; forward=true; waypoint=pointFor(x,y,z);
        originalNoGravity=mc.player.isNoGravity(); enabled=true;
        say.accept("§a[Flight Route] Flight started. M to stop.§r");
    }

    private void stop(Minecraft mc, String message) {
        enabled=false; waypoint=null;
        if(mc.player!=null) mc.player.setNoGravity(originalNoGravity);
        say.accept("§e[Flight Route] "+message+"§r");
    }

    private Vec3 pointFor(int bx,int by,int bz) { return new Vec3(bx+0.5, by+0.7, bz+0.5); }
    private Vec3 boxCentre() { return new Vec3((minX+maxX+1.0)/2.0,(minY+maxY+1.0)/2.0,(minZ+maxZ+1.0)/2.0); }

    // Sweep X, reverse at each Z row, then rise three Y layers. Reset at the bottom after the top.
    private void advance() {
        if(forward) { if(x<maxX) x++; else if(z<maxZ){z++;forward=false;} else nextLayer(); }
        else { if(x>minX) x--; else if(z<maxZ){z++;forward=true;} else nextLayer(); }
    }
    private void nextLayer() {
        if(y+layerStep<=maxY){y+=layerStep;z=minZ;x=forward?maxX:minX;forward=!forward;}
        else { y=minY; z=minZ; x=minX; forward=true; }
    }

    private void aimAt(Minecraft mc, Vec3 point) {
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
            try(var out=Files.newOutputStream(file)){p.store(out,"TechMines flight route bounds");}
        }catch(IOException e){say.accept("§c[Flight Route] Could not save area.§r");}
    }
    private void load(){if(!Files.isRegularFile(file))return;try(var in=Files.newInputStream(file)){Properties p=new Properties();p.load(in);first=parse(p.getProperty("first"));second=parse(p.getProperty("second"));}catch(Exception e){say.accept("§c[Flight Route] Saved area could not be loaded.§r");}}
    private BlockPos parse(String s){if(s==null)return null;String[] a=s.split(",");if(a.length!=3)return null;return new BlockPos(Integer.parseInt(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]));}
}
