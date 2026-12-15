# Autonomous survival progression

This document records the current survival foundation and the remaining gaps after switching FRIEND to autonomous learning.

## Available from startup

- The agent uses its native ServerPlayer inventory and vanilla survival state.
- MinecraftKnowledgeBase reads the active item/block registries and actual recipe manager, including loaded modded recipes.
- MinecraftCompletionPlanner chooses missing capabilities from current inventory and recipe dependencies.
- Pickup selection uses current hunger and required materials.
- Mining candidates are checked against current progression needs and actual block loot with a suitable tool.
- The selected tool is chosen from the inventory by vanilla harvest eligibility and destroy speed.
- Blocks are broken through the agent's normal game-mode destroy call. Drops are not forced.
- Crafting table/furnace placement and a subset of recipe-backed progression actions are implemented.

No owner demonstrations are needed to discover these facts or start this progression. Previous demonstration memories are no longer written by the active skill-memory format; old format-1 skill memories are ignored.

## Important implementation gaps

### Crafting and containers

Crafting target selection and recipe validation use the real RecipeManager. However, the current auto-crafting executor assembles a result in a TransientCraftingContainer, consumes matching inventory stacks and inserts the output directly. It does not yet operate the actual 2×2 InventoryMenu or 3×3 crafting-table menu by moving items into slots and taking the real result slot.

This must be replaced with genuine vanilla container transactions before claiming full player-interface understanding. Container inspection, sorting, chest logistics and furnace fuel/input/output handling also need proper executors.

### Mining and navigation

Mining is restricted to visible/reachable candidates that can produce resources required by the current objective, and it uses vanilla block-breaking/loot rules. That is better grounded than copying blocks the owner once mined, but it is not a safe mining-route planner.

Remaining work:
- plan a staircase/tunnel before changing terrain below the agent;
- protect support blocks and avoid unplanned shafts or cavities;
- find and route to ore clusters without scanning through walls;
- replan around cliffs, water, doors, stairs and complex structures;
- track break, loot and pickup as separate outcomes.

### Equipment and survival

The agent can read inventory and current body needs, but a complete controller is still needed for:
- food and saturation management;
- armor and offhand selection;
- durability-aware tool replacement;
- shelter and lighting design;
- sleeping/hostile management;
- combat and retreat decisions beyond immediate threat escape.

### Construction

Construction blueprints learned by copying human placement events have been disabled. FRIEND does not copy the owner's house. A built-in autonomous shelter planner is still required; it must choose a safe site and produce a validated plan from available blocks.

## Progression model

The current objective system is dependency-driven. It can plan backwards from capability goals such as a crafting table, tools, furnace, food, lighting, armor and later progression items. Existing inventory is subtracted from requirements, and the active recipe manager determines ingredient alternatives.

This is a starting Minecraft player's knowledge prior, not a hard-coded step-by-step playthrough. The objective can change with hunger, inventory, resource availability and threats.

## Success criteria

A task is complete only when the server confirms its result:
- block break: intended block became air;
- harvest: vanilla generated loot for the held tool;
- pickup: expected item entered the inventory;
- craft: recipe output was produced and received;
- placement: block state changed at the intended position;
- food: food/saturation changed;
- progression: the active objective's prerequisites are satisfied and persisted.

Compilation is not proof of autonomous survival. The final standard is repeatable progress in fresh, unfamiliar worlds without owner demonstrations.
