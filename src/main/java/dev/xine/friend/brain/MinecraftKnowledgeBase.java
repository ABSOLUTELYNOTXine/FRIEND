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

    public long revision() {
        return this.lastRefreshTick;
    }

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
                    String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())),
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

    public DependencyPlan planDependencies(
            String targetItemId,
            int targetCount,
            Map<String, Integer> inventory,
            int maximumDepth
    ) {
        return planDependencies(this.recipesByOutput, targetItemId, targetCount, inventory, maximumDepth);
    }

    public static DependencyPlan planDependencies(
            Map<String, List<RecipeFact>> recipeGraph,
            String targetItemId,
            int targetCount,
            Map<String, Integer> inventory,
            int maximumDepth
    ) {
        if (recipeGraph == null || targetItemId == null || targetItemId.isBlank() || targetCount <= 0) {
            return DependencyPlan.empty(targetItemId);
        }

        PlanState state = new PlanState();
        if (inventory != null) {
            inventory.forEach((item, count) -> {
                if (item != null && !item.isBlank() && count != null && count > 0) {
                    state.inventory.put(item, count);
                }
            });
        }

        boolean resolved = resolveDependency(
                targetItemId,
                targetCount,
                Math.max(1, Math.min(12, maximumDepth)),
                0,
                new java.util.HashSet<>(),
                state,
                recipeGraph
        );

        return new DependencyPlan(
                targetItemId,
                targetCount,
                Map.copyOf(state.rawRequirements),
                List.copyOf(state.recipeSteps),
                state.rawRequirements.values().stream().mapToInt(Integer::intValue).sum(),
                resolved
        );
    }

    private static boolean resolveDependency(
            String itemId,
            int requestedCount,
            int maximumDepth,
            int depth,
            java.util.Set<String> activePath,
            PlanState state,
            Map<String, List<RecipeFact>> recipeGraph
    ) {
        if (requestedCount <= 0) return true;

        int available = state.inventory.getOrDefault(itemId, 0);
        int taken = Math.min(available, requestedCount);
        if (taken > 0) {
            setInventoryCount(state, itemId, available - taken);
        }
        int missing = requestedCount - taken;
        if (missing <= 0) return true;

        if (depth >= maximumDepth || activePath.contains(itemId)) {
            addRawRequirement(state, itemId, missing);
            return false;
        }

        List<RecipeFact> candidates = recipeGraph.getOrDefault(itemId, List.of());
        if (candidates.isEmpty()) {
            addRawRequirement(state, itemId, missing);
            return false;
        }

        PlanState bestState = null;
        double bestCost = Double.POSITIVE_INFINITY;
        boolean bestResolved = false;

        java.util.Set<String> nextPath = new java.util.HashSet<>(activePath);
        nextPath.add(itemId);

        for (RecipeFact recipe : candidates) {
            if (recipe.outputCount() <= 0) continue;
            int batches = (missing + recipe.outputCount() - 1) / recipe.outputCount();
            PlanState candidateState = state.copy();
            boolean allIngredientsResolved = true;
            boolean recipePossible = true;
            Map<String, Integer> ingredientUse = new HashMap<>();

            for (IngredientFact ingredient : recipe.ingredients()) {
                if (ingredient.choices().isEmpty()) continue;
                for (int batch = 0; batch < batches; batch++) {
                    AlternativeResolution alternative = resolveIngredientAlternative(
                            ingredient.choices(),
                            maximumDepth,
                            depth + 1,
                            nextPath,
                            candidateState,
                            recipeGraph
                    );
                    if (alternative == null) {
                        recipePossible = false;
                        break;
                    }
                    candidateState = alternative.state();
                    ingredientUse.merge(alternative.itemId(), 1, Integer::sum);
                    allIngredientsResolved &= alternative.fullyResolved();
                }
                if (!recipePossible) break;
            }

            if (!recipePossible) continue;

            int craftedCount = batches * recipe.outputCount();
            candidateState.inventory.merge(itemId, craftedCount - missing, Integer::sum);
            candidateState.recipeSteps.add(new RecipeStep(
                    recipe.id(),
                    recipe.type(),
                    itemId,
                    batches,
                    craftedCount,
                    recipe.width(),
                    recipe.height(),
                    Map.copyOf(ingredientUse)
            ));

            int rawUnits = candidateState.rawRequirements.values().stream()
                    .mapToInt(Integer::intValue)
                    .sum();
            double cost = rawUnits
                    + candidateState.recipeSteps.size() * 0.08D
                    + (allIngredientsResolved ? 0.0D : 0.02D);
            if (cost < bestCost) {
                bestCost = cost;
                bestState = candidateState;
                bestResolved = allIngredientsResolved
                        && candidateState.rawRequirements.isEmpty();
            }
        }

        if (bestState == null) {
            addRawRequirement(state, itemId, missing);
            return false;
        }

        state.replaceWith(bestState);
        return bestResolved;
    }

    private static AlternativeResolution resolveIngredientAlternative(
            List<String> choices,
            int maximumDepth,
            int depth,
            java.util.Set<String> activePath,
            PlanState currentState,
            Map<String, List<RecipeFact>> recipeGraph
    ) {
        PlanState bestState = null;
        String bestItem = "";
        double bestCost = Double.POSITIVE_INFINITY;
        boolean bestResolved = false;

        for (String choice : choices) {
            if (choice == null || choice.isBlank()) continue;
            PlanState trial = currentState.copy();
            int previousRaw = trial.rawRequirements.values().stream().mapToInt(Integer::intValue).sum();
            boolean resolved = resolveDependency(
                    choice,
                    1,
                    maximumDepth,
                    depth,
                    activePath,
                    trial,
                    recipeGraph
            );
            int nextRaw = trial.rawRequirements.values().stream().mapToInt(Integer::intValue).sum();
            int recipeCount = trial.recipeSteps.size() - currentState.recipeSteps.size();
            double cost = nextRaw - previousRaw + recipeCount * 0.08D;
            if (cost < bestCost) {
                bestCost = cost;
                bestState = trial;
                bestItem = choice;
                bestResolved = resolved;
            }
        }

        return bestState == null
                ? null
                : new AlternativeResolution(bestItem, bestState, bestResolved);
    }

    private static void addRawRequirement(PlanState state, String itemId, int count) {
        if (count <= 0) return;
        state.rawRequirements.merge(itemId, count, Integer::sum);
    }

    private static void setInventoryCount(PlanState state, String itemId, int count) {
        if (count <= 0) state.inventory.remove(itemId);
        else state.inventory.put(itemId, count);
    }

    private record AlternativeResolution(
            String itemId,
            PlanState state,
            boolean fullyResolved
    ) {
    }

    private static final class PlanState {
        private final Map<String, Integer> inventory = new HashMap<>();
        private final Map<String, Integer> rawRequirements = new HashMap<>();
        private final List<RecipeStep> recipeSteps = new ArrayList<>();

        private PlanState copy() {
            PlanState copy = new PlanState();
            copy.inventory.putAll(this.inventory);
            copy.rawRequirements.putAll(this.rawRequirements);
            copy.recipeSteps.addAll(this.recipeSteps);
            return copy;
        }

        private void replaceWith(PlanState source) {
            this.inventory.clear();
            this.inventory.putAll(source.inventory);
            this.rawRequirements.clear();
            this.rawRequirements.putAll(source.rawRequirements);
            this.recipeSteps.clear();
            this.recipeSteps.addAll(source.recipeSteps);
        }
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

    public record EntityFact(String id, String category, boolean fireImmune) {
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

    public record RecipeStep(
            String recipeId,
            String type,
            String outputId,
            int batches,
            int outputCount,
            int width,
            int height,
            Map<String, Integer> ingredientCounts
    ) {
        public RecipeStep {
            ingredientCounts = Map.copyOf(ingredientCounts);
        }
    }

    public record DependencyPlan(
            String targetItemId,
            int targetCount,
            Map<String, Integer> rawRequirements,
            List<RecipeStep> recipeSteps,
            int estimatedGatherUnits,
            boolean resolvedFromKnownRecipes
    ) {
        public DependencyPlan {
            rawRequirements = Map.copyOf(rawRequirements);
            recipeSteps = List.copyOf(recipeSteps);
        }

        static DependencyPlan empty(String targetItemId) {
            return new DependencyPlan(targetItemId, 0, Map.of(), List.of(), 0, false);
        }
    }

    public record SemanticFact(String subject, String relation, String object) {
    }
}