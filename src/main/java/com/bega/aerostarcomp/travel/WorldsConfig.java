package com.bega.aerostarcomp.travel;

import com.bega.aerostarcomp.AeroStarComp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Lets a modpack add destinations without changing the mod: reads {@code config/aerostarcomp-worlds.json}.
 *
 * <pre>
 * {
 *   "worlds": [
 *     {
 *       "name": "black_hole",                    lower case letters, digits and _; used in lang keys and item ids
 *       "dimension": "aocgt:black_hole_orbit",   the dimension's id
 *       "orbit": true,                           true: ships float and need a Star Map to leave. false: a surface
 *       "system": "black_hole",                  crossing between different systems needs a navigator (default: the name)
 *       "counterpart": "",                       surface: the orbit above it. orbit: the surface below it, or empty for none
 *       "map_arrival": "black_hole"              where this world's Star Map leads; leave out for no Star Map
 *       "ship_gravity": 22.0                     orbits only: pull on ships, in blocks per second squared. Leave out and
 *                                                ships float. Earth's surface is 11. With a pull and no world underneath,
 *                                                a ship that sinks out of the bottom is destroyed
 *       "ship_steadying": 1.0                    with a pull only: how strongly ships are kept upright and their rocking
 *                                                and bobbing damped. 1 if left out, 0 for none
 *     }
 *   ]
 * }
 * </pre>
 *
 * <p>A world with a "map_arrival" gets an item named {@code aerostarcomp:star_map_<name>}. The pack has to
 * supply its model, texture and name, a name for the world ({@code gui.aerostarcomp.planet.<name>}), a recipe,
 * and for an orbit a Sable {@code dimension_physics} file.
 *
 * <p>Beside "worlds" the file may hold {@code "seat_delay_ticks": 20}: how long after a jump a seated
 * player is sat back down, counted from when their game confirms it is in the new dimension (20 ticks
 * are one second). They are held in place meanwhile. Read by the server only.
 *
 * <p>The file must be the same on the server and on every client, because it decides which items exist.
 */
final class WorldsConfig {
   static final String FILE_NAME = "aerostarcomp-worlds.json";
   /** Ticks between a player's game confirming a jump and the player being sat back down. */
   static int seatDelayTicks = 20;

   private WorldsConfig() {
   }

   static void load() {
      Path file;

      try {
         file = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
         if (!Files.isRegularFile(file)) {
            return;
         }
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Could not look for {}", FILE_NAME, e);
         return;
      }

      try (Reader reader = Files.newBufferedReader(file)) {
         JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
         if (root.has("seat_delay_ticks")) {
            seatDelayTicks = Math.max(1, Math.min(600, root.get("seat_delay_ticks").getAsInt()));
            AeroStarComp.LOGGER.info("{}: players are sat down {} ticks after a jump", FILE_NAME, seatDelayTicks);
         }

         JsonArray worlds = root.getAsJsonArray("worlds");
         if (worlds == null) {
            return;
         }

         for (JsonElement element : worlds) {
            JsonObject entry = element.getAsJsonObject();
            String name = text(entry, "name");
            String dimension = text(entry, "dimension");
            ResourceLocation dimensionId = dimension == null ? null : ResourceLocation.tryParse(dimension);
            if (name == null || !name.matches("[a-z0-9_]+") || dimensionId == null) {
               AeroStarComp.LOGGER.warn("{}: skipped a world with a bad name or dimension: {}", FILE_NAME, entry);
               continue;
            }

            boolean orbit = entry.has("orbit") && entry.get("orbit").getAsBoolean();
            String system = text(entry, "system");
            boolean added = Worlds.register(
               name,
               ResourceKey.create(Registries.DIMENSION, dimensionId),
               orbit,
               system == null ? name : system,
               text(entry, "counterpart"),
               text(entry, "map_arrival")
            );
            if (added && orbit && entry.has("ship_gravity")) {
               Worlds.setShipGravity(name, entry.get("ship_gravity").getAsDouble());
               AeroStarComp.LOGGER.info("{}: ships in '{}' are pulled down at {} blocks per second squared", FILE_NAME, name, entry.get("ship_gravity").getAsDouble());
            }

            if (added && orbit && entry.has("ship_steadying")) {
               Worlds.setShipSteadying(name, entry.get("ship_steadying").getAsDouble());
            }

            if (added) {
               AeroStarComp.LOGGER.info("{}: added world '{}' ({})", FILE_NAME, name, dimensionId);
            } else {
               AeroStarComp.LOGGER.warn("{}: skipped '{}', there is already a world of that name", FILE_NAME, name);
            }
         }
      } catch (Exception e) {
         AeroStarComp.LOGGER.error("Could not read {}; no extra worlds were added", FILE_NAME, e);
      }
   }

   /** A text value, or null if it is missing, null or empty. */
   private static String text(JsonObject entry, String key) {
      if (!entry.has(key) || entry.get(key).isJsonNull()) {
         return null;
      }

      String value = entry.get(key).getAsString().trim();
      return value.isEmpty() ? null : value;
   }
}
