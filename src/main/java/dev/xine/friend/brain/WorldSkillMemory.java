package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;


import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class WorldSkillMemory {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_EVENTS = 96;
    private static final int MAX_PLACEMENTS = 128;
    private static final int MAX_RECIPES = 96;
    private static final int MAX_MINING_EXPERIENCES = 128;
    private static final long MAX_SEQUENCE_GAP = 2400L;

    private final Map<String, Integer> blockBreaks = new HashMap<>();
    private final Map<String, Integer> blockPlaces = new HashMap<>();
    private final Map<String, Integer> craftedItems = new HashMap<>();
    private final Map<String, Integer> smeltedItems = new HashMap<>();
    private final Map<String, Integer> pickedItems = new HashMap<>();
    private final Map<String, String> placementItems = new HashMap<>();
    private final Map<String, Map<String, Integer>> dropsByBlock = new HashMap<>();
    private final Map<String, Map<String, Integer>> toolsByBlock = new HashMap<>();
    private final Map<String, RecipeExperience> recipes = new HashMap<>();
    private final Map<String, Integer> transitions = new HashMap<>();
    private final ArrayDeque<SkillEvent> recentEvents = new ArrayDeque<>();
    private final ArrayDeque<MiningExperience> recentMining = new ArrayDeque<>();
    private final ArrayDeque<PlacementExperience> recentPlacements = new ArrayDeque<>();

    private String previousAction = "";
    private long previousActionTick = Long.MIN_VALUE;
    private long totalActions;
    private String pendingDropBlock = "";
    private long pendingDropTick = Long.MIN_VALUE;
    private int pendingDropX;
    private int pendingDropY;
    private int pendingDropZ;
    private long lastAutocraftTick = Long.MIN_VALUE;
    private long agentMiningAttempts;
    private long agentMiningSuccesses;
    private long agentMiningFailures;
    private long agentPlacementAttempts;
    private long agentPlacementSuccesses;
    private long agentPlacementFailures;
    private long agentCraftSuccesses;
    private String lastAutocraftOutput = "";

    public void recordBlockBreak(
            String blockId,
            BlockState state,
            long tick,
            BlockPos pos,
            ServerPlayer player
    ) {
        String block = normalize(blockId);
        ItemStack held = player.getMainHandItem();
        String tool = held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        increment(this.blockBreaks, block);
        this.pendingDropBlock = block;
        this.pendingDropTick = tick;
        this.pendingDropX = pos.getX();
        this.pendingDropY = pos.getY();
        this.pendingDropZ = pos.getZ();

        if (!tool.isEmpty()) {
            increment(this.toolsByBlock.computeIfAbsent(block, ignored -> new HashMap<>()), tool);
        }

        Vec3 eye = player.getEyePosition();
        Vec3 target = Vec3.atCenterOf(pos);
        Vec3 difference = target.subtract(eye);
        double distance = difference.length();
        double horizontalDistance = Math.max(0.001D, difference.horizontalDistance());
        float targetYaw = (float) Math.toDegrees(Math.atan2(-difference.x, difference.z));
        float targetPitch = (float) -Math.toDegrees(Math.atan2(difference.y, horizontalDistance));
        float yawDifference = Math.abs(Mth.wrapDegrees(targetYaw - player.getYHeadRot()));
        float pitchDifference = Math.abs(Mth.wrapDegrees(targetPitch - player.getXRot()));
        Vec3 look = lookVector(player.getYHeadRot(), player.getXRot());
        HitResult crosshair = player.level().clip(new ClipContext(
                eye,
                eye.add(look.scale(5.0D)),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player
        ));
        boolean crosshairTarget = crosshair instanceof BlockHitResult hit
                && hit.getBlockPos().equals(pos);
        String biomeId = player.level().getBiome(pos).unwrapKey()
                .map(key -> key.location().toString())
                .orElse("unknown");
        String dimension = player.level().dimension().location().toString();
        int blockLight = player.level().getBrightness(LightLayer.BLOCK, pos);
        boolean raining = player.level().isRainingAt(pos);
        MiningExperience experience = new MiningExperience(
                block,
                tool,
                tick,
                pos.getX(), pos.getY(), pos.getZ(),
                player.getX(), player.getY(), player.getZ(),
                player.getYHeadRot(),
                player.getXRot(),
                distance,
                yawDifference,
                pitchDifference,
                crosshairTarget,
                !state.getCollisionShape(player.level(), pos).isEmpty(),
                state.requiresCorrectToolForDrops(),
                held.getDestroySpeed(state),
                player.getInventory().selected,
                dimension,
                biomeId,
                player.level().getDayTime(),
                blockLight,
                raining,
                "",
                "UNKNOWN",
                0.0F
        );
        this.recentMining.addLast(experience);
        while (this.recentMining.size() > MAX_MINING_EXPERIENCES) this.recentMining.removeFirst();
        this.record("BREAK", block, tool, "aimed=" + crosshairTarget, tick,
                pos.getX(), pos.getY(), pos.getZ());
    }

    private static Vec3 lookVector(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double horizontal = Math.cos(pitchRadians);
        return new Vec3(
                -Math.sin(yawRadians) * horizontal,
                -Math.sin(pitchRadians),
                Math.cos(yawRadians) * horizontal
        ).normalize();
    }

    private void associateDropWithMining(
            String itemId,
            long tick,
            int x,
            int y,
            int z
    ) {
        String item = normalize(itemId);
        List<MiningExperience> values = new ArrayList<>(this.recentMining);
        for (int i = values.size() - 1; i >= 0; i--) {
            MiningExperience experience = values.get(i);
            long age = tick - experience.tick();
            int dx = x - experience.x();
            int dy = y - experience.y();
            int dz = z - experience.z();
            if (age < 0L || age > 40L || dx * dx + dy * dy + dz * dz > 4) continue;
            values.set(i, experience.withDropItem(item));
            this.replaceMining(values);
            return;
        }
    }

    private void associatePurposeWithMining(String itemId, String purpose, long tick) {
        String item = normalize(itemId);
        List<MiningExperience> values = new ArrayList<>(this.recentMining);
        for (int i = values.size() - 1; i >= 0; i--) {
            MiningExperience experience = values.get(i);
            long age = tick - experience.tick();
            if (!experience.dropItem().equals(item) || age < 0L || age > 12000L) continue;
            values.set(i, experience.withPurpose(purpose, 0.85F));
            this.replaceMining(values);
            return;
        }
    }

    private void replaceMining(List<MiningExperience> values) {
        this.recentMining.clear();
        this.recentMining.addAll(values);
    }

    public void observeDemonstratorFrame(ServerPlayer demonstrator, PerceptionFrame frame) {
        if (demonstrator == null || frame == null
                || !(demonstrator.level() instanceof ServerLevel)) return;

        List<MiningExperience> values = new ArrayList<>(this.recentMining);
        boolean changed = false;
        for (int i = values.size() - 1; i >= 0; i--) {
            MiningExperience experience = values.get(i);
            long age = frame.gameTick() - experience.tick();
            if (age < 1L) continue;
            if (age > 100L) break;
            if (!experience.crosshairTarget()) continue;

            MiningExperience updated = experience;
            if (age <= 8L) {
                BlockObservation revealed = frame.blocks().stream()
                        .filter(BlockObservation::centerRay)
                        .filter(BlockObservation::hit)
                        .filter(block -> block.packedPosition()
                                != BlockPos.asLong(experience.x(), experience.y(), experience.z()))
                        .filter(block -> block.distance() > experience.distance() + 0.2D)
                        .filter(block -> isResourceBlockId(block.blockId()))
                        .findFirst()
                        .orElse(null);
                if (revealed != null) {
                    String purpose = "REVEALS_RESOURCE:" + revealed.blockId();
                    if (!hasPurposeToken(updated.purpose(), purpose)) {
                        updated = updated.withPurpose(purpose, 0.96F);
                        this.record("BREAK_INTENT", experience.blockId(), "",
                                purpose, frame.gameTick(), experience.x(), experience.y(), experience.z());
                    }
                }
            }

            if (age >= 2L && age <= 40L && experience.blocksMovement()) {
                double towardX = experience.x() + 0.5D - experience.playerX();
                double towardZ = experience.z() + 0.5D - experience.playerZ();
                double blockAlong = Math.sqrt(towardX * towardX + towardZ * towardZ);
                if (blockAlong > 0.05D) {
                    double directionX = towardX / blockAlong;
                    double directionZ = towardZ / blockAlong;
                    double movedX = demonstrator.getX() - experience.playerX();
                    double movedZ = demonstrator.getZ() - experience.playerZ();
                    double forwardProgress = movedX * directionX + movedZ * directionZ;
                    double lateralProgress = Math.abs(-movedX * directionZ + movedZ * directionX);
                    double verticalChange = Math.abs(demonstrator.getY() - experience.playerY());
                    if (infersClearPath(
                            true, true, blockAlong, forwardProgress, lateralProgress, verticalChange
                    )) {
                        String purpose = "CLEAR_PATH";
                        if (!hasPurposeToken(updated.purpose(), purpose)) {
                            updated = updated.withPurpose(purpose, 0.90F);
                            this.record("BREAK_INTENT", experience.blockId(), "",
                                    purpose, frame.gameTick(), experience.x(), experience.y(), experience.z());
                        }
                    }
                }
            }

            if (updated != experience) {
                values.set(i, updated);
                changed = true;
            }
        }

        if (changed) this.replaceMining(values);
    }

    static boolean infersClearPath(
            boolean crosshairTarget,
            boolean blocksMovement,
            double blockAlong,
            double forwardProgress,
            double lateralProgress,
            double verticalChange
    ) {
        return crosshairTarget
                && blocksMovement
                && blockAlong >= 0.35D
                && blockAlong <= 4.5D
                && forwardProgress >= blockAlong + 0.65D
                && lateralProgress <= 1.35D
                && verticalChange <= 1.6D;
    }

    static boolean isResourceBlockId(String blockId) {
        if (blockId == null) return false;
        String normalized = normalize(blockId);
        return normalized.endsWith("_ore")
                || normalized.equals("minecraft:ancient_debris");
    }

    private static boolean hasKnownPurpose(String purpose) {
        return purpose != null && !purpose.isBlank() && !purpose.equals("UNKNOWN");
    }

    private static boolean hasPurposePrefix(String purpose, String prefix) {
        if (!hasKnownPurpose(purpose) || prefix == null) return false;
        for (String token : purpose.split("\\|")) {
            if (token.startsWith(prefix)) return true;
        }
        return false;
    }

    private static boolean hasPurposeToken(String purpose, String expected) {
        if (!hasKnownPurpose(purpose) || expected == null) return false;
        for (String token : purpose.split("\\|")) {
            if (token.equals(expected)) return true;
        }
        return false;
    }

    public void recordBlockPlace(String blockId, String itemId, long tick, int x, int y, int z) {
        String block = normalize(blockId);
        String item = normalize(itemId);
        increment(this.blockPlaces, block);
        if (!item.isEmpty()) this.placementItems.put(block, item);
        this.recentPlacements.addLast(new PlacementExperience(block, x, y, z, tick));
        while (this.recentPlacements.size() > MAX_PLACEMENTS) this.recentPlacements.removeFirst();
        this.associatePurposeWithMining(item, "USED_IN_BUILD:" + block, tick);
        this.record("PLACE", block, item, "placed", tick, x, y, z);
    }

    public void recordCraft(
            String outputId,
            int outputCount,
            Map<String, Integer> ingredients,
            int gridSize,
            long tick
    ) {
        String output = normalize(outputId);
        if (output.isEmpty()) return;
        increment(this.craftedItems, output);
        if (ingredients != null && !ingredients.isEmpty()) {
            Map<String, Integer> normalized = new HashMap<>();
            ingredients.forEach((id, count) -> {
                String item = normalize(id);
                if (!item.isEmpty() && count != null && count > 0) normalized.merge(item, count, Integer::sum);
            });
            if (!normalized.isEmpty() && (this.recipes.size() < MAX_RECIPES || this.recipes.containsKey(output))) {
                this.recipes.put(output, new RecipeExperience(
                        Math.max(1, Math.min(64, outputCount)),
                        Math.max(1, Math.min(9, gridSize)),
                        normalized,
                        tick
                ));
            }
        }
        if (ingredients != null) {
            for (String ingredient : ingredients.keySet()) {
                this.associatePurposeWithMining(ingredient, "USED_IN_CRAFT:" + output, tick);
            }
        }
        this.record("CRAFT", output, "", "x" + Math.max(1, outputCount), tick, 0, 0, 0);
    }

    public void recordSmelt(String outputId, int count, long tick) {
        String output = normalize(outputId);
        increment(this.smeltedItems, output);
        this.record("SMELT", output, "", "x" + Math.max(1, count), tick, 0, 0, 0);
    }

    public void recordPickup(String itemId, int count, long tick, int x, int y, int z) {
        String item = normalize(itemId);
        increment(this.pickedItems, item);
        this.associateDropWithMining(item, tick, x, y, z);
        int dx = x - this.pendingDropX;
        int dy = y - this.pendingDropY;
        int dz = z - this.pendingDropZ;
        if (!this.pendingDropBlock.isEmpty()
                && tick >= this.pendingDropTick
                && tick - this.pendingDropTick <= 40L
                && dx * dx + dy * dy + dz * dz <= 4) {
            increment(this.dropsByBlock.computeIfAbsent(this.pendingDropBlock, ignored -> new HashMap<>()), item);
        }
        this.record("PICKUP", item, "", "x" + Math.max(1, count), tick, x, y, z);
    }

    public void recordAgentMiningAttempt() {
        this.agentMiningAttempts++;
    }

    public void recordAgentMiningResult(boolean success) {
        if (success) this.agentMiningSuccesses++;
        else this.agentMiningFailures++;
    }

    public void recordAgentPlacementAttempt() {
        this.agentPlacementAttempts++;
    }

    public void recordAgentPlacementResult(boolean success) {
        if (success) this.agentPlacementSuccesses++;
        else this.agentPlacementFailures++;
    }

    public void recordAgentCraftSuccess() {
        this.agentCraftSuccesses++;
    }

    public String preferredToolFor(String blockId) {
        Map<String, Integer> choices = this.toolsByBlock.get(normalize(blockId));
        if (choices == null || choices.isEmpty()) return "";
        return choices.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("");
    }

    public String preferredBuildingBlock() {
        return this.blockPlaces.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("");
    }

    public int observedBreakCount(String blockId) {
        return this.blockBreaks.getOrDefault(normalize(blockId), 0);
    }

    public boolean isUsefulPickup(ServerPlayer actor, String itemId) {
        return !this.itemPickupPurpose(actor, itemId).isBlank();
    }

    public String itemPickupPurpose(ServerPlayer actor, String itemId) {
        if (actor == null || itemId == null || itemId.isBlank()) return "";
        ResourceLocation key = ResourceLocation.tryParse(itemId);
        if (key == null) return "";
        Item item = BuiltInRegistries.ITEM.get(key);
        int owned = countItem(actor, itemId);
        if (item == Items.AIR || owned >= item.getMaxStackSize() || !hasRoomForItem(actor, item)) {
            return "";
        }

        ItemStack candidate = new ItemStack(item);
        if (candidate.isEdible() && actor.getFoodData().getFoodLevel() <= 16) {
            return "FOOD_FOR_HUNGER";
        }

        if (this.needsLogsForSurvivalProgression(actor) && candidate.is(ItemTags.LOGS)) {
            return "WOOD_FOR_CURRENT_CRAFTING_PROGRESSION";
        }
        if (this.needsCobblestoneForSurvivalProgression(actor) && item == Items.COBBLESTONE) {
            return "STONE_FOR_CURRENT_TOOL_OR_STATION_GOAL";
        }

        int missing = this.missingRawItemsForCurrentGoals(actor).getOrDefault(itemId, 0);
        if (missing > 0) {
            return "MATERIAL_FOR_ACTIVE_RECIPE_OR_BUILD_GOAL:" + missing;
        }

        for (MiningExperience experience : this.recentMining) {
            if (!experience.dropItem().equals(itemId) || !hasKnownPurpose(experience.purpose())) continue;
            if (hasPurposePrefix(experience.purpose(), "USED_IN_CRAFT:")) {
                return "MATERIAL_WITH_DEMONSTRATED_CRAFT_USE";
            }
            if (hasPurposePrefix(experience.purpose(), "USED_IN_BUILD:")) {
                return "MATERIAL_WITH_DEMONSTRATED_BUILD_USE";
            }
            if (hasPurposePrefix(experience.purpose(), "REVEALS_RESOURCE:")) {
                return "RESOURCE_FROM_A_DEMONSTRATED_MINING_CONTEXT";
            }
        }

        Block block = Block.byItem(item);
        if (block != Blocks.AIR && !(block instanceof FallingBlock)
                && block.defaultBlockState().isSolidRender(actor.level(), actor.blockPosition())
                && countSolidBuildingBlocks(actor) < 16) {
            return "SOLID_MATERIAL_FOR_CONSTRUCTION_OR_VERTICAL_TRAVERSAL";
        }
        return "";
    }

    private static int countSolidBuildingBlocks(ServerPlayer actor) {
        int total = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            Block block = Block.byItem(stack.getItem());
            if (block == Blocks.AIR || block instanceof FallingBlock) continue;
            if (block.defaultBlockState().isSolidRender(actor.level(), actor.blockPosition())) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private List<String> learnedResourceTargets() {
        java.util.Set<String> targets = new java.util.HashSet<>();
        for (MiningExperience experience : this.recentMining) {
            if (!experience.crosshairTarget()) continue;
            if (isResourceBlockId(experience.blockId()) && !experience.dropItem().isBlank()) {
                targets.add(experience.blockId());
            }
            for (String token : experience.purpose().split("\\|")) {
                if (token.startsWith("REVEALS_RESOURCE:")) {
                    String target = token.substring("REVEALS_RESOURCE:".length());
                    if (isResourceBlockId(target)) targets.add(target);
                }
            }
        }
        return targets.stream().sorted().toList();
    }

    private Map<String, Integer> missingRawItemsForCurrentGoals(ServerPlayer actor) {
        Map<String, Integer> missingRawItems = new HashMap<>();
        List<BlueprintBlock> blueprint = this.latestBlueprint();
        if (blueprint.size() >= 12 && blueprint.size() <= 128) {
            Map<String, Integer> requiredBlocks = new HashMap<>();
            for (BlueprintBlock block : blueprint) {
                requiredBlocks.merge(this.itemForPlacedBlock(block.blockId()), 1, Integer::sum);
            }
            for (Map.Entry<String, Integer> entry : requiredBlocks.entrySet()) {
                int missing = entry.getValue() - countItem(actor, entry.getKey());
                if (missing > 0) {
                    this.collectMissingIngredients(
                            actor, entry.getKey(), missing, 0, new java.util.HashSet<>(), missingRawItems
                    );
                }
            }
        }

        if (missingRawItems.isEmpty()) {
            List<Map.Entry<String, RecipeExperience>> goals = this.recipes.entrySet().stream()
                    .filter(entry -> countItem(actor, entry.getKey())
                            < Math.max(1, entry.getValue().outputCount()))
                    .sorted(Comparator
                            .comparingInt((Map.Entry<String, RecipeExperience> entry) -> countItem(actor, entry.getKey()))
                            .thenComparing((first, second) -> Integer.compare(
                                    this.craftedItems.getOrDefault(second.getKey(), 0),
                                    this.craftedItems.getOrDefault(first.getKey(), 0)
                            )))
                    .toList();
            if (!goals.isEmpty()) {
                Map.Entry<String, RecipeExperience> activeGoal = goals.get(0);
                this.collectMissingIngredients(
                        actor,
                        activeGoal.getKey(),
                        Math.max(1, activeGoal.getValue().outputCount()),
                        0,
                        new java.util.HashSet<>(),
                        missingRawItems
                );
            }
        }
        return missingRawItems;
    }

    public List<String> miningTargetsForCurrentNeeds(ServerPlayer actor) {
        boolean needsLogs = this.needsLogsForSurvivalProgression(actor);
        boolean needsCobblestone = this.needsCobblestoneForSurvivalProgression(actor);
        if (needsLogs || needsCobblestone) {
            Map<String, Integer> supportedBlockCounts = new HashMap<>();
            for (MiningExperience experience : this.recentMining) {
                if (!experience.crosshairTarget() || experience.dropItem().isBlank()) continue;
                ResourceLocation key = ResourceLocation.tryParse(experience.dropItem());
                if (key == null) continue;
                Item item = BuiltInRegistries.ITEM.get(key);
                boolean usefulDrop = needsLogs
                        && new ItemStack(item).is(ItemTags.LOGS)
                        || needsCobblestone && item == Items.COBBLESTONE;
                if (!usefulDrop) continue;
                supportedBlockCounts.merge(experience.blockId(), 1, Integer::sum);
            }
            if (!supportedBlockCounts.isEmpty()) {
                return supportedBlockCounts.keySet().stream()
                        .sorted(Comparator.comparingInt(
                                (String id) -> supportedBlockCounts.getOrDefault(id, 0)
                        ).reversed())
                        .toList();
            }
            return List.of();
        }

        Map<String, Integer> missingRawItems = this.missingRawItemsForCurrentGoals(actor);

        if (missingRawItems.isEmpty()) return this.learnedResourceTargets();

        Map<String, Integer> supportedBlockCounts = new HashMap<>();
        for (MiningExperience experience : this.recentMining) {
            if (!experience.crosshairTarget()
                    || experience.dropItem().isBlank()
                    || !hasKnownPurpose(experience.purpose())
                    || !missingRawItems.containsKey(experience.dropItem())) {
                continue;
            }
            supportedBlockCounts.merge(experience.blockId(), 1, Integer::sum);
        }

        java.util.Set<String> targets = new java.util.HashSet<>(this.learnedResourceTargets());
        targets.addAll(supportedBlockCounts.keySet());
        return targets.stream().sorted(Comparator.comparingInt(
                (String id) -> supportedBlockCounts.getOrDefault(id, 0)
        ).reversed()).toList();
    }

    private void collectMissingIngredients(
            ServerPlayer actor,
            String itemId,
            int neededCount,
            int depth,
            java.util.Set<String> visited,
            Map<String, Integer> rawNeeds
    ) {
        if (neededCount <= 0 || depth >= 6) return;
        int available = countItem(actor, itemId);
        int missing = Math.max(0, neededCount - available);
        if (missing == 0) return;

        RecipeExperience recipe = this.recipes.get(itemId);
        if (recipe == null || !visited.add(itemId)) {
            rawNeeds.merge(itemId, missing, Integer::sum);
            return;
        }

        int batches = Math.max(1, (missing + recipe.outputCount() - 1) / recipe.outputCount());
        for (Map.Entry<String, Integer> ingredient : recipe.ingredients().entrySet()) {
            this.collectMissingIngredients(
                    actor,
                    ingredient.getKey(),
                    ingredient.getValue() * batches,
                    depth + 1,
                    new java.util.HashSet<>(visited),
                    rawNeeds
            );
        }
    }

    public double miningContextSimilarity(
            String blockId,
            String dimension,
            String biome,
            int relativeHeight,
            long dayTime,
            int blockLight,
            boolean raining
    ) {
        double best = 0.0D;
        boolean night = Math.floorMod(dayTime, 24000L) >= 13000L
                && Math.floorMod(dayTime, 24000L) < 23000L;
        for (MiningExperience experience : this.recentMining) {
            if (!experience.blockId().equals(normalize(blockId))
                    || !experience.crosshairTarget()
                    || !hasKnownPurpose(experience.purpose())) {
                continue;
            }
            double score = experience.purposeConfidence() * 0.15D;
            if (experience.dimension().equals(dimension)) score += 0.35D;
            if (experience.biome().equals(biome)) score += 0.25D;
            int demonstratedHeight = experience.y() - (int) Math.floor(experience.playerY());
            score += Math.max(0.0D, 0.12D - Math.abs(demonstratedHeight - relativeHeight) * 0.03D);
            boolean demonstratedNight = Math.floorMod(experience.dayTime(), 24000L) >= 13000L
                    && Math.floorMod(experience.dayTime(), 24000L) < 23000L;
            if (demonstratedNight == night) score += 0.05D;
            score += Math.max(0.0D, 0.05D - Math.abs(experience.blockLight() - blockLight) * 0.003D);
            if (experience.raining() == raining) score += 0.03D;
            best = Math.max(best, score);
        }
        return best;
    }
    public String miningContextSummary() {
        long aimed = this.recentMining.stream().filter(MiningExperience::crosshairTarget).count();
        long linkedPurpose = this.recentMining.stream()
                .filter(experience -> hasKnownPurpose(experience.purpose()))
                .count();
        long clearPath = this.recentMining.stream()
                .filter(experience -> hasPurposePrefix(experience.purpose(), "CLEAR_PATH"))
                .count();
        long revealedResources = this.recentMining.stream()
                .filter(experience -> hasPurposePrefix(experience.purpose(), "REVEALS_RESOURCE:"))
                .count();
        return "contexts=" + this.recentMining.size()
                + " aimed=" + aimed
                + " purposeLinked=" + linkedPurpose
                + " clearPath=" + clearPath
                + " revealedResources=" + revealedResources;
    }

    public String itemForPlacedBlock(String blockId) {
        String item = this.placementItems.get(normalize(blockId));
        return item == null || item.isBlank() ? normalize(blockId) : item;
    }

    public boolean hasMaterialsForBlueprint(
            ServerPlayer actor,
            List<BlueprintBlock> blueprint
    ) {
        Map<String, Integer> required = new HashMap<>();
        for (BlueprintBlock block : blueprint) {
            required.merge(this.itemForPlacedBlock(block.blockId()), 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> entry : required.entrySet()) {
            if (countItem(actor, entry.getKey()) < entry.getValue()) return false;
        }
        return true;
    }

    public boolean wasRecentlyPlacedAt(long packedPosition) {
        return this.recentPlacements.stream().anyMatch(placement ->
                BlockPos.asLong(placement.x(), placement.y(), placement.z()) == packedPosition
        );
    }

    public List<BlueprintBlock> latestBlueprint() {
        if (this.recentPlacements.size() < 8) return List.of();
        PlacementExperience anchor = this.recentPlacements.getLast();
        Map<Long, PlacementExperience> unique = new HashMap<>();
        for (PlacementExperience placement : this.recentPlacements) {
            int dx = placement.x() - anchor.x();
            int dy = placement.y() - anchor.y();
            int dz = placement.z() - anchor.z();
            if (anchor.tick() - placement.tick() > 12000L
                    || Math.abs(dx) > 10 || Math.abs(dy) > 6 || Math.abs(dz) > 10) {
                continue;
            }
            unique.put(BlockPos.asLong(placement.x(), placement.y(), placement.z()), placement);
        }
        if (unique.size() < 8) return List.of();
        int minX = unique.values().stream().mapToInt(PlacementExperience::x).min().orElse(anchor.x());
        int minY = unique.values().stream().mapToInt(PlacementExperience::y).min().orElse(anchor.y());
        int minZ = unique.values().stream().mapToInt(PlacementExperience::z).min().orElse(anchor.z());
        int maxX = unique.values().stream().mapToInt(PlacementExperience::x).max().orElse(minX);
        int maxY = unique.values().stream().mapToInt(PlacementExperience::y).max().orElse(minY);
        int maxZ = unique.values().stream().mapToInt(PlacementExperience::z).max().orElse(minZ);
        if (maxX - minX > 12 || maxY - minY > 8 || maxZ - minZ > 12) return List.of();
        return unique.values().stream()
                .map(placement -> new BlueprintBlock(
                        placement.blockId(),
                        placement.x() - minX,
                        placement.y() - minY,
                        placement.z() - minZ
                ))
                .sorted(Comparator.comparingInt(BlueprintBlock::dy)
                        .thenComparingInt(BlueprintBlock::dz)
                        .thenComparingInt(BlueprintBlock::dx))
                .toList();
    }

    public boolean craftOneAffordableRecipe(ServerPlayer actor, long tick) {
        if (this.lastAutocraftTick != Long.MIN_VALUE && tick - this.lastAutocraftTick < 20L) {
            return false;
        }

        boolean hasCraftingTable = hasNearbyCraftingTable(actor);
        String progressionTarget = progressionCraftTarget(actor, hasCraftingTable);
        int gridSize = hasCraftingTable ? 3 : 2;

        if (progressionTarget != null) {
            if (progressionTarget.isBlank()) return false;
            if (this.craftOutputFromVanillaRecipes(actor, progressionTarget, gridSize, tick)) {
                return true;
            }
            return false;
        }

        List<String> learnedOutputs = this.recipes.keySet().stream()
                .filter(id -> {
                    RecipeExperience experience = this.recipes.get(id);
                    int desired = experience == null ? 4 : Math.max(4, experience.outputCount() * 4);
                    return countItem(actor, id) < desired;
                })
                .sorted(Comparator.comparingInt(id -> countItem(actor, id)))
                .toList();
        for (String outputId : learnedOutputs) {
            if (this.craftOutputFromVanillaRecipes(actor, outputId, gridSize, tick)) {
                return true;
            }
        }
        return false;
    }

    private boolean craftOutputFromVanillaRecipes(
            ServerPlayer actor,
            String outputTarget,
            int gridSize,
            long tick
    ) {
        List<CraftingRecipe> availableRecipes =
                actor.level().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING);
        for (CraftingRecipe recipe : availableRecipes) {
            if (recipe.isSpecial() || !recipe.canCraftInDimensions(gridSize, gridSize)) continue;
            ItemStack preview = recipe.getResultItem(actor.level().registryAccess());
            if (preview.isEmpty() || !matchesCraftTarget(preview, outputTarget)) continue;

            CraftingPlan plan = createCraftingPlan(actor, recipe, gridSize);
            if (plan == null || !canStoreItem(actor, plan.result())) continue;
            boolean remaindersFit = true;
            for (ItemStack remainder : plan.remainingItems()) {
                if (!remainder.isEmpty() && !canStoreItem(actor, remainder)) {
                    remaindersFit = false;
                    break;
                }
            }
            if (!remaindersFit) continue;

            for (Map.Entry<Integer, Integer> consumed : plan.consumedSlots().entrySet()) {
                ItemStack stack = actor.getInventory().getItem(consumed.getKey());
                stack.shrink(consumed.getValue());
                if (stack.isEmpty()) actor.getInventory().setItem(consumed.getKey(), ItemStack.EMPTY);
            }
            for (ItemStack remainder : plan.remainingItems()) {
                if (!remainder.isEmpty()) actor.getInventory().add(remainder.copy());
            }
            actor.getInventory().add(plan.result().copy());
            actor.getInventory().setChanged();
            actor.inventoryMenu.broadcastChanges();

            String resultId = BuiltInRegistries.ITEM.getKey(plan.result().getItem()).toString();
            this.agentCraftSuccesses++;
            this.lastAutocraftTick = tick;
            this.lastAutocraftOutput = resultId;
            LOGGER.info(
                    "[FRIEND_PROGRESS] action=craft output={} recipe={} grid={} ingredients={}",
                    resultId,
                    recipe.getId(),
                    gridSize,
                    plan.consumedSlots()
            );
            return true;
        }
        return false;
    }

    private static CraftingPlan createCraftingPlan(
            ServerPlayer actor,
            CraftingRecipe recipe,
            int gridSize
    ) {
        TransientCraftingContainer grid = new TransientCraftingContainer(
                actor.inventoryMenu,
                gridSize,
                gridSize
        );
        Map<Integer, Integer> consumedSlots = new HashMap<>();
        List<Ingredient> ingredients = recipe.getIngredients();

        if (recipe instanceof ShapedRecipe shaped) {
            int width = shaped.getWidth();
            int height = shaped.getHeight();
            if (width > gridSize || height > gridSize || ingredients.size() < width * height) {
                return null;
            }
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    Ingredient ingredient = ingredients.get(y * width + x);
                    if (ingredient.getItems().length == 0) continue;
                    int inventorySlot = findIngredientSlot(actor, ingredient, consumedSlots);
                    if (inventorySlot < 0) return null;
                    ItemStack source = actor.getInventory().getItem(inventorySlot);
                    grid.setItem(y * gridSize + x, source.copyWithCount(1));
                    consumedSlots.merge(inventorySlot, 1, Integer::sum);
                }
            }
        } else {
            int gridSlot = 0;
            for (Ingredient ingredient : ingredients) {
                if (ingredient.getItems().length == 0) continue;
                while (gridSlot < gridSize * gridSize && !grid.getItem(gridSlot).isEmpty()) gridSlot++;
                if (gridSlot >= gridSize * gridSize) return null;
                int inventorySlot = findIngredientSlot(actor, ingredient, consumedSlots);
                if (inventorySlot < 0) return null;
                ItemStack source = actor.getInventory().getItem(inventorySlot);
                grid.setItem(gridSlot++, source.copyWithCount(1));
                consumedSlots.merge(inventorySlot, 1, Integer::sum);
            }
        }

        if (!recipe.matches(grid, actor.level())) return null;
        ItemStack result = recipe.assemble(grid, actor.level().registryAccess());
        if (result.isEmpty()) return null;
        NonNullList<ItemStack> remaining = recipe.getRemainingItems(grid);
        return new CraftingPlan(result.copy(), Map.copyOf(consumedSlots), remaining);
    }

    private static int findIngredientSlot(
            ServerPlayer actor,
            Ingredient ingredient,
            Map<Integer, Integer> reserved
    ) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            int available = stack.getCount() - reserved.getOrDefault(slot, 0);
            if (available > 0 && ingredient.test(stack)) return slot;
        }
        return -1;
    }

    private static boolean canStoreItem(ServerPlayer actor, ItemStack item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack existing = actor.getInventory().getItem(slot);
            if (existing.isEmpty()) return true;
            if (ItemStack.isSameItemSameTags(existing, item)
                    && existing.getCount() + item.getCount() <= existing.getMaxStackSize()) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesCraftTarget(ItemStack result, String target) {
        if ("minecraft:planks".equals(target)) return result.is(ItemTags.PLANKS);
        return BuiltInRegistries.ITEM.getKey(result.getItem()).toString().equals(target);
    }

    private static String progressionCraftTarget(ServerPlayer actor, boolean hasCraftingTable) {
        return progressionCraftTarget(
                hasCraftingTable,
                countItem(actor, "minecraft:crafting_table") > 0,
                countTaggedItems(actor, ItemTags.PLANKS),
                countItem(actor, "minecraft:stick"),
                countItem(actor, "minecraft:cobblestone"),
                hasAnyPickaxe(actor),
                hasStonePickaxe(actor),
                countItem(actor, "minecraft:furnace") > 0,
                hasNearbyBlock(actor, Blocks.FURNACE, 6)
        );
    }

    static String progressionCraftTarget(
            boolean hasCraftingTable,
            boolean hasCraftingTableItem,
            int planks,
            int sticks,
            int cobblestone,
            boolean hasAnyPickaxe,
            boolean hasStonePickaxe,
            boolean hasFurnaceItem,
            boolean hasFurnacePlaced
    ) {
        if (!hasCraftingTable) {
            if (hasCraftingTableItem) return "";
            return planks >= 4 ? "minecraft:crafting_table" : "minecraft:planks";
        }

        if (!hasAnyPickaxe) {
            if (sticks < 2) return planks >= 2 ? "minecraft:stick" : "minecraft:planks";
            if (planks < 3) return "minecraft:planks";
            return "minecraft:wooden_pickaxe";
        }

        if (!hasStonePickaxe) {
            if (sticks < 2) return planks >= 2 ? "minecraft:stick" : "minecraft:planks";
            if (cobblestone < 3) return "";
            return "minecraft:stone_pickaxe";
        }

        if (!hasFurnacePlaced) {
            if (hasFurnaceItem) return "";
            if (cobblestone < 8) return "";
            return "minecraft:furnace";
        }
        return null;
    }

    private static boolean hasAnyPickaxe(ServerPlayer actor) {
        return countItem(actor, "minecraft:wooden_pickaxe") > 0
                || hasStonePickaxe(actor);
    }

    private static boolean hasStonePickaxe(ServerPlayer actor) {
        return countItem(actor, "minecraft:stone_pickaxe") > 0
                || countItem(actor, "minecraft:iron_pickaxe") > 0
                || countItem(actor, "minecraft:golden_pickaxe") > 0
                || countItem(actor, "minecraft:diamond_pickaxe") > 0
                || countItem(actor, "minecraft:netherite_pickaxe") > 0;
    }

    private static int countTaggedItems(ServerPlayer actor, net.minecraft.tags.TagKey<Item> tag) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(tag)) count += stack.getCount();
        }
        return count;
    }

    public boolean needsProgressionDropDiscovery(ServerPlayer actor) {
        return this.needsLogsForSurvivalProgression(actor)
                || this.needsCobblestoneForSurvivalProgression(actor);
    }

    public boolean blockDropsNeededForProgression(
            ServerPlayer actor,
            ServerLevel level,
            BlockState state,
            BlockPos pos
    ) {
        boolean needsLogs = this.needsLogsForSurvivalProgression(actor);
        boolean needsCobblestone = this.needsCobblestoneForSurvivalProgression(actor);
        if (!needsLogs && !needsCobblestone) return false;

        ItemStack tool = bestToolForDrops(actor, state);
        if (state.requiresCorrectToolForDrops() && tool.isEmpty()) return false;
        LootParams.Builder loot = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.BLOCK_STATE, state)
                .withParameter(LootContextParams.TOOL, tool)
                .withOptionalParameter(LootContextParams.BLOCK_ENTITY, level.getBlockEntity(pos))
                .withOptionalParameter(LootContextParams.THIS_ENTITY, actor);

        for (ItemStack drop : state.getDrops(loot)) {
            if (drop.isEmpty()) continue;
            if (needsLogs && drop.is(ItemTags.LOGS)) return true;
            if (needsCobblestone && drop.is(Items.COBBLESTONE)) return true;
        }
        return false;
    }

    private static ItemStack bestToolForDrops(ServerPlayer actor, BlockState state) {
        ItemStack best = ItemStack.EMPTY;
        float bestSpeed = 1.0F;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack candidate = actor.getInventory().getItem(slot);
            if (candidate.isEmpty()) continue;
            if (state.requiresCorrectToolForDrops() && !candidate.isCorrectToolForDrops(state)) continue;
            float speed = candidate.getDestroySpeed(state);
            if (speed > bestSpeed) {
                best = candidate;
                bestSpeed = speed;
            }
        }
        return best;
    }

    private boolean needsLogsForSurvivalProgression(ServerPlayer actor) {
        int planks = countTaggedItems(actor, ItemTags.PLANKS);
        int logs = countTaggedItems(actor, ItemTags.LOGS);
        int sticks = countItem(actor, "minecraft:stick");
        if (!hasNearbyCraftingTable(actor)) {
            return countItem(actor, "minecraft:crafting_table") == 0 && planks < 4 && logs == 0;
        }
        if (!hasAnyPickaxe(actor)) {
            return sticks < 2 && planks < 2 && logs == 0
                    || sticks >= 2 && planks < 3 && logs == 0
                    || sticks < 2 && planks < 5 && logs == 0;
        }
        if (!hasStonePickaxe(actor)) {
            return sticks < 2 && planks < 2 && logs == 0;
        }
        return false;
    }

    private boolean needsCobblestoneForSurvivalProgression(ServerPlayer actor) {
        if (!hasNearbyCraftingTable(actor) || !hasAnyPickaxe(actor)) return false;
        int cobblestone = countItem(actor, "minecraft:cobblestone");
        if (!hasStonePickaxe(actor)) return cobblestone < 3;
        return countItem(actor, "minecraft:furnace") == 0 && cobblestone < 8;
    }

    public String lastAutocraftOutput() {
        return this.lastAutocraftOutput;
    }

    public boolean needsCraftingTablePlacement(ServerPlayer actor) {
        return !hasNearbyCraftingTable(actor)
                && countItem(actor, "minecraft:crafting_table") > 0;
    }

    public boolean needsFurnacePlacement(ServerPlayer actor) {
        return countItem(actor, "minecraft:furnace") > 0
                && !hasNearbyBlock(actor, Blocks.FURNACE, 6);
    }

    public boolean hasNearbyCraftingTableForAgent(ServerPlayer actor) {
        return hasNearbyCraftingTable(actor);
    }

    private static boolean hasNearbyBlock(ServerPlayer actor, net.minecraft.world.level.block.Block block, int radius) {
        BlockPos center = actor.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -2, -radius),
                center.offset(radius, 2, radius)
        )) {
            if (actor.level().getBlockState(pos).is(block)) return true;
        }
        return false;
    }

    private static boolean hasRoomForItem(ServerPlayer actor, Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (stack.isEmpty()
                    || (stack.is(item) && stack.getCount() < stack.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    private static int countItem(ServerPlayer actor, String itemId) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(itemId)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static void consumeItem(ServerPlayer actor, String itemId, int amount) {
        int remaining = amount;
        for (int slot = 0; slot < 36 && remaining > 0; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(itemId)) continue;
            int removed = Math.min(remaining, stack.getCount());
            stack.shrink(removed);
            remaining -= removed;
            if (stack.isEmpty()) actor.getInventory().setItem(slot, ItemStack.EMPTY);
        }
    }

    private static boolean hasNearbyCraftingTable(ServerPlayer actor) {
        BlockPos center = actor.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-3, -2, -3),
                center.offset(3, 2, 3)
        )) {
            if (actor.level().getBlockState(pos).is(Blocks.CRAFTING_TABLE)) return true;
        }
        return false;
    }

    public record BlueprintBlock(String blockId, int dx, int dy, int dz) {
    }

    public int observedPlaceCount(String blockId) {
        return this.blockPlaces.getOrDefault(normalize(blockId), 0);
    }

    public int recipeCount() {
        return this.recipes.size();
    }

    public int sequenceCount() {
        return this.transitions.values().stream().mapToInt(Integer::intValue).sum();
    }

    public int blueprintObservationCount() {
        return this.recentPlacements.size();
    }

    public String summary() {
        return "break=" + sum(this.blockBreaks)
                + " place=" + sum(this.blockPlaces)
                + " craft=" + sum(this.craftedItems)
                + " smelt=" + sum(this.smeltedItems)
                + " pickup=" + sum(this.pickedItems)
                + " recipes=" + this.recipes.size()
                + " sequences=" + this.sequenceCount()
                + " buildBlocks=" + this.recentPlacements.size()
                + " npcMine=" + this.agentMiningSuccesses + "/" + this.agentMiningAttempts + "/" + this.agentMiningFailures
                + " npcPlace=" + this.agentPlacementSuccesses + "/" + this.agentPlacementAttempts + "/" + this.agentPlacementFailures
                + " npcCraft=" + this.agentCraftSuccesses
                + " lastCraft=" + this.lastAutocraftOutput
                + " miningContext={" + this.miningContextSummary() + "}";
    }

    public CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 1);
        root.putLong("TotalActions", this.totalActions);
        root.putString("PreviousAction", this.previousAction);
        root.putLong("PreviousActionTick", this.previousActionTick);
        root.put("BlockBreaks", writeCounts(this.blockBreaks));
        root.put("BlockPlaces", writeCounts(this.blockPlaces));
        root.put("CraftedItems", writeCounts(this.craftedItems));
        root.put("SmeltedItems", writeCounts(this.smeltedItems));
        root.put("PickedItems", writeCounts(this.pickedItems));
        root.put("Transitions", writeCounts(this.transitions));
        CompoundTag placementItemTag = new CompoundTag();
        this.placementItems.forEach(placementItemTag::putString);
        root.put("PlacementItems", placementItemTag);
        root.putString("PendingDropBlock", this.pendingDropBlock);
        root.putLong("PendingDropTick", this.pendingDropTick);
        root.putInt("PendingDropX", this.pendingDropX);
        root.putInt("PendingDropY", this.pendingDropY);
        root.putInt("PendingDropZ", this.pendingDropZ);
        root.putLong("LastAutocraftTick", this.lastAutocraftTick);
        root.putLong("AgentMiningAttempts", this.agentMiningAttempts);
        root.putLong("AgentMiningSuccesses", this.agentMiningSuccesses);
        root.putLong("AgentMiningFailures", this.agentMiningFailures);
        root.putLong("AgentPlacementAttempts", this.agentPlacementAttempts);
        root.putLong("AgentPlacementSuccesses", this.agentPlacementSuccesses);
        root.putLong("AgentPlacementFailures", this.agentPlacementFailures);
        root.putLong("AgentCraftSuccesses", this.agentCraftSuccesses);
        root.putString("LastAutocraftOutput", this.lastAutocraftOutput);

        CompoundTag drops = new CompoundTag();
        this.dropsByBlock.forEach((block, items) -> drops.put(block, writeCounts(items)));
        root.put("DropsByBlock", drops);

        CompoundTag tools = new CompoundTag();
        this.toolsByBlock.forEach((block, choices) -> tools.put(block, writeCounts(choices)));
        root.put("ToolsByBlock", tools);

        CompoundTag recipeTag = new CompoundTag();
        this.recipes.forEach((output, recipe) -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("OutputCount", recipe.outputCount());
            entry.putInt("GridSize", recipe.gridSize());
            entry.putLong("ObservedAt", recipe.observedAtTick());
            entry.put("Ingredients", writeCounts(recipe.ingredients()));
            recipeTag.put(output, entry);
        });
        root.put("Recipes", recipeTag);

        ListTag events = new ListTag();
        for (SkillEvent event : this.recentEvents) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Action", event.action());
            entry.putString("Subject", event.subject());
            entry.putString("Tool", event.tool());
            entry.putString("Outcome", event.outcome());
            entry.putLong("Tick", event.tick());
            entry.putInt("X", event.x());
            entry.putInt("Y", event.y());
            entry.putInt("Z", event.z());
            events.add(entry);
        }
        root.put("RecentEvents", events);

        ListTag miningExperiences = new ListTag();
        for (MiningExperience experience : this.recentMining) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Block", experience.blockId());
            entry.putString("Tool", experience.toolId());
            entry.putLong("Tick", experience.tick());
            entry.putInt("X", experience.x());
            entry.putInt("Y", experience.y());
            entry.putInt("Z", experience.z());
            entry.putDouble("PlayerX", experience.playerX());
            entry.putDouble("PlayerY", experience.playerY());
            entry.putDouble("PlayerZ", experience.playerZ());
            entry.putFloat("HeadYaw", experience.headYaw());
            entry.putFloat("Pitch", experience.pitch());
            entry.putDouble("Distance", experience.distance());
            entry.putFloat("YawDifference", experience.yawDifference());
            entry.putFloat("PitchDifference", experience.pitchDifference());
            entry.putBoolean("CrosshairTarget", experience.crosshairTarget());
            entry.putBoolean("BlocksMovement", experience.blocksMovement());
            entry.putBoolean("RequiresCorrectTool", experience.requiresCorrectTool());
            entry.putFloat("ToolSpeed", experience.toolSpeed());
            entry.putInt("SelectedSlot", experience.selectedSlot());
            entry.putString("Dimension", experience.dimension());
            entry.putString("Biome", experience.biome());
            entry.putLong("DayTime", experience.dayTime());
            entry.putInt("BlockLight", experience.blockLight());
            entry.putBoolean("Raining", experience.raining());
            entry.putString("DropItem", experience.dropItem());
            entry.putString("Purpose", experience.purpose());
            entry.putFloat("PurposeConfidence", experience.purposeConfidence());
            miningExperiences.add(entry);
        }
        root.put("MiningExperiences", miningExperiences);

        ListTag placements = new ListTag();
        for (PlacementExperience placement : this.recentPlacements) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Block", placement.blockId());
            entry.putInt("X", placement.x());
            entry.putInt("Y", placement.y());
            entry.putInt("Z", placement.z());
            entry.putLong("Tick", placement.tick());
            placements.add(entry);
        }
        root.put("RecentPlacements", placements);
        return root;
    }

    public void loadState(CompoundTag root) {
        if (root.getInt("Version") != 1) return;
        this.totalActions = Math.max(0L, root.getLong("TotalActions"));
        this.previousAction = root.getString("PreviousAction");
        this.previousActionTick = root.getLong("PreviousActionTick");
        readCounts(root.getCompound("BlockBreaks"), this.blockBreaks);
        readCounts(root.getCompound("BlockPlaces"), this.blockPlaces);
        readCounts(root.getCompound("CraftedItems"), this.craftedItems);
        readCounts(root.getCompound("SmeltedItems"), this.smeltedItems);
        readCounts(root.getCompound("PickedItems"), this.pickedItems);
        readCounts(root.getCompound("Transitions"), this.transitions);
        this.placementItems.clear();
        CompoundTag placementItemTag = root.getCompound("PlacementItems");
        for (String block : placementItemTag.getAllKeys()) {
            this.placementItems.put(block, placementItemTag.getString(block));
        }
        this.pendingDropBlock = root.getString("PendingDropBlock");
        this.pendingDropTick = root.getLong("PendingDropTick");
        this.pendingDropX = root.getInt("PendingDropX");
        this.pendingDropY = root.getInt("PendingDropY");
        this.pendingDropZ = root.getInt("PendingDropZ");
        this.lastAutocraftTick = root.getLong("LastAutocraftTick");
        this.agentMiningAttempts = Math.max(0L, root.getLong("AgentMiningAttempts"));
        this.agentMiningSuccesses = Math.max(0L, root.getLong("AgentMiningSuccesses"));
        this.agentMiningFailures = Math.max(0L, root.getLong("AgentMiningFailures"));
        this.agentPlacementAttempts = Math.max(0L, root.getLong("AgentPlacementAttempts"));
        this.agentPlacementSuccesses = Math.max(0L, root.getLong("AgentPlacementSuccesses"));
        this.agentPlacementFailures = Math.max(0L, root.getLong("AgentPlacementFailures"));
        this.agentCraftSuccesses = Math.max(0L, root.getLong("AgentCraftSuccesses"));
        this.lastAutocraftOutput = root.getString("LastAutocraftOutput");
        this.dropsByBlock.clear();
        CompoundTag drops = root.getCompound("DropsByBlock");
        for (String block : drops.getAllKeys()) {
            Map<String, Integer> items = new HashMap<>();
            readCounts(drops.getCompound(block), items);
            this.dropsByBlock.put(block, items);
        }

        this.toolsByBlock.clear();
        CompoundTag tools = root.getCompound("ToolsByBlock");
        for (String block : tools.getAllKeys()) {
            Map<String, Integer> choices = new HashMap<>();
            readCounts(tools.getCompound(block), choices);
            this.toolsByBlock.put(block, choices);
        }

        this.recipes.clear();
        CompoundTag recipeTag = root.getCompound("Recipes");
        for (String output : recipeTag.getAllKeys()) {
            CompoundTag entry = recipeTag.getCompound(output);
            Map<String, Integer> ingredients = new HashMap<>();
            readCounts(entry.getCompound("Ingredients"), ingredients);
            if (!ingredients.isEmpty()) {
                this.recipes.put(output, new RecipeExperience(
                        Math.max(1, entry.getInt("OutputCount")),
                        Math.max(1, entry.getInt("GridSize")),
                        ingredients,
                        entry.getLong("ObservedAt")
                ));
            }
        }

        this.recentEvents.clear();
        ListTag events = root.getList("RecentEvents", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, events.size() - MAX_EVENTS); i < events.size(); i++) {
            CompoundTag entry = events.getCompound(i);
            this.recentEvents.addLast(new SkillEvent(
                    entry.getString("Action"),
                    entry.getString("Subject"),
                    entry.getString("Tool"),
                    entry.getString("Outcome"),
                    entry.getLong("Tick"),
                    entry.getInt("X"),
                    entry.getInt("Y"),
                    entry.getInt("Z")
            ));
        }

        this.recentMining.clear();
        ListTag miningExperiences = root.getList("MiningExperiences", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, miningExperiences.size() - MAX_MINING_EXPERIENCES);
             i < miningExperiences.size(); i++) {
            CompoundTag entry = miningExperiences.getCompound(i);
            this.recentMining.addLast(new MiningExperience(
                    entry.getString("Block"),
                    entry.getString("Tool"),
                    entry.getLong("Tick"),
                    entry.getInt("X"), entry.getInt("Y"), entry.getInt("Z"),
                    entry.getDouble("PlayerX"), entry.getDouble("PlayerY"), entry.getDouble("PlayerZ"),
                    entry.getFloat("HeadYaw"),
                    entry.getFloat("Pitch"),
                    entry.getDouble("Distance"),
                    entry.getFloat("YawDifference"),
                    entry.getFloat("PitchDifference"),
                    entry.getBoolean("CrosshairTarget"),
                    entry.getBoolean("BlocksMovement"),
                    entry.getBoolean("RequiresCorrectTool"),
                    entry.getFloat("ToolSpeed"),
                    entry.getInt("SelectedSlot"),
                    entry.getString("Dimension"),
                    entry.getString("Biome"),
                    entry.getLong("DayTime"),
                    entry.getInt("BlockLight"),
                    entry.getBoolean("Raining"),
                    entry.getString("DropItem"),
                    entry.getString("Purpose"),
                    entry.getFloat("PurposeConfidence")
            ));
        }

        this.recentPlacements.clear();
        ListTag placements = root.getList("RecentPlacements", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, placements.size() - MAX_PLACEMENTS); i < placements.size(); i++) {
            CompoundTag entry = placements.getCompound(i);
            this.recentPlacements.addLast(new PlacementExperience(
                    entry.getString("Block"),
                    entry.getInt("X"),
                    entry.getInt("Y"),
                    entry.getInt("Z"),
                    entry.getLong("Tick")
            ));
        }
    }

    private void record(String action, String subject, String tool, String outcome, long tick, int x, int y, int z) {
        if (!this.previousAction.isEmpty()
                && tick >= this.previousActionTick
                && tick - this.previousActionTick <= MAX_SEQUENCE_GAP) {
            increment(this.transitions, this.previousAction + "->" + action);
        }
        this.previousAction = action;
        this.previousActionTick = tick;
        this.totalActions++;
        this.recentEvents.addLast(new SkillEvent(action, subject, tool, outcome, tick, x, y, z));
        while (this.recentEvents.size() > MAX_EVENTS) this.recentEvents.removeFirst();
    }

    private static CompoundTag writeCounts(Map<String, Integer> values) {
        CompoundTag tag = new CompoundTag();
        values.forEach((key, value) -> tag.putInt(key, Math.max(0, value)));
        return tag;
    }

    private static void readCounts(CompoundTag tag, Map<String, Integer> target) {
        target.clear();
        for (String key : tag.getAllKeys()) target.put(key, Math.max(0, tag.getInt(key)));
    }

    private static void increment(Map<String, Integer> values, String key) {
        if (key == null || key.isBlank()) return;
        values.merge(key, 1, (first, second) -> Math.min(Integer.MAX_VALUE, first + second));
    }

    private static int sum(Map<String, Integer> values) {
        return values.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().substring(0, Math.min(256, value.trim().length()));
    }

    private record MiningExperience(
            String blockId,
            String toolId,
            long tick,
            int x,
            int y,
            int z,
            double playerX,
            double playerY,
            double playerZ,
            float headYaw,
            float pitch,
            double distance,
            float yawDifference,
            float pitchDifference,
            boolean crosshairTarget,
            boolean blocksMovement,
            boolean requiresCorrectTool,
            float toolSpeed,
            int selectedSlot,
            String dimension,
            String biome,
            long dayTime,
            int blockLight,
            boolean raining,
            String dropItem,
            String purpose,
            float purposeConfidence
    ) {
        MiningExperience withDropItem(String itemId) {
            return new MiningExperience(blockId, toolId, tick, x, y, z,
                    playerX, playerY, playerZ, headYaw, pitch, distance,
                    yawDifference, pitchDifference, crosshairTarget, blocksMovement,
                    requiresCorrectTool, toolSpeed, selectedSlot, dimension, biome, dayTime,
                    blockLight, raining, itemId, purpose, purposeConfidence);
        }

        MiningExperience withPurpose(String nextPurpose, float confidence) {
            String merged = purpose == null || purpose.isBlank() || purpose.equals("UNKNOWN")
                    ? nextPurpose
                    : purpose.contains(nextPurpose) ? purpose : purpose + "|" + nextPurpose;
            return new MiningExperience(blockId, toolId, tick, x, y, z,
                    playerX, playerY, playerZ, headYaw, pitch, distance,
                    yawDifference, pitchDifference, crosshairTarget, blocksMovement,
                    requiresCorrectTool, toolSpeed, selectedSlot, dimension, biome, dayTime,
                    blockLight, raining, dropItem, merged, Math.max(purposeConfidence, confidence));
        }
    }

    private record SkillEvent(
            String action,
            String subject,
            String tool,
            String outcome,
            long tick,
            int x,
            int y,
            int z
    ) {
    }

    private record PlacementExperience(String blockId, int x, int y, int z, long tick) {
    }

    private record CraftingPlan(
            ItemStack result,
            Map<Integer, Integer> consumedSlots,
            NonNullList<ItemStack> remainingItems
    ) {
    }

    private record RecipeExperience(
            int outputCount,
            int gridSize,
            Map<String, Integer> ingredients,
            long observedAtTick
    ) {
    }
}
