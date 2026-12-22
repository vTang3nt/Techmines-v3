# TechMines Utility (Fabric)

This project is currently configured for Minecraft 26.2, Fabric Loader 0.20.1, Fabric API 0.161.0+26.2 and Java 25.

## Central configuration screen

Press **K** in-game to open the TechMines central configuration screen. Settings are saved in `config/techmines/` (HUD, general and mission settings are stored separately).

The existing `/tm` commands, dungeon tracking, drop counters, Dungeon Frenzy tracking and Auto Fish implementation are retained.

## Current additions in this build

- Central GUI with Overview, Dungeon HUD, Drops, Missions, Abilities and General tabs.
- HUD enable/background/title/scale/opacity/anchor/position controls.
- 32-colour preset palette for per-drop counters, plus global HUD text, value, title and background colours.
- Toggleable wave-cleared on-screen notification.
- Ability cooldown overlay that reads boss-bar labels in the `Ability Name - Ns` format; its position, scale and visibility are configurable and rendered independently from the main statistics HUD.
- Boss reward detection correlates a matching boss bar disappearing, a recent local attack on that named entity, and a matching reward item entering the local inventory. It is a best-effort client-side check, not server-authoritative.
- Mining mission progress uses successful local client block-break events, so a blast effect removing extra blocks does not multiply the local count.
- Mission tab shows the last captured mission lanes, sync/comparison counts, tracker toggle, team-mission toggle and estimated cooldown settings.
- Guild Missions capture reads item names and tooltip/lore from the missions inventory. It requests `/mission` automatically every 30 seconds when no boss bar is active and no screen is open, captures the opened inventory, then closes the screen it opened. It does not send the command while a boss bar is active; the server remains authoritative and may still reject a request if its combat state differs. Team missions are excluded unless enabled.
- Raw mission-screen text and comparison details are written to `config/techmines/missions_dump.txt` and `missions.log` for troubleshooting.

## Build

Use Java 25 and run `gradle build` with Gradle compatible with Fabric Loom 1.19-SNAPSHOT.

## Missions

The Missions tab also has separate HUD visibility toggles for Mining, Boss, Misc, Team and Global mission lines. These visibility toggles do not disable mission tracking.

## Custom capsule detection

Use `/tm capsule add <exact name>` to register a capsule (for example `/tm capsule add Gumdrop Capsule`). The rule is saved in `config/techmines/detection.json`, added to the HUD and statistics automatically, and matches the exact capsule name case-insensitively. Use `/tm capsule list` to see registered names or `/tm capsule remove <id>` to remove a custom entry.

## Inventory slot locks

Open a normal inventory or container and middle-click a slot in your own 36-slot inventory to toggle its lock. A cyan marker is drawn on locked slots. Locked slots block direct clicks, drag placement, shift-click transfers, drop-key actions, hotbar number-key swaps and offhand swaps. Q and F are also blocked in normal gameplay when the selected hotbar slot is locked. Lock data is saved in `config/techmines/locked-slots.json`; locks apply to the slot, not the item.

## Mining Test Helper (authorised test servers)

Press **M** to toggle the Mining Test helper. While enabled, it holds the game's normal attack/mining input. You steer and fly manually; it does not navigate the mine or automate flight paths. Press **M** again to stop. Opening a menu, disconnecting, or leaving the world stops it and releases the attack input. This helper is not designed to conceal automation or bypass anti-cheat.

## Mining waypoint test helper
Open TechMines with K, go to General, and click “Mining route: add waypoint at current position” at each point in the mine. Click “Clear mining waypoints” to reset the route. Press M to start or stop. The helper flies toward the saved points in the order they were added while holding the normal mine input. It stops if a menu opens or the player leaves the world. Use only where automated mining is permitted.
