package dev.techmines.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/** Rebindable key mappings for the central GUI and HUD toggle (Minecraft 26.2 input API). */
final class TechMinesKeyMappings {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("techmines", "controls"));
    static final KeyMapping OPEN_GUI = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.techmines.open_gui", InputConstants.Type.KEYSYM, InputConstants.KEY_K, CATEGORY));
    static final KeyMapping TOGGLE_HUD = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.techmines.toggle_hud", InputConstants.Type.KEYSYM, InputConstants.KEY_J, CATEGORY));
    static void init() {}
    private TechMinesKeyMappings() {}
}
