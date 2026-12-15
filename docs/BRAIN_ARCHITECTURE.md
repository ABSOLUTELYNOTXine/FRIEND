# Brain-inspired autonomous cognitive architecture

## Design boundary

FRIEND is being built as an embodied cognitive agent, not as a summonable mob with an oversized behaviour tree. Its architecture uses computational ideas associated with biological systems: recurrent processing, bounded working memory, episodic and semantic memory, homeostatic drives, prediction error, action selection, motor prediction and learning from consequences.

This is a functional engineering model. It does not reproduce human neurobiology cell-for-cell, and it does not establish subjective consciousness. Neuroscience has not fully explained the human brain. The implementation copies useful organizational principles rather than claiming a literal brain simulation.

## Functional correspondence

| Biological inspiration | FRIEND subsystem | Responsibility |
|---|---|---|
| Sensory pathways and thalamic gating | MinecraftPerception + CognitiveWorkspace | Build bounded observations and compete for a limited attention broadcast |
| Interoception and homeostasis | SelfModel + MotivationSystem | Represent health, hunger, injury, energy, movement capacity and survival needs |
| Hippocampal episodic/spatial memory | MemorySystem + EpisodicMemory + WorldMemory + StructureKnowledge | Store episodes, places, observed entities and discoveries |
| Semantic memory | MinecraftKnowledgeBase + MinecraftCompletionPlanner | Represent active registry facts, recipes, item/block properties and prerequisite relations |
| Executive control | WorkingMemory + GoalSelector + Planner + ProgressMonitor | Maintain intentions, compare goals, detect failure and replan |
| Basal ganglia and reward learning | BasalGangliaSystem + NeuromodulatorSystem | Learn action values from reward prediction error and influence goal persistence/selection |
| Cerebellar forward model | CerebellarForwardModel | Predict the physical consequences of the agent's own motor output |
| Motor execution | PlayerMotor + SurvivalTaskController + vanilla ServerPlayer physics | Produce smooth input and validate world interactions through Minecraft rules |

These are functional analogies, not claims that a Minecraft class is biologically identical to a brain structure.

## Processing cycle

The server updates the agent at the game-tick rate, nominally 20 Hz:

1. Capture self-state, visible entities, view rays, environment and inventory.
2. Update the embodied self-model and retrieve relevant episodic/world memory.
3. Publish threats, bodily needs, novelty, obstacles, social cues, memories, intentions and prediction errors into the cognitive workspace.
4. Compete contents for a bounded broadcast; attention uses the winning contents to bias focus.
5. Update motivations and slowly changing neuromodulator-like state.
6. Generate candidate goals and let the basal-ganglia-style policy bias selection. Immediate danger retains priority.
7. Plan and emit a motor command.
8. Apply a context-dependent reaction delay, motor smoothing and ordinary ServerPlayer physics.
9. Compare the next observation with the cerebellar prediction and expected task outcome.
10. Update action values and the forward model from the agent's own prediction errors.

The workspace is bounded. It is not an unlimited transcript and does not mean that the agent has human-like inner speech.

## Knowledge available from the first tick

FRIEND does not start as an empty imitation learner. It begins with:

- runtime facts from Minecraft and modded registries;
- recipe, ingredient-alternative and prerequisite relations from the loaded RecipeManager;
- basic survival capability objectives such as a workstation, tools, furnace, food, lighting, defense and equipment;
- bounded human-timing priors for visual attention, movement correction, complex decisions and urgent orientation;
- motor priors for independent gaze/body orientation, acceleration and braking.

The exact items, blocks, recipe alternatives and modded outputs are read from the running installation rather than assumed from a fixed list of vanilla IDs. Details and limits are listed in [Starting knowledge and human timing](STARTING_KNOWLEDGE.md).

## Three autonomous learning streams

### Motor consequence learning

CerebellarForwardModel receives the actual PlayerMotor output after movement inputs and rotation have been smoothed. It predicts position, velocity, health, food and inventory-capability changes. The next observation provides the target. The model updates from its own transitions and does not need a human demonstration.

### Goal/outcome learning

BasalGangliaSystem uses an actor-critic over broad action categories such as escape, gather, craft, explore, social, observe, rest and interact. It computes reward prediction error from the agent's own health/food changes, inventory progress, target progress, novelty, action costs and plan failure. Eligibility traces carry credit across successive choices.

### Episodic learning

EpisodicMemory groups continuous actions, stores their context and outcome, and recalls similar successes and failures. The memory can bias later action selection, while the current world state and safety checks remain authoritative.

These are initial online learning mechanisms, not a finished general-purpose reinforcement-learning system. Diagnostics should show transitions, reward, prediction error, policy entropy and motor prediction error, not just a rising training counter.

## Human timing is a starting prior

ReactionDelayModel starts with distributions for visual acquisition, movement correction, complex decisions and urgent orientation. It samples a bounded delay once when an event is accepted and adjusts it for attention and cognitive load. PlayerMotor separately models camera motion, body turning, acceleration and braking. This timing exists from the first run and is not learned by recording the owner.

## Current limitations

A structured fact database is not natural-language understanding. Knowing item and recipe properties does not mean the agent can infer every mod mechanic. The current survival planner handles an initial range of grounded tasks, not a complete human survival campaign. Global pathfinding, complex terrain recovery, autonomous shelter design, real container logistics, complete combat and the full Nether/End progression chain remain unfinished. Success must be measured with repeatable unseen-world tasks, long-run survival and reduced prediction error.
