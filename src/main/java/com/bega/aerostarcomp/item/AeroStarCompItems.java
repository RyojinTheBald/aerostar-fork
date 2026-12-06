package com.bega.aerostarcomp.item;

import com.bega.aerostarcomp.travel.Worlds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredRegister;

public class AeroStarCompItems {
   public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("aerostarcomp");
   /** Star Maps are registered as "star_map_" plus the name of the world they lead to. */
   public static final String STAR_MAP_PREFIX = "star_map_";

   static {
      // One Star Map per world that has one (see Worlds). They have no recipes here: a modpack adds its own.
      for (String world : Worlds.mapTargets()) {
         ITEMS.register(STAR_MAP_PREFIX + world, () -> new Item(new Item.Properties().stacksTo(1)));
      }
   }

   /** The world a Star Map of this mod leads to ("mars"), or null if the stack is not one. */
   public static String starMapTarget(ItemStack stack) {
      if (stack == null || stack.isEmpty()) {
         return null;
      }

      ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
      if (id == null || !id.getNamespace().equals("aerostarcomp") || !id.getPath().startsWith(STAR_MAP_PREFIX)) {
         return null;
      }

      String target = id.getPath().substring(STAR_MAP_PREFIX.length());
      return Worlds.byName(target) != null ? target : null;
   }
}
