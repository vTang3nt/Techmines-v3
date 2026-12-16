package dev.techmines.mod;

import dev.techmines.core.Settings;
import dev.techmines.core.TechMinesCore;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;

/** Keyboard shortcuts that are not Auto Fish (those live in FishingController). Ignored while any screen is open. */
final class HotKeys {
    private boolean hudDown;

    void tick(Minecraft mc, TechMinesCore core, Consumer<String> say) {
        if (mc.player == null || McUtil.menuOpen(mc)) return;
        long w = McUtil.windowHandle(mc);
        if (w == 0) return;
        Settings s = core.settings;
        boolean h = GLFW.glfwGetKey(w, s.hudKey) == GLFW.GLFW_PRESS;
        if (h && !hudDown) {
            core.hud.enabled = !core.hud.enabled;
            core.saveHud();
            say.accept("\u00A7b[TechMines]\u00A7r HUD " + (core.hud.enabled ? "\u00A7aON" : "\u00A7cOFF"));
        }
        hudDown = h;
    }
}
