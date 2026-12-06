package com.bega.aerostarcomp.command;

import com.bega.aerostarcomp.AeroStarComp;
import com.bega.aerostarcomp.transfer.SubLevelDimensionTransfer;
import com.bega.aerostarcomp.travel.Worlds;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * /drivetransfer &lt;world&gt;: operator-only. Sends the ship the player is on straight to a world,
 * ignoring Star Maps, navigators and altitude. Meant for testing.
 */
public final class DriveTransferCommand {
   private static final SuggestionProvider<CommandSourceStack> PLANET_SUGGESTIONS = (ctx, builder) -> SharedSuggestionProvider.suggest(Worlds.names(), builder);

   private DriveTransferCommand() {
   }

   public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      dispatcher.register(
         Commands.literal("drivetransfer")
            .requires(src -> src.hasPermission(2))
            .then(
               Commands.argument("planet", StringArgumentType.word())
                  .suggests(PLANET_SUGGESTIONS)
                  .executes(ctx -> execute(ctx.getSource(), StringArgumentType.getString(ctx, "planet")))
            )
      );
      AeroStarComp.LOGGER.info("Registered /drivetransfer command.");
   }

   private static int execute(CommandSourceStack source, String planet) {
      ServerPlayer player;
      try {
         player = source.getPlayerOrException();
      } catch (Exception e) {
         source.sendFailure(Component.literal("This command must be run by a player."));
         return 0;
      }

      ResourceKey<Level> targetDimKey = resolveDimension(planet);
      if (targetDimKey == null) {
         source.sendFailure(Component.literal("Unknown world '" + planet + "'. Valid: " + String.join(", ", Worlds.names())));
         return 0;
      }

      ServerSubLevel subLevel = findSubLevel(player);
      if (subLevel == null) {
         source.sendFailure(Component.literal("You are not on a physics ship."));
         return 0;
      }

      ServerLevel sourceLevel = (ServerLevel)player.level();
      ServerLevel targetLevel = player.getServer().getLevel(targetDimKey);
      if (targetLevel == null) {
         source.sendFailure(Component.literal("Dimension '" + targetDimKey.location() + "' is not loaded on this server."));
         return 0;
      } else if (sourceLevel.dimension().equals(targetDimKey)) {
         source.sendFailure(Component.literal("You are already in that dimension."));
         return 0;
      }

      source.sendSuccess(() -> Component.literal("Initiating transfer to " + targetDimKey.location() + "..."), false);
      boolean success = SubLevelDimensionTransfer.transfer(subLevel, sourceLevel, targetLevel);
      if (!success) {
         source.sendFailure(Component.literal("Transfer failed. Check server logs for details."));
         return 0;
      }

      source.sendSuccess(() -> Component.literal("Transfer complete! Welcome to " + targetDimKey.location()), false);
      return 1;
   }

   /**
    * The ship the player is standing on, or sitting in a seat of.
    *
    * <p>The original fell back to "the first ship in this dimension" for any seated player, so sitting
    * in an ordinary chair next to someone else's ship was enough to send that ship away.
    */
   private static ServerSubLevel findSubLevel(ServerPlayer player) {
      if (Sable.HELPER.getTrackingSubLevel(player) instanceof ServerSubLevel ssl) {
         return ssl;
      }

      Entity vehicle = player.getVehicle();
      if (vehicle != null) {
         SubLevel containing = Sable.HELPER.getContaining(vehicle);
         if (containing instanceof ServerSubLevel ssl && !ssl.isRemoved()) {
            return ssl;
         }
      }

      return null;
   }

   /** The dimension behind a world name ("mars_orbit"), or null if there is no such world. */
   public static ResourceKey<Level> resolveDimension(String planet) {
      Worlds.World world = planet == null ? null : Worlds.byName(planet.toLowerCase(Locale.ROOT));
      return world == null ? null : world.dimension();
   }
}
