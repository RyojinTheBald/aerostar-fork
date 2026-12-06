# AeroStar (aocgt fork)

Lets Create Aeronautics ships travel between Northstar's worlds with a Dimensional Drive.
Minecraft 1.21.1, NeoForge 21.1. What differs from the released AeroStar 1.0.1 is in `CHANGES.md`.

## Building

You need JDK 21. Nothing else has to be installed; the `gradlew` script fetches the rest.

1. Copy three jars from the modpack's `mods` folder into `libs/` (the list is in `libs/README.txt`).
2. Open a Command Prompt in this folder and run:

       gradlew build

   The first run downloads Gradle, NeoForge and Minecraft and takes several minutes.
3. The mod is written to `build/libs/AeroStar-1.5.2-aocgt.jar`.

If the build stops with errors, the lines starting with a file name and ending in `error:` are the
ones that matter. Every error is listed in one run.

## Installing

Put the built jar in the `mods` folder and remove any other AeroStar jar. Block and item ids are
unchanged, so existing worlds keep their Dimensional Drives.

## Where things are

| What | Where |
| --- | --- |
| Which worlds exist and how travel between them works | `src/main/java/com/bega/aerostarcomp/travel/Worlds.java` |
| The drive block: arming, checking height, firing | `.../block/entity/DimensionalDriveBlockEntity.java` |
| Moving a ship, its blocks, glue, seats and passengers | `.../transfer/SubLevelDimensionTransfer.java` |
| Zero gravity in orbits, falling out of an orbit | `.../physics/OrbitGravitySystem.java` |
| Star Map items | `.../item/AeroStarCompItems.java` |
| Recipe type that needs a charted Space Atlas | `.../recipe/ChartedStarMapRecipe.java`, `SpaceAtlas.java` |
| `/drivetransfer` (operators only, for testing) | `.../command/DriveTransferCommand.java` |
| Names, textures, models | `src/main/resources/assets/aerostarcomp/` |
| Gravity and air per dimension (read by Sable) | `src/main/resources/data/aerostarcomp/dimension_physics/` |

## Adding a destination

Without changing the mod: put a file named `aerostarcomp-worlds.json` in the game's `config` folder.
The format is described at the top of `travel/WorldsConfig.java`. A world with a `map_arrival` gets a
Star Map item named `aerostarcomp:star_map_<name>`; the pack then supplies that item's model, texture
and name, a name for the world (`gui.aerostarcomp.planet.<name>`), a recipe, and for an orbit a
`dimension_physics` file. The config file has to be the same on the server and on every client.

An orbit can be given a pull on ships with `"ship_gravity"` on its entry in that file (blocks per second
squared; Earth's surface is 11). If it has no world underneath, a ship that sinks out of the bottom is
destroyed.

Where there is a pull, ships are also kept upright and their rocking damped, because nothing a player can
build does that in a vacuum; `"ship_steadying"` on the same entry scales it (1 if left out, 0 for none).

The same file can set how long a seated player waits to be sat back down after a jump:
`"seat_delay_ticks": 20` beside `"worlds"` (see `travel/WorldsConfig.java`). Only the server reads it.

A Star Map recipe can require that the world has been observed first. Use the recipe type
`aerostarcomp:charted_star_map` (see `recipe/ChartedStarMapRecipe.java` for the file format): it is a
shapeless recipe with two more fields, `planet` (Northstar's id for the world) and `required_science`,
and it only works with a Northstar Space Atlas in the grid that holds that much science for the world.
List the atlas among the ingredients. It is not used up.

In the mod itself: add a line to the table at the top of `Worlds.java` and the same resources under
`src/main/resources`.

The version number is in two places: `gradle.properties` and `src/main/resources/META-INF/neoforge.mods.toml`.
