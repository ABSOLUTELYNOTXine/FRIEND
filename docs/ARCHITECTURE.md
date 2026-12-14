
# Architecture

## Product identity

FRIEND is one autonomous player-shaped presence. The visible name is Steve and the initial appearance uses the ordinary default Steve skin. It must behave like an ordinary player, not like a creature or a theatrical NPC.

## Server player body

The current body extends Minecraft's `ServerPlayer`. The spawn handler registers it through `PlayerList.placeNewPlayer` using an embedded Netty channel, allowing it to take part in server-side player tracking and name-based player selectors without a second connected client.

The previous custom `PathfinderMob` and `friend:silent_player` entity registration have been removed. The mod no longer exposes that body through `/summon`. The intended outcomes are a TAB player entry and targeting by its profile name, such as `/tp Steve`; both must still be checked in a real client because CI cannot verify network presentation.

The embedded channel is a server-side simulation. It is not a real Minecraft account, does not authenticate with Mojang, and cannot independently receive client key presses.

## Core execution rule

The brain does not teleport to destinations. It emits intentions. The motor converts these intentions into smoothed movement and gaze control, and Minecraft resolves collisions and physics. The brain observes the outcome and adjusts its next decision.

1. Bounded sensory observation.
2. World and episodic memory.
3. Attention and motivation.
4. Recurrent neural policy state update.
5. Candidate goal selection and reaction scheduling.
6. Short-horizon planning.
7. Player-like motor input.
8. Outcome monitoring and memory update.

## Cognitive architecture

The neural policy has fixed-size arrays for sensory weights, recurrent connections, action projections, and neuron activations. This avoids a heavyweight Java object for every biological metaphor. Dendrite-like inputs encode the observation frame; recurrent synapses preserve state across ticks; output projections provide action biases.

The initial weights are hand-authored. The network has not been trained on human gameplay. It currently modulates the symbolic safety and planning layer rather than replacing the physics/action validation layer. It is not a language model and does not generate free-form answers.

## Authority boundaries

### Server authority

The server owns profile identity, player state, movement, health, inventory, interactions, and persistence.

### Input authority

Only the motor writes movement input values and the body/head rotations derived from the current intention. The policy does not write world coordinates or block states.

### Perception authority

The brain receives only data produced by the sensory adapter. Visible observations have a direction and line-of-sight constraint. Remembered positions remain memories, not live coordinates.

### Action authority

Future interactions must be validated against current reach, visibility or remembered knowledge, inventory, permissions, and world state.

## Movement and gaze

Gaze yaw/pitch and locomotion yaw are separate signals. A social glance must not rotate the whole body into continuous pursuit. Movement uses smoothed forward/strafe values and normal player travel physics. The body follows a movement heading; the head may look elsewhere.

## Persistence

A world-level `AgentId` creates a stable profile UUID. The agent is recreated on a later human player join if that UUID is not already in the player list. Brain memory, relationships, motivations, attention, and recurrent neuron state are stored in player NBT.

## Performance

- No blocking language-model request on the server thread.
- No full-world scans each tick.
- No forced chunk loading for distant activity.
- Perception uses a bounded local volume and sparse rays.
- Neural inference uses fixed-size arrays and bounded loops.

## Current implementation boundary

Implemented:
- Forge 1.20.1 / Java 17 project and Windows CI;
- one persistent agent profile and server-player-list registration;
- bounded entity and block-ray perception;
- entity, block, episodic and relationship memory;
- attention and slow motivation state;
- fixed-size recurrent neural policy with saved hidden state;
- reaction scheduling and short-horizon goal plans;
- separated gaze and movement headings;
- smoothed forward/strafe motor input.

Not implemented or not yet proven:
- real-client TAB and `/tp Steve` behaviour after the player-list injection;
- robust obstacle-aware global pathfinding;
- learned neural weights and training pipeline;
- arbitrary natural-language answers or open-ended conversation;
- inventory, mining, placement, crafting, eating, combat and sound perception;
- death recovery and complete dimension migration.

Do not describe an untested or planned feature as complete.
