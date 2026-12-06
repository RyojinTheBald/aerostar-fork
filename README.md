# AeroStar (1.1.0-aocgt fork)

Lets Create Aeronautics ships travel between Northstar's worlds with a Dimensional Drive.
Minecraft 1.21.1, NeoForge 21.1. What differs from the released AeroStar 1.0.1 is in `CHANGES.md`.

## Building

You need JDK 21. Nothing else has to be installed; the `gradlew` script fetches the rest.

1. Copy three jars from the modpack's `mods` folder into `libs/` (the list is in `libs/README.txt`).
2. Open a Command Prompt in this folder and run:

       gradlew build

   The first run downloads Gradle, NeoForge and Minecraft and takes several minutes.
3. The mod is written to `build/libs/AeroStar-1.1.0-aocgt.jar`.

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
| `/drivetransfer` (operators only, for testing) | `.../command/DriveTransferCommand.java` |
| Names, textures, models | `src/main/resources/assets/aerostarcomp/` |
| Gravity and air per dimension (read by Sable) | `src/main/resources/data/aerostarcomp/dimension_physics/` |

## Adding a destination

Add a line to the table at the top of `Worlds.java`, a name for it in the lang files
(`gui.aerostarcomp.planet.<name>`), and, for an orbit, a file in `dimension_physics/`.
A world listed with a map arrival gets a Star Map item named `star_map_<name>`, which then needs
a model, a texture and a name.

The version number is in two places: `gradle.properties` and `src/main/resources/META-INF/neoforge.mods.toml`.
