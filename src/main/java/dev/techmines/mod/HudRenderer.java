package dev.techmines.mod;

import dev.techmines.core.HudModel;
import dev.techmines.core.HudModel.HudLine;
import dev.techmines.core.HudSettings;
import dev.techmines.core.TechMinesCore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

/** Draws the statistics HUD, independent ability HUD, and short-lived notifications. */
final class HudRenderer {
    private HudRenderer() {}

    static void render(GuiGraphicsExtractor g) {
        TechMinesCore core = TechMinesMod.core();
        if (core == null) return;
        HudSettings h = core.hud;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || McUtil.guiHidden(mc)) return;

        if (core.waveNotificationVisible()) drawWaveNotice(g, mc, core.waveNotificationText());

        List<HudLine> allLines = HudModel.build(core, TechMinesMod.fishingInfo());
        if (h.enabled) {
            List<HudLine> mainLines = new ArrayList<>();
            for (HudLine line : allLines) {
                if (isAbilityLine(core, line)) continue;
                mainLines.add(line);
            }
            drawMainHud(g, mc, h, mainLines);
        }
        if (h.abilityCooldownHud && h.isOn("abilities")) drawAbilityHud(g, mc, core, h);
    }

    private static void drawWaveNotice(GuiGraphicsExtractor g, Minecraft mc, String notice) {
        var font = mc.font;
        int noticeW = font.width(notice) + 24;
        int left = (McUtil.guiSize(mc)[0] - noticeW) / 2;
        g.fill(left, 12, left + noticeW, 34, 0xD0202020);
        g.fill(left, 12, left + 3, 34, 0xFF55FFFF);
        g.text(font, notice, left + 12, 19, 0xFF55FFFF, true);
    }

    private static boolean isAbilityLine(TechMinesCore core, HudLine line) {
        for (var ability : core.abilities.lines()) if (line.label().equals(ability.name() + ": ")) return true;
        return false;
    }

    private static void drawMainHud(GuiGraphicsExtractor g, Minecraft mc, HudSettings h, List<HudLine> lines) {
        if (lines.isEmpty()) return;
        var font = mc.font;
        int pad = Math.max(0, h.padding);
        int lineH = 9 + Math.max(0, h.lineSpacing);
        boolean title = h.showTitle && !h.title.isBlank();

        int width = title ? font.width(h.title) : 0;
        for (HudLine l : lines) width = Math.max(width, font.width(l.label()) + font.width(l.value()));
        int rows = lines.size() + (title ? 1 : 0);
        int boxW = width + pad * 2;
        int boxH = rows * lineH - Math.max(0, h.lineSpacing) + pad * 2;

        float scale = (float) Math.max(0.5, Math.min(3.0, h.scale));
        int[] screen = McUtil.guiSize(mc);
        float px = h.anchor.endsWith("RIGHT") ? screen[0] - boxW * scale - h.x : h.x;
        float py = h.anchor.startsWith("BOTTOM") ? screen[1] - boxH * scale - h.y : h.y;

        double opacity = h.opacity;
        int textC = HudModel.argb(HudModel.parseRgb(h.textColor, 0xFFFFFF), opacity);
        int titleC = HudModel.argb(HudModel.parseRgb(h.titleColor, 0xFFAA00), opacity);
        int valueRgb = HudModel.parseRgb(h.valueColor, 0x55FFFF);

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(px, py);
        pose.scale(scale, scale);
        if (h.showBackground) g.fill(0, 0, boxW, boxH, HudModel.argb(HudModel.parseRgb(h.backgroundColor, 0x000000), h.backgroundOpacity * opacity));
        int y = pad;
        if (title) {
            g.text(font, h.title, pad + (width - font.width(h.title)) / 2, y, titleC, true);
            y += lineH;
        }
        for (HudLine l : lines) {
            int labelC = l.labelRgb() >= 0 ? HudModel.argb(l.labelRgb(), opacity) : textC;
            int valueC = HudModel.argb(l.valueRgb() >= 0 ? l.valueRgb() : HudModel.kindColor(l.kind(), valueRgb), opacity);
            g.text(font, l.label(), pad, y, labelC, true);
            g.text(font, l.value(), pad + font.width(l.label()), y, valueC, true);
            y += lineH;
        }
        pose.popMatrix();
    }

    /** Ability cooldowns are rendered in their own independently positioned panel. */
    private static void drawAbilityHud(GuiGraphicsExtractor g, Minecraft mc, TechMinesCore core, HudSettings h) {
        List<dev.techmines.core.AbilityTracker.AbilityLine> abilities = new ArrayList<>();
        for (var ability : core.abilities.lines()) if (!h.hiddenAbilities.contains(ability.id())) abilities.add(ability);
        if (abilities.isEmpty()) return;

        var font = mc.font;
        int textWidth = font.width("ABILITIES");
        for (var ability : abilities) {
            String value = ability.remainingMs() > 0 ? HudModel.abilityTime(ability.remainingMs()) : "READY";
            textWidth = Math.max(textWidth, font.width(ability.name() + ": " + value));
        }
        int pad = 6;
        int lineHeight = 11;
        int boxW = textWidth + pad * 2;
        int boxH = (abilities.size() + 1) * lineHeight + pad * 2;
        float scale = (float) Math.max(0.5, Math.min(3.0, h.abilityScale));
        int[] screen = McUtil.guiSize(mc);
        float x = Math.max(0, Math.min(h.abilityX, screen[0] - boxW * scale));
        float y = Math.max(0, Math.min(h.abilityY, screen[1] - boxH * scale));

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);
        g.fill(0, 0, boxW, boxH, 0xD0181D2A);
        g.fill(0, 0, 3, boxH, 0xFF55FFFF);
        g.text(font, "ABILITIES", pad, pad, HudModel.argb(HudModel.parseRgb(h.titleColor, 0x55FFFF), h.opacity), true);
        int rowY = pad + lineHeight;
        int normal = HudModel.parseRgb(h.valueColor, 0x55FFFF);
        for (var ability : abilities) {
            boolean cooling = ability.remainingMs() > 0;
            String value = cooling ? HudModel.abilityTime(ability.remainingMs()) : "READY";
            int valueColor = cooling ? 0xFFFFAA00 : 0xFF55FF55;
            g.text(font, ability.name() + ": ", pad, rowY, HudModel.argb(HudModel.parseRgb(h.textColor, 0xFFFFFF), h.opacity), true);
            g.text(font, value, pad + font.width(ability.name() + ": "), rowY, HudModel.argb(cooling ? valueColor : normal, h.opacity), true);
            rowY += lineHeight;
        }
        pose.popMatrix();
    }
}
