# Brain-inspired cognitive architecture

## Design boundary

MOTUS is being developed as an embodied cognitive agent, not as a summonable mob with a large behaviour tree. The architecture uses computational ideas associated with biological systems: recurrent processing, working memory, episodic and semantic memory, homeostatic drives, prediction error, action selection, motor prediction and learning from consequences.

This is a functional engineering model. It does not reproduce human neurobiology cell-for-cell, and it does not establish subjective consciousness. Neuroscience has not fully explained the human brain. The implementation therefore copies useful organizational principles rather than claiming a literal brain simulation.

## Functional correspondence

| Biological inspiration | MOTUS subsystem | Responsibility |
|---|---|---|
| Sensory pathways and thalamic gating | MinecraftPerception + CognitiveWorkspace | Build a bounded multimodal observation and compete for limited conscious-access-like broadcast |
| Interoception and hypothalamic homeostasis | SelfModel + MotivationSystem | Represent body state, hunger, injury, energy, mobility and survival needs |
| Hippocampal episodic/spatial memory | MemorySystem + WorldMemory + StructureKnowledge | Store episodes, encountered entities, places, observed blocks, chests and structure locations |
| Neocortical semantic memory | MinecraftKnowledgeBase + WorldSkillMemory | Represent registered game concepts, item/block/entity properties, recipes and learned world interactions |
| Prefrontal working memory and executive control | WorkingMemory + GoalSelector + Planner + ProgressMonitor | Maintain active intention, compare alternatives, detect failure and stop unproductive activity |
| Basal ganglia and dopamine-gated learning | BasalGangliaSystem + NeuromodulatorSystem | Learn action values from reward prediction error and bias goal persistence/selection |
| Cerebellar forward model | CerebellarForwardModel | Predict the physical consequences of issued movement commands and learn from sensory prediction error |
| Motor cortex and spinal motor execution | HumanBehaviorModel + TemporalPolicy + PlayerMotor | Produce movement, camera, interaction and timing signals under vanilla server physics |

These are functional analogies, not claims that each Minecraft class is biologically identical to a brain structure.

## Processing cycle

The server updates the agent at the game-tick rate (nominally 20 Hz):

1. Capture current self-state, visible entities, directional block observations, environment and inventory context.
2. Update the embodied self-model and retrieve relevant episodic/world memory.
3. Publish salient signals into the global cognitive workspace: threat, body need, novelty, obstruction, social cue, intention, memory recall and prediction error.
4. Compete these contents for a bounded broadcast. The attention system uses the broadcast to bias the next focus.
5. Update motivations using homeostatic needs and slowly changing neuromodulator state.
6. Generate candidate goals and allow the learned basal-ganglia-style policy to bias goal persistence and selection. Immediate danger retains priority.
7. Plan and emit a motor command. The real ServerPlayer and vanilla physics remain authoritative.
8. Compare the next observation with the cerebellar forward prediction and the expected task outcome.
9. Update the action-value critic and actor policy from reward prediction error; update the forward model from sensory prediction error.
10. Persist model parameters, hidden/context state, pending transitions and long-term memories in NBT.

The global workspace is not an unlimited transcript. It retains a bounded set of contents, lets activations decay, and broadcasts only the strongest active contents.

## Three complementary learning streams

### Demonstration learning

The player recorder supplies supervised examples for the motor model: movement axes, camera deltas, jumping, sprinting, attack/use, hotbar choice and inventory interaction. The expanded motor MLP has two 256-neuron hidden layers and 94,487 trainable weights and biases. The temporal motor policy retains a 64-unit fast state and a 32-unit slower state.

### Self-observation learning

The cerebellar forward model receives the state and the command MOTUS actually issued. It predicts displacement, velocity change, health, food and inventory-capability changes. On the next observation it compares prediction with outcome and updates a recursive least-squares readout. This learning does not require human demonstrations.

### Outcome-based action learning

The basal-ganglia-style actor-critic learns which categories of goal tend to produce useful outcomes in a given context. Its reward signal includes survival changes, hunger changes, inventory capability, route progress, novelty and plan failures. Eligibility traces carry credit across consecutive decisions. The neuromodulator subsystem tracks reward prediction error, surprise/arousal, uncertainty/attention and patience-related state.

This is an initial online actor-critic, not a finished general-purpose reinforcement-learning system. It is intentionally instrumented so long overnight runs can show reward, prediction error, policy entropy, selected action counts and forward-model error rather than merely increasing a training counter.

## Minecraft 1.20.1 semantic knowledge

MinecraftKnowledgeBase indexes the registries and the currently loaded recipe manager at runtime, so the knowledge corresponds to the actual installed Minecraft 1.20.1 datapacks and mods. It records:

- registered item IDs, stack limits, durability, edible/tool/placeable status and log/plank relations;
- block IDs, destroy speed, correct-tool requirement, solid/fluid/log/leaves state and light emission;
- entity type IDs, categories, summonability and fire immunity;
- biome and structure registry IDs;
- recipe IDs, output IDs/counts, shaped dimensions and each ingredient's alternatives;
- both directions of the recipe graph: outputs produced by a recipe and recipes that consume a given item.

WorldSkillMemory adds experience-grounded relationships observed while playing, such as actual drops, tool effectiveness, placement use, crafting and pickup context. Static game facts and learned experience are kept distinct.

## Runtime and resource bounds

- The agent remains a normal ServerPlayer; normal collision, movement, reach, item and damage rules remain server-authoritative.
- Autonomous chunk retention is bounded to a 3×3 area around the agent (at most nine forced chunks), updated as it moves and released on shutdown.
- Known chest locations and structure discoveries are capped and persisted.
- The runtime registry index refreshes periodically rather than being rebuilt each tick.
- Learning matrices and pending transitions are persisted so a server restart does not erase acquired policy state.

## Current limitations

A structured fact database is not natural-language understanding. It does not mean that the agent can explain every game mechanic in arbitrary language or infer every strategy a human player can.

Remembering a chest location is not the same as understanding its inventory, deciding what to take, and using the contents correctly. Structure locating is not yet full route planning. The complete dependency chain for Nether entry, fortress navigation, blaze rods, pearls, stronghold navigation, End access and dragon combat still needs dedicated grounded controllers. These remain explicit implementation goals, not completed capabilities.

Human-level cognition and subjective consciousness are not claimed. Success must be measured through reproducible unseen-world tasks, long-run survival, effective learning curves, reduced prediction error and successful completion of increasingly difficult Minecraft objectives.
