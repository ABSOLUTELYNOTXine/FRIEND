
# Cognitive System

## Design target

FRIEND should not run a permanent "look at the nearest player" loop. It should build a limited view of the current situation, keep some internal context, and decide whether a person, a threat, an obstacle, or an independent activity deserves attention.

## Processing cycle

Each server tick updates a compact observation frame. High-level goals are selected at a slower behavioural scale through reaction delays; the motor continues to apply smooth input.

1. Perception samples visible entities, self-state, and sparse block rays.
2. Memory stores discoveries, last known positions, and selected events.
3. Attention ranks currently visible entities without forcing gaze to follow the winner.
4. Motivation tracks safety, social interest, curiosity, fatigue and competence.
5. The recurrent policy updates a persistent hidden state from the new sensory frame.
6. Goal selection considers emergency conditions and social cues.
7. A short plan produces movement or gaze intentions.
8. The motor turns those intentions into smooth input and normal player physics.
9. Progress monitoring detects stalled movement and records failure.

## Recurrent policy

The current policy is a small recurrent neural controller, not a biological simulation.

- 26 inputs encode the nearest hostile/player/passive entity, health, player attention, relationship state, motivation, novelty, local block-ray directions, grounded/water state, weather/time, focus direction and local observation density.
- 24 recurrent neurons maintain a bounded activation state.
- Input weights are represented as dendrite-like matrices; recurrent connections are the synapses; output projections are axon-like action channels.
- 8 outputs represent safety, social, curiosity, gaze, movement, obstacle, caution and jump tendencies.
- Hidden neuron activations are saved in NBT.

The initial weights are manually specified and have not been trained on recorded human input. The network gives the architecture a persistent recurrent state, but it does not magically acquire human skill or language understanding. Human-like behaviour requires data, evaluation, and later weight training.

## Social attention without stalking

The agent no longer chooses every visible player as an automatic follow target. A player can become a social goal when they appear to look toward FRIEND, when they come very close and the social drive supports approach, or when an established relationship and social drive justify it.

A player merely standing somewhere in visual range should not force an approach plan. Gaze is also separate from locomotion: the agent can glance at a person without turning its entire body to track them. Waiting steps do not continuously stare at the selected focus.

## Perception and uncertainty

The sensory adapter samples entities within a bounded 38-block region, subject to a directional field of view and line of sight. It records entity identity, type, name, category, position, velocity, approximate distance, whether the observation is peripheral, whether a visible player appears to be looking at the agent, and observation time.

During a human demonstration, block sensing uses a 9-by-7 grid of 63 rays centred on the demonstrator's exact client camera yaw and pitch. Each angular sample records either the first block/fluid hit or a measured miss, plus range, hit face and material properties. It remains a sampled view rather than a pixel-perfect screenshot or a complete map, and cannot infer what lies behind occluders.

## Memory

The memory layer stores:
- entity identity, type, name, category, first/last observation, last known position, and repeated sightings;
- up to 512 directly observed block locations with a time-decaying confidence;
- a bounded set of discovery, movement and blocked-plan events;
- player relationships keyed by UUID.

Memory confidence decays with age. The agent must not treat old positions as current visibility. State is serialized into the player's NBT, including recurrent neuron activations.

## Goals and plans

The initial goals remain limited: escape immediate threats, approach a socially engaged player, briefly socialize, observe a new entity, explore when curiosity warrants it, and idle otherwise.

Movement plans express a target heading and forward/strafe intent. They do not teleport the player. The plan executor offers basic steering and local obstacle modulation, but there is not yet a reliable route search around complex terrain, cliffs, water, or buildings.

## Reactions and timing

A candidate action passes through a seeded reaction scheduler. Urgent safety conditions can preempt ordinary activity. Reactions are not restarted every tick for the same event. The motor then changes movement and gaze with acceleration and braking.

## Language is a separate subsystem

This network is not designed to answer arbitrary chat questions. A language model must be connected through a separate asynchronous provider that returns structured intents or text. Its output must be validated before it can trigger movement or world interaction. No such provider is currently connected.
