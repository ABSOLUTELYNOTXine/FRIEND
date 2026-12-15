package dev.xine.friend.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.entity.EntityType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MinecraftKnowledgeBase {
    private static final long REFRESH_INTERVAL = 1200L;
    private static final int MAX_RECIPE_FACTS = 16384;

    private final Map<String, List<RecipeFact>> recipesByOutput = new HashMap<>();
    private long lastRefreshTick = Long.MIN_VALUE;
    private int itemCount;
    private int blockCount;
    private int entityTypeCount;
    private int biomeCount;
    private int structureCount;
    private int recipeCount;
    private int craftingRecipeCount;
    private int smeltingRecipeCount;
    private int brewingRecipeCount;
    private int indexedIngredientCount;

    public void tick(ServerLevel level, long gameTick) {
        if (level == null) return;
        if (this.lastRefreshTick != Long.MIN_VALUE
                && gameTick - this.lastRefreshTick < REFRESH_INTERVAL) {
            return;
        }
        this.rebuild(level);
        this.lastRefreshTick = gameTick;
    }

    private void rebuild(ServerLevel level) {
        this.itemCount = BuiltInRegistries.ITEM.size();
        this.blockCount = BuiltInRegistries.BLOCK.size();
        this.entityTypeCount = BuiltInRegistries.ENTITY_TYPE.size();
        this.biomeCount = level.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .size();
        this.structureCount = level.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                .size();

        this.recipesByOutput.clear();
        this.recipeCount = 0;
        this.craftingRecipeCount = 0;
        this.smeltingRecipeCount = 0;
        this.brewingRecipeCount = 0;
        this.indexedIngredientCount = 0;

        List<Recipe<?>> recipes = new ArrayList<>(level.getRecipeManager().getRecipes());
        recipes.sort(Comparator.comparing(recipe -> recipe.getId().toString()));
        for (Recipe<?> recipe : recipes) {
            if (this.recipeCount >= MAX_RECIPE_FACTS) break;
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (result.isEmpty()) continue;

            ResourceLocation outputKey = BuiltInRegistries.ITEM.getKey(result.getItem());
            if (outputKey == null) continue;
            String outputId = outputKey.toString();
            String recipeType = String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()));
            Map<String, Integer> ingredients = new HashMap<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) continue;
                for (ItemStack candidate : ingredient.getItems()) {
                    if (candidate.isEmpty()) continue;
                    ResourceLocation key = BuiltInRegistries.ITEM.getKey(candidate.getItem());
                    if (key != null) ingredients.merge(key.toString(), 1, Math::max);
                }
                this.indexedIngredientCount++;
            }

            RecipeFact fact = new RecipeFact(
                    recipe.getId().toString(),
                    recipeType,
                    outputId,
                    result.getCount(),
                    Map.copyOf(ingredients)
            );
            this.recipesByOutput.computeIfAbsent(outputId, ignored -> new ArrayList<>()).add(fact);
            this.recipeCount++;
            if (recipe.getType() == net.minecraft.world.item.crafting.RecipeType.CRAFTING) {
                this.craftingRecipeCount++;
            } else if (recipe.getType() == net.minecraft.world.item.crafting.RecipeType.SMELTING) {
                this.smeltingRecipeCount++;
            } else if (recipe.getType() == net.minecraft.world.item.crafting.RecipeType.BLASTING
                    || recipe.getType() == net.minecraft.world.item.crafting.RecipeType.SMOKING
                    || recipe.getType() == net.minecraft.world.item.crafting.RecipeType.CAMPFIRE_COOKING) {
                this.smeltingRecipeCount++;
            }
        }

        this.recipesByOutput.replaceAll((id, facts) -> List.copyOf(facts));
    }

    public void reset() {
        this.recipesByOutput.clear();
        this.lastRefreshTick = Long.MIN_VALUE;
        this.itemCount = 0;
        this.blockCount = 0;
        this.entityTypeCount = 0;
        this.biomeCount = 0;
        this.structureCount = 0;
        this.recipeCount = 0;
        this.craftingRecipeCount = 0;
        this.smeltingRecipeCount = 0;
        this.brewingRecipeCount = 0;
        this.indexedIngredientCount = 0;
    }

    public List<RecipeFact> recipesFor(String itemId) {
        return this.recipesByOutput.getOrDefault(itemId, List.of());
    }

    public int itemCount() {
        return this.itemCount;
    }

    public int blockCount() {
        return this.blockCount;
    }

    public int entityTypeCount() {
        return this.entityTypeCount;
    }

    public int biomeCount() {
        return this.biomeCount;
    }

    public int structureCount() {
        return this.structureCount;
    }

    public int recipeCount() {
        return this.recipeCount;
    }

    public int craftingRecipeCount() {
        return this.craftingRecipeCount;
    }

    public int smeltingRecipeCount() {
        return this.smeltingRecipeCount;
    }

    public int brewingRecipeCount() {
        return this.brewingRecipeCount;
    }

    public int indexedIngredientCount() {
        return this.indexedIngredientCount;
    }

    public String diagnosticsJson() {
        return "{\"items\":" + this.itemCount
                + ",\"blocks\":" + this.blockCount
                + ",\"entityTypes\":" + this.entityTypeCount
                + ",\"biomes\":" + this.biomeCount
                + ",\"structures\":" + this.structureCount
                + ",\"recipes\":" + this.recipeCount
                + ",\"craftingRecipes\":" + this.craftingRecipeCount
                + ",\"smeltingAndCookingRecipes\":" + this.smeltingRecipeCount
                + ",\"indexedIngredientChoices\":" + this.indexedIngredientCount + "}";
    }

    public record RecipeFact(
            String id,
            String type,
            String outputId,
            int outputCount,
            Map<String, Integer> ingredientChoices
    ) {
    }
}