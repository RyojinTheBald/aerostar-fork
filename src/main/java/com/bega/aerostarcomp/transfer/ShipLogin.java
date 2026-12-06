package com.bega.aerostarcomp.transfer;

import com.bega.aerostarcomp.AeroStarComp;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundFreezePlayerPacket;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Puts a player who logged out on a ship back on that ship when the ship is not in the Overworld.
 *
 * <p>Sable does this itself: on logout it stores a "login point" (the ship and the spot on it) with the
 * dimension, and on login it moves the player there and holds them still until the ship has loaded.
 * But in Sable 2.0.6 the login half looks the point up in the dimension the player object happens to
 * be in while its data is read, and Minecraft reads a player's data before moving them to the
 * dimension they logged out in. So the lookup always happens in the Overworld. A player who logged
 * out on a ship anywhere else is not put back on it, and may instead be sent to a point left over
 * from an Overworld ship.
 *
 * <p>This repeats Sable's own steps once the player is in the right dimension. If Sable changes how
 * this works, the whole thing fails quietly and logs a warning.
 */
public final class ShipLogin {
   /** Saved with the player: whether they were on a ship when they logged out. */
   private static final String ON_SHIP_KEY = "aerostarcomp_on_ship";
   /** Saved with the player: the seat block they were sitting on, if it was a Create seat on a ship. */
   private static final String SEAT_KEY = "aerostarcomp_seat";
   /** How long to wait for the ship and its seat to load before giving up on sitting the player down. */
   private static final int RESEAT_TICKS = 600;
   private static final ConcurrentLinkedQueue<PendingSeat> PENDING_SEATS = new ConcurrentLinkedQueue<>();

   private ShipLogin() {
   }

   /**
    * Notes whether the player is on a ship as they leave. Sable also writes login points during
    * autosaves, so finding one at login does not by itself mean the player logged out on a ship.
    */
   public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
      if (!(event.getEntity() instanceof ServerPlayer player)) {
         return;
      }

      boolean onShip = false;

      try {
         Entity vehicle = player.getVehicle();
         onShip = Sable.HELPER.getTrackingSubLevel(player) != null || vehicle != null && Sable.HELPER.getContaining(vehicle) != null;
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not tell whether {} is leaving from a ship", player.getGameProfile().getName(), t);
      }

      player.getPersistentData().putBoolean(ON_SHIP_KEY, onShip);
      player.getPersistentData().remove(SEAT_KEY);

      try {
         Entity vehicle = player.getVehicle();
         if (vehicle != null && Sable.HELPER.getContaining(vehicle) != null) {
            BlockPos seat = vehicle.blockPosition();
            if (player.level().getBlockState(seat).getBlock() instanceof SeatBlock) {
               player.getPersistentData().putLong(SEAT_KEY, seat.asLong());
            }
         }
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not note the seat {} is leaving from", player.getGameProfile().getName(), t);
      }
   }

   /**
    * Sits returning players back down once their ship and its seat have loaded. Sable puts a player back
    * standing where their seat is, which on a ship that has turned over is not on the ship at all.
    * Called every server tick.
    */
   public static void tick() {
      if (PENDING_SEATS.isEmpty()) {
         return;
      }

      PENDING_SEATS.removeIf(job -> {
         try {
            ServerPlayer player = job.level.getServer().getPlayerList().getPlayer(job.player);
            if (player == null || player.level() != job.level || player.getVehicle() != null || --job.ticksLeft <= 0) {
               return true;
            }

            if (player instanceof PlayerFreezeExtension frozen && frozen.sable$getFrozenToSubLevel() != null) {
               // Sable is still holding the player until the ship arrives.
               return false;
            }

            if (!(job.level.getBlockState(job.seat).getBlock() instanceof SeatBlock)) {
               // The ship's blocks are not there yet.
               return false;
            }

            if (!SeatBlock.isSeatOccupied(job.level, job.seat)) {
               SeatBlock.sitDown(job.level, job.seat, player);
               AeroStarComp.LOGGER.info("[LOGIN] sat {} back down on the seat at {}", player.getGameProfile().getName(), job.seat.toShortString());
            }

            return true;
         } catch (Throwable t) {
            AeroStarComp.LOGGER.warn("Could not sit a returning player back down", t);
            return true;
         }
      });
   }

   private static final class PendingSeat {
      final UUID player;
      final ServerLevel level;
      final BlockPos seat;
      int ticksLeft = RESEAT_TICKS;

      PendingSeat(UUID player, ServerLevel level, BlockPos seat) {
         this.player = player;
         this.level = level;
         this.seat = seat;
      }
   }

   public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
      if (!(event.getEntity() instanceof ServerPlayer player)) {
         return;
      }

      ServerLevel level = player.serverLevel();

      // In every dimension: if they left sitting on a ship's seat, sit them back down when it has loaded.
      try {
         if (player.getPersistentData().contains(SEAT_KEY)) {
            PENDING_SEATS.add(new PendingSeat(player.getUUID(), level, BlockPos.of(player.getPersistentData().getLong(SEAT_KEY))));
            player.getPersistentData().remove(SEAT_KEY);
         }
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not queue {} to be sat back down", player.getGameProfile().getName(), t);
      }

      if (level.dimension().equals(Level.OVERWORLD)) {
         // The one dimension where Sable's own lookup is right.
         player.getPersistentData().remove(ON_SHIP_KEY);
         return;
      }

      try {
         boolean leftFromShip = player.getPersistentData().getBoolean(ON_SHIP_KEY);
         player.getPersistentData().remove(ON_SHIP_KEY);
         SubLevelTrackingPointSavedData points = SubLevelTrackingPointSavedData.getOrLoad(level);
         if (!leftFromShip) {
            // Any point here is a leftover from an autosave; it must not pull the player back to a ship.
            points.removeTrackingPoint(player.getUUID());
            return;
         }

         SubLevelTrackingPointSavedData.TakenLoginPoint point = points.take(player.getUUID(), true);
         if (point == null) {
            return;
         }

         // Minecraft may already have sat the player back on their saved seat. That seat is stored inside
         // a ship that has not loaded yet, so it is in the wrong place; Sable drops it too.
         Entity vehicle = player.getVehicle();
         if (vehicle != null) {
            player.stopRiding();
            vehicle.discard();
         }

         Vector3dc at = point.position();
         player.teleportTo(level, at.x(), at.y(), at.z(), player.getYRot(), player.getXRot());
         if (point.subLevelId() != null && point.localAnchor() != null && player instanceof PlayerFreezeExtension frozen) {
            // Held in place until the ship arrives, then set down on it. The 0.2 is Sable's own margin.
            Vector3d anchor = new Vector3d(point.localAnchor()).add(0.0, 0.2, 0.0);
            frozen.sable$freezeTo(point.subLevelId(), anchor);
            player.connection.send(new ClientboundCustomPayloadPacket(new ClientboundFreezePlayerPacket(point.subLevelId(), anchor)));
         }

         AeroStarComp.LOGGER
            .info(
               "[LOGIN] put {} back at ({}) in {}, ship {}",
               new Object[]{
                  player.getGameProfile().getName(),
                  String.format(Locale.ROOT, "%.1f, %.1f, %.1f", at.x(), at.y(), at.z()),
                  level.dimension().location(),
                  point.subLevelId() == null ? "unknown" : point.subLevelId()
               }
            );
      } catch (Throwable t) {
         AeroStarComp.LOGGER.warn("Could not put {} back on their ship after login", player.getGameProfile().getName(), t);
      }
   }
}
