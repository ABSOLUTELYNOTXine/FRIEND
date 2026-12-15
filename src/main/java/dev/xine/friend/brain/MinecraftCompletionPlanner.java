package dev.xine.friend.brain;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.LinkedHashSet;
import java.util.Set;

public final class MinecraftCompletionPlanner {
    private MinecraftCompletionPlanner() {
    }

    public static String nextCraftingTarget(ServerPlayer actor, boolean hasCraftingTable) {
        if (actor == null) return null;

        int planks = count(actor, Items.OAK_PLANKS)
                + count(actor, Items.SPRUCE_PLANKS)
                + count(actor, Items.BIRCH_PLANKS)
                + count(actor, Items.JUNGLE_PLANKS)
                + count(actor, Items.ACACIA_PLANKS)
                + count(actor, Items.DARK_OAK_PLANKS)
                + count(actor, Items.MANGROVE_PLANKS)
                + count(actor, Items.CHERRY_PLANKS)
                + count(actor, Items.BAMBOO_PLANKS);
        int sticks = count(actor, Items.STICK);
        int cobblestone = count(actor, Items.COBBLESTONE);
        int iron = count(actor, Items.IRON_INGOT);
        int diamonds = count(actor, Items.DIAMOND);

        boolean hasTableItem = count(actor, Items.CRAFTING_TABLE) > 0;
        if (!hasCraftingTable) {
            if (hasTableItem) return "";
            return planks >= 4 ? id(Items.CRAFTING_TABLE) : id(Items.OAK_PLANKS);
        }

        boolean hasWoodPickaxe = count(actor, Items.WOODEN_PICKAXE) > 0;
        boolean hasStonePickaxe = hasStoneOrBetterPickaxe(actor);
        if (!hasWoodPickaxe && !hasStonePickaxe) {
            if (planks < 3) return id(Items.OAK_PLANKS);
            if (sticks < 2) return id(Items.STICK);
            return id(Items.WOODEN_PICKAXE);
        }

        if (!hasStonePickaxe) {
            if (cobblestone < 3) return null;
            if (sticks < 2) return id(Items.STICK);
            return id(Items.STONE_PICKAXE);
        }

        boolean furnacePlaced = hasNearbyBlock(actor, net.minecraft.world.level.block.Blocks.FURNACE, 8);
        boolean furnaceItem = count(actor, Items.FURNACE) > 0;
        if (!furnacePlaced && !furnaceItem) {
            if (cobblestone >= 8) return id(Items.FURNACE);
            return null;
        }
        if (!furnacePlaced) return "";

        if (count(actor, Items.IRON_PICKAXE) == 0 && iron >= 3) {
            return id(Items.IRON_PICKAXE);
        }

        if (count(actor, Items.IRON_SWORD) == 0 && iron >= 2
                && count(actor, Items.IRON_PICKAXE) > 0) {
            return id(Items.IRON_SWORD);
        }

        if (count(actor, Items.BUCKET) == 0 && iron >= 3
                && count(actor, Items.IRON_PICKAXE) > 0) {
            return id(Items.BUCKET);
        }

        if (count(actor, Items.FLINT_AND_STEEL) == 0
                && count(actor, Items.FLINT) > 0
                && iron > 0) {
            return id(Items.FLINT_AND_STEEL);
        }

        if (count(actor, Items.DIAMOND_PICKAXE) == 0 && diamonds >= 3) {
            return id(Items.DIAMOND_PICKAXE);
        }

        if (count(actor, Items.BLAZE_POWDER) == 0 && count(actor, Items.BLAZE_ROD) > 0) {
            return id(Items.BLAZE_POWDER);
        }

        int eyes = count(actor, Items.ENDER_EYE);
        if (eyes < 12
                && count(actor, Items.ENDER_PEARL) > 0
                && count(actor, Items.BLAZE_POWDER) > 0) {
            return id(Items.ENDER_EYE);
        }

        return null;
    }

    public static Set<String> requiredDropIds(ServerPlayer actor) {
        Set<String> required = new LinkedHashSet<>();
        if (actor == null) return required;

        int logs = countTagLogs(actor);
        int planks = countPlanks(actor);
        if (count(actor, Items.CRAFTING_TABLE) == 0
                && !hasNearbyBlock(actor, net.minecraft.world.level.block.Blocks.CRAFTING_TABLE, 6)
                && planks < 4 && logs == 0) {
            required.add("minecraft:oak_log");
            required.add("minecraft:spruce_log");
            required.add("minecraft:birch_log");
            required.add("minecraft:jungle_log");
            required.add("minecraft:acacia_log");
            required.add("minecraft:dark_oak_log");
            required.add("minecraft:mangrove_log");
            required.add("minecraft:cherry_log");
        }

        if (needsCobblestoneForStoneTools(actor)) {
            required.add("minecraft:cobblestone");
        }

        boolean hasStonePickaxe = hasStoneOrBetterPickaxe(actor);
        if (hasStonePickaxe && !hasNearbyBlock(actor, net.minecraft.world.level.block.Blocks.FURNACE, 8)
                && count(actor, Items.FURNACE) == 0 && count(actor, Items.COBBLESTONE) < 8) {
            required.add("minecraft:cobblestone");
        }

        if (hasStonePickaxe && count(actor, Items.IRON_PICKAXE) == 0
                && count(actor, Items.IRON_INGOT) + count(actor, Items.RAW_IRON) < 3) {
            required.add("minecraft:raw_iron");
            if (count(actor, Items.RAW_IRON) > 0 && count(actor, Items.COAL) < 2) {
                required.add("minecraft:coal");
            }
        }

        if (count(actor, Items.IRON_PICKAXE) > 0
                && count(actor, Items.DIAMOND_PICKAXE) == 0
                && count(actor, Items.DIAMOND) < 3) {
            required.add("minecraft:diamond");
        }

        if (count(actor, Items.DIAMOND_PICKAXE) > 0 && count(actor, Items.OBSIDIAN) < 10) {
            required.add("minecraft:obsidian");
        }

        if (actor.serverLevel().dimension() == Level.NETHER) {
            if (count(actor, Items.BLAZE_ROD) < 6) {
                required.add("minecraft:blaze_rod");
            }
            if (count(actor, Items.ENDER_PEARL) < 12) {
                required.add("minecraft:ender_pearl");
            }
        }

        if (count(actor, Items.FLINT_AND_STEEL) == 0 && count(actor, Items.IRON_INGOT) > 0
                && count(actor, Items.FLINT) == 0) {
            required.add("minecraft:flint");
        }

        return required;
    }

    public static boolean isRequiredPickup(ServerPlayer actor, String itemId) {
        if (actor == null || itemId == null || itemId.isBlank()) return false;
        return requiredDropIds(actor).contains(itemId);
    }

    public static String stage(ServerPlayer actor) {
        if (actor == null) return "inactive";
        if (actor.serverLevel().dimension() == Level.END) return "ender_dragon";
        if (actor.serverLevel().dimension() == Level.NETHER) {
            return count(actor, Items.BLAZE_ROD) < 6 || count(actor, Items.ENDER_PEARL) < 12
                    ? "nether_resources" : "return_to_stronghold";
        }
        if (count(actor, Items.ENDER_EYE) > 0) return "find_stronghold";
        if (count(actor, Items.DIAMOND_PICKAXE) > 0) return "prepare_nether_portal";
        if (count(actor, Items.IRON_PICKAXE) > 0) return "diamond_mining";
        if (hasStoneOrBetterPickaxe(actor)) return "iron_age";
        return "stone_age";
    }

    public static int count(ServerPlayer actor, Item item) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static int countTagLogs(ServerPlayer actor) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(net.minecraft.tags.ItemTags.LOGS)) count += stack.getCount();
        }
        return count;
    }

    private static int countPlanks(ServerPlayer actor) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(net.minecraft.tags.ItemTags.PLANKS)) count += stack.getCount();
        }
        return count;
    }

    private static boolean needsCobblestoneForStoneTools(ServerPlayer actor) {
        boolean hasPickaxe = count(actor, Items.WOODEN_PICKAXE) > 0 || hasStoneOrBetterPickaxe(actor);
        return hasPickaxe && !hasStoneOrBetterPickaxe(actor) && count(actor, Items.COBBLESTONE) < 3;
    }

    private static boolean hasStoneOrBetterPickaxe(ServerPlayer actor) {
        return count(actor, Items.STONE_PICKAXE) > 0
                || count(actor, Items.IRON_PICKAXE) > 0
                || count(actor, Items.GOLDEN_PICKAXE) > 0
                || count(actor, Items.DIAMOND_PICKAXE) > 0
                || count(actor, Items.NETHERITE_PICKAXE) > 0;
    }

    private static boolean hasNearbyBlock(ServerPlayer actor, net.minecraft.world.level.block.Block block, int radius) {
        net.minecraft.core.BlockPos center = actor.blockPosition();
        for (net.minecraft.core.BlockPos pos : net.minecraft.core.BlockPos.betweenClosed(
                center.offset(-radius, -2, -radius),
                center.offset(radius, 2, radius)
        )) {
            if (actor.level().getBlockState(pos).is(block)) return true;
        }
        return false;
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }
}