# Color Floor (Minecraft 1.21.1 - Fabric, Gradle 9.8+)

Every so often, a color name pops up big on your screen. Stand on a block of that color before the countdown hits zero — because every block that is NOT that color disappears for 10 to 15 seconds!

## Download & Install
1. Go to the **Releases** page on the right side of this repo and download `colorfloor-1.0.0.jar`.
2. Put it inside your `.minecraft/mods/` folder (along with **Fabric Loader** and **Fabric API** for Minecraft **1.21.1**).
3. Launch the game once and `config/colorfloor.json` will appear automatically!

## Build Requirements
- **Gradle 9.8.0 or newer** (configured with `net.fabricmc.fabric-loom-remap` `1.19.3`)
- **Java 25** to run Gradle / Fabric Loom 1.19.3
- *(The mod itself still compiles to **Java 21** bytecode for Minecraft 1.21.1!)*

If you only have **Java 21** installed and don't want to install Java 25, change `loom_version=1.19.3` in `gradle.properties` to `loom_version=1.17.11` (note: Loom 1.17 supports Gradle 9.4+ and Java 21, though installing Java 25 is the safest match for Gradle 9.8.0).

## How to Build Into a `.jar`
1. Check your Java version: `java -version` (you want **25** for Loom 1.19.3).
2. Inside this folder, run:
   ```bash
   gradle build
   ```
3. Grab your finished mod from `build/libs/colorfloor-1.0.0.jar` (not the `-sources.jar`) and drop it in `.minecraft/mods/` along with **Fabric Loader** and **Fabric API** for 1.21.1.

## Config File (`config/colorfloor.json`)
Launch the game once and `config/colorfloor.json` is created automatically inside your Minecraft folder. (A copy of the default config is in `example-config/colorfloor.json`.)

| Setting | Default | What it does |
| --- | --- | --- |
| `enabled` | `true` | Turns rounds on or off |
| `intervalSeconds` | `60` | Seconds between color rounds (minimum `5`) |
| `warningSeconds` | `5` | Seconds the color name shows before blocks disappear (`0` = instant!) |
| `minDisappearSeconds` | `10` | Minimum seconds blocks stay gone |
| `maxDisappearSeconds` | `15` | Maximum seconds blocks stay gone |
| `horizontalRadius` | `16` | How far sideways around each player blocks vanish (max `48`) |
| `verticalUpRadius` | `8` | How far above each player blocks vanish |
| `verticalDownRadius` | `36` | How far below each player blocks vanish |
| `onlyPickNearbyColors` | `true` | Only picks colors that actually exist near players |
| `forceKillIfNotOnColor` | `true` | Kills players not standing on that color after `killDelayTicks` |
| `killDelayTicks` | `20` | Delay before killing unsafe players (`20` ticks = 1 second) |
| `affectCreativeAndSpectator` | `false` | Whether Creative/Spectator players trigger rounds or die |
| `protectBlockEntities` | `true` | Keeps chests, furnaces, signs, etc. safe |
| `protectBedrockAndPortals` | `true` | Keeps bedrock, portals, and command blocks safe |
| `enabledColors` | All 11 colors | Remove any colors you don't want picked |

## In-Game Commands (Requires Cheats / OP)
- `/colorfloor trigger` — starts a round right now
- `/colorfloor restore` — immediately puts all vanished blocks back
- `/colorfloor reload` — reloads `config/colorfloor.json` without restarting
- `/colorfloor pause` / `/colorfloor resume` — pauses or resumes the timer
- `/colorfloor status` — shows current phase, color, and time left
