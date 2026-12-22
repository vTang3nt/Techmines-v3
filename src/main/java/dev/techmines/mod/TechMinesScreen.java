package dev.techmines.mod;

import dev.techmines.core.HudModel;
import dev.techmines.core.HudSettings;
import dev.techmines.core.TechMinesCore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Central TechMines configuration screen. Kept deliberately self-contained so the GUI does not alter tracking logic. */
final class TechMinesScreen extends Screen {
    private enum Tab { OVERVIEW, DUNGEON_HUD, DROPS, MISSIONS, ABILITIES, GENERAL }
    private Tab tab = Tab.OVERVIEW;
    private int scroll;
    private int contentRows;
    private int maxScroll;
    private boolean rebuilding;
    private final List<Row> rows = new ArrayList<>();
    private record Row(int x, int y, int w, int h, String label, Runnable action) {}

    TechMinesScreen() { super(Component.literal("TechMines")); }

    private TechMinesCore core() { return TechMinesMod.core(); }

    @Override
    protected void init() { rebuildRows(); }

    private void rebuildRows() {
        rows.clear();
        TechMinesCore c = core();
        if (c == null) return;
        HudSettings h = c.hud;
        int panelH = Math.min(height - 24, 390);
        int panelX = (width - 430) / 2;
        int panelY = (height - panelH) / 2;
        int left = panelX + 12;
        int y = panelY + 78 - scroll;
        int w = panelW() - 24;
        switch (tab) {
            case OVERVIEW -> {
                add(left,y,w,"Dungeon HUD: " + on(h.enabled), () -> h.enabled = !h.enabled); y += 27;
                add(left,y,w,"Wave-cleared notification: " + on(h.waveClearedNotification), () -> h.waveClearedNotification = !h.waveClearedNotification); y += 27;
                add(left,y,w,"Ability cooldown HUD: " + on(h.abilityCooldownHud), () -> h.abilityCooldownHud = !h.abilityCooldownHud); y += 27;
                add(left,y,w,"Open Dungeon HUD settings", () -> tab = Tab.DUNGEON_HUD); y += 27;
                add(left,y,w,"Customise individual drop colours", () -> tab = Tab.DROPS); y += 27;
                add(left,y,w,"Mission tracker settings", () -> tab = Tab.MISSIONS); y += 27;
                add(left,y,w,"Ability cooldown settings", () -> tab = Tab.ABILITIES); y += 27;
                add(left,y,w,"General settings", () -> tab = Tab.GENERAL);
            }
            case DUNGEON_HUD -> {
                add(left,y,w,"HUD enabled: " + on(h.enabled), () -> h.enabled = !h.enabled); y += 27;
                add(left,y,w,"Background: " + on(h.showBackground), () -> h.showBackground = !h.showBackground); y += 27;
                add(left,y,w,"Title: " + on(h.showTitle), () -> h.showTitle = !h.showTitle); y += 27;
                add(left,y,w,"Scale: " + String.format("%.1f",h.scale) + "  (click to cycle)", () -> h.scale = h.scale >= 1.8 ? 0.7 : h.scale + 0.1); y += 27;
                add(left,y,w,"Opacity: " + String.format("%.1f",h.opacity) + "  (click to cycle)", () -> h.opacity = h.opacity >= 1.0 ? 0.4 : h.opacity + 0.1); y += 27;
                add(left,y,w,"Anchor: " + h.anchor + "  (click to cycle)", () -> h.anchor = switch(h.anchor) { case "TOP_LEFT" -> "TOP_RIGHT"; case "TOP_RIGHT" -> "BOTTOM_RIGHT"; case "BOTTOM_RIGHT" -> "BOTTOM_LEFT"; default -> "TOP_LEFT"; }); y += 27;
                add(left,y,w,"Move X: " + h.x + "  (click +10)", () -> h.x = Math.min(4000,h.x+10)); y += 27;
                add(left,y,w,"Move Y: " + h.y + "  (click +10)", () -> h.y = Math.min(4000,h.y+10)); y += 27;
                add(left,y,w,"Reset HUD position", () -> { h.x=6; h.y=30; h.anchor="TOP_LEFT"; }); y += 27;
                add(left,y,w,"Text colour: " + h.textColor, () -> h.textColor=nextColor(h.textColor)); y += 27;
                add(left,y,w,"Value colour: " + h.valueColor, () -> h.valueColor=nextColor(h.valueColor)); y += 27;
                add(left,y,w,"Title colour: " + h.titleColor, () -> h.titleColor=nextColor(h.titleColor)); y += 27;
                add(left,y,w,"Background colour: " + h.backgroundColor, () -> h.backgroundColor=nextColor(h.backgroundColor));
            }
            case DROPS -> {
                add(left,y,w,"Cycle all drop colours", () -> cycleAllColors(c)); y += 27;
                add(left,y,w,"Reset all drop colours", () -> h.itemColors.clear()); y += 27;
                for (String id : HudModel.defaultOrder(c)) {
                    if (!(id.startsWith("capsule:") || id.equals("modules") || id.equals("credits") || id.equals("dungeonCredits"))) continue;
                    String name = HudModel.blockName(c,id);
                    String colour = h.itemColors.getOrDefault(id, "#55FFFF");
                    final String key=id;
                    add(left,y,w,name + "  " + colour, () -> h.itemColors.put(key,nextColor(h.itemColors.getOrDefault(key,"#55FFFF"))));
                    y += 27;
                }
            }
            case MISSIONS -> {
                var ms = c.missions.settings();
                add(left,y,w,"Mission tracker: " + on(ms.enabled), () -> ms.enabled = !ms.enabled); y += 27;
                add(left,y,w,"Show Mining mission on HUD: " + on(h.isOn("missionMining")), () -> h.elements.put("missionMining", !h.isOn("missionMining"))); y += 27;
                add(left,y,w,"Show Boss mission on HUD: " + on(h.isOn("missionBoss")), () -> h.elements.put("missionBoss", !h.isOn("missionBoss"))); y += 27;
                add(left,y,w,"Show Misc mission on HUD: " + on(h.isOn("missionMisc")), () -> h.elements.put("missionMisc", !h.isOn("missionMisc"))); y += 27;
                add(left,y,w,"Show Team mission on HUD: " + on(h.isOn("missionTeam")), () -> h.elements.put("missionTeam", !h.isOn("missionTeam"))); y += 27;
                add(left,y,w,"Show Global mission on HUD: " + on(h.isOn("missionGlobal")), () -> h.elements.put("missionGlobal", !h.isOn("missionGlobal"))); y += 27;
                add(left,y,w,"Track team missions: " + on(ms.trackTeam), () -> ms.trackTeam = !ms.trackTeam); y += 27;
                add(left,y,w,"Normal cooldown: " + ms.normalCooldownSec + "s  (click +30s)", () -> ms.normalCooldownSec = ms.normalCooldownSec >= 900 ? 60 : ms.normalCooldownSec + 30); y += 27;
                add(left,y,w,"Team cooldown: " + ms.teamCooldownSec + "s  (click +60s)", () -> ms.teamCooldownSec = ms.teamCooldownSec >= 3600 ? 300 : ms.teamCooldownSec + 60); y += 27;
                add(left,y,w,"Mission screen reads: " + c.missions.data().syncs, () -> {}); y += 24;
                add(left,y,w,"Count comparisons: " + c.missions.data().compared + "  |  mismatches: " + c.missions.data().mismatches, () -> {}); y += 24;
                List<String> missionLines = c.missions.status();
                if (missionLines.isEmpty()) { add(left,y,w,"No mission data yet — open /missions in-game", () -> {}); y += 24; }
                else {
                    for (String line : missionLines) {
                        String clean = line.replaceAll("§.", "");
                        if (clean.length() > 43) clean = clean.substring(0, 42) + "…";
                        add(left,y,w,clean,() -> {}); y += 24;
                    }
                }
                add(left,y,w,"Open /missions in-game to sync server progress", () -> {});
            }
            case ABILITIES -> {
                add(left,y,w,"Ability cooldown HUD: " + on(h.abilityCooldownHud), () -> h.abilityCooldownHud = !h.abilityCooldownHud); y += 27;
                add(left,y,w,"Tracks all detected ability bossbars", () -> {}); y += 24;
                add(left,y,w,"Position X: " + h.abilityX + "   (click +25)", () -> h.abilityX = Math.min(4000,h.abilityX+25)); y += 27;
                add(left,y,w,"Position X -25", () -> h.abilityX = Math.max(0,h.abilityX-25)); y += 27;
                add(left,y,w,"Position Y: " + h.abilityY + "   (click +25)", () -> h.abilityY = Math.min(4000,h.abilityY+25)); y += 27;
                add(left,y,w,"Position Y -25", () -> h.abilityY = Math.max(0,h.abilityY-25)); y += 27;
                add(left,y,w,"Fine adjust X +1", () -> h.abilityX = Math.min(4000,h.abilityX+1)); y += 27;
                add(left,y,w,"Fine adjust X -1", () -> h.abilityX = Math.max(0,h.abilityX-1)); y += 27;
                add(left,y,w,"Fine adjust Y +1", () -> h.abilityY = Math.min(4000,h.abilityY+1)); y += 27;
                add(left,y,w,"Fine adjust Y -1", () -> h.abilityY = Math.max(0,h.abilityY-1)); y += 27;
                add(left,y,w,"Scale: " + String.format("%.1f",h.abilityScale) + "  (click to cycle)", () -> h.abilityScale = h.abilityScale >= 1.8 ? 0.7 : h.abilityScale + 0.1); y += 27;
                add(left,y,w,"Reset position", () -> {h.abilityX=8;h.abilityY=58;h.abilityScale=1.0;}); y += 27;
                add(left,y,w,"Remove ability HUD", () -> h.abilityCooldownHud = false);
            }
            case GENERAL -> {
                add(left,y,w,"Chat readout: " + on(c.settings.chatReadout), () -> c.settings.chatReadout = !c.settings.chatReadout); y += 27;
                add(left,y,w,"Debug logging: " + on(c.settings.debugLog), () -> c.settings.debugLog = !c.settings.debugLog); y += 27;
                add(left,y,w,"Module detection: " + on(c.settings.moduleDetection), () -> c.settings.moduleDetection = !c.settings.moduleDetection); y += 27;
                add(left,y,w,"Save settings now", c::saveAll); y += 27;
                add(left,y,w,"Mining route: add waypoint at current position", TechMinesMod::addMiningWaypoint); y += 27;
                add(left,y,w,"Waypoints saved: " + TechMinesMod.miningWaypointCount(), () -> {}); y += 27;
                add(left,y,w,"Clear mining waypoints", TechMinesMod::clearMiningWaypoints); y += 27;
                add(left,y,w,"Area mining test: B = first corner, V = second corner", () -> {}); y += 27;
                add(left,y,w,"Press M to start/stop automated area mining", () -> {});
            }
        }
        contentRows = rows.size();
        int viewportHeight = panelH - 72 - 52 - 8;
        int contentHeight = rows.isEmpty() ? 0 : rows.get(rows.size() - 1).y + 22 - (panelY + 78 - scroll);
        maxScroll = Math.max(0, contentHeight - viewportHeight);
        int clamped = Math.max(0, Math.min(maxScroll, scroll));
        if (!rebuilding && clamped != scroll) {
            scroll = clamped;
            rebuilding = true;
            rebuildRows();
            rebuilding = false;
            return;
        }
        add(Math.max(18,panelX+12),panelY+panelH-43,108,"← Back",() -> { tab = Tab.OVERVIEW; scroll = 0; });
        add(panelX+panelW()-120,panelY+panelH-43,108,"Save & close",() -> { c.saveAll(); onClose(); });
    }

    private int panelW() { return 430; }
    private void add(int x,int y,int w,String label,Runnable action) { rows.add(new Row(x,y,w,22,label,action)); }
    private static String on(boolean b) { return b ? "ON" : "OFF"; }
    private static String nextColor(String c) {
        String[] colours={"#FFFFFF","#E6E6E6","#AAAAAA","#777777","#555555","#222222","#000000",
                "#FF5555","#FF8888","#AA0000","#800000","#FFAA00","#FFD166","#FFFF55","#AAAA00",
                "#55FF55","#00AA00","#006600","#55FFFF","#00AAAA","#006666","#55AAFF","#0088FF",
                "#5555FF","#0000AA","#AA88FF","#FF55FF","#AA00AA","#FFAAFF","#FFD5A6","#A66A42","#55AA88"};
        for(int i=0;i<colours.length;i++) if(colours[i].equalsIgnoreCase(c)) return colours[(i+1)%colours.length];
        return colours[0];
    }
    private static void cycleAllColors(TechMinesCore c) {
        for(String id:HudModel.defaultOrder(c)) if(id.startsWith("capsule:") || id.equals("modules") || id.equals("credits") || id.equals("dungeonCredits"))
            c.hud.itemColors.put(id,nextColor(c.hud.itemColors.getOrDefault(id,"#55FFFF")));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g,mouseX,mouseY,partialTick);
        int panelW=430, panelH=Math.min(height-24,390), x=(width-panelW)/2, y=(height-panelH)/2;
        g.fill(0,0,width,height,0xA9000000);
        g.fill(x,y,x+panelW,y+panelH,0xF0181D2A);
        g.fill(x,y,x+panelW,y+2,0xFF36DCE8);
        g.text(font,"TECHMINES  /  CENTRAL CONTROL",x+16,y+12,0xFF55FFFF,true);
        g.text(font,"Configure overlays, tracking and colours",x+16,y+27,0xFFB7C5D8,true);
        String[] tabs={"Home","HUD","Drops","Missions","Abilities","General"};
        Tab[] ids=Tab.values();
        int tx=x+14;
        for(int i=0;i<tabs.length;i++) {
            int tw=63, ty=y+47;
            int col=tab==ids[i]?0xFF245D70:0xFF303849;
            g.fill(tx,ty,tx+tw,ty+20,col);
            g.text(font,tabs[i],tx+5,ty+6,tab==ids[i]?0xFFFFFFFF:0xFFB8C3D3,true);
            tx+=tw+3;
        }
        g.fill(x+12,y+72,x+panelW-12,y+panelH-52,0x552D3545);
        for(Row r:rows) {
            if(r.y<y+73 || r.y>y+panelH-54) continue;
            boolean hover=mouseX>=r.x && mouseX<=r.x+r.w && mouseY>=r.y && mouseY<=r.y+r.h;
            g.fill(r.x,r.y,r.x+r.w,r.y+r.h,hover?0xFF3A5268:0xFF293343);
            g.text(font,r.label,r.x+7,r.y+7,0xFFF0F4FA,true);
        }
        g.text(font,"Click an option to change it. Changes save automatically.",x+15,y+panelH-35,0xFF9BAABD,true);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int)Math.signum(scrollY) * 27));
        rebuildRows();
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if(event.button() != 0) return super.mouseClicked(event,doubleClick);
        double mx=event.x(), my=event.y();
        int panelW=430, panelH=Math.min(height-24,390), x=(width-panelW)/2, y=(height-panelH)/2;
        String[] tabs={"Home","HUD","Drops","Missions","Abilities","General"};
        Tab[] ids=Tab.values();
        int tx=x+14;
        for(int i=0;i<tabs.length;i++) { if(mx>=tx && mx<=tx+63 && my>=y+47 && my<=y+67) { tab=ids[i]; scroll=0; rebuildRows(); return true; } tx+=66; }
        for(Row r:rows) if(mx>=r.x && mx<=r.x+r.w && my>=r.y && my<=r.y+r.h
                && my>=y+73 && my<=y+panelH-54) { r.action.run(); rebuildRows(); if(core()!=null) core().saveAll(); return true; }
        return super.mouseClicked(event,doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if(event.isEscape()) { if(core()!=null) core().saveAll(); onClose(); return true; }
        return super.keyPressed(event);
    }

    @Override public void onClose() { if(core()!=null) core().saveAll(); Minecraft.getInstance().gui.setScreen(null); }
    @Override public boolean isPauseScreen() { return false; }
}
