# Temporal policy

## Role

TemporalPolicy is the learned action and motor-control path. It complements the symbolic planner rather than replacing Minecraft's game rules or claiming general human-level understanding.

## Representation

The input contains 368 values covering:

- player health, hunger, armour, ground/water state, velocity and camera orientation;
- time, weather, dimension and biome context;
- all 41 inventory slots, item counts and durability, held/cursor item and active menu size;
- up to seven nearby visible entities and eight nearest ray-observed blocks;
- interaction-event categories and hashed event context, including exact block coordinates in the training archive.

Human input is sampled at 20 Hz. Camera yaw and pitch are represented as per-tick angular deltas, so the model receives a motion trace rather than isolated absolute angles.

## Temporal memory and learning

The fast recurrent state has 64 units. A second 32-unit state evolves more slowly through a leaky update, retaining context over longer intervals. The readout predicts 30 action channels.

The next-state predictor is action-conditioned: its input contains both the recurrent state and the action performed at that state. It learns to predict the next observation vector. Human demonstrations train the action head and transition model. FRIEND's own consecutive observations also update the dynamics predictor.

Readout parameters use recursive least squares with a forgetting factor. A bounded one-step gradient update adjusts recurrent input/recurrent weights from action prediction error. This is an online temporal model with explicit prediction error, not a transformer, not a language model, and not full backpropagation through arbitrarily long sequences.

The current inference blend is gated by valid gameplay/transition sample counts and next-state prediction error. It does not treat a low training loss alone as proof of human-like behaviour.

## Persistence and compatibility

The agent saves action and prediction readouts, covariance matrices, trainable recurrent matrices and biases, sample counters, and both hidden states in NBT. Older temporal save versions retain compatible action weights where possible; incompatible transition/context dimensions are reinitialized and must be relearned. The legacy MLP remains as a fallback for older worlds and external weight files.

## Boundaries

The model does not observe every voxel in the world. It receives a bounded view-ray sample plus exact server events for recorded placements/breaks and other interactions. Container menus are represented by menu mode/slot count, cursor state and sampled clicks; the full contents of every external container slot are not yet a model input. GUI automation and natural-language generation are not fully implemented. These limits are explicit rather than hidden behind the word “everything”.
