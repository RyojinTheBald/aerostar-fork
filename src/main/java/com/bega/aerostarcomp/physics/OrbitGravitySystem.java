package com.bega.aerostarcomp.physics;

import com.bega.aerostarcomp.AeroStarComp;
import com.bega.aerostarcomp.transfer.SubLevelDimensionTransfer;
import com.bega.aerostarcomp.travel.Worlds;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Makes orbits behave like orbits: ships float there, and whatever sinks below
 * {@link Worlds#REENTRY_ALTITUDE} falls to the world underneath.
 *
 * <p>The original did this for Earth orbit only. It now covers every orbit listed in {@link Worlds}.
 */
public final class OrbitGravitySystem {
   private static final double RETURN_SKY_Y = SubLevelDimensionTransfer.ARRIVAL_ALTITUDE;
   /** A sinking ship is lost this far below the bottom of the world, where the void starts to kill. */
   private static final double LOST_DEPTH = 64.0;
   /** How hard a leaning ship is turned upright: radians per second squared for a ship on its side. */
   private static final double RIGHTING = 20.0;
   /** How fast tipping dies away, per second. With {@link #RIGHTING} this rights a ship without overshoot. */
   private static final double TILT_DAMPING = 9.0;
   /** How fast rising and sinking die away, per second. Light: a falling ship still falls fast. */
   private static final double BOB_DAMPING = 0.5;
   /**
    * How fast sideways drift dies away, per second. Without it a hovering ship kept whatever sideways
    * speed it had picked up and, left in loaded chunks, wandered off for good (seen on 6 Dec). Light
    * enough that sideways thrust still moves the ship: its top speed is four times its acceleration.
    */
   private static final double DRIFT_DAMPING = 0.25;
   private static boolean steadyingFailed;

   private OrbitGravitySystem() {
   }

   /**
    * Sets the pull on ships.
    *
    * <p>In an orbit, gravity on every ship is cancelled, so ships float while players can still walk
    * their decks. An orbit may instead have a pull of its own ({@link Worlds#shipGravity}), which then
    * replaces whatever the dimension's physics file says.
    *
    * <p>Anywhere, a ship that has just arrived floats until its pilot has been sat back down
    * ({@link SubLevelDimensionTransfer#isAwaitingPilot}). The pilot is held still for those seconds and
    * cannot fly; without this a ship with no lift dropped away from under them, and where the pull is
    * strong it would be gone before they had the controls.
    */
   public static void onPrePhysicsTick(ForgeSablePrePhysicsTickEvent event) {
      SubLevelPhysicsSystem physicsSystem = event.getPhysicsSystem();
      ServerLevel level = physicsSystem.getLevel();
      Worlds.World world = Worlds.byDimension(level.dimension());
      boolean orbit = world != null && world.orbit();
      if (!orbit && !SubLevelDimensionTransfer.anyAwaitingPilot()) {
         return;
      }

      double pull = orbit ? Worlds.shipGravity(world) : 0.0;

      ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
      if (container == null) {
         return;
      }

      double timeStep = event.getTimeStep();
      Vector3d gravity = DimensionPhysicsData.getGravity(level);

      for (ServerSubLevel subLevel : container.getAllSubLevels()) {
         if (!subLevel.isRemoved()) {
            boolean held = SubLevelDimensionTransfer.isAwaitingPilot(subLevel);
            if (!orbit && !held) {
               continue;
            }

            // The downward acceleration left acting on this ship.
            double keep = held ? 0.0 : pull;
            MassData massData = subLevel.getMassTracker();
            if (!massData.isInvalid()) {
               Vector3dc centerOfMass = massData.getCenterOfMass();
               if (centerOfMass != null) {
                  double mass = massData.getMass();
                  // Sable takes these forces in the ship's own axes, so the push has to be turned from the
                  // world's axes into the ship's. The original passed it straight through, which is only
                  // right for a ship that is level: tilted, it was pushed off to one side.
                  Vector3d antiGravity = new Vector3d(-gravity.x * mass * timeStep, (-gravity.y - keep) * mass * timeStep, -gravity.z * mass * timeStep);
                  new Quaterniond(subLevel.logicalPose().orientation()).conjugate().transform(antiGravity);
                  QueuedForceGroup levitation = subLevel.getOrCreateQueuedForceGroup(ForceGroups.LEVITATION.get());
                  levitation.applyAndRecordPointForce(centerOfMass, antiGravity);
               }
            }

            if (pull > 0.0 && !held) {
               steady(subLevel, timeStep, Worlds.shipSteadying(world));
            }
         }
      }
   }

   public static void onServerTick(ServerTickEvent.Post event) {
      MinecraftServer server = event.getServer();

      // Ships that sink out of the bottom of an orbit fall to the world below.
      for (Worlds.World orbit : Worlds.orbits()) {
         ServerLevel orbitLevel = server.getLevel(orbit.dimension());
         ServerLevel surface = surfaceBelow(server, orbit);
         if (orbitLevel == null) {
            continue;
         }

         ServerSubLevelContainer container = SubLevelContainer.getContainer(orbitLevel);
         if (container == null) {
            continue;
         }

         if (surface == null) {
            // Nothing underneath. Where there is a pull, what sinks out of the bottom is gone.
            if (Worlds.shipGravity(orbit) > 0.0) {
               loseSunkShips(orbitLevel, container);
            }

            continue;
         }

         // A copy, because a transfer takes the ship out of the list being walked.
         for (ServerSubLevel subLevel : new ArrayList<>(container.getAllSubLevels())) {
            if (!subLevel.isRemoved() && subLevel.logicalPose().position().y() < Worlds.REENTRY_ALTITUDE) {
               SubLevelDimensionTransfer.transfer(subLevel, orbitLevel, surface);
            }
         }
      }

      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         SubLevel tracking = Sable.HELPER.getTrackingSubLevel(player);
         if (player.isNoGravity()) {
            player.setNoGravity(false);
         }

         // A player who is not on a ship and drops out of the bottom of an orbit falls to the world below too.
         if (tracking != null || player.getY() >= Worlds.REENTRY_ALTITUDE) {
            continue;
         }

         Worlds.World here = Worlds.byDimension(player.level().dimension());
         if (here == null || !here.orbit()) {
            continue;
         }

         ServerLevel surface = surfaceBelow(server, here);
         if (surface == null) {
            continue;
         }

         if (surface.dimension().equals(Level.OVERWORLD)) {
            // As in the original: over Earth, come down above the world spawn.
            BlockPos spawn = surface.getSharedSpawnPos();
            player.teleportTo(surface, spawn.getX() + 0.5, RETURN_SKY_Y, spawn.getZ() + 0.5, player.getYRot(), player.getXRot());
         } else {
            player.teleportTo(surface, player.getX(), RETURN_SKY_Y, player.getZ(), player.getYRot(), player.getXRot());
         }
      }
   }

   /**
    * Keeps a ship in an orbit with a pull the right way up, and takes the swing out of it.
    *
    * <p>Held up by thrusters alone, with no air, a ship has nothing to stop it rocking: every push that is
    * a little off centre tips it, and the redstone sensors a player has for correcting that answer too
    * late to do anything but make it worse (tried on 6 Dec; the ship rocked harder and harder until it
    * went over). So the orbit does the steadying, as a strong tide would: the ship is turned keel-down,
    * its tipping is damped, and so are its bobbing up and down and its sideways drift. Turning about the
    * vertical is left alone.
    * What is left to the crew is the hard part that can be solved: enough thrust, and holding a height.
    *
    * <p>The changes are made to the ship's speeds directly, so ships of every size and weight respond
    * alike.
    */
   private static void steady(ServerSubLevel subLevel, double timeStep, double strength) {
      if (strength <= 0.0) {
         return;
      }

      try {
         RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
         if (handle == null || !handle.isValid()) {
            return;
         }

         // Which way the ship's own "up" points, and the turn that would bring it back to the world's.
         Vector3d up = subLevel.logicalPose().orientation().transform(new Vector3d(0.0, 1.0, 0.0));
         Vector3d righting = new Vector3d(up).cross(0.0, 1.0, 0.0);
         double lean = righting.length();
         if (up.y < 0.0) {
            // More than a quarter turn over: turn back at full strength, about whichever axis it fell.
            if (lean < 1.0E-6) {
               righting.set(1.0, 0.0, 0.0);
            } else {
               righting.div(lean);
            }
         }

         Vector3d spin = handle.getAngularVelocity(new Vector3d());
         Vector3d speed = handle.getLinearVelocity(new Vector3d());
         Vector3d turn = righting.mul(RIGHTING * strength * timeStep)
            .sub(spin.x * TILT_DAMPING * strength * timeStep, 0.0, spin.z * TILT_DAMPING * strength * timeStep);
         Vector3d push = new Vector3d(
            -speed.x * DRIFT_DAMPING * strength * timeStep, -speed.y * BOB_DAMPING * strength * timeStep, -speed.z * DRIFT_DAMPING * strength * timeStep
         );
         handle.addLinearAndAngularVelocity(push, turn);
      } catch (Throwable t) {
         if (!steadyingFailed) {
            steadyingFailed = true;
            AeroStarComp.LOGGER.warn("Could not steady a ship; ships in orbits with a pull will not be kept upright", t);
         }
      }
   }

   /**
    * Destroys ships that have fallen out of the bottom of an orbit with a pull and no world below it.
    * Anyone aboard is put off at the ship's position first, far enough down for the void to take them;
    * left in their seats they would sit unharmed in the ship's stored blocks for ever.
    */
   private static void loseSunkShips(ServerLevel level, ServerSubLevelContainer container) {
      double lostBelow = level.getMinBuildHeight() - LOST_DEPTH;

      for (ServerSubLevel subLevel : new ArrayList<>(container.getAllSubLevels())) {
         if (subLevel.isRemoved()) {
            continue;
         }

         Vector3dc position = subLevel.logicalPose().position();
         if (position.y() >= lostBelow) {
            continue;
         }

         for (ServerPlayer player : new ArrayList<>(level.players())) {
            Entity vehicle = player.getVehicle();
            boolean aboard = Sable.HELPER.getTrackingSubLevel(player) == subLevel || vehicle != null && Sable.HELPER.getContaining(vehicle) == subLevel;
            if (aboard) {
               player.stopRiding();
               player.teleportTo(level, position.x(), position.y(), position.z(), player.getYRot(), player.getXRot());
            }
         }

         AeroStarComp.LOGGER
            .info(
               "Ship {} sank out of the bottom of {} and is lost",
               subLevel.getUniqueId(),
               level.dimension().location()
            );
         container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
      }
   }

   /**
    * In an orbit that pulls on ships, blocks can only be placed on ships. A block placed in open space
    * belongs to the world, and those never fall: a Deployer setting one down beside its ship would be
    * the start of a platform that stays up for nothing.
    *
    * <p>This covers everything placed by using an item, by a player or by a machine acting as one. Players
    * in creative mode are let through, for whoever runs the server.
    */
   public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
      if (!(event.getLevel() instanceof ServerLevel level)) {
         return;
      }

      if (Worlds.shipGravity(Worlds.byDimension(level.dimension())) <= 0.0) {
         return;
      }

      Entity placer = event.getEntity();
      if (placer instanceof Player builder && builder.isCreative()) {
         return;
      }

      if (Sable.HELPER.getContaining(level, event.getPos()) != null) {
         // On a ship.
         return;
      }

      event.setCanceled(true);
      if (placer instanceof ServerPlayer player) {
         player.displayClientMessage(Component.translatable("aerostarcomp.open_space.no_building"), true);
      }
   }

   private static ServerLevel surfaceBelow(MinecraftServer server, Worlds.World orbit) {
      Worlds.World below = Worlds.byName(orbit.counterpart());
      return below == null ? null : server.getLevel(below.dimension());
   }
}
