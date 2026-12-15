package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MinecraftKnowledgeBase {
    private static final long REFRESH_INTERVAL = 1200L;
    private static final int MAX_RECIPE_FACTS = 16384;

    private final Map<String, ItemFact> items = new HashMap<>();
    private final Map<String, BlockFact> blocks = new HashMap<>();
    private final Map<String, EntityFact> entityTypes = new HashMap<>();
    private final Map<String, List<RecipeFact>> recipesByOutput = new HashMap<>();
    private final Map<String, List<RecipeFact>> recipesByIngredient = new HashMap<>();
    private List<String> biomeIds = List.of();
    private List<String> structureIds = List.of();

    private long lastRefreshTick = Long.MIN_VALUE;
    private int recipeCount;
    private int craftingRecipeCount;
    private int cookingRecipeCount;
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
        this.items.clear();
        this.blocks.clear();
        this.entityTypes.clear();
        this.recipesByOutput.clear();
        this.recipesByIngredient.clear();
        this.recipeCount = 0;
        this.craftingRecipeCount = 0;
        this.cookingRecipeCount = 0;
        this.indexedIngredientCount = 0;

        this.indexItems();
        this.indexBlocks(level);
        this.indexEntityTypes();

        this.biomeIds = registryIds(level.registryAccess().registryOrThrow(
                net.minecraft.core.registries.Registries.BIOME
        ));
        this.structureIds = registryIds(level.registryAccess().registryOrThrow(
                net.minecraft.core.registries.Registries.STRUCTURE
        ));
        this.indexRecipes(level);
    }

    private void indexItems() {
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
            if (key == null) continue;

            ItemStack stack = new ItemStack(item);
            String blockId = item instanceof BlockItem blockItem
                    ? BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()).toString()
                    : "";
            this.items.put(key.toString(), new ItemFact(
                    key.toString(),
                    item.getMaxStackSize(),
                    item.getMaxDamage(),
                    item.isEdible(),
                    item instanceof DiggerItem,
                    item instanceof BlockItem,
                    stack.is(ItemTags.LOGS),
                    stack.is(ItemTags.PLANKS),
                    blockId
            ));
        }
    }

    private void indexBlocks(ServerLevel level) {
        BlockPos samplePosition = BlockPos.ZERO;
        for (Block block : BuiltInRegistries.BLOCK) {
            ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
            if (key == null) continue;
            BlockState state = block.defaultBlockState();
            this.blocks.put(key.toString(), new BlockFact(
                    key.toString(),
                    state.getDestroySpeed(level, samplePosition),
                    state.requiresCorrectToolForDrops(),
                    state.isSolidRender(level, samplePosition),
                    !state.getFluidState().isEmpty(),
                    state.is(BlockTags.LOGS),
                    state.is(BlockTags.LEAVES),
                    state.getLightEmission(level, samplePosition)
            ));
        }
    }

    private void indexEntityTypes() {
        for (EntityType<?> entityType : BuiltInRegistries.ENTITY_TYPE) {
            ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(entityType);
            if (key == null) continue;
            this.entityTypes.put(key.toString(), new EntityFact(
                    key.toString(),
                    entityType.getCategory().name(),
                    entityType.isSummonable(),
                    entityType.fireImmune()
            ));
        }
    }

    private void indexRecipes(ServerLevel level) {
        List<Recipe<?>> recipes = new ArrayList<>(level.getRecipeManager().getRecipes());
        recipes.sort(Comparator.comparing(recipe -> recipe.getId().toString()));
        for (Recipe<?> recipe : recipes) {
            if (this.recipeCount >= MAX_RECIPE_FACTS) break;
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (result.isEmpty()) continue;

            ResourceLocation outputKey = BuiltInRegistries.ITEM.getKey(result.getItem());
            if (outputKey == null) continue;
            String outputId = outputKey.toString();

            List<IngredientFact> ingredientFacts = new ArrayList<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) {
                    ingredientFacts.add(new IngredientFact(List.of()));
                    continue;
                }

                List<String> choices = new ArrayList<>();
                for (ItemStack candidate : ingredient.getItems()) {
                    if (candidate.isEmpty()) continue;
                    ResourceLocation key = BuiltInRegistries.ITEM.getKey(candidate.getItem());
                    if (key != null) choices.add(key.toString());
                }
                choices = choices.stream().distinct().sorted().toList();
                ingredientFacts.add(new IngredientFact(choices));
                this.indexedIngredientCount++;
            }

            int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 0;
            int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : 0;
            RecipeFact fact = new RecipeFact(
                    recipe.getId().toString(),
                    recipe.getType().toString(),
                    outputId,
                    result.getCount(),
                    width,
                    height,
                    List.copyOf(ingredientFacts)
            );
            this.recipesByOutput.computeIfAbsent(outputId, ignored -> new ArrayList<>()).add(fact);
            for (IngredientFact ingredient : ingredientFacts) {
                for (String choice : ingredient.choices()) {
                    this.recipesByIngredient.computeIfAbsent(choice, ignored -> new ArrayList<>()).add(fact);
                }
            }

            this.recipeCount++;
            if (recipe.getType() == net.minecraft.world.item.crafting.RecipeType.CRAFTING) {
                this.craftingRecipeCount++;
            } else if (recipe.getType() == net.minecraft.world.item.crafting.RecipeType.SMELTING
                    || recipe.getType() == net.minecraft.world.item.crafting.RecipeType.BLASTING
                    || recipe.getType() == net.minecraft.world.item.crafting.RecipeType.SMOKING
                    || recipe.getType() == net.minecraft.world.item.crafting.RecipeType.CAMPFIRE_COOKING) {
                this.cookingRecipeCount++;
            }
        }

        this.recipesByOutput.replaceAll((id, facts) -> List.copyOf(facts));
        this.recipesByIngredient.replaceAll((id, facts) -> facts.stream()
                .distinct()
                .sorted(Comparator.comparing(RecipeFact::id))
                .toList());
    }

    private static List<String> registryIds(Registry<?> registry) {
        return registry.keySet().stream().map(ResourceLocation::toString).sorted().toList();
    }

    public void reset() {
        this.items.clear();
        this.blocks.clear();
        this.entityTypes.clear();
        this.recipesByOutput.clear();
        this.recipesByIngredient.clear();
        this.biomeIds = List.of();
        this.structureIds = List.of();
        this.lastRefreshTick = Long.MIN_VALUE;
        this.recipeCount = 0;
        this.craftingRecipeCount = 0;
        this.cookingRecipeCount = 0;
        this.indexedIngredientCount = 0;
    }

    public ItemFact item(String itemId) {
        return this.items.get(itemId);
    }

    public BlockFact block(String blockId) {
        return this.blocks.get(blockId);
    }

    public EntityFact entityType(String entityId) {
        return this.entityTypes.get(entityId);
    }

    public List<RecipeFact> recipesFor(String outputItemId) {
        return this.recipesByOutput.getOrDefault(outputItemId, List.of());
    }

    public List<RecipeFact> recipesUsing(String ingredientItemId) {
        return this.recipesByIngredient.getOrDefault(ingredientItemId, List.of());
    }

    public List<String> biomeIds() {
        return this.biomeIds;
    }

    public List<String> structureIds() {
        return this.structureIds;
    }

    public int itemCount() {
        return this.items.size();
    }

    public int blockCount() {
        return this.blocks.size();
    }

    public int entityTypeCount() {
        return this.entityTypes.size();
    }

    public int biomeCount() {
        return this.biomeIds.size();
    }

    public int structureCount() {
        return this.structureIds.size();
    }

    public int recipeCount() {
        return this.recipeCount;
    }

    public int craftingRecipeCount() {
        return this.craftingRecipeCount;
    }

    public int cookingRecipeCount() {
        return this.cookingRecipeCount;
    }

    public int indexedIngredientCount() {
        return this.indexedIngredientCount;
    }

    public List<SemanticFact> factsAbout(String subjectId) {
        List<SemanticFact> facts = new ArrayList<>();
        ItemFact item = this.items.get(subjectId);
        if (item != null) {
            facts.add(new SemanticFact(subjectId, "MAX_STACK_SIZE", Integer.toString(item.maxStackSize())));
            if (item.damageable()) facts.add(new SemanticFact(subjectId, "HAS_DURABILITY", Integer.toString(item.maxDamage())));
            if (item.edible()) facts.add(new SemanticFact(subjectId, "IS_EDIBLE", "true"));
            if (item.tool()) facts.add(new SemanticFact(subjectId, "IS_TOOL", "true"));
            if (item.placeable()) facts.add(new SemanticFact(subjectId, "PLACES_BLOCK", item.blockId()));
            if (item.log()) facts.add(new SemanticFact(subjectId, "IS_LOG", "true"));
            if (item.plank()) facts.add(new SemanticFact(subjectId, "IS_PLANK", "true"));
        }

        BlockFact block = this.blocks.get(subjectId);
        if (block != null) {
            facts.add(new SemanticFact(subjectId, "DESTROY_SPEED", Float.toString(block.destroySpeed())));
            if (block.requiresCorrectTool()) facts.add(new SemanticFact(subjectId, "REQUIRES_CORRECT_TOOL", "true"));
            facts.add(new SemanticFact(subjectId, "SOLID_RENDER", Boolean.toString(block.solid())));
            if (block.fluid()) facts.add(new SemanticFact(subjectId, "CONTAINS_FLUID", "true"));
            if (block.log()) facts.add(new SemanticFact(subjectId, "IS_LOG_BLOCK", "true"));
            if (block.leaves()) facts.add(new SemanticFact(subjectId, "IS_LEAVES", "true"));
            if (block.lightEmission() > 0) {
                facts.add(new SemanticFact(subjectId, "EMITS_LIGHT", Integer.toString(block.lightEmission())));
            }
        }

        EntityFact entity = this.entityTypes.get(subjectId);
        if (entity != null) {
            facts.add(new SemanticFact(subjectId, "ENTITY_CATEGORY", entity.category()));
            facts.add(new SemanticFact(subjectId, "SUMMONABLE", Boolean.toString(entity.summonable())));
            facts.add(new SemanticFact(subjectId, "FIRE_IMMUNE", Boolean.toString(entity.fireImmune())));
        }

        for (RecipeFact recipe : this.recipesFor(subjectId)) {
            facts.add(new SemanticFact(subjectId, "PRODUCED_BY_RECIPE", recipe.id()));
        }
        for (RecipeFact recipe : this.recipesUsing(subjectId)) {
            facts.add(new SemanticFact(subjectId, "USED_IN_RECIPE", recipe.id()));
        }
        return List.copyOf(facts);
    }

    public String diagnosticsJson() {
        return "{\"items\":" + this.itemCount()
                + ",\"blocks\":" + this.blockCount()
                + ",\"entityTypes\":" + this.entityTypeCount()
                + ",\"biomes\":" + this.biomeCount()
                + ",\"structures\":" + this.structureCount()
                + ",\"recipes\":" + this.recipeCount
                + ",\"craftingRecipes\":" + this.craftingRecipeCount
                + ",\"cookingRecipes\":" + this.cookingRecipeCount
                + ",\"indexedIngredientChoices\":" + this.indexedIngredientCount + "}";
    }

    public record ItemFact(
            String id,
            int maxStackSize,
            int maxDamage,
            boolean edible,
            boolean tool,
            boolean placeable,
            boolean log,
            boolean plank,
            String blockId
    ) {
        public boolean damageable() {
            return this.maxDamage > 0;
        }
    }

    public record BlockFact(
            String id,
            float destroySpeed,
            boolean requiresCorrectTool,
            boolean solid,
            boolean fluid,
            boolean log,
            boolean leaves,
            int lightEmission
    ) {
    }

    public record EntityFact(String id, String category, boolean summonable, boolean fireImmune) {
    }

    public record IngredientFact(List<String> choices) {
        public IngredientFact {
            choices = List.copyOf(choices);
        }
    }

    public record RecipeFact(
            String id,
            String type,
            String outputId,
            int outputCount,
            int width,
            int height,
            List<IngredientFact> ingredients
    ) {
        public RecipeFact {
            ingredients = List.copyOf(ingredients);
        }
    }

    public record SemanticFact(String subject, String relation, String object) {
    }
}