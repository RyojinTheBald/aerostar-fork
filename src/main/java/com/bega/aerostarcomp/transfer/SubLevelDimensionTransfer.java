package com.bega.aerostarcomp.transfer;

import com.bega.aerostarcomp.AeroStarComp;
import com.bega.aerostarcomp.travel.Worlds;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.joml.Vector3d;

public final class SubLevelDimensionTransfer {
   public static final double ARRIVAL_ALTITUDE = 300.0;
   private static final ConcurrentLinkedQueue<SubLevelDimensionTransfer.PendingReapply> PENDING = new ConcurrentLinkedQueue<>();
   private static final int REAPPLY_TICKS = 60;
   private static final ConcurrentLinkedQueue<SubLevelDimensionTransfer.PendingRemount> PENDING_REMOUNT = new ConcurrentLinkedQueue<>();
   /** Tag on the invisible entity a player rides while waiting to be sat down (see {@link #hold}). */
   private static final String HOLD_TAG = "aerostarcomp_hold";
   /** A waiting player's feet are this far above the bottom of their seat block (a seat is 0.5 tall). */
   private static final double SEAT_ANCHOR_HEIGHT = 0.6;
   /** A riding player's feet are this far below the entity they ride. */
   private static final double RIDING_DROP = 0.6;
   /** Stop trying to sit a player down this long after the jump. */
   private static final int REMOUNT_GIVE_UP_TICKS = 1200;
   private static final String SUPER_GLUE_ID = "create:super_glue";
   /** Clear space kept between an arriving ship and any ship already there, in blocks. */
   private static final double ARRIVAL_MARGIN = 8.0;
   /** How many places along the row are tried before giving up and arriving at the last one. */
   private static final int ARRIVAL_ATTEMPTS = 32;
   private static final String DRIVE_ID = "aerostarcomp:dimensional_drive";

   private SubLevelDimensionTransfer() {
   }

   public static void scheduleReapply(CompoundTag plotData, ServerSubLevel newSubLevel, BlockPos sourcePlotCenter, int sourceMinBuildHeight) {
      PENDING.add(new SubLevelDimensionTransfer.PendingReapply(plotData, newSubLevel, sourcePlotCenter, sourceMinBuildHeight));
   }

   public static void tick() {
      if (!PENDING.isEmpty()) {
         PENDING.removeIf(job -> {
            try {
               reapplyBlockEntities(job.plotData, job.newSubLevel, job.sourcePlotCenter, job.sourceMinBuildHeight, false);
            } catch (Exception e) {
               return true;
            }

            return --job.ticksLeft <= 0;
         });
      }

      if (!PENDING_REMOUNT.isEmpty()) {
         PENDING_REMOUNT.removeIf(job -> {
            ServerPlayer player = job.newPlotLevel.getServer().getPlayerList().getPlayer(job.playerUuid);
            if (player == null || ++job.waitedTicks > REMOUNT_GIVE_UP_TICKS) {
               discardHolder(job);
               return true;
            }

            keepHeld(player, job);
            if (player.isChangingDimension()) {
               // Their game has not yet confirmed it is in the new dimension.
               job.settledTicks = 0;
               return false;
            }

            if (++job.settledTicks < Worlds.seatDelayTicks()) {
               return false;
            }

            remountSeated(job);
            return true;
         });
      }
   }

   /**
    * Holds a player in place from the moment they arrive until they are sat back down: they ride an
    * invisible entity placed where their seat is. Riding, they cannot fall and cannot wander off.
    *
    * <p>The wait is short ({@code seat_delay_ticks} in the config file, 20 by default, counted from when
    * the player's game confirms the change of dimension). It gives their game time to receive the ship
    * before they are put on it. The long waits of 1.2.3 to 1.4.2 were aimed at a fault that turned out
    * to have another cause; see {@link #onPlayerChangedDimension}.
    *
    * <p>Earlier versions left the player loose during that wait, and on a world with gravity they fell
    * (1.2.3); 1.2.4 and 1.2.5 tried to hold them with Sable's login freeze, which did not stop a fall
    * on arrival at Earth.
    */
   private static Entity hold(ServerPlayer player, ServerLevel level, double x, double y, double z) {
      try {
         Entity holder = EntityType.TEXT_DISPLAY.create(level);
         if (holder == null) {
            return null;
         }

         holder.moveTo(x, y + RIDING_DROP, z, 0.0F, 0.0F);
         holder.addTag(HOLD_TAG);
         if (!level.addFreshEntity(holder)) {
            return null;
         }

         if (!player.startRiding(holder, true)) {
            holder.discard();
            return null;
         }

         return holder;
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not hold {} in place after the jump", player.getUUID(), t);
         return null;
      }
   }

   /** Puts a waiting player back on their holder if they have got off it (sneaking dismounts). */
   private static void keepHeld(ServerPlayer player, SubLevelDimensionTransfer.PendingRemount job) {
      Entity holder = job.holder;
      if (holder != null && !holder.isRemoved() && player.getVehicle() == null && player.level() == holder.level()) {
         player.startRiding(holder, true);
      }
   }

   private static void discardHolder(SubLevelDimensionTransfer.PendingRemount job) {
      if (job.holder != null && !job.holder.isRemoved()) {
         job.holder.ejectPassengers();
         job.holder.discard();
      }
   }

   /**
    * When a player leaves a dimension, makes the ships there forget them at once.
    *
    * <p>Sable keeps, for every ship, a list of the players whose games have been sent it. A player who
    * changes dimension stays on the lists of the ships left behind until Sable next looks, and it then
    * tells that player's game to drop each of them, naming the ship only by its storage slot. By then the
    * game is in the new dimension, where the same slot number means a different ship: very often the one
    * the player has just arrived on, since a dimension's first ship always takes the first slot. That
    * ship vanishes from their screen for good, and sat on it they are shown out in ship storage space.
    *
    * <p>This was the fault put down to "sat down too early" on 6 Dec. The log of that jump shows the ship
    * left behind in Mars orbit being unloaded, and the errors for the missing ship start in the player's
    * game at once after. It happens on any change of dimension, not only this mod's jumps, so it is
    * handled for all of them. Nothing needs sending: the game has already let go of the old dimension.
    */
   public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
      if (!(event.getEntity() instanceof ServerPlayer player)) {
         return;
      }

      try {
         ServerLevel left = player.server.getLevel(event.getFrom());
         ServerSubLevelContainer container = left == null ? null : SubLevelContainer.getContainer(left);
         if (container == null) {
            return;
         }

         int forgotten = 0;
         for (ServerSubLevel ship : container.getAllSubLevels()) {
            if (ship.getTrackingPlayers().remove(player.getUUID())) {
               forgotten++;
            }
         }

         if (forgotten > 0) {
            AeroStarComp.LOGGER
               .info("{} ship(s) left behind in {} no longer count {} as watching", new Object[]{forgotten, event.getFrom().location(), player.getUUID()});
         }
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not clear the ships {} left behind", player.getUUID(), t);
      }
   }

   /** Whether any ship has arrived whose pilot is still waiting to be sat down. */
   public static boolean anyAwaitingPilot() {
      return !PENDING_REMOUNT.isEmpty();
   }

   /** Whether this ship has just arrived and its pilot is still waiting to be sat down. */
   public static boolean isAwaitingPilot(SubLevel subLevel) {
      for (SubLevelDimensionTransfer.PendingRemount job : PENDING_REMOUNT) {
         if (job.newSubLevel == subLevel) {
            return true;
         }
      }

      return false;
   }

   /** A player who leaves the game while waiting is let go first, so that the holder is not saved with them. */
   public static void releaseHold(ServerPlayer player) {
      PENDING_REMOUNT.removeIf(job -> {
         if (!job.playerUuid.equals(player.getUUID())) {
            return false;
         }

         discardHolder(job);
         return true;
      });
   }

   /** The spot just above a seat, in the ship's own coordinates. */
   private static Vec3 seatAnchor(BlockPos plotCenter, Vec3 seatLocalOffset, double seatYCorrection) {
      BlockPos seatPos = BlockPos.containing(
         plotCenter.getX() + seatLocalOffset.x, plotCenter.getY() + seatLocalOffset.y + seatYCorrection, plotCenter.getZ() + seatLocalOffset.z
      );
      return new Vec3(seatPos.getX() + 0.5, seatPos.getY() + SEAT_ANCHOR_HEIGHT, seatPos.getZ() + 0.5);
   }

   /** Where that spot is in the world right now, or null if the ship cannot say. */
   private static Vec3 anchorInWorld(ServerSubLevel subLevel, Vec3 anchor) {
      try {
         Vec3 world = subLevel.logicalPose().transformPosition(anchor);
         return Double.isFinite(world.x) && Double.isFinite(world.y) && Double.isFinite(world.z) ? world : null;
      } catch (Throwable t) {
         return null;
      }
   }

   private static void remountSeated(SubLevelDimensionTransfer.PendingRemount job) {
      try {
         ServerPlayer player = job.newPlotLevel.getServer().getPlayerList().getPlayer(job.playerUuid);
         if (player == null) {
            AeroStarComp.LOGGER.info("[REMOUNT] player {} gone before delayed re-seat", job.playerUuid);
            return;
         }

         if (player.getVehicle() != null && player.getVehicle() != job.holder) {
            // They have sat down somewhere themselves.
            return;
         }

         AeroStarComp.LOGGER.info("[REMOUNT] sitting {} down {} ticks after the change of dimension", job.playerUuid, job.settledTicks);
         player.resetFallDistance();

         double sx = job.newPlotCenter.getX() + job.seatLocalOffset.x;
         double sy = job.newPlotCenter.getY() + job.seatLocalOffset.y + job.seatYCorrection;
         double sz = job.newPlotCenter.getZ() + job.seatLocalOffset.z;

         // Tell Sable which ship the player is on now. A seated player never touches the deck, so Sable
         // does not notice by itself and goes on believing they are on the ship that was left behind.
         retrack(player, job.newSubLevel);

         // Where the ship has a Create seat at that spot, sit down on it the way Create does: a new seat
         // entity, carrying nothing over from the ship that was left behind.
         BlockPos seatPos = BlockPos.containing(sx, sy, sz);
         if (job.newPlotLevel.getBlockState(seatPos).getBlock() instanceof SeatBlock) {
            SeatBlock.sitDown(job.newPlotLevel, seatPos, player);
            logSeated(player, job, "sat down on the seat block at " + seatPos.toShortString());
            return;
         }

         // Any other kind of seat: rebuild the one that was captured before the jump.
         Optional<Entity> recreated = EntityType.create(job.seatNbt, job.newPlotLevel);
         if (recreated.isEmpty()) {
            AeroStarComp.LOGGER.warn("[REMOUNT] EntityType.create returned empty for captured seat of player {}", job.playerUuid);
            return;
         }

         Entity seat = recreated.get();
         seat.moveTo(sx, sy, sz, seat.getYRot(), seat.getXRot());
         job.newPlotLevel.addFreshEntity(seat);
         boolean ok = player.startRiding(seat, true);
         logSeated(player, job, "recreated the captured seat, startRiding=" + ok);
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Failed delayed re-seat of player after transfer", e);
      } finally {
         discardHolder(job);
      }
   }

   /**
    * Removes the login point Sable keeps for this player in the dimension they have just left.
    *
    * <p>Sable writes one whenever a player on a ship is saved, autosaves included. It names the ship that
    * has now gone. Left behind in the Overworld, it is what Sable finds the next time the player logs in
    * (see {@link ShipLogin}), and it sends them to where that ship used to be.
    */
   private static void forgetLoginPoint(ServerPlayer player, ServerLevel left) {
      try {
         SubLevelTrackingPointSavedData.getOrLoad(left).removeTrackingPoint(player.getUUID());
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not clear the old login point of {}", player.getUUID(), t);
      }
   }

   /** Points Sable's record of "the ship this entity is on" at the given ship. */
   private static void retrack(Entity entity, ServerSubLevel subLevel) {
      try {
         if (entity instanceof EntityMovementExtension tracked) {
            tracked.sable$setTrackingSubLevel(subLevel);
         }
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not update which ship {} is on", entity.getUUID(), t);
      }
   }

   /** One line saying where a re-seated player ended up and which ship Sable thinks they are on. */
   private static void logSeated(ServerPlayer player, SubLevelDimensionTransfer.PendingRemount job, String how) {
      SubLevel tracking = Sable.HELPER.getTrackingSubLevel(player);
      Entity vehicle = player.getVehicle();
      SubLevel seatShip = vehicle == null ? null : Sable.HELPER.getContaining(vehicle);
      AeroStarComp.LOGGER
         .info(
            "[REMOUNT] player {} {} | player at ({}) | ship={} tracked={} seat-on={}",
            new Object[]{
               job.playerUuid,
               how,
               String.format(Locale.ROOT, "%.1f, %.1f, %.1f", player.getX(), player.getY(), player.getZ()),
               job.newSubLevel.getUniqueId(),
               tracking == null ? "none" : tracking.getUniqueId(),
               seatShip == null ? "none" : seatShip.getUniqueId()
            }
         );
   }

   public static boolean transfer(ServerSubLevel subLevel, ServerLevel source, ServerLevel target) {
      try {
         return doTransfer(subLevel, source, target);
      } catch (Exception e) {
         AeroStarComp.LOGGER.error("SubLevel dimension transfer threw an exception", e);
         return false;
      }
   }

   private static boolean doTransfer(ServerSubLevel subLevel, ServerLevel source, ServerLevel target) {
      double worldX = subLevel.logicalPose().position().x();
      double worldY = subLevel.logicalPose().position().y();
      double worldZ = subLevel.logicalPose().position().z();
      Vector3d linearVelocity = new Vector3d(subLevel.latestLinearVelocity);
      Vector3d angularVelocity = new Vector3d(subLevel.latestAngularVelocity);
      BlockPos sourcePlotCenter = subLevel.getPlot().getCenterBlock();
      AeroStarComp.LOGGER
         .info(
            "Transfer: {} -> {} | pos=({})",
            new Object[]{source.dimension().location(), target.dimension().location(), String.format(Locale.ROOT, "%.1f, %.1f, %.1f", worldX, worldY, worldZ)}
         );
      List<SubLevelDimensionTransfer.PassengerRecord> passengers = collectPassengers(subLevel, source, worldX, worldY, worldZ);
      // Measured now, while the ship still exists in the world it is leaving.
      double[] shipSize = sizeOf(subLevel);
      ServerLevelPlot sourcePlot = subLevel.getPlot();

      CompoundTag plotData;
      try {
         plotData = sourcePlot.save();
      } catch (Exception e) {
         AeroStarComp.LOGGER.error("Failed to save plot data", e);
         return false;
      }

      ServerSubLevelContainer sourceContainer = SubLevelContainer.getContainer(source);
      if (sourceContainer == null) {
         AeroStarComp.LOGGER.error("Source has no SubLevelContainer");
         return false;
      }

      List<CompoundTag> glueJoints = collectSuperGlue(subLevel, sourcePlotCenter);
      // Force-load tickets go with the ship's id, and Sable drops them when the ship is removed.
      Object forceLoads = null;

      try {
         forceLoads = ForceLoadCarry.take(sourceContainer, subLevel);
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not read the ship's force-load tickets; it will arrive without them", t);
      }

      subLevel.getPlot().kickAllEntities();
      sourceContainer.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
      ServerSubLevelContainer targetContainer = SubLevelContainer.getContainer(target);
      if (targetContainer == null) {
         AeroStarComp.LOGGER.error("Target has no SubLevelContainer");
         return false;
      }

      // Same place over the ground as it left from, unless another ship is already sitting there.
      double arrivalX = findFreeArrivalX(targetContainer, shipSize, worldX, worldZ);
      Pose3d arrivalPose = new Pose3d();
      arrivalPose.position().set(arrivalX, ARRIVAL_ALTITUDE, worldZ);
      arrivalPose.orientation().set(subLevel.logicalPose().orientation());
      ServerSubLevel newSubLevel = (ServerSubLevel)targetContainer.allocateNewSubLevel(arrivalPose);
      sanitizeStalePlotIds(plotData);
      disarmDrives(plotData);

      try {
         newSubLevel.getPlot().load(plotData);
      } catch (Exception e) {
         AeroStarComp.LOGGER.error("Failed to load plot data into new sub-level", e);
         targetContainer.removeSubLevel(newSubLevel, SubLevelRemovalReason.REMOVED);
         return false;
      }

      newSubLevel.updateLastPose();

      try {
         int carried = ForceLoadCarry.give(targetContainer, newSubLevel, forceLoads);
         if (carried > 0) {
            AeroStarComp.LOGGER.info("Carried {} force-load ticket(s) over to the arrived ship", carried);
         }
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not put the ship's force-load tickets back; force-load it again by hand", t);
      }

      applyScaledVelocity(newSubLevel, targetContainer, linearVelocity, angularVelocity, source.dimension(), target.dimension());
      int sourceMinBuildHeight = source.getMinBuildHeight();
      reapplyBlockEntities(plotData, newSubLevel, sourcePlotCenter, sourceMinBuildHeight, true);
      scheduleReapply(plotData, newSubLevel, sourcePlotCenter, sourceMinBuildHeight);
      recreateSuperGlue(glueJoints, newSubLevel, sourcePlotCenter, sourceMinBuildHeight);
      teleportPassengers(passengers, newSubLevel, source, target, arrivalX, worldZ);
      AeroStarComp.LOGGER.info("Transfer complete. New sub-level: {}", newSubLevel.getUniqueId());
      return true;
   }

   /** Width, height and depth of a ship as it sits in the world. Falls back to a chunk-sized guess if Sable reports nonsense. */
   private static double[] sizeOf(ServerSubLevel subLevel) {
      double[] size = new double[]{16.0, 16.0, 16.0};

      try {
         BoundingBox3dc box = subLevel.boundingBox();
         double[] measured = new double[]{box.maxX() - box.minX(), box.maxY() - box.minY(), box.maxZ() - box.minZ()};

         for (int i = 0; i < 3; i++) {
            if (Double.isFinite(measured[i]) && measured[i] > 0.0 && measured[i] < 1024.0) {
               size[i] = measured[i];
            }
         }
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Could not measure the ship before transfer; assuming 16 blocks each way", e);
      }

      return size;
   }

   /**
    * Ships arrive above the spot they left from. Two ships leaving from the same dock would therefore
    * arrive inside one another, most of all in an orbit, where the first one stays put. This looks for
    * the nearest free place in a row heading east (+X) and returns its X.
    */
   private static double findFreeArrivalX(ServerSubLevelContainer targetContainer, double[] shipSize, double x, double z) {
      double step = shipSize[0] + ARRIVAL_MARGIN;
      double candidate = x;

      try {
         for (int attempt = 0; attempt < ARRIVAL_ATTEMPTS; attempt++) {
            candidate = x + attempt * step;
            if (isArrivalSpotFree(targetContainer, shipSize, candidate, z)) {
               if (attempt > 0) {
                  AeroStarComp.LOGGER.info("[ARRIVAL] spot occupied; arriving {} blocks further east", String.format(Locale.ROOT, "%.0f", candidate - x));
               }

               return candidate;
            }
         }

         AeroStarComp.LOGGER.warn("[ARRIVAL] no free spot found in {} attempts; arriving at the last one tried", ARRIVAL_ATTEMPTS);
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Could not check the arrival spot for other ships", e);
         return x;
      }

      return candidate;
   }

   private static boolean isArrivalSpotFree(ServerSubLevelContainer targetContainer, double[] shipSize, double x, double z) {
      double halfX = shipSize[0] / 2.0 + ARRIVAL_MARGIN;
      double halfY = shipSize[1] / 2.0 + ARRIVAL_MARGIN;
      double halfZ = shipSize[2] / 2.0 + ARRIVAL_MARGIN;

      for (ServerSubLevel other : targetContainer.getAllSubLevels()) {
         if (other.isRemoved()) {
            continue;
         }

         BoundingBox3dc box = other.boundingBox();
         double sizeX = box.maxX() - box.minX();
         double sizeY = box.maxY() - box.minY();
         double sizeZ = box.maxZ() - box.minZ();
         if (!Double.isFinite(sizeX + sizeY + sizeZ) || sizeX > 1024.0 || sizeY > 1024.0 || sizeZ > 1024.0) {
            // A ship Sable has not measured yet. Go by where it is and assume the same size as ours.
            Vector3d at = other.logicalPose().position();
            if (Math.abs(at.x() - x) < 2.0 * halfX && Math.abs(at.y() - ARRIVAL_ALTITUDE) < 2.0 * halfY && Math.abs(at.z() - z) < 2.0 * halfZ) {
               return false;
            }

            continue;
         }

         boolean overlaps = box.maxX() > x - halfX
            && box.minX() < x + halfX
            && box.maxY() > ARRIVAL_ALTITUDE - halfY
            && box.minY() < ARRIVAL_ALTITUDE + halfY
            && box.maxZ() > z - halfZ
            && box.minZ() < z + halfZ;
         if (overlaps) {
            return false;
         }
      }

      return true;
   }

   private static List<SubLevelDimensionTransfer.PassengerRecord> collectPassengers(
      ServerSubLevel subLevel, ServerLevel source, double cx, double cy, double cz
   ) {
      ArrayList<SubLevelDimensionTransfer.PassengerRecord> records = new ArrayList<>();
      BlockPos plotCenter = subLevel.getPlot().getCenterBlock();

      for (Entity entity : source.getAllEntities()) {
         SubLevel tracking = Sable.HELPER.getTrackingSubLevel(entity);
         if (tracking != null
            && tracking.getUniqueId().equals(subLevel.getUniqueId())
            && !SUPER_GLUE_ID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString())) {
            Entity vehicle = entity instanceof ServerPlayer ? entity.getVehicle() : null;
            boolean seatedAboard = vehicle != null && isAboard(vehicle, subLevel);
            // Someone sitting in a seat that is part of the ship is, like the seat, stored in the ship's own
            // block space, far from where the ship appears to be. Work from where the seat really is.
            Vec3 worldPos = seatedAboard ? subLevel.logicalPose().transformPosition(vehicle.position()) : entity.position();
            Vec3 offset = new Vec3(worldPos.x - cx, worldPos.y - cy, worldPos.z - cz);
            CompoundTag nbt = new CompoundTag();
            if (!(entity instanceof ServerPlayer)) {
               // Only entities that are rebuilt on the other side need their data. A player is moved as they
               // are, and saving a player who is on a ship makes Sable record a login point on this ship,
               // in this dimension, which is about to be wrong on both counts.
               entity.saveWithoutId(nbt);
            }

            UUID trackedVehicleUuid = null;
            CompoundTag seatNbt = null;
            Vec3 seatLocalOffset = null;
            if (vehicle != null) {
               trackedVehicleUuid = vehicle.getUUID();
               SubLevelDimensionTransfer.SeatCapture cap = captureSeat(vehicle, subLevel, plotCenter);
               if (cap != null) {
                  seatNbt = cap.nbt();
                  seatLocalOffset = cap.offset();
               }
            }

            records.add(
               new SubLevelDimensionTransfer.PassengerRecord(
                  entity.getUUID(), entity, nbt, offset, entity instanceof ServerPlayer, trackedVehicleUuid, seatNbt, seatLocalOffset
               )
            );
         }
      }

      // Players in a seat that is part of this ship, whom Sable did not report as being on it.
      // (The original took every seated player in the dimension here, wherever they were sitting.)
      for (Entity entity : source.getAllEntities()) {
         if (entity instanceof ServerPlayer player) {
            boolean alreadyCollected = records.stream().anyMatch(rx -> rx.uuid().equals(player.getUUID()));
            Entity vehicle = player.getVehicle();
            if (!alreadyCollected && vehicle != null && isAboard(vehicle, subLevel)) {
               Vec3 worldVehiclePos = subLevel.logicalPose().transformPosition(vehicle.position());
               Vec3 offset = new Vec3(worldVehiclePos.x - cx, worldVehiclePos.y - cy, worldVehiclePos.z - cz);
               CompoundTag nbt = new CompoundTag();
               SubLevelDimensionTransfer.SeatCapture cap = captureSeat(vehicle, subLevel, plotCenter);
               CompoundTag seatNbt = cap != null ? cap.nbt() : null;
               Vec3 seatLocalOffset = cap != null ? cap.offset() : null;
               records.add(
                  new SubLevelDimensionTransfer.PassengerRecord(player.getUUID(), player, nbt, offset, true, vehicle.getUUID(), seatNbt, seatLocalOffset)
               );
            }
         }
      }

      AeroStarComp.LOGGER.info("Collected {} passengers.", records.size());

      for (SubLevelDimensionTransfer.PassengerRecord r : records) {
         AeroStarComp.LOGGER
            .info("[PASSENGER] uuid={} isPlayer={} vehicleUuid={} seatCaptured={}", new Object[]{r.uuid(), r.isPlayer(), r.vehicleUuid(), r.seatNbt() != null});
      }

      return records;
   }

   /** True if the entity is stored in this ship's own block space, as a seat built on the ship is. */
   private static boolean isAboard(Entity entity, ServerSubLevel subLevel) {
      try {
         SubLevel containing = Sable.HELPER.getContaining(entity);
         if (containing != null) {
            return containing.getUniqueId().equals(subLevel.getUniqueId());
         }

         // Should Sable not report it: is the entity inside this ship's block storage?
         return subLevel.getPlot().contains(entity.position());
      } catch (Exception e) {
         return false;
      }
   }

   private static SubLevelDimensionTransfer.SeatCapture captureSeat(Entity seat, ServerSubLevel subLevel, BlockPos plotCenter) {
      if (!isAboard(seat, subLevel)) {
         // A seat standing in the world next to the ship. The original took any seat in the same dimension
         // for one of the ship's, and rebuilt it at its old coordinates in the new world.
         AeroStarComp.LOGGER.info("[SEAT] vehicle {} is not part of the ship; its rider travels unseated", seat.getUUID());
         return null;
      } else {
         CompoundTag tag = new CompoundTag();
         boolean saved = seat.save(tag);
         if (saved && tag.contains("id")) {
            Vec3 offset = new Vec3(seat.getX() - plotCenter.getX(), seat.getY() - plotCenter.getY(), seat.getZ() - plotCenter.getZ());
            AeroStarComp.LOGGER.info("[SEAT] captured seat {} ({}) offsetFromCenter={}", new Object[]{seat.getUUID(), seat.getType(), offset});
            return new SubLevelDimensionTransfer.SeatCapture(tag, offset);
         } else {
            AeroStarComp.LOGGER
               .warn(
                  "[SEAT] vehicle {} ({}) is not serializable (saved={}, hasId={}); cannot recreate it",
                  new Object[]{seat.getUUID(), seat.getType(), saved, tag.contains("id")}
               );
            return null;
         }
      }
   }

   private static void teleportPassengers(
      List<SubLevelDimensionTransfer.PassengerRecord> passengers,
      ServerSubLevel newSubLevel,
      ServerLevel source,
      ServerLevel target,
      double arrivalX,
      double arrivalZ
   ) {
      ServerLevel newPlotLevel = newSubLevel.getLevel();
      BlockPos newPlotCenter = newSubLevel.getPlot().getCenterBlock();
      int sourceCenterY = (source.getMinBuildHeight() + source.getMaxBuildHeight()) / 2;
      int centerYDelta = newPlotCenter.getY() - sourceCenterY;
      int yShift = newPlotLevel.getMinBuildHeight() - source.getMinBuildHeight();
      double seatYCorrection = yShift - centerYDelta;

      for (SubLevelDimensionTransfer.PassengerRecord record : passengers) {
         if (!record.isPlayer()) {
            double destX = arrivalX + record.offset().x;
            double destY = ARRIVAL_ALTITUDE + record.offset().y;
            double destZ = arrivalZ + record.offset().z;
            Entity sourceEntity = source.getEntity(record.uuid());
            if (sourceEntity != null) {
               sourceEntity.remove(RemovalReason.CHANGED_DIMENSION);
               Entity newEntity = sourceEntity.getType().create(target);
               if (newEntity != null) {
                  newEntity.load(record.nbt());
                  newEntity.moveTo(destX, destY, destZ, newEntity.getYRot(), newEntity.getXRot());
                  target.addFreshEntity(newEntity);
               }
            }
         }
      }

      for (SubLevelDimensionTransfer.PassengerRecord record : passengers) {
         if (record.isPlayer()) {
            double destX = arrivalX + record.offset().x;
            double destY = ARRIVAL_ALTITUDE + record.offset().y;
            double destZ = arrivalZ + record.offset().z;
            ServerPlayer player = source.getServer().getPlayerList().getPlayer(record.uuid());
            if (player != null) {
               boolean reseat = record.seatNbt() != null && record.seatLocalOffset() != null;
               if (reseat) {
                  // Arrive where the seat is, and wait there.
                  Vec3 seatWorld = anchorInWorld(newSubLevel, seatAnchor(newPlotCenter, record.seatLocalOffset(), seatYCorrection));
                  if (seatWorld != null && seatWorld.distanceToSqr(destX, destY, destZ) < 16.0 * 16.0) {
                     destX = seatWorld.x;
                     destY = seatWorld.y;
                     destZ = seatWorld.z;
                  }
               }

               player.stopRiding();
               player.teleportTo(target, destX, destY, destZ, player.getYRot(), player.getXRot());
               retrack(player, newSubLevel);
               forgetLoginPoint(player, source);
               if (reseat) {
                  Entity holder = hold(player, target, destX, destY, destZ);
                  PENDING_REMOUNT.add(
                     new SubLevelDimensionTransfer.PendingRemount(
                        newSubLevel, newPlotLevel, newPlotCenter, record.uuid(), record.seatNbt(), record.seatLocalOffset(), seatYCorrection, holder
                     )
                  );
                  AeroStarComp.LOGGER
                     .info(
                        "[REMOUNT] holding player {} at their seat ({}); sitting them down {} ticks after their game confirms the change of dimension",
                        new Object[]{record.uuid(), holder == null ? "could not create the holder" : "held", Worlds.seatDelayTicks()}
                     );
               } else {
                  AeroStarComp.LOGGER.info("[REMOUNT] no seat captured for player {}; staying unseated", record.uuid());
               }
            }
         }
      }
   }

   private static void applyScaledVelocity(
      ServerSubLevel newSubLevel,
      ServerSubLevelContainer targetContainer,
      Vector3d linearVelocity,
      Vector3d angularVelocity,
      ResourceKey<Level> sourceDim,
      ResourceKey<Level> targetDim
   ) {
      SubLevelPhysicsSystem physicsSystem = targetContainer.physicsSystem();
      PhysicsPipeline pipeline = physicsSystem.getPipeline();
      pipeline.teleport(newSubLevel, newSubLevel.logicalPose().position(), newSubLevel.logicalPose().orientation());
      Vector3d beforeLin = pipeline.getLinearVelocity(newSubLevel, new Vector3d());
      Vector3d beforeAng = pipeline.getAngularVelocity(newSubLevel, new Vector3d());
      AeroStarComp.LOGGER
         .info("[ARRIVAL] captured(old) lin={} ang={} | body-before-reset lin={} ang={}", new Object[]{linearVelocity, angularVelocity, beforeLin, beforeAng});
      pipeline.resetVelocity(newSubLevel);
      Vector3d afterLin = pipeline.getLinearVelocity(newSubLevel, new Vector3d());
      Vector3d afterAng = pipeline.getAngularVelocity(newSubLevel, new Vector3d());
      AeroStarComp.LOGGER.info("[ARRIVAL] body-after-reset lin={} ang={}", afterLin, afterAng);
      Worlds.World arrival = Worlds.byDimension(targetDim);
      if (arrival == null || !arrival.orbit()) {
         // A gentle push downwards so a ship settles instead of hanging in the sky. Not in an orbit, where
         // nothing would ever stop it and the ship would drift down until it fell back out.
         pipeline.addLinearAndAngularVelocity(newSubLevel, new Vector3d(0.0, -2.0, 0.0), new Vector3d(0.0, 0.0, 0.0));
      }
   }

   private static void reapplyBlockEntities(
      CompoundTag plotData, ServerSubLevel newSubLevel, BlockPos sourcePlotCenter, int sourceMinBuildHeight, boolean verbose
   ) {
      try {
         ServerLevel newPlotLevel = newSubLevel.getLevel();
         BlockPos newPlotCenter = newSubLevel.getPlot().getCenterBlock();
         Provider registries = newPlotLevel.registryAccess();
         int xShift = newPlotCenter.getX() - sourcePlotCenter.getX();
         int zShift = newPlotCenter.getZ() - sourcePlotCenter.getZ();
         int yShift = newPlotLevel.getMinBuildHeight() - sourceMinBuildHeight;
         CompoundTag chunks = plotData.getCompound("chunks");
         int reapplied = 0;
         int missing = 0;
         int diagLogged = 0;
         if (verbose) {
            AeroStarComp.LOGGER
               .info(
                  "[BE-DIAG] sourceCenter={} newCenter={} shift=({}, {}, {}) [Y from minBuild {} -> {}]",
                  new Object[]{sourcePlotCenter, newPlotCenter, xShift, yShift, zShift, sourceMinBuildHeight, newPlotLevel.getMinBuildHeight()}
               );
         }

         for (String key : chunks.getAllKeys()) {
            CompoundTag chunkTag = chunks.getCompound(key);
            ListTag bes = chunkTag.getList("block_entities", 10);

            for (int i = 0; i < bes.size(); i++) {
               CompoundTag beTag = bes.getCompound(i);
               if (!beTag.getBoolean("keepPacked") && beTag.contains("x") && beTag.contains("y") && beTag.contains("z")) {
                  int tx = beTag.getInt("x") + xShift;
                  int ty = beTag.getInt("y") + yShift;
                  int tz = beTag.getInt("z") + zShift;
                  BlockPos targetPos = new BlockPos(tx, ty, tz);
                  CompoundTag fixed = beTag.copy();
                  fixed.putInt("x", tx);
                  fixed.putInt("y", ty);
                  fixed.putInt("z", tz);
                  BlockEntity be = newPlotLevel.getBlockEntity(targetPos);
                  if (be == null) {
                     BlockState st = newPlotLevel.getBlockState(targetPos);
                     if (st.isAir()) {
                        missing++;
                        if (verbose && diagLogged < 5) {
                           diagLogged++;
                           BlockPos savedPos = new BlockPos(beTag.getInt("x"), beTag.getInt("y"), beTag.getInt("z"));
                           AeroStarComp.LOGGER
                              .info(
                                 "[BE-DIAG] miss {} | savedPos={} state@saved={} | targetPos={} state@target={}",
                                 new Object[]{beTag.getString("id"), savedPos, newPlotLevel.getBlockState(savedPos), targetPos, st}
                              );
                        }
                     } else {
                        try {
                           BlockEntity created = BlockEntity.loadStatic(targetPos, st, fixed, registries);
                           if (created == null) {
                              missing++;
                           } else {
                              newPlotLevel.setBlockEntity(created);
                              created.setChanged();
                              reapplied++;
                           }
                        } catch (Exception e) {
                           missing++;
                           AeroStarComp.LOGGER.warn("[BE-REAPPLY] recreate failed for {} at {}", new Object[]{beTag.getString("id"), targetPos, e});
                        }
                     }
                  } else {
                     try {
                        be.loadWithComponents(fixed, registries);
                        be.setChanged();
                        reapplied++;
                     } catch (Exception e) {
                        AeroStarComp.LOGGER.warn("[BE-REAPPLY] failed for {} at {}", new Object[]{beTag.getString("id"), targetPos, e});
                     }
                  }
               }
            }
         }

         AeroStarComp.LOGGER.info("[BE-REAPPLY] reapplied={} missing={}", reapplied, missing);
      } catch (Exception e) {
         AeroStarComp.LOGGER.error("Failed to re-apply block entity NBT after transfer", e);
      }
   }

   private static List<CompoundTag> collectSuperGlue(ServerSubLevel subLevel, BlockPos center) {
      ArrayList<CompoundTag> out = new ArrayList<>();

      try {
         ServerLevel plotLevel = subLevel.getLevel();
         AABB area = new AABB(
            center.getX() - 1024.0,
            plotLevel.getMinBuildHeight(),
            center.getZ() - 1024.0,
            center.getX() + 1024.0,
            plotLevel.getMaxBuildHeight(),
            center.getZ() + 1024.0
         );

         for (Entity e : plotLevel.getEntitiesOfClass(Entity.class, area)) {
            if (SUPER_GLUE_ID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString())) {
               CompoundTag tag = new CompoundTag();
               if (e.save(tag)) {
                  out.add(tag);
               }
            }
         }

         if (!out.isEmpty()) {
            AeroStarComp.LOGGER.info("[GLUE] captured {} super glue joint(s)", out.size());
         }
      } catch (Exception ex) {
         AeroStarComp.LOGGER.warn("Failed to capture super glue before transfer", ex);
      }

      return out;
   }

   private static void recreateSuperGlue(List<CompoundTag> glue, ServerSubLevel newSubLevel, BlockPos sourceCenter, int sourceMinBuildHeight) {
      if (!glue.isEmpty()) {
         try {
            ServerLevel newPlotLevel = newSubLevel.getLevel();
            BlockPos newCenter = newSubLevel.getPlot().getCenterBlock();
            int xShift = newCenter.getX() - sourceCenter.getX();
            int zShift = newCenter.getZ() - sourceCenter.getZ();
            int yShift = newPlotLevel.getMinBuildHeight() - sourceMinBuildHeight;
            int restored = 0;

            for (CompoundTag tag : glue) {
               ListTag pos = tag.getList("Pos", 6);
               if (pos.size() == 3) {
                  double nx = pos.getDouble(0) + xShift;
                  double ny = pos.getDouble(1) + yShift;
                  double nz = pos.getDouble(2) + zShift;
                  Optional<Entity> created = EntityType.create(tag, newPlotLevel);
                  if (!created.isEmpty()) {
                     Entity glueEntity = created.get();
                     glueEntity.setPos(nx, ny, nz);
                     newPlotLevel.addFreshEntity(glueEntity);
                     restored++;
                  }
               }
            }

            AeroStarComp.LOGGER.info("[GLUE] restored {}/{} super glue joint(s)", restored, glue.size());
         } catch (Exception ex) {
            AeroStarComp.LOGGER.warn("Failed to restore super glue after transfer", ex);
         }
      }
   }

   private static String remapStaleId(String id) {
      return "cnbridge:dimensional_drive".equals(id) ? DRIVE_ID : null;
   }

   /** Renames blocks saved under the id the mod had before it was called AeroStar. */
   private static void sanitizeStalePlotIds(CompoundTag plotData) {
      try {
         int blocks = 0;
         int bes = 0;
         CompoundTag chunks = plotData.getCompound("chunks");

         for (String key : chunks.getAllKeys()) {
            CompoundTag chunkTag = chunks.getCompound(key);
            CompoundTag sections = chunkTag.getCompound("sections");

            for (String sectionKey : sections.getAllKeys()) {
               ListTag palette = sections.getCompound(sectionKey).getCompound("block_states").getList("palette", 10);

               for (int i = 0; i < palette.size(); i++) {
                  CompoundTag entry = palette.getCompound(i);
                  String remap = remapStaleId(entry.getString("Name"));
                  if (remap != null) {
                     entry.putString("Name", remap);
                     blocks++;
                  }
               }
            }

            ListTag beList = chunkTag.getList("block_entities", 10);

            for (int i = 0; i < beList.size(); i++) {
               CompoundTag beTag = beList.getCompound(i);
               String remap = remapStaleId(beTag.getString("id"));
               if (remap != null) {
                  beTag.putString("id", remap);
                  bes++;
               }
            }
         }

         if (blocks > 0 || bes > 0) {
            AeroStarComp.LOGGER.info("[SANITIZE] remapped stale ids: blocks={} blockEntities={}", blocks, bes);
         }
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Failed to sanitize stale plot ids", e);
      }
   }

   /**
    * Switches off every Dimensional Drive in the saved ship before it is rebuilt.
    *
    * <p>The ship is saved while its drive is still armed. Left like that, the drive would arrive armed
    * and, now that the destination depends on where the ship is, set off again by itself later.
    */
   private static void disarmDrives(CompoundTag plotData) {
      try {
         CompoundTag chunks = plotData.getCompound("chunks");

         for (String key : chunks.getAllKeys()) {
            ListTag beList = chunks.getCompound(key).getList("block_entities", 10);

            for (int i = 0; i < beList.size(); i++) {
               CompoundTag beTag = beList.getCompound(i);
               if (DRIVE_ID.equals(beTag.getString("id"))) {
                  beTag.putBoolean("armed", false);
               }
            }
         }
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Failed to disarm drives before transfer", e);
      }
   }

   private record PassengerRecord(
      UUID uuid, Entity entity, CompoundTag nbt, Vec3 offset, boolean isPlayer, UUID vehicleUuid, CompoundTag seatNbt, Vec3 seatLocalOffset
   ) {
   }

   private static final class PendingReapply {
      final CompoundTag plotData;
      final ServerSubLevel newSubLevel;
      final BlockPos sourcePlotCenter;
      final int sourceMinBuildHeight;
      int ticksLeft;

      PendingReapply(CompoundTag plotData, ServerSubLevel newSubLevel, BlockPos sourcePlotCenter, int sourceMinBuildHeight) {
         this.plotData = plotData;
         this.newSubLevel = newSubLevel;
         this.sourcePlotCenter = sourcePlotCenter;
         this.sourceMinBuildHeight = sourceMinBuildHeight;
         this.ticksLeft = 60;
      }
   }

   private static final class PendingRemount {
      final ServerSubLevel newSubLevel;
      final ServerLevel newPlotLevel;
      final BlockPos newPlotCenter;
      final UUID playerUuid;
      final CompoundTag seatNbt;
      final Vec3 seatLocalOffset;
      final double seatYCorrection;
      /** The invisible entity the player rides while waiting; null if it could not be made. */
      final Entity holder;
      int waitedTicks;
      int settledTicks;

      PendingRemount(
         ServerSubLevel newSubLevel,
         ServerLevel newPlotLevel,
         BlockPos newPlotCenter,
         UUID playerUuid,
         CompoundTag seatNbt,
         Vec3 seatLocalOffset,
         double seatYCorrection,
         Entity holder
      ) {
         this.newSubLevel = newSubLevel;
         this.newPlotLevel = newPlotLevel;
         this.newPlotCenter = newPlotCenter;
         this.playerUuid = playerUuid;
         this.seatNbt = seatNbt;
         this.seatLocalOffset = seatLocalOffset;
         this.seatYCorrection = seatYCorrection;
         this.holder = holder;
      }
   }

   private record SeatCapture(CompoundTag nbt, Vec3 offset) {
   }
}
