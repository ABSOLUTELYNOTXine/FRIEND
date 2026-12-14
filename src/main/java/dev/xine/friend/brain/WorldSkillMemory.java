package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;


import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class WorldSkillMemory {
    private static final int MAX_EVENTS = 96;
    private static final int MAX_PLACEMENTS = 128;
    private static final int MAX_RECIPES = 96;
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

    public void recordBlockBreak(String blockId, String toolId, long tick, int x, int y, int z) {
        String block = normalize(blockId);
        String tool = normalize(toolId);
        increment(this.blockBreaks, block);
        this.pendingDropBlock = block;
        this.pendingDropTick = tick;
        this.pendingDropX = x;
        this.pendingDropY = y;
        this.pendingDropZ = z;
        if (!tool.isEmpty()) {
            increment(this.toolsByBlock.computeIfAbsent(block, ignored -> new HashMap<>()), tool);
        }
        this.record("BREAK", block, tool, "", tick, x, y, z);
    }

    public void recordBlockPlace(String blockId, String itemId, long tick, int x, int y, int z) {
        String block = normalize(blockId);
        String item = normalize(itemId);
        increment(this.blockPlaces, block);
        if (!item.isEmpty()) this.placementItems.put(block, item);
        this.recentPlacements.addLast(new PlacementExperience(block, x, y, z, tick));
        while (this.recentPlacements.size() > MAX_PLACEMENTS) this.recentPlacements.removeFirst();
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
        int dx = x - this.pendingDropX;
        int dy = y - this.pendingDropY;
        int dz = z - this.pendingDropZ;
        if (!this.pendingDropBlock.isEmpty()
                && tick >= this.pendingDropTick
                && tick - this.pendingDropTick <= 120L
                && dx * dx + dy * dy + dz * dz <= 100) {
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

    public List<String> knownMinedBlockIds() {
        return this.blockBreaks.keySet().stream()
                .sorted(Comparator.comparingInt((String id) -> this.blockBreaks.getOrDefault(id, 0)).reversed())
                .toList();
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
        if (this.lastAutocraftTick != Long.MIN_VALUE && tick - this.lastAutocraftTick < 80L) return false;
        boolean hasCraftingTable = hasNearbyCraftingTable(actor);
        List<Map.Entry<String, RecipeExperience>> candidates = this.recipes.entrySet().stream()
                .sorted(Comparator.comparingInt(entry -> countItem(actor, entry.getKey())))
                .toList();
        for (Map.Entry<String, RecipeExperience> candidate : candidates) {
            String outputId = candidate.getKey();
            RecipeExperience recipe = candidate.getValue();
            Item output = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(outputId));
            if (output == Items.AIR) continue;
            if (recipe.gridSize() > 4 && !hasCraftingTable) continue;
            int currentOutput = countItem(actor, outputId);
            int desiredOutput = Math.max(4, recipe.outputCount() * 4);
            if (currentOutput >= desiredOutput) continue;
            boolean affordable = true;
            for (Map.Entry<String, Integer> ingredient : recipe.ingredients().entrySet()) {
                if (countItem(actor, ingredient.getKey()) < ingredient.getValue()) {
                    affordable = false;
                    break;
                }
            }
            if (!affordable) continue;
            if (actor.getInventory().getFreeSlot() < 0 && currentOutput == 0) continue;
            for (Map.Entry<String, Integer> ingredient : recipe.ingredients().entrySet()) {
                consumeItem(actor, ingredient.getKey(), ingredient.getValue());
            }
            actor.getInventory().add(new ItemStack(output, recipe.outputCount()));
            actor.getInventory().setChanged();
            actor.inventoryMenu.broadcastChanges();
            this.agentCraftSuccesses++;
            this.lastAutocraftTick = tick;
            return true;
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
                + " npcCraft=" + this.agentCraftSuccesses;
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

    private record RecipeExperience(
            int outputCount,
            int gridSize,
            Map<String, Integer> ingredients,
            long observedAtTick
    ) {
    }
}
