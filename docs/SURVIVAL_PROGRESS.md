# Survival Inventory and Progression

This document defines the next survival layer for FRIEND after the 2026-12-14 field test, where the agent partially cut two trees, dug a roughly 2×1-block vertical entrance, reached an underground area, and then actively excavated a larger chamber from inside it.

## Existing vanilla foundation

The agent is a ServerPlayer and already has ordinary Minecraft player data structures:
- Inventory has 41 slots, including hotbar/main inventory, armor and offhand.
- The default InventoryMenu includes the standard 2×2 crafting grid and result slot.
- Vanilla FoodData tracks food level and saturation.
- Respawn snapshots already serialize the full Inventory.getContainerSize() range, including armor and offhand.

Keep these vanilla systems. Do not introduce a second inventory that can drift out of sync.

## Current gaps

- The brain reads food level and armor value as a few model features, but has no routine to manage hunger or equip armor.
- The model sees coarse inventory features and UI interactions; it does not semantically reason over all 41 slots or choose equipment.
- Current automatic crafting consumes remembered ingredients and directly inserts an output stack. It bypasses the actual 2×2 grid, result slot and server recipe validation.
- Recorded crafting ingredients must be validated against RecipeManager before being treated as reliable recipes.
- The mining controller selects nearby blocks because the player previously mined the same block type. It does not require a survival goal or resource dependency.

## Inventory controller

Build a single inventory view from the actual ServerPlayer inventory:
- Slot categories: hotbar, main inventory, helmet, chestplate, leggings, boots and offhand.
- Item registry ID, count, damage/durability, max stack size, food and armor properties, tool properties and relevant tags.
- Empty slots, selected hotbar slot, carried cursor stack, current menu and crafting result.
- Inventory diffs after each action so the planner verifies what actually happened.

All movements, equipping and crafting must follow vanilla inventory/container rules.

## Crafting

- 2×2 recipes use InventoryMenu's normal player crafting grid and result slot.
- 3×3 recipes require a reachable crafting table and its menu.
- Plan exact ingredient requirements before opening the grid.
- Put ingredients in recipe cells, wait for the server to calculate the result, take the result via the result slot and verify inventory deltas.
- Account for recipe remainders and output counts. Never insert a fabricated result.

## Hunger, health and equipment

- Track food level, saturation, health, armor points and durability.
- Seek food when reserves cross a threshold; do not eat at full hunger.
- Prefer safe available food and verify food level/saturation changes after eating.
- Equip armor only when it improves the current loadout and does not waste useful durability.
- Use offhand for a shield or utility item with a concrete role. Preserve valuable items when swapping.

## Goal-driven progression

The planner should persist a current stage and active objective derived from inventory and world state. Example dependency chain:
1. Obtain logs.
2. Convert logs to planks.
3. Craft a crafting table.
4. Craft sticks and a wooden pickaxe.
5. Use that pickaxe to collect cobblestone.
6. Craft stone tools and a furnace.
7. Secure fuel and food.
8. Make a lit, enclosed shelter.
9. Upgrade equipment and continue to later materials.

This is a dependency graph, not a blind tutorial. Existing inventory, available recipes, biome, nearby resources, hunger, time and threats must affect priority.

## Mining safety

Until a proper route planner exists, disable downward mining:
- Never select the block directly beneath the agent.
- Never break a block supporting the agent or exposing it to a fall.
- Do not mine terrain merely because the player once mined that type.
- Mine only when an active goal requires the resource, the required tool is available, the target is reachable and geometry is safe.
- Prefer exposed resources at or above the agent's feet.
- A future mine route needs a planned staircase or supported tunnel, depth budget and escape path.

The corrected screenshot review shows one roughly 2×1-block entrance leading down into an agent-excavated cavity that it was still enlarging. This is not just three unrelated shallow holes or a naturally generated cave: the agent had dug down and continued excavating the underground chamber. The surface screenshot also shows incomplete tree cutting and a separate small ground hole. The player reports cobblestone drops while using an empty hand. The current destroyBlock(target, true, actor) forces drops and must be replaced with vanilla-correct harvest logic. The excavation is an emergent sequence from the current nearest-known-block selector, not evidence that the agent understands mining strategy or deliberately planned a mine.

## Verified success criteria

- Break success: intended block changed to air.
- Harvest success: vanilla generated expected loot under the held tool's harvest rules.
- Pickup success: expected item entered inventory.
- Craft success: RecipeManager generated the expected output and the real result slot was taken.
- Equip success: intended stack occupies correct armor/offhand slot.
- Eat success: food level/saturation changed as expected.
- Progression success: prerequisites for the active stage are met and saved.

Breaking a block, receiving a drop and picking it up are three separate outcomes.
