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

### Inventory slot locks
Open a normal inventory or container and middle-click a slot in your own inventory to lock it. Middle-click again to unlock it. Locked player-inventory slots are protected from ordinary mouse clicks, shift-clicks, drag placement, drop-key actions and hotbar number-key swaps. Locks are saved in `config/techmines/locked-slots.json` and apply to the slot, not the item.

The Missions tab also has separate HUD visibility toggles for Mining, Boss, Misc, Team and Global mission lines. These visibility toggles do not disable mission tracking.


## Custom capsule tracking

Add a new capsule without editing Java or `detection.json` in-game:

- `/tm capsule add Gumdrop Capsule` — adds the name to drop detection, statistics, and the HUD list.
- `/tm capsule list` — lists configured capsule names and their IDs.
- `/tm capsule remove gumdrop_capsule` — removes a custom capsule type (use its ID from the list).

The drop still needs to arrive in a chat announcement matching one of the configured drop announcement formats, and the announced item name must contain the configured capsule name.
