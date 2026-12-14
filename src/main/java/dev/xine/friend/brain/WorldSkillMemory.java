package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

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
    private final Map<String, Map<String, Integer>> toolsByBlock = new HashMap<>();
    private final Map<String, RecipeExperience> recipes = new HashMap<>();
    private final Map<String, Integer> transitions = new HashMap<>();
    private final ArrayDeque<SkillEvent> recentEvents = new ArrayDeque<>();
    private final ArrayDeque<PlacementExperience> recentPlacements = new ArrayDeque<>();

    private String previousAction = "";
    private long previousActionTick = Long.MIN_VALUE;
    private long totalActions;

    public void recordBlockBreak(String blockId, String toolId, long tick, int x, int y, int z) {
        String block = normalize(blockId);
        String tool = normalize(toolId);
        increment(this.blockBreaks, block);
        if (!tool.isEmpty()) {
            increment(this.toolsByBlock.computeIfAbsent(block, ignored -> new HashMap<>()), tool);
        }
        this.record("BREAK", block, tool, "", tick, x, y, z);
    }

    public void recordBlockPlace(String blockId, String itemId, long tick, int x, int y, int z) {
        String block = normalize(blockId);
        String item = normalize(itemId);
        increment(this.blockPlaces, block);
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
            if (!normalized.isEmpty() && this.recipes.size() < MAX_RECIPES || this.recipes.containsKey(output)) {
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
        this.record("PICKUP", item, "", "x" + Math.max(1, count), tick, x, y, z);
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
                + " buildBlocks=" + this.recentPlacements.size();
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
