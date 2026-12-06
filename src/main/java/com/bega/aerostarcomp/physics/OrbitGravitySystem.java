package com.bega.aerostarcomp.physics;

import com.bega.aerostarcomp.transfer.SubLevelDimensionTransfer;
import com.bega.aerostarcomp.travel.Worlds;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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

   private OrbitGravitySystem() {
   }

   private static boolean isOrbit(Level level) {
      Worlds.World world = Worlds.byDimension(level.dimension());
      return world != null && world.orbit();
   }

   /** Cancels gravity on every ship in an orbit, so ships float while players can still walk their decks. */
   public static void onPrePhysicsTick(ForgeSablePrePhysicsTickEvent event) {
      SubLevelPhysicsSystem physicsSystem = event.getPhysicsSystem();
      ServerLevel level = physicsSystem.getLevel();
      if (!isOrbit(level)) {
         return;
      }

      ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
      if (container == null) {
         return;
      }

      double timeStep = event.getTimeStep();
      Vector3d gravity = DimensionPhysicsData.getGravity(level);

      for (ServerSubLevel subLevel : container.getAllSubLevels()) {
         if (!subLevel.isRemoved()) {
            MassData massData = subLevel.getMassTracker();
            if (!massData.isInvalid()) {
               Vector3dc centerOfMass = massData.getCenterOfMass();
               if (centerOfMass != null) {
                  double mass = massData.getMass();
                  Vector3d antiGravity = new Vector3d(-gravity.x * mass * timeStep, -gravity.y * mass * timeStep, -gravity.z * mass * timeStep);
                  QueuedForceGroup levitation = subLevel.getOrCreateQueuedForceGroup(ForceGroups.LEVITATION.get());
                  levitation.applyAndRecordPointForce(centerOfMass, antiGravity);
               }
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
         if (orbitLevel == null || surface == null) {
            continue;
         }

         ServerSubLevelContainer container = SubLevelContainer.getContainer(orbitLevel);
         if (container == null) {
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

   private static ServerLevel surfaceBelow(MinecraftServer server, Worlds.World orbit) {
      Worlds.World below = Worlds.byName(orbit.counterpart());
      return below == null ? null : server.getLevel(below.dimension());
   }
}
