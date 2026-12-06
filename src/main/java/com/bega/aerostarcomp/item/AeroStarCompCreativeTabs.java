package com.bega.aerostarcomp.item;

import com.bega.aerostarcomp.block.AeroStarCompBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class AeroStarCompCreativeTabs {
   public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "aerostarcomp");
   public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = TABS.register(
      "main",
      () -> CreativeModeTab.builder()
         .title(Component.translatable("itemGroup.aerostarcomp"))
         .icon(() -> new ItemStack((ItemLike)AeroStarCompBlocks.DIMENSIONAL_DRIVE.get()))
         .displayItems((params, output) -> AeroStarCompItems.ITEMS.getEntries().forEach(holder -> output.accept((ItemLike)holder.get())))
         .build()
   );
}
