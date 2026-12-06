package com.bega.aerostarcomp;

import com.bega.aerostarcomp.block.AeroStarCompBlocks;
import com.bega.aerostarcomp.block.entity.AeroStarCompBlockEntityTypes;
import com.bega.aerostarcomp.command.DriveTransferCommand;
import com.bega.aerostarcomp.item.AeroStarCompCreativeTabs;
import com.bega.aerostarcomp.item.AeroStarCompItems;
import com.bega.aerostarcomp.menu.AeroStarCompMenuTypes;
import com.bega.aerostarcomp.physics.OrbitGravitySystem;
import com.bega.aerostarcomp.recipe.AeroStarCompRecipes;
import com.bega.aerostarcomp.transfer.ShipLogin;
import com.bega.aerostarcomp.transfer.SubLevelDimensionTransfer;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod("aerostarcomp")
public class AeroStarComp {
   public static final String MOD_ID = "aerostarcomp";
   public static final Logger LOGGER = LogUtils.getLogger();

   public AeroStarComp(IEventBus modEventBus, ModContainer modContainer) {
      LOGGER.info("AeroStar initializing.");
      AeroStarCompBlocks.BLOCKS.register(modEventBus);
      AeroStarCompItems.ITEMS.register(modEventBus);
      AeroStarCompCreativeTabs.TABS.register(modEventBus);
      AeroStarCompBlockEntityTypes.BLOCK_ENTITY_TYPES.register(modEventBus);
      AeroStarCompMenuTypes.MENU_TYPES.register(modEventBus);
      AeroStarCompRecipes.SERIALIZERS.register(modEventBus);
      modEventBus.addListener(this::onAddBlockEntityBlocks);
      NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
      NeoForge.EVENT_BUS.addListener(this::onServerTick);
      NeoForge.EVENT_BUS.addListener(OrbitGravitySystem::onPrePhysicsTick);
      NeoForge.EVENT_BUS.addListener(OrbitGravitySystem::onServerTick);
      NeoForge.EVENT_BUS.addListener(OrbitGravitySystem::onBlockPlaced);
      NeoForge.EVENT_BUS.addListener(ShipLogin::onPlayerLoggedIn);
      NeoForge.EVENT_BUS.addListener(ShipLogin::onPlayerLoggedOut);
      NeoForge.EVENT_BUS.addListener(SubLevelDimensionTransfer::onPlayerChangedDimension);
   }

   private void onAddBlockEntityBlocks(BlockEntityTypeAddBlocksEvent event) {
      ResourceKey<BlockEntityType<?>> physicsAssembler = ResourceKey.create(
         Registries.BLOCK_ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("simulated", "physics_assembler")
      );
      event.modify(physicsAssembler, AeroStarCompBlocks.ORBITAL_PHYSICS_ASSEMBLER.get());
   }

   private void onRegisterCommands(RegisterCommandsEvent event) {
      DriveTransferCommand.register(event.getDispatcher());
   }

   private void onServerTick(ServerTickEvent.Post event) {
      SubLevelDimensionTransfer.tick();
      ShipLogin.tick(event.getServer());
   }
}
