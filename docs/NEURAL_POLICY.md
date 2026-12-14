# Neural Policy

## Purpose

The neural policy is the recurrent decision layer between perception/motivation and the symbolic planner/motor. It uses two hidden layers of 64 neurons each. The network is evaluated with fixed-size matrix operations so server-tick cost stays predictable.

## Topology

| Layer | Size | Role |
|---|---:|---|
| Sensory input | 26 | Current observations and motivation signals |
| Recurrent hidden layer | 64 | Sensory features and persistent short-term state |
| Associative hidden layer | 64 | Combines temporal and contextual features |
| Action projection | 8 | Behavioural biases |

The first hidden layer receives weighted sensory input and recurrent signals from its previous activation state. The second hidden layer combines those activations before the eight action channels are calculated.

The original 24 recurrent features are retained as the core pathways. The expanded neurons add deterministic feature combinations and connections into the associative layer. Existing worlds remain compatible: legacy `Neuron0` through `Neuron23` state is loaded into the first 24 neurons, while new neurons start neutral.

## Signal interpretation

The sensory encoding includes:
- hostile proximity and health deficit;
- whether a visible player is looking at FRIEND, player distance, familiarity and avoidance;
- social/curiosity/fatigue/competence drives;
- newly observed entities and nearby passive entities;
- nearest visible block-ray evidence in front/left/right sectors;
- grounded and water states, time/weather;
- focus direction, focus distance, and local observation density.

The output channels represent safety, social, curiosity, gaze, movement, obstacle avoidance, caution and jump tendencies. A separate symbolic layer still owns emergency priorities, plan validity and action constraints.

Each detailed trace records the weighted path: sensory input contributions, recurrent contributions to each first-layer unit, every second-layer incoming connection, and every output projection. It includes previous membrane state, sensory/recurrent potentials, candidate activation, gate value, and resulting activation for all 64 first-layer neurons.

## Synapses and training status

Weights are currently hand-authored initial priors. They are not learned, fitted, or trained on human gameplay. Increasing the number of neurons does not by itself make behaviour more human or give the agent new knowledge. The intended next step is to record representative human movement traces, train weights offline, and compare the policy against held-out traces and in-game tasks.

The model's recurrent state is saved with the player's brain state. The weight topology is deterministic in code, so a save stores activations rather than duplicating every fixed matrix.

## Safety and authority

The policy can bias a candidate action but cannot directly change coordinates, write blocks, bypass collision, or issue unchecked interactions. The server-side action layer remains authoritative.

## Not a language model

The network has no token vocabulary, language dataset, attention stack for text, or generative decoder. It cannot answer arbitrary questions. Natural-language conversation requires a separate language model provider and a validated bridge from text to structured Minecraft actions.
