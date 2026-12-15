package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MinecraftCompletionPlanner {
    private static final List<Objective> CAPABILITY_OBJECTIVES = List.of(
            new Objective("minecraft:crafting_table", 1, 8.0D, "workstation"),
            new Objective("minecraft:wooden_pickaxe", 1, 4.2D, "basic_mining"),
            new Objective("minecraft:stone_pickaxe", 1, 6.2D, "stone_mining"),
            new Objective("minecraft:furnace", 1, 5.6D, "processing"),
            new Objective("minecraft:shield", 1, 4.4D, "defense"),
            new Objective("minecraft:torch", 16, 4.0D, "lighting"),
            new Objective("minecraft:bread", 8, 4.5D, "food_reserve"),
            new Objective("minecraft:iron_pickaxe", 1, 7.0D, "iron_mining"),
            new Objective("minecraft:iron_chestplate", 1, 4.8D, "armor"),
            new Objective("minecraft:bucket", 1, 5.2D, "fluid_control"),
            new Objective("minecraft:flint_and_steel", 1, 5.4D, "portal_ignition"),
            new Objective("minecraft:diamond_pickaxe", 1, 8.5D, "diamond_mining"),
            new Objective("minecraft:diamond_chestplate", 1, 6.0D, "advanced_armor"),
            new Objective("minecraft:blaze_powder", 6, 7.2D, "nether_progress"),
            new Objective("minecraft:ender_eye", 12, 10.0D, "stronghold_search"),
            new Objective("minecraft:bow", 1, 4.0D, "ranged_combat"),
            new Objective("minecraft:arrow", 32, 3.8D, "ranged_ammunition")
    );

    private static final Map<java.util.UUID, CachedObjective> OBJECTIVE_CACHE = new HashMap<>();
    private static final Map<java.util.UUID, CachedBlockSearch> BLOCK_SEARCH_CACHE = new HashMap<>();
    private static final long BLOCK_SEARCH_CACHE_TICKS = 10L;

    private MinecraftCompletionPlanner() {
    }

    public static ObjectivePlan selectObjective(
            ServerPlayer actor,
            MinecraftKnowledgeBase knowledge,
            boolean hasCraftingTable
    ) {
        if (actor == null || knowledge == null || knowledge.recipeCount() == 0) return null;
        long tick = actor.serverLevel().getGameTime();
        int inventorySignature = inventorySignature(actor);
        java.util.UUID actorId = actor.getUUID();
        CachedObjective cached = OBJECTIVE_CACHE.get(actorId);
        if (cached != null
                && cached.inventorySignature() == inventorySignature
                && cached.recipeCount() == knowledge.recipeCount()
                && cached.knowledgeRevision() == knowledge.revision()
                && cached.hasCraftingTable() == hasCraftingTable) {
            return cached.plan();
        }

        ObjectivePlan selected = computeObjective(actor, knowledge, hasCraftingTable);
        OBJECTIVE_CACHE.put(actorId, new CachedObjective(
                tick, inventorySignature, knowledge.recipeCount(), knowledge.revision(), hasCraftingTable, selected
        ));
        if (OBJECTIVE_CACHE.size() > 64) {
            OBJECTIVE_CACHE.entrySet().removeIf(entry -> tick - entry.getValue().tick() > 1200L);
            if (OBJECTIVE_CACHE.size() > 64) OBJECTIVE_CACHE.clear();
        }
        return selected;
    }

    private static ObjectivePlan computeObjective(
            ServerPlayer actor,
            MinecraftKnowledgeBase knowledge,
            boolean hasCraftingTable
    ) {
        Map<String, Integer> inventory = inventoryCounts(actor);
        ObjectivePlan best = null;
        double bestUtility = Double.NEGATIVE_INFINITY;

        for (Objective objective : CAPABILITY_OBJECTIVES) {
            if (isSatisfied(actor, objective)) continue;
            MinecraftKnowledgeBase.DependencyPlan dependencies = knowledge.planDependencies(
                    objective.itemId(),
                    objective.count(),
                    inventory,
                    8
            );
            double rawCost = weightedGatherCost(dependencies.rawRequirements());
            double recipeCost = dependencies.recipeSteps().size() * 0.14D;
            double unavailableStationCost = 0.0D;
            if (!hasCraftingTable && dependencies.recipeSteps().stream()
                    .anyMatch(step -> step.width() > 2 || step.height() > 2)) {
                unavailableStationCost = 3.0D;
            }
            double utility = objective.utility()
                    / (1.0D + rawCost * 0.28D + recipeCost + unavailableStationCost);
            if (dependencies.recipeSteps().isEmpty()
                    && dependencies.rawRequirements().isEmpty()) {
                utility *= 0.2D;
            }
            if (utility > bestUtility) {
                bestUtility = utility;
                best = new ObjectivePlan(objective, dependencies, utility);
            }
        }

        return best;
    }

    public static String nextCraftingTarget(
            ServerPlayer actor,
            boolean hasCraftingTable,
            MinecraftKnowledgeBase knowledge
    ) {
        ObjectivePlan objective = selectObjective(actor, knowledge, hasCraftingTable);
        if (objective == null) return null;

        for (MinecraftKnowledgeBase.RecipeStep step : objective.dependencies().recipeSteps()) {
            if (!"minecraft:crafting".equals(step.type())) continue;
            if ((step.width() > 2 || step.height() > 2) && !hasCraftingTable) {
                return null;
            }
            return step.outputId();
        }
        return null;
    }

    public static Set<String> requiredDropIds(
            ServerPlayer actor,
            MinecraftKnowledgeBase knowledge
    ) {
        Set<String> required = new LinkedHashSet<>();
        ObjectivePlan objective = selectObjective(
                actor,
                knowledge,
                hasNearbyBlock(actor, Blocks.CRAFTING_TABLE, 8)
        );
        if (objective != null) {
            required.addAll(objective.dependencies().rawRequirements().keySet());
        }

        if (actor != null && actor.getFoodData().getFoodLevel() <= 14) {
            required.add("minecraft:bread");
            required.add("minecraft:apple");
            required.add("minecraft:cooked_beef");
            required.add("minecraft:cooked_porkchop");
            required.add("minecraft:cooked_mutton");
        }
        return Set.copyOf(required);
    }

    public static Set<String> requiredDropIds(ServerPlayer actor) {
        return requiredDropIds(actor, null);
    }

    public static boolean isRequiredPickup(
            ServerPlayer actor,
            String itemId,
            MinecraftKnowledgeBase knowledge
    ) {
        if (actor == null || itemId == null || itemId.isBlank()) return false;
        return requiredDropIds(actor, knowledge).contains(itemId);
    }

    public static boolean isRequiredPickup(ServerPlayer actor, String itemId) {
        return isRequiredPickup(actor, itemId, null);
    }

    public static String stage(ServerPlayer actor) {
        if (actor == null) return "inactive";
        if (actor.serverLevel().dimension() == Level.END) return "ender_dragon";
        if (actor.serverLevel().dimension() == Level.NETHER) return "nether_world_exploration";
        return "overworld_capability_acquisition";
    }

    public static int count(ServerPlayer actor, Item item) {
        if (actor == null || item == null) return 0;
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static int inventorySignature(ServerPlayer actor) {
        int hash = 1;
        for (int slot = 0; slot < actor.getInventory().getContainerSize(); slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            hash = 31 * hash + (stack.isEmpty() ? 0 : stack.getItem().hashCode());
            hash = 31 * hash + stack.getCount();
            hash = 31 * hash + stack.getDamageValue();
        }
        return hash;
    }

    private record CachedObjective(
            long tick,
            int inventorySignature,
            int recipeCount,
            long knowledgeRevision,
            boolean hasCraftingTable,
            ObjectivePlan plan
    ) {
    }

    private static Map<String, Integer> inventoryCounts(ServerPlayer actor) {
        Map<String, Integer> result = new HashMap<>();
        for (int slot = 0; slot < actor.getInventory().getContainerSize(); slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            result.merge(itemId, stack.getCount(), Integer::sum);
        }
        return result;
    }

    private static double weightedGatherCost(Map<String, Integer> rawRequirements) {
        double cost = 0.0D;
        for (Map.Entry<String, Integer> entry : rawRequirements.entrySet()) {
            String item = entry.getKey();
            double unitCost = switch (item) {
                case "minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log",
                        "minecraft:jungle_log", "minecraft:acacia_log", "minecraft:dark_oak_log",
                        "minecraft:mangrove_log", "minecraft:cherry_log", "minecraft:bamboo" -> 0.55D;
                case "minecraft:cobblestone", "minecraft:coal", "minecraft:flint", "minecraft:sand" -> 0.7D;
                case "minecraft:raw_iron", "minecraft:iron_ingot", "minecraft:copper_ingot" -> 1.4D;
                case "minecraft:diamond", "minecraft:obsidian" -> 4.2D;
                case "minecraft:ender_pearl", "minecraft:blaze_rod" -> 5.0D;
                default -> 1.0D;
            };
            cost += entry.getValue() * unitCost;
        }
        return cost;
    }

    private static boolean isSatisfied(ServerPlayer actor, Objective objective) {
        String id = objective.itemId();
        return switch (id) {
            case "minecraft:crafting_table" -> count(actor, Items.CRAFTING_TABLE) > 0
                    || hasNearbyBlock(actor, Blocks.CRAFTING_TABLE, 8);
            case "minecraft:wooden_pickaxe" -> hasPickaxeTier(actor, 1);
            case "minecraft:stone_pickaxe" -> hasPickaxeTier(actor, 2);
            case "minecraft:iron_pickaxe" -> hasPickaxeTier(actor, 3);
            case "minecraft:diamond_pickaxe" -> hasPickaxeTier(actor, 4);
            case "minecraft:furnace" -> count(actor, Items.FURNACE) > 0
                    || hasNearbyBlock(actor, Blocks.FURNACE, 8);
            case "minecraft:bread" -> hasEdibleFood(actor);
            case "minecraft:torch" -> count(actor, Items.TORCH) >= objective.count();
            case "minecraft:shield" -> count(actor, Items.SHIELD) > 0;
            case "minecraft:iron_chestplate" -> hasArmorTier(actor, 2);
            case "minecraft:diamond_chestplate" -> hasArmorTier(actor, 3);
            case "minecraft:bucket" -> count(actor, Items.BUCKET) > 0;
            case "minecraft:flint_and_steel" -> count(actor, Items.FLINT_AND_STEEL) > 0;
            case "minecraft:blaze_powder" -> count(actor, Items.BLAZE_POWDER) >= objective.count();
            case "minecraft:ender_eye" -> count(actor, Items.ENDER_EYE) >= objective.count();
            case "minecraft:bow" -> count(actor, Items.BOW) > 0;
            case "minecraft:arrow" -> count(actor, Items.ARROW) >= objective.count();
            default -> countItem(actor, id) >= objective.count();
        };
    }

    private static boolean hasPickaxeTier(ServerPlayer actor, int minimumTier) {
        return count(actor, Items.WOODEN_PICKAXE) > 0 && minimumTier <= 1
                || count(actor, Items.STONE_PICKAXE) > 0 && minimumTier <= 2
                || count(actor, Items.IRON_PICKAXE) > 0 && minimumTier <= 3
                || count(actor, Items.DIAMOND_PICKAXE) > 0 && minimumTier <= 4
                || count(actor, Items.NETHERITE_PICKAXE) > 0;
    }

    private static boolean hasArmorTier(ServerPlayer actor, int minimumTier) {
        ItemStack chest = actor.getInventory().getArmor(2);
        if (chest.isEmpty()) return false;
        if (minimumTier <= 1) return chest.is(Items.LEATHER_CHESTPLATE)
                || chest.is(Items.CHAINMAIL_CHESTPLATE)
                || chest.is(Items.IRON_CHESTPLATE)
                || chest.is(Items.DIAMOND_CHESTPLATE)
                || chest.is(Items.NETHERITE_CHESTPLATE);
        if (minimumTier == 2) return chest.is(Items.IRON_CHESTPLATE)
                || chest.is(Items.DIAMOND_CHESTPLATE)
                || chest.is(Items.NETHERITE_CHESTPLATE);
        return chest.is(Items.DIAMOND_CHESTPLATE) || chest.is(Items.NETHERITE_CHESTPLATE);
    }

    private static boolean hasEdibleFood(ServerPlayer actor) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.isEdible() && stack.getCount() >= 8) return true;
        }
        return false;
    }

    private static int countItem(ServerPlayer actor, String itemId) {
        int result = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty()
                    && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(itemId)) {
                result += stack.getCount();
            }
        }
        return result;
    }

    private static boolean hasNearbyBlock(ServerPlayer actor, Block block, int radius) {
        if (actor == null || block == null) return false;

        long tick = actor.level().getGameTime();
        BlockPos center = actor.blockPosition();
        String dimension = actor.level().dimension().location().toString();
        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
        int levelIdentity = System.identityHashCode(actor.level());
        java.util.UUID actorId = actor.getUUID();
        CachedBlockSearch cached = BLOCK_SEARCH_CACHE.get(actorId);
        if (cached != null
                && tick >= cached.tick()
                && tick - cached.tick() < BLOCK_SEARCH_CACHE_TICKS
                && cached.centerPosition() == center.asLong()
                && cached.dimension().equals(dimension)
                && cached.blockId().equals(blockId)
                && cached.radius() == radius
                && cached.levelIdentity() == levelIdentity) {
            return cached.found();
        }

        boolean found = false;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -2, -radius),
                center.offset(radius, 2, radius)
        )) {
            BlockState state = actor.level().getBlockState(pos);
            if (state.is(block)) {
                found = true;
                break;
            }
        }

        BLOCK_SEARCH_CACHE.put(actorId, new CachedBlockSearch(
                tick,
                center.asLong(),
                dimension,
                blockId,
                radius,
                levelIdentity,
                found
        ));
        if (BLOCK_SEARCH_CACHE.size() > 64) {
            BLOCK_SEARCH_CACHE.entrySet().removeIf(entry ->
                    tick - entry.getValue().tick() > 1200L
            );
            if (BLOCK_SEARCH_CACHE.size() > 64) BLOCK_SEARCH_CACHE.clear();
        }
        return found;
    }

    private record CachedBlockSearch(
            long tick,
            long centerPosition,
            String dimension,
            String blockId,
            int radius,
            int levelIdentity,
            boolean found
    ) {
    }

    public record Objective(
            String itemId,
            int count,
            double utility,
            String capability
    ) {
    }

    public record ObjectivePlan(
            Objective objective,
            MinecraftKnowledgeBase.DependencyPlan dependencies,
            double utilityScore
    ) {
    }
}