# Village Bots (Minecraft 1.20.1, Forge 47+)

Bots with names, personalities and jobs that chop, mine, farm, fight, build houses, found villages and talk to each other.

## Get the .jar

**Option A: on your own PC**
1. Install Java 17 (https://adoptium.net).
2. Open a terminal in this folder and run `gradlew.bat build` (Windows) or `sh gradlew build` (Mac/Linux). The first run downloads Minecraft and Forge and can take a while.
3. The mod is in `build/libs/`.

**Option B: let GitHub build it**
1. Make a new GitHub repository and upload everything in this folder, including `.github`.
2. Open the Actions tab, wait for "Build mod" to finish and download `villagebots-jar`.

Put the .jar in your `mods` folder. In multiplayer, both the server and the players need it.

## Play

Stand somewhere with trees and fairly flat ground and run `/bots spawn`. Cheats must be on.

| Command | What it does |
|---|---|
| `/bots spawn [1-20]` | Spawns bots (4 by default). They pick a spot and start a village. |
| `/bots info` | Villages, inhabitants, supplies and current building. |
| `/bots speed <1-10>` | Work speed. 3 is normal, 10 is very fast. |
| `/bots supply` | Gives the nearest village a pile of materials. |
| `/bots war <peaceful\|defensive\|aggressive>` | Sets how hostile bots are. Aggressive is the default. |
| `/bots army` | Fills the nearest village's army right away. |
| `/bots attack` | Sends the nearest army after you. You must be in survival mode. |
| `/bots peace` | Ends raids on you; all villages leave you alone for three days. |
| `/bots clear` | Removes all loaded bots. Buildings stay. |

- Right-click a bot to talk. Right-click with wood, stone, iron, diamonds or food to donate the whole stack.
- Sneak + right-click: the bot follows you, or stops following you.
- Chat near a bot or say its name: "Mila, what are you building?", "Finn, build a library", "any news?", "follow me".
- There is also a Bot Spawn Egg in the creative menu.

## Armies

- A village builds barracks, then recruits up to 8 soldiers (every third one is an archer). Recruiting costs food, wood and stone.
- With a smithy, iron and diamonds from the mine become soldier gear. More grinding means a stronger army.
- About 10 minutes after the barracks are done, the army starts raiding survival players within 400 blocks. You get a warning first. After that there is a raid roughly every 20 minutes.
- To stop it: donate supplies until they like you, say "peace" near a bot, use `/bots peace`, or beat the army.
- Villages also go to war with each other. The winner takes a third of the loser's supplies.
- Soldiers don't break your blocks, but they do open wooden doors. On Peaceful difficulty they don't attack players.

## Settings

`config/villagebots-common.toml`: speed, chattiness, population, army size, raid interval and range, stockpile size, and `keepLoadedRadius`.

## Good to know

- Villages keep running while you're far away, because the mod keeps their chunks loaded. The world itself must be running: single-player stops when you pause or quit.
- Each village keeps 81 chunks or more loaded. If the game lags, lower `keepLoadedRadius` to 3 or set `maxVillages` to 2.
- They dig and build in your world. They avoid player-made blocks, but try it in a new world or make a backup first.
- Village supplies are a shared counter (see `/bots info`), not items in the chests.
