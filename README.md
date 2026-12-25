# Color Floor

**Think fast, find the color, or fall to bedrock!**

Every so often, a color name pops up on your screen with a short countdown. Before the timer hits zero, you need to stand on a block of that color—because **every other block around you vanishes all the way down to bedrock** for 10 to 15 seconds!

Don't worry, missing the color doesn't instant-kill you. You just fall normally, so you can still save yourself with a water bucket clutch, Feather Falling boots, or a lucky landing!

## Preview

| Color Warning & Countdown | Everything Gone to Bedrock |
| :---: | :---: |
| <img width="2193" height="1237" alt="Screenshot_20261225_215127" src="https://github.com/user-attachments/assets/e0f16ef5-7d48-4f00-91c4-1a9a1549b1f0" /> | <img width="2197" height="1239" alt="Screenshot_20261225_215151" src="https://github.com/user-attachments/assets/a2c68195-dac9-4bdf-8854-d93d3c9a547c" /> |

## How to Install
1. Click **Releases** on the right side of this page and download the file that matches your Minecraft version and mod loader:

   **Fabric:**
   - `colorfloor-fabric-1.5.1+mc1.21.1.jar` *(requires FastAsyncWorldEdit / WorldEdit installed separately)*
   - `colorfloor-fabric-1.5.1+mc1.21.4.jar`
   - `colorfloor-fabric-1.5.1+mc1.21.5.jar`
   - `colorfloor-fabric-1.5.1+mc1.21.8.jar`
   - `colorfloor-fabric-1.5.1+mc1.21.11.jar`
   - `colorfloor-fabric-1.5.1+mc26.1.2.jar` *(Java 25+)*
   - `colorfloor-fabric-1.5.1+mc26.2.jar` *(Java 25+)*
   - `colorfloor-fabric-1.5.1+mc26.3.jar` *(Java 25+)*
   - `colorfloor-fabric-1.5.1+mc26.4.1.jar` *(Java 25+)*

   **Forge:**
   - `colorfloor-forge-1.5.1+mc1.19.2.jar` *(Forge 43+, Java 17+)*
   - `colorfloor-forge-1.5.1+mc1.20.1.jar` *(Forge 47+, Java 17+)*
   - `colorfloor-forge-1.5.1+mc1.20.4.jar` *(Forge 49+, Java 17+)*
   - `colorfloor-forge-1.5.1+mc1.21.1.jar` *(Forge 52+, Java 21+)*

2. Drop the `.jar` file into your `.minecraft/mods/` folder.
   - **Fabric** players also need **Fabric Loader** and **Fabric API**.
   - **Forge** players just need the matching **Forge** version.
   - **Playing on a server?** Vanilla players can still join without installing anything! They just won't see the little countdown box in the top-left corner.
3. Launch Minecraft and have fun! A settings file (`config/colorfloor.json`) will be created automatically.
   - *Updating from an older version?* You can delete your old `config/colorfloor.json` if you want to start fresh with the newest defaults.

## In-Game Commands
*(Requires cheats enabled or OP on a server)*

- `/colorfloor trigger` — Starts a color round right away!
- `/colorfloor pause` / `/colorfloor resume` — Pauses or unpauses the timer.
- `/colorfloor restore` — Immediately brings all vanished blocks back.
- `/colorfloor status` — Shows the current timer, active color, and settings.
- `/colorfloor countdown` — Turns the top-left countdown box on or off (or use `true` / `false`).
- `/colorfloor interval set <seconds>` — Sets a fixed wait time between rounds (at least 5 seconds).
- `/colorfloor interval random` — Switches to random wait times between rounds (hides the next-round countdown).
- `/colorfloor interval random <true|false>` — Turns random wait times on or off.
- `/colorfloor interval random range <min> <max>` — Sets the shortest and longest random wait time.
- `/colorfloor reload` — Reloads your settings file without restarting the game.

## Customization (Config File)
Want to tweak the chaos? After launching the game once, open `config/colorfloor.json` with Notepad (or any text editor). A default copy is also available in `example-config/colorfloor.json`.

| Setting | Default | What it changes |
| --- | --- | --- |
| `enabled` | `true` | Turns the mod on or off. |
| `intervalSeconds` | `60` | Seconds between rounds (minimum `5`). |
| `randomInterval` | `false` | Makes the wait time random so you never know when it's coming! |
| `minRandomIntervalSeconds` | `20` | Shortest possible random wait (minimum `5`). |
| `maxRandomIntervalSeconds` | `120` | Longest possible random wait. |
| `showCountdown` | `true` | Shows or hides the countdown box in the top-left corner. |
| `warningSeconds` | `5` | How many seconds you get to find the color (`0` = instant drop!). |
| `minDisappearSeconds` | `10` | Shortest time blocks stay gone. |
| `maxDisappearSeconds` | `15` | Longest time blocks stay gone. |
| `useRenderDistance` | `true` | Clears blocks across your whole render distance (up to `512` blocks). |
| `horizontalRadius` | `160` | Custom sideways range (used only if `useRenderDistance` is `false`). |
| `disappearDownToBedrock` | `true` | Clears everything down to bedrock instead of stopping early. |
| `verticalUpRadius` | `8` | How many blocks above you disappear. |
| `verticalDownRadius` | `36` | How many blocks below you disappear (if bedrock clearing is off). |
| `onlyPickNearbyColors` | `true` | Only chooses colors that actually exist near players. |
| `affectCreativeAndSpectator` | `false` | Whether Creative and Spectator players trigger rounds. |
| `protectBlockEntities` | `true` | Keeps chests, furnaces, signs, and storage blocks safe. |
| `protectBedrockAndPortals` | `true` | Keeps bedrock, portals, and command blocks safe. |
| `enabledColors` | All 11 colors | Remove any color you don't want to play with. |

---

<details>
<summary><b>For Developers: Building Locally</b></summary>

- Configured for **Gradle 9.8.0+** and **Java 25** (`1.21.x` targets Java 21 via `net.fabricmc.fabric-loom-remap`; `26.x` targets Java 25 via `net.fabricmc.fabric-loom`).
- Run `./build-all.sh` (or `GRADLE_OFFLINE=0 ./build-all.sh` on first run) to build all 13 jars into `release/`.
- Fabric `1.21.1` only: `./gradlew build` → `build/libs/colorfloor-fabric-1.5.1+mc1.21.1.jar`
- Forge `1.20.1` only: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk forge/1.20.1/gradlew -p forge/1.20.1 build`

</details>

