package com.bega.aerostarcomp.recipe;

import com.bega.aerostarcomp.AeroStarComp;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Reads Northstar's Space Atlas without depending on Northstar's classes.
 *
 * <p>The atlas keeps what a player has learned at the telescope: for each world, the readings filed at
 * the Astronomy Table and the science they add up to. This class reads that through the saved form of
 * the atlas (the same data that is written to disk), so it needs only the names used there:
 * {@code planets}, and in each entry {@code planet} and {@code science} (Northstar 0.6.6).
 */
public final class SpaceAtlas {
   private static final ResourceLocation ITEM_ID = ResourceLocation.fromNamespaceAndPath("northstar", "space_atlas");
   private static final ResourceLocation CONTENT_ID = ResourceLocation.fromNamespaceAndPath("northstar", "space_atlas_content");
   private static boolean warned;

   private SpaceAtlas() {
   }

   public static boolean isAtlas(ItemStack stack) {
      return stack != null && !stack.isEmpty() && ITEM_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
   }

   /** The science this atlas holds for a world ("northstar:mars"); 0 if it holds none or is not an atlas. */
   public static float science(ItemStack stack, ResourceLocation planet, Level level) {
      if (!isAtlas(stack)) {
         return 0.0F;
      }

      try {
         DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(CONTENT_ID);
         if (type == null) {
            return 0.0F;
         }

         Tag saved = save(type, stack, level.registryAccess().createSerializationContext(NbtOps.INSTANCE));
         if (!(saved instanceof CompoundTag root)) {
            return 0.0F;
         }

         String wanted = planet.toString();
         ListTag planets = root.getList("planets", Tag.TAG_COMPOUND);
         for (int i = 0; i < planets.size(); i++) {
            CompoundTag entry = planets.getCompound(i);
            if (wanted.equals(entry.getString("planet"))) {
               return entry.getFloat("science");
            }
         }
      } catch (Throwable t) {
         if (!warned) {
            warned = true;
            AeroStarComp.LOGGER.warn("Could not read a Space Atlas; Star Maps that need one cannot be crafted", t);
         }
      }

      return 0.0F;
   }

   private static <T> Tag save(DataComponentType<T> type, ItemStack stack, DynamicOps<Tag> ops) {
      T content = stack.get(type);
      Codec<T> codec = type.codec();
      if (content == null || codec == null) {
         return null;
      }

      return codec.encodeStart(ops, content).result().orElse(null);
   }
}
