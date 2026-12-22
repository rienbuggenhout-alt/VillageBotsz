# Village Bots (Minecraft 1.20.1, Forge 47+)

A civilization simulator: bots with memories, families and ambitions build villages that grow into cities, elect leaders, trade, form alliances, go to war and write their own history, also while you are far away.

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
| `/bots info` | All villages and where they are. |
| `/bots village`, `list`, `economy`, `technology`, `leader`, `diplomacy` | Reports on the nearest village. Add a name for another one: `/bots leader Oakford`. |
| `/bots history [number]` | The latest events in the world. |
| `/bots chronicle` | Gives you the history as a book. |
| `/bots debug days <1-50>` | Simulates days instantly, to see what happens. |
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

## How the world works

- **People** have a character (ambitious, careful, brave, greedy, curious, loyal) that decides which jobs they like, how they vote and whether they flee or fight. They remember events, make friends and enemies, marry, have children and die of old age.
- **Villages** grow from settlement to hamlet, village, developed village, town and city. Every stage needs people, buildings and knowledge, and unlocks more.
- **Leaders** are chosen by influence, election or force. Unhappy villages rebel or split in two.
- **Diplomacy**: villages trade what they have too much of, sign treaties, demand tribute and declare war for a reason you can read in `/bots diplomacy` and `/bots history`.
- **Armies** attack you if you hurt their people, or if their leader is greedy, ambitious or brave and you aren't their friend. Supplies, saying "peace" or `/bots peace` stop that.
- **Far away** villages are calculated once per Minecraft day. When you come back, everything they built is placed for real.

## Settings

`config/villagebots-common.toml`: speed, chattiness, limits on people and villages, war mode, raid interval and range.

## Good to know

- The world itself must be running: single-player stops when you pause or quit.
- They dig and build in your world. They avoid player-made blocks, but try it in a new world or make a backup first.
- Village supplies are a shared counter (see `/bots info`), not items in the chests.

## Roadmap

Done in 2.0: memories and character, families, village stages, leaders and governments, economy and trade between villages, research, diplomacy, wars with causes and consequences, history, simulation without loaded chunks.

Not done yet: a graphical village screen, custom animations and sounds, walking merchants and ambassadors you can meet, trading with villages, hiring mercenaries, becoming leader yourself, exploration by curious bots, scouts and commanders, more building styles, upgrading existing buildings.
