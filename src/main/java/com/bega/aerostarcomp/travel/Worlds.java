package com.bega.aerostarcomp.travel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * The worlds a Dimensional Drive can reach and the rules for travelling between them.
 *
 * <p>The rules, in one place so they are easy to change:
 * <ul>
 *   <li>From a surface, the drive only goes straight up: to the orbit above it. No Star Map needed.</li>
 *   <li>From an orbit with no Star Map (or the map of the world below), it goes down to that world.</li>
 *   <li>From an orbit with any other Star Map, it goes to that world's orbit. The Moon has no orbit
 *       dimension in Northstar, so a Moon map arrives above the Moon's surface.</li>
 *   <li>Leaving one planet for another needs an Interplanetary Navigator on the ship.</li>
 * </ul>
 *
 * <p>Northstar's dimensions are referred to by id, never through Northstar's classes, so a
 * Northstar update that moves its code around cannot break this mod.
 *
 * <p>More worlds can be added without touching this file: see {@link WorldsConfig}.
 */
public final class Worlds {
   /** Height a ship has to climb above to leave a surface. */
   public static final int LAUNCH_ALTITUDE = 1750;
   /** Height a ship has to climb above to leave an orbit for another world. */
   public static final int ESCAPE_ALTITUDE = 600;
   /** Height below which anything in an orbit falls to the world underneath. */
   public static final int REENTRY_ALTITUDE = 20;

   /**
    * @param name        short name, also used in lang keys ("gui.aerostarcomp.planet.<name>") and by /drivetransfer
    * @param dimension   the dimension itself
    * @param orbit       true for an orbit, false for a surface
    * @param system      the planet this world belongs to; the Moon belongs to "earth"
    * @param counterpart for a surface: the orbit a ship climbs to. For an orbit: the surface underneath, or
    *                    null for an orbit with nothing below it, which can then only be left with a Star Map
    * @param mapArrival  where a Star Map of this world takes a ship; null if this world has no Star Map
    */
   public record World(String name, ResourceKey<Level> dimension, boolean orbit, String system, String counterpart, String mapArrival) {
   }

   /** When an armed drive fires: once the ship is above, or below, a height. */
   public record Trigger(int altitude, boolean above) {
      public boolean reached(double shipY) {
         return this.above ? shipY >= this.altitude : shipY < this.altitude;
      }
   }

   private static final Map<String, World> BY_NAME = new LinkedHashMap<>();
   /** Downward pull on ships, in blocks per second squared, for the orbits that have one (config file). */
   private static final Map<String, Double> SHIP_GRAVITY = new LinkedHashMap<>();
   /** How strongly such an orbit steadies ships; 1 where nothing is set (config file). */
   private static final Map<String, Double> SHIP_STEADYING = new LinkedHashMap<>();

   static {
      surface("earth", Level.OVERWORLD, "earth", "earth_orbit", "earth_orbit");
      orbit("earth_orbit", northstar("earth_orbit"), "earth", "earth");
      // No orbit of its own: ships leave the Moon for Earth orbit and arrive above its surface.
      surface("moon", northstar("moon"), "earth", "earth_orbit", "moon");
      surface("mars", northstar("mars"), "mars", "mars_orbit", "mars_orbit");
      orbit("mars_orbit", northstar("mars_orbit"), "mars", "mars");
      surface("venus", northstar("venus"), "venus", "venus_orbit", "venus_orbit");
      orbit("venus_orbit", northstar("venus_orbit"), "venus", "venus");
      surface("mercury", northstar("mercury"), "mercury", "mercury_orbit", "mercury_orbit");
      orbit("mercury_orbit", northstar("mercury_orbit"), "mercury", "mercury");
      // Worlds added by the modpack. Read here, before anything asks which Star Maps exist.
      WorldsConfig.load();
   }

   private Worlds() {
   }

   private static ResourceKey<Level> northstar(String path) {
      return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("northstar", path));
   }

   private static void surface(String name, ResourceKey<Level> dimension, String system, String orbitAbove, String mapArrival) {
      BY_NAME.put(name, new World(name, dimension, false, system, orbitAbove, mapArrival));
   }

   private static void orbit(String name, ResourceKey<Level> dimension, String system, String surfaceBelow) {
      BY_NAME.put(name, new World(name, dimension, true, system, surfaceBelow, null));
   }

   /**
    * Adds a world. Meant for {@link WorldsConfig}; must happen before items are registered, because
    * every world with a map arrival gets a Star Map item.
    *
    * @return false if the name is already taken
    */
   public static boolean register(String name, ResourceKey<Level> dimension, boolean orbit, String system, String counterpart, String mapArrival) {
      if (BY_NAME.containsKey(name)) {
         return false;
      }

      BY_NAME.put(name, new World(name, dimension, orbit, system, counterpart, mapArrival));
      return true;
   }

   public static World byName(String name) {
      return name == null ? null : BY_NAME.get(name);
   }

   public static World byDimension(ResourceKey<Level> dimension) {
      if (dimension == null) {
         return null;
      }

      for (World world : BY_NAME.values()) {
         if (world.dimension().equals(dimension)) {
            return world;
         }
      }

      return null;
   }

   /** Every world name, for command suggestions. */
   public static List<String> names() {
      return new ArrayList<>(BY_NAME.keySet());
   }

   /** The worlds a Star Map exists for. */
   public static List<String> mapTargets() {
      List<String> out = new ArrayList<>();

      for (World world : BY_NAME.values()) {
         if (world.mapArrival() != null) {
            out.add(world.name());
         }
      }

      return out;
   }

   public static List<World> orbits() {
      List<World> out = new ArrayList<>();

      for (World world : BY_NAME.values()) {
         if (world.orbit()) {
            out.add(world);
         }
      }

      return out;
   }

   /**
    * Where an armed drive would take its ship.
    *
    * @param current   the dimension the ship is in
    * @param mapTarget the world named by the Star Map in the drive ("mars"), or null if the slot is empty
    * @return the destination, or null if there is none (an unknown dimension with no map, or an unknown map)
    */
   public static World destination(ResourceKey<Level> current, String mapTarget) {
      World here = byDimension(current);
      World mapped = byName(mapTarget);
      World mapArrival = mapped == null ? null : byName(mapped.mapArrival());
      if (here == null) {
         // A dimension this mod knows nothing about: the only way out is a Star Map.
         return mapArrival;
      }

      if (!here.orbit()) {
         return byName(here.counterpart());
      }

      if (mapped == null || mapped.name().equals(here.counterpart())) {
         return byName(here.counterpart());
      }

      return mapArrival;
   }

   /**
    * On a surface a Star Map is not used yet: the drive only climbs to the orbit above. This is where
    * the map would then lead from that orbit, so the drive can show the whole route.
    *
    * @return the second leg, or null if there is none (no map, not on a surface, or the map leads back here)
    */
   public static World onward(ResourceKey<Level> current, String mapTarget) {
      World here = byDimension(current);
      if (here == null || here.orbit() || byName(mapTarget) == null) {
         return null;
      }

      World firstLeg = destination(current, mapTarget);
      if (firstLeg == null) {
         return null;
      }

      World secondLeg = destination(firstLeg.dimension(), mapTarget);
      return secondLeg == null || secondLeg.name().equals(here.name()) ? null : secondLeg;
   }

   /** The condition an armed drive waits for before it fires. */
   public static Trigger trigger(ResourceKey<Level> current, World destination) {
      World here = byDimension(current);
      if (here != null && here.orbit()) {
         return destination.name().equals(here.counterpart()) ? new Trigger(REENTRY_ALTITUDE, false) : new Trigger(ESCAPE_ALTITUDE, true);
      }

      return new Trigger(LAUNCH_ALTITUDE, true);
   }

   /** Travelling from one planet to another needs an Interplanetary Navigator. Moons count as part of their planet. */
   public static boolean navigatorRequired(ResourceKey<Level> current, World destination) {
      World here = byDimension(current);
      return here == null || !here.system().equals(destination.system());
   }

   /** Ticks between a player's game confirming a jump and the player being sat back down (config file). */
   public static int seatDelayTicks() {
      return WorldsConfig.seatDelayTicks;
   }

   /**
    * The pull on ships in an orbit, in blocks per second squared. 0, the default, is a true orbit: ships
    * float. Sable's own figure for Earth's surface is 11.
    */
   public static double shipGravity(World world) {
      Double pull = world == null ? null : SHIP_GRAVITY.get(world.name());
      return pull == null ? 0.0 : pull;
   }

   /**
    * How strongly an orbit with a pull keeps ships upright and damps their rocking: 1 is the standard
    * strength, 0 turns it off. Only matters where {@link #shipGravity} is above 0.
    */
   public static double shipSteadying(World world) {
      Double strength = world == null ? null : SHIP_STEADYING.get(world.name());
      return strength == null ? 1.0 : strength;
   }

   static void setShipSteadying(String name, double strength) {
      SHIP_STEADYING.put(name, Math.max(0.0, strength));
   }

   static void setShipGravity(String name, double pull) {
      SHIP_GRAVITY.put(name, Math.max(0.0, pull));
   }
}
