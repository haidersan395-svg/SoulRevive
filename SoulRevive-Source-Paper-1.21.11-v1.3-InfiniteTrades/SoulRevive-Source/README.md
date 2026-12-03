# SoulRevive 1.1.0 — Paper 1.21.11

Author: **_Nitozs0**

## Requirements
- Paper 1.21.11
- Java 21
- Maven 3.9+

## Revival system
- First death: Spectator; teammates or an operator throw the player's head + Heavy Core into Soul Fire on Soul Sand/Soul Soil.
- Second death: Spectator; teammates or an operator throw the player's head + Netherite Block into Soul Fire.
- Lightning visual effect; player returns in Survival at the fire.
- Third death: ban.
- `/soul reset <player>` resets one player's death count (operator permission).
`/soul reset @a` resets the death count for all known players (saved players + currently online players), clears pending revival states, returns online spectators to Survival, and pardons their SoulRevive name bans.

## Team system
- `/team create <name> <color>` — create a team. Team names may contain spaces when quoted, e.g. `/team create "The Black" green`, which displays as `[The Black] Player`. Colors: black, dark_blue, dark_green, dark_aqua, dark_red, dark_purple, gold, gray, dark_gray, blue, green, aqua, red, light_purple, yellow, white.
- `/team invite <player>` then `/team accept`
- `/team leave` or `/leave team`
- `/team chat` toggles team-only chat
- `/team color <color>`
- Owner commands: `/team kick <player>`, `/team ban <player>`, `/team unban <player>`, `/team mute <player>`, `/team unmute <player>`, `/team hide <player>`, `/team show <player>`
- Operator commands: `/team private on|off` globally locks/unlocks team creation; `/team disable <player>` and `/team enable <player>` blocks/unblocks a player's ability to create teams.
- Only the owner can manage their team. A player can only belong to one team at a time.
- Reviving a dead player requires the helper to be in that player's team, or be an operator.

## Name tag note
The plugin uses Bukkit's built-in scoreboard Team API internally only to display the colored `[Team] Player` name tag. You do not need a separate scoreboard plugin or scoreboard objectives.

## Build
Run `mvn clean package` from this folder. JAR: `target/SoulRevive-1.0.0.jar`.
Copy it to `plugins/` and restart Paper.


## Infinite villager trading (v1.2.0)

Villager trade recipes are assigned the maximum integer use limit (`2147483647`), both for villagers already loaded when the plugin starts and for newly acquired trades. This prevents normal trade exhaustion.
