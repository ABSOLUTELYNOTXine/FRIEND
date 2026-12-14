
# Neural Policy

## Purpose

The neural policy is the recurrent decision layer between perception/motivation and the symbolic planner/motor. It is not intended to simulate every biological neuron. It uses arrays and fixed-size matrix operations so the server tick remains predictable.

## Topology

| Layer | Size | Role |
|---|---:|---|
| Sensory input | 26 | Current observations and motivation signals |
| Recurrent state | 24 | Persistent activations and short context |
| Action projection | 8 | Behavioural biases |

Each recurrent unit receives weighted sensory input and signals from the previous tick's recurrent state. A bounded activation function and leaky update preserve some history without allowing activations to grow without limit.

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

## Synapses and training status

Weights are currently hand-authored initial priors. They are not learned, fitted, or trained on human gameplay. Adding a recurrent layer alone does not make the behaviour human. The intended next step is to record representative human movement traces, construct bounded training examples, train weights offline, and compare the policy against held-out traces and in-game tasks.

The model state is saved with the player's brain state. The weight topology is deterministic in code, so a save stores the recurrent activation state rather than duplicating every fixed matrix.

## Safety and authority

The policy can bias a candidate action but cannot directly change coordinates, write blocks, bypass collision, or issue unchecked interactions. The server-side action layer remains authoritative.

## Not a language model

The network has no token vocabulary, language dataset, attention stack for text, or generative decoder. It cannot answer arbitrary questions. Natural-language conversation requires a separate language model provider and a validated bridge from text to structured Minecraft actions.
