package com.bega.aerostarcomp.block.entity;

import com.bega.aerostarcomp.AeroStarComp;
import com.bega.aerostarcomp.item.AeroStarCompItems;
import com.bega.aerostarcomp.menu.DimensionalDriveMenu;
import com.bega.aerostarcomp.network.DriveFeedbackPacket;
import com.bega.aerostarcomp.transfer.SubLevelDimensionTransfer;
import com.bega.aerostarcomp.travel.Worlds;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3dc;

public class DimensionalDriveBlockEntity extends BlockEntity implements IHaveGoggleInformation {
   private static final ResourceLocation NAVIGATOR_ID = ResourceLocation.fromNamespaceAndPath("northstar", "interplanetary_navigator");
   private final ItemStackHandler starMap = new ItemStackHandler(1) {
      protected void onContentsChanged(int slot) {
         DimensionalDriveBlockEntity.this.setChanged();
      }

      public boolean isItemValid(int slot, ItemStack stack) {
         return DimensionalDriveBlockEntity.isStarMap(stack);
      }

      public int getSlotLimit(int slot) {
         return 1;
      }
   };
   private boolean armed = false;
   private int cooldownTicks = 0;
   private boolean transferred = false;
   private double teleSpeed = 0.0;
   private double teleAltitude = 0.0;
   private boolean teleHasShip = false;
   private static final ResourceLocation PLANET_COMPONENT_ID = ResourceLocation.fromNamespaceAndPath("northstar", "planet");

   public DimensionalDriveBlockEntity(BlockPos pos, BlockState state) {
      super(AeroStarCompBlockEntityTypes.DIMENSIONAL_DRIVE.get(), pos, state);
   }

   public ItemStackHandler getStarMapHandler() {
      return this.starMap;
   }

   public boolean isArmed() {
      return this.armed;
   }

   /** True for this mod's Star Maps, and for the "northstar:star_map" item of older Northstar versions. */
   public static boolean isStarMap(ItemStack stack) {
      return AeroStarCompItems.starMapTarget(stack) != null || isLegacyStarMap(stack);
   }

   private static boolean isLegacyStarMap(ItemStack stack) {
      if (stack != null && !stack.isEmpty()) {
         ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
         return id != null && id.getNamespace().equals("northstar") && id.getPath().startsWith("star_map");
      } else {
         return false;
      }
   }

   /** The world a Star Map leads to ("mars"), or null if the stack is not a usable Star Map. */
   public static String planetFromStarMap(ItemStack stack) {
      String own = AeroStarCompItems.starMapTarget(stack);
      if (own != null) {
         return own;
      } else if (!isLegacyStarMap(stack)) {
         return null;
      } else {
         DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(PLANET_COMPONENT_ID);
         if (type == null) {
            return null;
         } else {
            Object value = stack.get(type);
            if (!(value instanceof String)) {
               return null;
            } else {
               String p = ((String)value).toLowerCase(Locale.ROOT);
               if (p.contains("moon")) {
                  return "moon";
               } else if (p.contains("mars")) {
                  return "mars";
               } else if (p.contains("venus")) {
                  return "venus";
               } else if (p.contains("mercury")) {
                  return "mercury";
               } else {
                  return p.contains("earth") ? "earth" : null;
               }
            }
         }
      }
   }

   /** Where this drive would take its ship right now (see {@link Worlds}), or null if nowhere. */
   public Worlds.World destinationWorld() {
      if (this.level == null) {
         return null;
      } else {
         return Worlds.destination(this.level.dimension(), planetFromStarMap(this.starMap.getStackInSlot(0)));
      }
   }

   /** The name of the destination ("mars_orbit"), or null. */
   public String resolveDestination() {
      Worlds.World destination = this.destinationWorld();
      return destination == null ? null : destination.name();
   }

   public static Component planetName(String planet) {
      return Component.translatable("gui.aerostarcomp.planet." + planet);
   }

   public void openMenu(ServerPlayer player) {
      player.openMenu(new MenuProvider() {
         public Component getDisplayName() {
            return Component.translatable("block.aerostarcomp.dimensional_drive");
         }

         public AbstractContainerMenu createMenu(int id, Inventory inv, Player p) {
            return new DimensionalDriveMenu(id, inv, DimensionalDriveBlockEntity.this);
         }
      }, buf -> buf.writeBlockPos(this.getBlockPos()));
   }

   private static void feedback(ServerPlayer player, Component message) {
      PacketDistributor.sendToPlayer(player, new DriveFeedbackPacket(message), new CustomPacketPayload[0]);
   }

   private static void err(ServerPlayer player, String key) {
      feedback(player, Component.translatable(key).withStyle(ChatFormatting.RED));
   }

   public void tryArm(ServerPlayer player) {
      if (this.level == null) {
         return;
      }

      ResourceKey<Level> here = this.level.dimension();
      Worlds.World destination = this.destinationWorld();
      if (destination == null) {
         // No destination: either a Star Map this mod does not understand, or an unknown dimension with an empty slot.
         err(player, this.starMap.getStackInSlot(0).isEmpty() ? "message.aerostarcomp.insert_star_map" : "message.aerostarcomp.unsupported");
         return;
      }

      ServerSubLevel subLevel = this.findOwnSubLevel();
      if (subLevel == null) {
         err(player, "message.aerostarcomp.not_on_ship");
      } else if (here.equals(destination.dimension())) {
         feedback(player, Component.translatable("message.aerostarcomp.already_there").withStyle(ChatFormatting.YELLOW));
      } else if (Worlds.navigatorRequired(here, destination) && !shipHasNavigator(subLevel)) {
         err(player, "message.aerostarcomp.need_navigator");
      } else {
         this.armed = true;
         this.setChanged();
         Worlds.Trigger trigger = Worlds.trigger(here, destination);
         String key = trigger.above() ? "message.aerostarcomp.armed" : "message.aerostarcomp.armed_descend";
         feedback(player, Component.translatable(key, planetName(destination.name()), trigger.altitude()).withStyle(ChatFormatting.GREEN));
         AeroStarComp.LOGGER.info("Dimensional Drive armed -> {}", destination.name());
      }
   }

   private static boolean shipHasNavigator(ServerSubLevel subLevel) {
      Block navBlock = (Block)BuiltInRegistries.BLOCK.get(NAVIGATOR_ID);
      if (navBlock != null && navBlock != Blocks.AIR) {
         try {
            for (PlotChunkHolder holder : subLevel.getPlot().getLoadedChunks()) {
               LevelChunk chunk = holder.getChunk();
               if (chunk != null) {
                  LevelChunkSection[] sections = chunk.getSections();

                  for (LevelChunkSection section : sections) {
                     if (section != null && !section.hasOnlyAir()) {
                        for (int x = 0; x < 16; x++) {
                           for (int y = 0; y < 16; y++) {
                              for (int z = 0; z < 16; z++) {
                                 if (section.getBlockState(x, y, z).is(navBlock)) {
                                    return true;
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }

            return false;
         } catch (Exception e) {
            AeroStarComp.LOGGER.warn("Navigator scan failed; allowing launch", e);
            return true;
         }
      } else {
         return true;
      }
   }

   /**
    * The ship this drive is built on, or null if it stands in the plain world.
    *
    * <p>The original looked through every ship in the dimension and took the first one, so with two
    * ships in the same world a drive could send off somebody else's.
    */
   private ServerSubLevel findOwnSubLevel() {
      if (!(this.level instanceof ServerLevel serverLevel)) {
         return null;
      }

      try {
         SubLevel containing = Sable.HELPER.getContaining(this.level, this.worldPosition);
         if (containing instanceof ServerSubLevel ssl && !ssl.isRemoved()) {
            return ssl;
         }

         // Fallback, should Sable not report the ship: the one whose block storage holds this position.
         ServerSubLevelContainer container = SubLevelContainer.getContainer(serverLevel);
         if (container != null) {
            for (ServerSubLevel candidate : container.getAllSubLevels()) {
               if (!candidate.isRemoved() && candidate.getPlot().contains(this.worldPosition.getX() + 0.5, this.worldPosition.getZ() + 0.5)) {
                  return candidate;
               }
            }
         }
      } catch (Exception e) {
         AeroStarComp.LOGGER.warn("Could not work out which ship the Dimensional Drive at {} is on", this.worldPosition, e);
      }

      return null;
   }

   private void updateTelemetry(Level level, BlockPos pos, BlockState state) {
      ServerSubLevel subLevel = this.findOwnSubLevel();
      if (subLevel == null) {
         this.teleHasShip = false;
         this.teleSpeed = 0.0;
         this.teleAltitude = 0.0;
      } else {
         Vector3dc v = subLevel.latestLinearVelocity;
         this.teleSpeed = Math.sqrt(v.x() * v.x() + v.y() * v.y() + v.z() * v.z());
         this.teleAltitude = subLevel.logicalPose().position().y();
         this.teleHasShip = true;
      }

      level.sendBlockUpdated(pos, state, state, 3);
   }

   public static void serverTick(Level level, BlockPos pos, BlockState state, DimensionalDriveBlockEntity be) {
      if (level instanceof ServerLevel && level.getGameTime() % 5L == 0L) {
         be.updateTelemetry(level, pos, state);
      }

      if (be.transferred) {
         be.transferred = false;
      } else if (be.cooldownTicks > 0) {
         be.cooldownTicks--;
      } else if (be.armed && level instanceof ServerLevel parentLevel) {
         Worlds.World destination = be.destinationWorld();
         if (destination == null || parentLevel.dimension().equals(destination.dimension())) {
            be.armed = false;
            be.setChanged();
            return;
         }

         ServerSubLevel subLevel = be.findOwnSubLevel();
         if (subLevel == null) {
            return;
         }

         double shipY = subLevel.logicalPose().position().y();
         if (!Worlds.trigger(parentLevel.dimension(), destination).reached(shipY)) {
            return;
         }

         ServerLevel targetLevel = parentLevel.getServer().getLevel(destination.dimension());
         if (targetLevel == null) {
            AeroStarComp.LOGGER.error("Target dimension {} not loaded.", destination.dimension().location());
            be.cooldownTicks = 100;
         } else {
            AeroStarComp.LOGGER.info("Dimensional Drive firing: {} -> {}", parentLevel.dimension().location(), destination.dimension().location());
            boolean success = SubLevelDimensionTransfer.transfer(subLevel, parentLevel, targetLevel);
            if (success) {
               be.transferred = true;
               be.armed = false;
               be.setChanged();
            } else {
               AeroStarComp.LOGGER.error("Transfer failed. Retrying in 5 seconds.");
               be.cooldownTicks = 100;
            }
         }
      }
   }

   protected void saveAdditional(CompoundTag tag, Provider registries) {
      super.saveAdditional(tag, registries);
      tag.putBoolean("armed", this.armed);
      tag.put("starMap", this.starMap.serializeNBT(registries));
   }

   protected void loadAdditional(CompoundTag tag, Provider registries) {
      super.loadAdditional(tag, registries);
      this.armed = tag.getBoolean("armed");
      if (tag.contains("starMap")) {
         this.starMap.deserializeNBT(registries, tag.getCompound("starMap"));
      }

      if (tag.contains("teleSpeed")) {
         this.teleSpeed = tag.getDouble("teleSpeed");
      }

      if (tag.contains("teleAltitude")) {
         this.teleAltitude = tag.getDouble("teleAltitude");
      }

      if (tag.contains("teleHasShip")) {
         this.teleHasShip = tag.getBoolean("teleHasShip");
      }
   }

   public CompoundTag getUpdateTag(Provider registries) {
      CompoundTag tag = new CompoundTag();
      this.saveAdditional(tag, registries);
      tag.putDouble("teleSpeed", this.teleSpeed);
      tag.putDouble("teleAltitude", this.teleAltitude);
      tag.putBoolean("teleHasShip", this.teleHasShip);
      return tag;
   }

   public ClientboundBlockEntityDataPacket getUpdatePacket() {
      return ClientboundBlockEntityDataPacket.create(this);
   }

   public static ChatFormatting planetColor(String planet) {
      if (planet == null) {
         return ChatFormatting.GRAY;
      }

      return switch (planet) {
         case "earth_orbit" -> ChatFormatting.AQUA;
         case "moon" -> ChatFormatting.WHITE;
         case "mars" -> ChatFormatting.RED;
         case "venus" -> ChatFormatting.GOLD;
         case "mercury" -> ChatFormatting.YELLOW;
         case "earth" -> ChatFormatting.GREEN;
         case "mars_orbit" -> ChatFormatting.RED;
         case "venus_orbit" -> ChatFormatting.GOLD;
         case "mercury_orbit" -> ChatFormatting.YELLOW;
         default -> ChatFormatting.LIGHT_PURPLE;
      };
   }

   public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
      String indent = "    ";
      tooltip.add(Component.literal(indent).append(Component.translatable("block.aerostarcomp.dimensional_drive").withStyle(ChatFormatting.WHITE)));
      String planet = this.resolveDestination();
      Component destValue = planet != null
         ? planetName(planet).copy().withStyle(planetColor(planet))
         : Component.translatable("gui.aerostarcomp.no_destination").withStyle(ChatFormatting.GRAY);
      tooltip.add(
         Component.literal(indent)
            .append(Component.translatable("gui.aerostarcomp.goggle.destination").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
            .append(destValue)
      );
      Worlds.World onward = this.level == null ? null : Worlds.onward(this.level.dimension(), planetFromStarMap(this.starMap.getStackInSlot(0)));
      if (onward != null) {
         tooltip.add(
            Component.literal(indent)
               .append(Component.translatable("gui.aerostarcomp.goggle.then").withStyle(ChatFormatting.GRAY))
               .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
               .append(planetName(onward.name()).copy().withStyle(planetColor(onward.name())))
         );
      }

      if (this.teleHasShip) {
         tooltip.add(
            Component.literal(indent)
               .append(Component.translatable("gui.aerostarcomp.goggle.speed").withStyle(ChatFormatting.GRAY))
               .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
               .append(Component.literal(String.format(Locale.ROOT, "%.2f m/s", this.teleSpeed)).withStyle(ChatFormatting.AQUA))
         );
         tooltip.add(
            Component.literal(indent)
               .append(Component.translatable("gui.aerostarcomp.goggle.altitude").withStyle(ChatFormatting.GRAY))
               .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
               .append(Component.literal(String.format(Locale.ROOT, "%.1f", this.teleAltitude)).withStyle(ChatFormatting.AQUA))
         );
      } else {
         tooltip.add(Component.literal(indent).append(Component.translatable("gui.aerostarcomp.goggle.no_ship").withStyle(ChatFormatting.DARK_GRAY)));
      }

      Worlds.World destination = this.destinationWorld();
      if (destination != null && this.level != null) {
         Worlds.Trigger trigger = Worlds.trigger(this.level.dimension(), destination);
         Component reqValue = Component.literal(Integer.toString(trigger.altitude()))
            .withStyle(this.teleHasShip && trigger.reached(this.teleAltitude) ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
         tooltip.add(
            Component.literal(indent)
               .append(
                  Component.translatable(trigger.above() ? "gui.aerostarcomp.goggle.required_altitude" : "gui.aerostarcomp.goggle.descend_below")
                     .withStyle(ChatFormatting.GRAY)
               )
               .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
               .append(reqValue)
         );
      }

      return true;
   }
}
