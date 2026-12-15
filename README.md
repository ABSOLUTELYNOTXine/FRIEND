# FRIEND

FRIEND is a Forge 1.20.1 / Java 17 project for an autonomous player-shaped presence in a Minecraft world. Its identity is a stable random nickname, and its appearance can be loaded from a public Mojang profile with the default Steve texture as a fallback.

The goal is not to make another mob that stares at the nearest player. FRIEND should perceive part of the world, remember what it has actually observed, choose its own activities, and express decisions through ordinary Minecraft movement and actions.

## Current implementation

- The brain is organized into interacting embodied, memory, attention, motivation, working-space, executive, learning and motor systems. See [Brain architecture](docs/BRAIN_ARCHITECTURE.md).
- A persistent self-model tracks health, hunger, injury, fall risk, movement capacity and inventory capability.
- A global cognitive workspace lets salient threats, needs, novelty, obstacles, memories, intentions and prediction errors compete for a bounded broadcast.
- An online actor-critic learns from the agent's own action/outcome transitions, while a cerebellar forward model learns the predicted physical consequences of issued motor commands.
- Neuromodulator-like signals track reward prediction error, surprise/arousal, uncertainty/attention and patience-related state.
- A runtime Minecraft 1.20.1 knowledge index reads item, block, entity, biome and structure registries plus bidirectional recipe/ingredient relations from the currently loaded datapacks.
- Known chest locations and structure discoveries are stored as bounded persistent world knowledge.
- Autonomous chunk loading is limited to a 3×3 area around the agent (at most nine forced chunks), updated as the agent moves.
- The body is a `ServerPlayer` registered through the server player list, rather than a summonable custom mob.
- A dedicated embedded serverbound connection is created for the fake player. The mod explicitly ticks its packet listener on the server tick because the embedded channel is not in the regular server socket connection list.
- Outgoing packets to the fake client are discarded after successful send callbacks, avoiding an unconsumed outbound packet queue.
- The body is kept in survival mode, with flight disabled, gravity enabled, and server-side fall checks enabled.
- Nicknames are assembled from readable word pairs, for example `MossyFox`, `RiverOtter`, or `CopperMiner`. The name is persisted per world and checked against players currently online.
- A signed skin texture may be fetched asynchronously from a small pool of public Mojang profile sources. The texture property is cached in world data. If no source resolves or the server has no internet connection, the default Steve skin remains.
- The source accounts are associated with classic skin uploads from around 2016. Mojang only provides their current profile texture, not an archive of the exact 2016 upload, so an old uploader's present-day skin may be different.
- The brain uses a small recurrent neural policy: 26 sensory inputs, 24 stateful neurons, recurrent connections, and 8 action-related outputs. Neuron state and the wandering schedule are saved with the brain.
- The initial neural weights are manually authored engineering priors. This is a recurrent neural controller, not a trained model.
- During demonstration, the observer captures the human player's exact camera yaw/pitch, position and velocity, inventory, nearby visible entities, 63 directional block/fluid rays, and timestamped world-interaction outcomes. FRIEND remains stationary while an online owner is recording.
- Looking direction and movement direction are separate. The motor smooths forward/strafe input and rotation.
- When social and safety goals are quiet, the planner schedules short random walks after variable pauses instead of relying on a rare modulo-tick trigger.

## Diagnostics

The server log includes structured FRIEND records:

- `[FRIEND_SPAWN]` for generated identity, spawn position, game mode, cached skin state, and connection state.
- `[FRIEND_SKIN]` for public profile lookup, skin application, or fallback.
- `[FRIEND_DECISION]` when the selected goal, focus, or action description changes.
- `[FRIEND_TRACE]` periodically with coordinates, velocity, input, grounded state, fall distance, gravity, collision flags, health, and connection listener.
- `[FRIEND_MOTION_STALLED]` when the brain requests movement but position does not change.
- `[FRIEND_DAMAGE]` for accepted and rejected damage attempts.
- `[FRIEND_CONNECTION_ERROR]` if servicing the fake connection throws.

See [Diagnostics](docs/DIAGNOSTICS.md) for what to extract from `logs/latest.log`. The log records chosen goals and action rationales, not a fabricated private monologue.

## Honest limitations

A successful Java build does not prove that player registration, damage, gravity, movement, or skin rendering behaves correctly in a real client. Those still need in-game validation. Local obstacle response is not global pathfinding; stairs, doors, water, cliffs, and complicated terrain remain weak points.

The recurrent controller is not a general language model. It cannot answer arbitrary questions or hold open-ended conversation. Full inventory use, mining, block placement, crafting, eating, combat, sound perception, and learned human motion are not implemented.

## Build

Requires JDK 17 and Gradle 8.1.1.

```powershell
gradle --no-daemon build
```

GitHub Actions uses Windows Server 2022, Temurin 17, and Gradle 8.1.1.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Brain-inspired cognitive architecture](docs/BRAIN_ARCHITECTURE.md)
- [Cognitive system](docs/COGNITIVE_SYSTEM.md)
- [Neural policy](docs/NEURAL_POLICY.md)
- [Human motor](docs/HUMAN_MOTOR.md)
- [Diagnostics](docs/DIAGNOSTICS.md)
- [Reaction model](docs/REACTION_MODEL.md)
- [Roadmap](docs/ROADMAP.md)
- [Test plan](docs/TEST_PLAN.md)
- [Decisions](docs/DECISIONS.md)
