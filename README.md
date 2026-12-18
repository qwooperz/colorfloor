# Color Floor (Minecraft 1.21.1 - Fabric)

Every so often, a color name pops up big on your screen. Stand on a block of that color before the countdown hits zero — because every block that is NOT that color across your **entire render distance** disappears **all the way down to bedrock** for 10 to 15 seconds! Missing the color never instant-kills you — you simply drop naturally (so you can survive with water clutches, feather falling, or landing on a safe ledge!).

## Download & Install
1. Go to the **Releases** page on the right side of this repo and download `colorfloor-1.2.0.jar`.
2. Put it inside your `.minecraft/mods/` folder (along with **Fabric Loader** and **Fabric API** for Minecraft **1.21.1**).
   - **Single-jar install:** FastAsyncWorldEdit (`worldedit-fabric-mc1.21.1-2.15.1-SNAPSHOT-dist.jar`) is bundled inside `colorfloor-1.2.0.jar` via Fabric jar-in-jar, so you do **not** need to install a second jar.
   - For the **top-left HUD countdown**, install the mod on the client too (dedicated servers still let vanilla clients join safely, they just won't see the top-left HUD box).
3. Launch the game once and `config/colorfloor.json` will appear automatically!
   - *Upgrading from an older version?* Delete your old `config/colorfloor.json` to get the new defaults (old removed fields are also ignored and stripped automatically on reload).

## Config File (`config/colorfloor.json`)
A copy of the default config is also in `example-config/colorfloor.json`.

| Setting | Default | What it does |
| --- | --- | --- |
| `enabled` | `true` | Turns rounds on or off |
| `intervalSeconds` | `60` | Seconds between color rounds when using a fixed interval (minimum `5`) |
| `randomInterval` | `false` | Picks a random wait time between `minRandomIntervalSeconds` and `maxRandomIntervalSeconds` (hides the top-left next-interval countdown) |
| `minRandomIntervalSeconds` | `20` | Shortest random wait between rounds (minimum `5`) |
| `maxRandomIntervalSeconds` | `120` | Longest random wait between rounds |
| `showCountdown` | `true` | Shows the countdown box in the top-left corner |
| `warningSeconds` | `5` | Seconds the color name shows before blocks disappear (`0` = instant!) |
| `minDisappearSeconds` | `10` | Minimum seconds blocks stay gone |
| `maxDisappearSeconds` | `15` | Maximum seconds blocks stay gone |
| `useRenderDistance` | `true` | Matches the server's render/view distance in blocks (capped at `512`) instead of using a fixed `horizontalRadius` |
| `horizontalRadius` | `160` | Sideways radius in blocks around each player when `useRenderDistance` is `false` (range `4`–`512`) |
| `disappearDownToBedrock` | `true` | Clears blocks all the way down to world bottom (bedrock) instead of stopping at `verticalDownRadius` |
| `verticalUpRadius` | `8` | How far above each player blocks vanish |
| `verticalDownRadius` | `36` | How far below each player blocks vanish (only used when `disappearDownToBedrock` is `false`) |
| `onlyPickNearbyColors` | `true` | Only picks colors that actually exist near players |
| `affectCreativeAndSpectator` | `false` | Whether Creative/Spectator players trigger rounds |
| `protectBlockEntities` | `true` | Keeps chests, furnaces, signs, etc. safe |
| `protectBedrockAndPortals` | `true` | Keeps bedrock, portals, and command blocks safe |
| `enabledColors` | All 11 colors | Remove any colors you don't want picked |

## In-Game Commands (Requires Cheats / OP)
- `/colorfloor interval set <seconds>` — sets a fixed interval (min `5`) and disables random intervals
- `/colorfloor interval random` — enables random intervals (hides the next-interval countdown)
- `/colorfloor interval random <true|false>` — turns random intervals on or off
- `/colorfloor interval random range <minSeconds> <maxSeconds>` — sets the random interval range and turns random intervals on
- `/colorfloor countdown` — toggles the top-left countdown HUD on/off
- `/colorfloor countdown <true|false>` — explicitly turns the top-left countdown HUD on or off
- `/colorfloor trigger` — starts a round right now
- `/colorfloor restore` — immediately puts all vanished blocks back
- `/colorfloor reload` — reloads `config/colorfloor.json` without restarting
- `/colorfloor pause` / `/colorfloor resume` — pauses or resumes the timer
- `/colorfloor status` — shows current phase, interval mode, countdown status, color, and time left

## Building Locally
- Configured for **Gradle 9.8.0+**, **Java 25** (to run Gradle/Loom `1.19.3`), and compiles to **Java 21** bytecode for Minecraft `1.21.1`.
- Run `gradle build` (or `./gradlew build`), then grab `build/libs/colorfloor-1.2.0.jar`.
