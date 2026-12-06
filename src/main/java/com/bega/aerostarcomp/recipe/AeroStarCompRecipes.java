package com.bega.aerostarcomp.recipe;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class AeroStarCompRecipes {
   public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, "aerostarcomp");
   /** Crafting that also needs a Space Atlas with enough science for a world; see {@link ChartedStarMapRecipe}. */
   public static final DeferredHolder<RecipeSerializer<?>, ChartedStarMapRecipe.Serializer> CHARTED_STAR_MAP = SERIALIZERS.register(
      "charted_star_map", ChartedStarMapRecipe.Serializer::new
   );
}
