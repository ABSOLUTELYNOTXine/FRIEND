
# FRIEND

FRIEND is a Forge 1.20.1 / Java 17 project for one autonomous, player-shaped presence in a Minecraft world. Its visible identity is an ordinary player profile named Steve using the default Steve appearance.

The goal is not to make another mob that stares at the nearest player. FRIEND should perceive a limited part of the world, remember what it has actually observed, choose its own activities, and express decisions through ordinary Minecraft movement and actions.

## Current implementation

- The body is now a `ServerPlayer` registered through the server player list, rather than a summonable custom mob. It uses an embedded network channel so normal server-player registration can be exercised without a real second client.
- The old `friend:silent_player` entity registration and renderer are removed. There is no FRIEND entity type to spawn with `/summon`.
- The brain uses a small recurrent neural policy: 26 sensory inputs, 24 stateful neurons, recurrent connections, and 8 action-related outputs. Neuron state is saved with the brain.
- Initial synaptic weights are manually authored engineering priors. This is a recurrent neural controller, not a trained model. Human-like behaviour still requires measured traces, calibration, and later training.
- Perception includes visible entities, whether a visible player appears to be looking at FRIEND, health, movement state, weather/time, and a sparse set of visible block rays.
- Looking direction and movement direction are separate. The motor smooths forward/strafe input and rotation instead of turning the whole body whenever gaze changes.
- The policy no longer treats every visible player as an automatic follow target. Social approach is conditional on social cues and distance.
- Memories, relationship state, neural hidden state, attention and motivation values are persisted.

## Honest limitations

This is still an early prototype. A successful Java build does not establish that the player registration, TAB display, movement, or navigation behaves correctly in a real client. Those need in-game validation.

The recurrent controller is not a general language model. It cannot yet answer arbitrary questions or hold an open-ended conversation. That requires a separate language model provider and a safe asynchronous integration. The current action set also does not implement full inventory use, mining, block placement, crafting, eating, combat, sound perception, or global obstacle-aware pathfinding.

## Build

Requires JDK 17 and Gradle 8.1.1.

```powershell
gradle --no-daemon build
```

GitHub Actions uses Windows Server 2022, Temurin 17, and Gradle 8.1.1.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Cognitive system](docs/COGNITIVE_SYSTEM.md)
- [Neural policy](docs/NEURAL_POLICY.md)
- [Human motor](docs/HUMAN_MOTOR.md)
- [Reaction model](docs/REACTION_MODEL.md)
- [Roadmap](docs/ROADMAP.md)
- [Test plan](docs/TEST_PLAN.md)
- [Decisions](docs/DECISIONS.md)
