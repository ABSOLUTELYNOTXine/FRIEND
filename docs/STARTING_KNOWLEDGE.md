# Starting knowledge and human timing

FRIEND starts with an initial working model of Minecraft. It does not need the owner to demonstrate ordinary player actions.

## Minecraft knowledge loaded at runtime

MinecraftKnowledgeBase reads the active installation's registries and RecipeManager. This includes content registered by loaded mods/datapacks, not only a hard-coded list of vanilla identifiers.

The runtime index records:

- item IDs, stack limits, durability, edibility, tool/placeable flags and log/plank tags;
- block IDs, destroy speed, correct-tool requirements, solid/fluid state, log/leaves tags and light emission;
- entity type IDs, categories and fire immunity;
- biome and structure registry identifiers;
- recipes, recipe types, output counts, shaped dimensions and ingredient alternatives;
- both directions of the recipe graph: recipes producing an item and recipes consuming it.

The index refreshes periodically rather than scanning every registry every tick. It is descriptive knowledge of the running installation; it does not automatically explain undocumented mod mechanics or arbitrary mod-specific quests.

## Basic survival priors

MinecraftCompletionPlanner begins with capability objectives such as:

1. crafting table and basic tools;
2. wooden-to-stone tool progression;
3. furnace and processing;
4. food reserves and lighting;
5. shield and armor;
6. iron and diamond capability;
7. portal-related and later progression items.

These are competing goals, not a mandatory script. The planner derives missing ingredients backwards through actual loaded recipes, subtracts what is already in the inventory and adjusts utility by material cost and workstation availability.

For mining, the agent checks the block's actual vanilla loot with a valid tool. The target must be reachable and visible; the block is destroyed through the player's normal game mode, so loot follows Minecraft harvest rules. A block break, a valid drop and picking the drop up are separate outcomes.

The current task layer has a subset of autonomous pickup, mining, recipe crafting and workstation placement. It does not yet cover the full survival loop: robust route planning, all container operations, autonomous shelter design, full combat and Nether/End progression remain unfinished.

## Human timing priors from the first run

ReactionDelayModel has bounded distributions for four categories:

| Category | Mean | Standard deviation | Bound |
|---|---:|---:|---:|
| Visual acquisition | 250 ms | 40 ms | 140–480 ms |
| Movement correction | 150 ms | 25 ms | 90–300 ms |
| Complex decision | 520 ms | 110 ms | 280–1100 ms |
| Urgent orientation | 210 ms | 35 ms | 120–420 ms |

These values are initial engineering priors informed by published reaction/movement research; they are not universal biological constants or a claim to reproduce a particular person.

The sampled delay is influenced by attention and cognitive load. A response delay is sampled when an event is accepted and is not reset on every tick. Urgency affects priority but does not bypass the motor's acceleration, rotation and physics constraints.

## Motor priors

PlayerMotor starts with:

- independent head yaw, pitch and body yaw controllers;
- bounded angular speed and acceleration;
- gradual forward/strafe acceleration and braking;
- separate handling of ordinary movement turns and urgent body orientation.

CerebellarForwardModel learns the consequences of actual smoothed motor output. After enough self-generated transitions it can make small, confidence-gated changes to forward/strafe input. It does not use the owner's movements as a target.

## Autonomous learning after spawn

The agent's first model is not blank. It starts with runtime game facts, capability goals and human-inspired timing/motor priors. It then improves from its own experiences:

- prediction error teaches the forward model what its own motor commands actually do;
- reward prediction error teaches the actor-critic which broad goal categories improve its condition and progress;
- episodic memory stores the context and outcomes of continuous actions for later retrieval.

Learning is gradual and uncertain. The initial weights are engineered priors, not proof of human-level cognition.
