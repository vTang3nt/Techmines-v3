package dev.techmines.mod;

import dev.techmines.core.ChatSource;
import dev.techmines.core.Clock;
import dev.techmines.core.HudModel;
import dev.techmines.core.TechMinesCore;
import dev.techmines.core.TmCommands;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Thin Minecraft layer. All logic lives in dev.techmines.core (no Minecraft imports there).
 * This class forwards chat to the core, supplies the logged-in username, prints readout lines,
 * runs Auto Fish, and saves on exit.
 */
public final class TechMinesMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("techmines");
    private static TechMinesCore core;
    private static FishingController fishing;
    private static MiningTestController miningTest;
    private static AreaMiningController areaMining;
    private static final ConcurrentLinkedQueue<String> READOUT = new ConcurrentLinkedQueue<>();
    private static int tickCounter;
    private static boolean warnedNoChat;
    private static boolean warnedNoBossBars;
    /** True while WE are adding a line to chat, so our own lines are not processed again. */
    private static boolean internalSend;

    private static final MissionReader MISSION_READER = new MissionReader();
    private static final BossBarReader BOSS_BARS = new BossBarReader();
    private static final BossKillTracker BOSS_KILLS = new BossKillTracker();

    public static TechMinesCore core() { return core; }

    static HudModel.FishingInfo fishingInfo() { return fishing == null ? HudModel.FishingInfo.OFF : fishing.info(); }
    static void addMiningWaypoint() { if (miningTest != null) miningTest.addWaypoint(Minecraft.getInstance()); }
    static void clearMiningWaypoints() { if (miningTest != null) miningTest.clearWaypoints(); }
    static int miningWaypointCount() { return miningTest == null ? 0 : miningTest.waypointCount(); }

    @Override
    public void onInitializeClient() {
        // Force class initialisation so Fabric registers both configurable key mappings.
        TechMinesKeyMappings.init();
        InventoryLocks.init();
        core = new TechMinesCore(FabricLoader.getInstance().getConfigDir().resolve("techmines"), Clock.SYSTEM, LOGGER::info);
        fishing = new FishingController(READOUT::add);
        miningTest = new MiningTestController(READOUT::add);
        areaMining = new AreaMiningController(READOUT::add, FabricLoader.getInstance().getConfigDir());

        // Count only blocks the local player successfully breaks, not extra blocks removed by server-side blast effects.
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
            if (player == Minecraft.getInstance().player) {
                try { core.onBlockMined(state.getBlock().getName().getString()); }
                catch (Throwable t) { LOGGER.error("mining mission update failed", t); }
            }
        });

        // Record a hit only when the attacked entity's name matches a currently displayed boss bar.
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (player == Minecraft.getInstance().player) BOSS_KILLS.onAttack(entity.getName().getString());
            return InteractionResult.PASS;
        });

        // Server/plugin messages (and the action bar, which the core deliberately ignores).
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (internalSend) return;
            handle(message, overlay ? ChatSource.OVERLAY : ChatSource.SYSTEM);
        });
        // Signed vanilla player chat: forwarded only so it can be logged and rejected, never trusted.
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, received) ->
                handle(message, ChatSource.PLAYER));

        // HUD overlay, drawn after the vanilla HUD
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("techmines", "hud"), (graphics, delta) -> {
            try {
                HudRenderer.render(graphics);
                String left = areaMining.timerText();
                if (left != null) graphics.text(Minecraft.getInstance().font, left, 4, graphics.guiHeight() - 12, 0xFF55FFFF, true);
            } catch (Throwable t) { warnHudOnce(t); }
        });

        // /tm and /techmines are handled here and never sent to the server
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            if (!TmCommands.isTmCommand(command)) return true;
            // /tm minetimer <minutes|off> belongs to the miner, so it is handled here.
            String[] words = command.trim().split("\\s+");
            if (words.length >= 2 && words[1].equalsIgnoreCase("minetimer")) {
                String value = words.length == 3 ? words[2] : "";
                if (value.equalsIgnoreCase("off")) areaMining.setTimer(0);
                else if (value.matches("[0-9]{1,4}")) areaMining.setTimer(Integer.parseInt(value));
                else READOUT.add("\u00A7b[TechMines]\u00A7r Usage: /tm minetimer <minutes|off>");
                return false;
            }
            try {
                READOUT.addAll(TmCommands.run(command, core, new TmCommands.FishControl() {
                    @Override public void toggle() { fishing.requestToggle(); }
                    @Override public void setLive(boolean live) { fishing.requestMode(live); }
                }));
            } catch (Throwable t) {
                LOGGER.error("TechMines command failed", t);
                READOUT.add("\u00A7c[TechMines] that command failed, see the game log");
            }
            return false;
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (++tickCounter % 20 == 0) {
                try { core.heartbeat(client.player != null); core.tick(); } catch (Throwable t) { LOGGER.error("tick failed", t); }
            }
            try { fishing.tick(client, core.settings); } catch (Throwable t) { LOGGER.error("auto fish tick failed", t); }
            try { areaMining.tick(client); } catch (Throwable t) { LOGGER.error("automated area mining tick failed", t); }
            try {
                if (client.player != null && TechMinesKeyMappings.OPEN_GUI.consumeClick()) {
                    client.gui.setScreen(new TechMinesScreen());
                }
            } catch (Throwable t) { LOGGER.error("GUI hotkey failed", t); }
            try {
                if (client.player != null && TechMinesKeyMappings.TOGGLE_HUD.consumeClick()) {
                    core.hud.enabled = !core.hud.enabled;
                    core.saveHud();
                    READOUT.add("\u00A7b[TechMines]\u00A7r HUD " + (core.hud.enabled ? "\u00A7aON" : "\u00A7cOFF"));
                }
            } catch (Throwable t) { LOGGER.error("HUD hotkey failed", t); }
            if (client.player != null) {
                try {
                    List<BossBarReader.Bar> bars = BOSS_BARS.bars(client);
                    if (bars == null && !warnedNoBossBars) {
                        warnedNoBossBars = true;
                        LOGGER.warn("TechMines could not read the Minecraft boss-bar overlay; boss-kill tracking is unavailable. See config/techmines/abilities.log");
                    }
                    BOSS_KILLS.tick(client, bars, core, READOUT::add);
                    try { MISSION_READER.tick(client, core, bars == null || !bars.isEmpty()); }
                    catch (Throwable t) { LOGGER.error("missions tick failed", t); }
                    if (tickCounter % 5 == 0 && bars != null) {
                        List<String> titles = bars.stream().map(BossBarReader.Bar::title).toList();
                        core.abilityUpdate(titles);
                    }
                } catch (Throwable t) { LOGGER.error("boss bar / kill tracking failed", t); }
            } else {
                try { BOSS_KILLS.tick(client, null, core, READOUT::add); } catch (Throwable t) { LOGGER.error("boss tracker reset failed", t); }
            }
            if (client.player != null) {
                String line;
                while ((line = READOUT.poll()) != null) send(client, Component.literal(line));
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> core.shutdown());
        LOGGER.info("TechMines loaded; data in config/techmines");
    }

    private static boolean warnedHud;

    private static void warnHudOnce(Throwable t) {
        if (warnedHud) return;
        warnedHud = true;
        LOGGER.error("TechMines HUD failed to draw", t);
    }

    private static void handle(Component message, ChatSource source) {
        try {
            Minecraft mc = Minecraft.getInstance();
            String user = mc.getUser() == null ? null : mc.getUser().getName();
            List<String> out = core.onChat(message.getString(), source, user);
            READOUT.addAll(out);
        } catch (Throwable t) {
            LOGGER.error("TechMines failed to process a chat message", t);
        }
    }

    /** Prints a line to the local chat. Tries several method names so it survives Minecraft renames. */
    private static void send(Minecraft mc, Component text) {
        boolean was = internalSend;
        internalSend = true;
        try {
            if (call(mc.player, new String[]{"sendSystemMessage"}, text)) return;
            if (!warnedNoChat) {
                warnedNoChat = true;
                LOGGER.warn("TechMines could not print to chat; lines are only in the log. Message: {}", text.getString());
            }
        } finally {
            internalSend = was;
        }
    }

    private static boolean call(Object target, String[] names, Component text) {
        if (target == null) return false;
        for (String name : names) {
            for (Method m : target.getClass().getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isAssignableFrom(text.getClass())) {
                    try { m.invoke(target, text); return true; } catch (Throwable ignored) { }
                }
            }
        }
        return false;
    }
}
