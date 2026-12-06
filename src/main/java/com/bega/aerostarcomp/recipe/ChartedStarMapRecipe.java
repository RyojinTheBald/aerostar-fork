package com.bega.aerostarcomp.recipe;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

/**
 * A shapeless crafting recipe that also needs a Northstar Space Atlas holding enough science for one
 * world. The atlas is not used up.
 *
 * <p>This is how a modpack makes a Star Map something that has to be observed first, the way Northstar's
 * own rocket destinations are. In the recipe file:
 *
 * <pre>
 * {
 *   "type": "aerostarcomp:charted_star_map",
 *   "planet": "northstar:mars",
 *   "required_science": 5.0,
 *   "ingredients": [ { "item": "northstar:space_atlas" }, ... ],
 *   "result": { "id": "aerostarcomp:star_map_mars", "count": 1 }
 * }
 * </pre>
 *
 * <p>List the atlas among the ingredients, so that recipe viewers show it.
 */
public class ChartedStarMapRecipe extends ShapelessRecipe {
   private final ItemStack output;
   private final ResourceLocation planet;
   private final float requiredScience;

   public ChartedStarMapRecipe(
      String group, CraftingBookCategory category, ItemStack output, NonNullList<Ingredient> ingredients, ResourceLocation planet, float requiredScience
   ) {
      super(group, category, output, ingredients);
      this.output = output;
      this.planet = planet;
      this.requiredScience = requiredScience;
   }

   @Override
   public boolean matches(CraftingInput input, Level level) {
      return super.matches(input, level) && hasChartedAtlas(input, level);
   }

   private boolean hasChartedAtlas(CraftingInput input, Level level) {
      for (int i = 0; i < input.size(); i++) {
         ItemStack stack = input.getItem(i);
         if (SpaceAtlas.isAtlas(stack) && SpaceAtlas.science(stack, this.planet, level) >= this.requiredScience) {
            return true;
         }
      }

      return false;
   }

   /** The atlas stays in the grid. */
   @Override
   public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
      NonNullList<ItemStack> remaining = super.getRemainingItems(input);
      for (int i = 0; i < input.size() && i < remaining.size(); i++) {
         ItemStack stack = input.getItem(i);
         if (SpaceAtlas.isAtlas(stack)) {
            remaining.set(i, stack.copyWithCount(1));
         }
      }

      return remaining;
   }

   @Override
   public RecipeSerializer<?> getSerializer() {
      return AeroStarCompRecipes.CHARTED_STAR_MAP.get();
   }

   public static class Serializer implements RecipeSerializer<ChartedStarMapRecipe> {
      private static final MapCodec<ChartedStarMapRecipe> CODEC = RecordCodecBuilder.mapCodec(
         instance -> instance.group(
               Codec.STRING.optionalFieldOf("group", "").forGetter(recipe -> recipe.getGroup()),
               CraftingBookCategory.CODEC.fieldOf("category").orElse(CraftingBookCategory.MISC).forGetter(recipe -> recipe.category()),
               ItemStack.STRICT_CODEC.fieldOf("result").forGetter(recipe -> recipe.output),
               Ingredient.CODEC_NONEMPTY
                  .listOf()
                  .xmap(Serializer::toNonNullList, Serializer::toList)
                  .fieldOf("ingredients")
                  .forGetter(recipe -> recipe.getIngredients()),
               ResourceLocation.CODEC.fieldOf("planet").forGetter(recipe -> recipe.planet),
               Codec.FLOAT.fieldOf("required_science").forGetter(recipe -> recipe.requiredScience)
            )
            .apply(instance, ChartedStarMapRecipe::new)
      );
      private static final StreamCodec<RegistryFriendlyByteBuf, ChartedStarMapRecipe> STREAM_CODEC = StreamCodec.of(
         Serializer::toNetwork, Serializer::fromNetwork
      );

      @Override
      public MapCodec<ChartedStarMapRecipe> codec() {
         return CODEC;
      }

      @Override
      public StreamCodec<RegistryFriendlyByteBuf, ChartedStarMapRecipe> streamCodec() {
         return STREAM_CODEC;
      }

      private static NonNullList<Ingredient> toNonNullList(List<Ingredient> list) {
         NonNullList<Ingredient> result = NonNullList.create();
         result.addAll(list);
         return result;
      }

      private static List<Ingredient> toList(NonNullList<Ingredient> list) {
         return list;
      }

      private static void toNetwork(RegistryFriendlyByteBuf buffer, ChartedStarMapRecipe recipe) {
         buffer.writeUtf(recipe.getGroup());
         buffer.writeEnum(recipe.category());
         NonNullList<Ingredient> ingredients = recipe.getIngredients();
         buffer.writeVarInt(ingredients.size());
         for (Ingredient ingredient : ingredients) {
            Ingredient.CONTENTS_STREAM_CODEC.encode(buffer, ingredient);
         }

         ItemStack.STREAM_CODEC.encode(buffer, recipe.output);
         buffer.writeResourceLocation(recipe.planet);
         buffer.writeFloat(recipe.requiredScience);
      }

      private static ChartedStarMapRecipe fromNetwork(RegistryFriendlyByteBuf buffer) {
         String group = buffer.readUtf();
         CraftingBookCategory category = buffer.readEnum(CraftingBookCategory.class);
         int count = buffer.readVarInt();
         NonNullList<Ingredient> ingredients = NonNullList.create();
         for (int i = 0; i < count; i++) {
            ingredients.add(Ingredient.CONTENTS_STREAM_CODEC.decode(buffer));
         }

         ItemStack output = ItemStack.STREAM_CODEC.decode(buffer);
         ResourceLocation planet = buffer.readResourceLocation();
         float requiredScience = buffer.readFloat();
         return new ChartedStarMapRecipe(group, category, output, ingredients, planet, requiredScience);
      }
   }
}
