# FRIEND runtime architecture

FRIEND is a server-side Minecraft agent. Its body remains a real ServerPlayer, so movement, collisions, block breaking, item use and interactions are resolved by ordinary Minecraft server mechanics.

## Perception

The brain updates on the server tick. Its current sensory frame includes:

- position, view and body orientation, velocity, health, hunger, armor, ground/water state and dimension;
- nearby visible entities and visible dropped-item identities/counts;
- time, weather and biome context;
- a bounded 9-by-7 set of 63 directional block/fluid rays, including hits and measured misses;
- the agent's actual inventory and held item.

This is a limited local observation, not a screenshot, full voxel map or omniscient world scan. The perception frame is taken from the agent's own state. No human player's camera, movement or inventory is recorded.

## Starting semantic knowledge

MinecraftKnowledgeBase refreshes from the active runtime registries and RecipeManager. It indexes registered items, blocks, entity types, biomes, structures and crafting/cooking recipes, including content added by loaded mods and datapacks. Recipe facts retain ingredient alternatives and shaped dimensions. The dependency planner can work backwards from a desired output to raw materials, while using current inventory as already available resources.

MinecraftCompletionPlanner gives the agent a small starting set of capability goals. It considers tools, workstation, furnace, food, lighting, defense, armor and progression items. These are priorities, not a hard-coded sequence: current inventory, available recipes, nearby resources and survival needs affect the objective.

## Cognitive cycle

1. Capture the agent's current body state and bounded local observations.
2. Update SelfModel, local/world memory and known Minecraft facts.
3. Publish salient needs, threats, obstacles, novelty, memories and intentions into CognitiveWorkspace.
4. Compete active contents for a bounded attention broadcast.
5. Update motivation and neuromodulator-like state.
6. Generate candidate goals and allow BasalGangliaSystem to bias goal selection using its learned action values.
7. Plan a short action and emit a MotorCommand.
8. Apply reaction timing, PlayerMotor smoothing and vanilla ServerPlayer physics.
9. Compare the next observation with the forward prediction and task outcome.
10. Update self-learning systems and persist their internal state.

## Autonomous learning

There is no active human demonstration or imitation-learning path. No client input recorder, training packet, demonstration event archive, temporal imitation policy or external human-policy weights are loaded.

Two main learning loops operate from the agent's own experience:

- **CerebellarForwardModel:** receives the state and motor output after PlayerMotor has smoothed camera/body orientation and forward/strafe inputs. It predicts position change, velocity change, health, food and inventory-capability change. On the next observation it measures prediction error and updates its readout with recursive least squares.
- **BasalGangliaSystem:** learns action values for broad goal categories from the agent's own reward/outcome transitions. Rewards include survival changes, hunger, inventory capability, progress toward a target, novelty, movement cost and failed plans. Eligibility traces carry credit across decisions.

EpisodicMemory groups consecutive behaviour into episodes and allows later retrieval of similar successes/failures. CognitiveWorkspace exposes prediction errors to attention and decision-making.

## Human timing and motor priors

ReactionDelayModel begins with bounded timing distributions for visual acquisition, movement correction, complex decisions and urgent orientation. It samples the delay once when an event is accepted and adjusts it for attention and cognitive load. PlayerMotor independently controls camera yaw/pitch, body yaw and smoothed movement inputs. These are engineering priors that make the agent non-instantaneous from its first tick; they are not values learned from the owner.

## Survival execution

SurvivalTaskController can select useful pickups, identify current material needs from recipe dependencies, validate block drops with vanilla loot rules and available tools, mine reachable targets, craft from registered recipes and place required workstations. The body uses actual inventory state and normal server interaction checks.

Some capabilities remain incomplete. The current construction path no longer copies a human player's base. Full autonomous shelter design, complex pathfinding, safe planned mining routes, real menu-driven container logistics, complete combat and Nether/End progression still need dedicated work.

## Persistence and validation

The agent saves its cognitive state, memories, current survival state and learned models through NBT. A successful Java build only verifies compilation and automated tests. Real acceptance requires repeated in-game tests in unfamiliar worlds, including survival progression and long-duration autonomy.
