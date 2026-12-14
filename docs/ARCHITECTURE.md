# Architecture

## Product identity

FRIEND is one ordinary Minecraft player presence. The first presentation is the classic Steve model, default Steve skin, and a normal player-style name. The body must not be presented as a creature, pet, species, or special class of NPC.

The design target is ordinary player behaviour. The system may be internally sophisticated, but nothing should advertise that sophistication through unusual body design, idle theatrics, chat, or voice.

## Core execution rule

The agent does not teleport to goals and does not directly set a destination position as its normal movement mechanism.

High-level decisions produce player-like input intentions. The motor turns those intentions into timed input frames. Minecraft physics resolves movement and collisions. The agent observes the result and corrects its next input.

The integrated pipeline is:

1. World observation and self-state.
2. World model and memory update.
3. Attention selection.
4. Motivation update.
5. Executive goal selection.
6. Reaction scheduling and interruption.
7. Hierarchical plan construction.
8. Player input intention.
9. Human motor and ordinary entity physics.
10. Outcome evaluation and memory update.

## Authority boundaries

### Server authority

The server owns identity, body state, health, inventory, movement, interactions, and persistence. Clients only interpolate and render the server-approved state.

### Input authority

Only the player-control motor may translate a validated intention into movement and look input. AI providers do not write entity coordinates, yaw, pitch, velocity, or block states directly.

### Perception authority

The brain receives only observations produced by the sensory pipeline and information about the agent's own state. Navigation may use collision information needed to avoid immediate physical collisions, but it must not reveal hidden destination contents or unseen terrain to the decision layer.

### Action authority

Every future action is validated on the server. The action layer checks current reach, visibility or remembered knowledge, inventory, permissions, and world state before execution.

## Cognitive architecture

The brain is separated into perception, memory, attention, motivation, executive selection, planning, execution, and outcome monitoring. The contracts and first implementation are described in COGNITIVE_SYSTEM.md.

The brain may decide what it wants to do, but it cannot directly move the entity. The plan executor emits a MotorCommand, the entity converts that command into InputFrame, and the motor controls view and body rotation.

## Player identity and body

The world has one persistent logical AgentId. A spawned entity has a separate BodyId/Minecraft entity UUID. Death or body replacement must not create a new personality.

The first implementation uses a custom PathfinderMob body rendered with the vanilla classic PlayerModel. This is a deliberately limited engineering choice, not a claim that the entity is a real ServerPlayer.

A real network player, fake network injection, and full selector compatibility are not silently assumed. Tab-list presentation is a separate milestone and must be prototyped without changing the body into a fake connection.

## Input model

InputFrame represents a sampled player control frame: forward and strafe axes; jump, sneak, and sprint; attack and use; selected hotbar slot; and mouse-derived yaw and pitch deltas.

A key can remain held across several frames. A press edge is distinct from a held state. Actions such as jump must not be accidentally repeated every tick just because the key remains down.

The current brain emits movement input and a desired gaze target. PlayerMotor turns gaze targets into bounded angular movement with acceleration and braking. Movement is still applied through normal entity travel and collision.

## Persistence

AgentWorldData is stored in Overworld SavedData, giving the world one registry even when the body is in another dimension.

The initial scaffold records the first successful body spawn and refuses to create a second body on later joins. Full recovery after death, dimension migration, chunk tickets, persistent episodic memory, and duplicate-body reconciliation remain later milestones.

## Performance

- No blocking HTTP request on the server thread.
- No full-world scans each tick.
- No unbounded forced-chunk loading.
- Perception uses a bounded local volume and line-of-sight filtering.
- AI planning is lightweight and currently runs in the server tick; expensive future planning must be scheduled separately.
- Motor state updates are small, deterministic calculations.

## Current implementation boundary

Implemented:
- Forge 1.20.1 project structure and Windows CI workflow;
- entity registration and classic Steve renderer;
- world-level logical identity and one-time safe spawn;
- server-side visible-entity perception;
- entity memory and bounded episodic events;
- attention competition and focus inertia;
- motivation variables;
- priority-based goal selection;
- timed multi-step plans;
- movement and look execution through player-like inputs;
- progress monitoring and stalled-plan abandonment;
- seeded reaction timing;
- tests for cognition primitives and motor primitives.

Not implemented:
- a true ServerPlayer or tab-list entry;
- sound, block, light, or full field-of-view perception;
- persistent memory across restarts;
- obstacle-aware route planning;
- inventory, combat, mining, crafting, eating, and placing;
- dimension migration, death recovery, and long-distance chunk simulation;
- complete player animation parity.

Do not describe a planned item as implemented.
