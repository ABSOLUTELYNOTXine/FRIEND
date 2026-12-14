# Architecture

## Product identity

FRIEND is one ordinary Minecraft player presence. The first presentation is the classic Steve model, default Steve skin, and a normal player-style name. The body must not be presented as a creature, pet, species, or special class of NPC.

The design target is ordinary player behaviour. The system may be internally sophisticated, but nothing should advertise that sophistication through unusual body design, idle theatrics, chat, or voice.

## Core execution rule

The agent does not teleport to goals and does not directly set a destination position as its normal movement mechanism.

High-level decisions produce player-like input intentions. The motor turns those intentions into timed input frames. Minecraft physics resolves movement and collisions. The agent observes the result and corrects its next input.

The pipeline is:

1. World event or current goal.
2. Perception and attention.
3. Reaction scheduling and action preparation.
4. Virtual player input frame.
5. Player motor and ordinary entity physics.
6. World result observation.
7. Memory and plan update.

## Authority boundaries

### Server authority

The server owns identity, body state, health, inventory, movement, interactions, and persistence. Clients only interpolate and render the server-approved state.

### Input authority

Only the player-control motor may translate a validated intention into movement and look input. AI providers do not write entity coordinates, yaw, pitch, velocity, or block states directly.

### Perception authority

The brain receives only observations produced by the sensory pipeline and information about the agent's own state. Navigation may use collision information needed to avoid immediate physical collisions, but it must not reveal hidden destination contents or unseen terrain to the decision layer.

### Action authority

Every action is validated on the server. The action layer checks current reach, visibility or remembered knowledge, inventory, permissions, and world state before execution.

## Player identity and body

The world has one persistent logical AgentId. A spawned entity has a separate BodyId/Minecraft entity UUID. Death or body replacement must not create a new personality.

The first implementation uses a custom PathfinderMob body rendered with the vanilla classic PlayerModel. This is a deliberately limited engineering choice, not a claim that the entity is a real ServerPlayer.

A real network player, fake network injection, and full selector compatibility are not silently assumed. Tab-list presentation is a separate milestone and must be prototyped without changing the body into a fake connection.

## Input model

InputFrame represents a sampled player control frame:

- forward and strafe axes;
- jump, sneak, sprint;
- attack and use;
- selected hotbar slot;
- mouse-derived yaw and pitch deltas.

A key can remain held across several frames. A press edge is distinct from a held state. Actions such as jump must not be accidentally repeated every tick just because the key remains down.

The current code applies forward/strafe through LivingEntity.travel, uses ordinary entity physics, and feeds camera deltas into a bounded angular controller. Interaction buttons are data only until their action controllers are implemented.

## Motion and reaction are separate

Camera movement is not the same as a decision to look. A gaze target may be selected at one time, a reaction may be scheduled, and the mouse trajectory may then move the view over several frames.

Movement preparation and movement initiation are separate. A target being visible does not force an instant response.

The reaction model uses elapsed time in milliseconds/nanoseconds. Entity motor updates run on server ticks. The action becomes available on the first server tick after its deadline, so actual execution is quantized by tick timing.

## Persistence

AgentWorldData is stored in Overworld SavedData, giving the world one registry even when the body is in another dimension.

The initial scaffold records the first successful body spawn and refuses to create a second body on later joins. Full recovery after death, dimension migration, chunk tickets, and duplicate-body reconciliation remain later milestones. The current boolean record intentionally favours avoiding duplicates over silently spawning a replacement.

## Performance

- No blocking HTTP request on the server thread.
- No full-world scans each tick.
- No unbounded forced-chunk loading.
- No expensive raycast over the full view range every tick; perception should be scheduled and incremental.
- Motor state updates are small, deterministic calculations.
- AI planning may run less frequently than the 20 Hz motor.

## Current implementation boundary

Implemented in the initial scaffold:
- Forge 1.20.1 project structure;
- entity registration and attributes;
- classic PlayerModel renderer using the default Steve skin;
- one-time safe spawn attempt around the first player login;
- world-level identity/spawn record;
- player input frame data structure;
- bounded angular movement controller;
- seeded reaction-delay sampler;
- unit tests for the motion and delay primitives.

Not implemented yet:
- tab-list entry;
- complete perception or sound coverage;
- memory and social behaviour;
- full interaction/containers;
- long-lived chunk simulation;
- death recovery and dimension migration;
- AI provider and planner;
- complete client-side animation parity.

Do not describe a planned item as implemented.
