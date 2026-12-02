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
- Guild Missions capture reads item names and tooltip/lore from the open missions inventory. The server remains the source of truth: open `/missions` to sync; local progress is compared against the next server read. Team missions are excluded unless enabled.
- Raw mission-screen text and comparison details are written to `config/techmines/missions_dump.txt` and `missions.log` for troubleshooting.

## Build

Use Java 25 and run `gradle build` with Gradle compatible with Fabric Loom 1.19-SNAPSHOT.
