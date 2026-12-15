# FRIEND diagnostics

Detailed cognitive diagnostics are emitted at debug level. Ordinary info logs retain compact decision and physics records.

| Tag | Contents |
|---|---|
| [FRIEND_PERCEPTION_JSON] | Self state, view cone, nearby entities, 63 directional ray observations including hits and misses, biome, dimension, weather and time |
| [FRIEND_COGNITION_JSON] | Self-model, runtime knowledge counts, cognitive workspace, neuromodulators, actor-critic, cerebellar prediction/error, episodes, goals and final commands |
| [FRIEND_NEURAL_JSON] | Legacy fixed-weight goal/motivation policy trace |
| [FRIEND_TEMPORAL_JSON] | Autonomous cerebellar forward-model transition count, prediction error, average error, predicted changes and observed changes |
| [FRIEND_DECISION] | Goal/action transition marker |
| [FRIEND_PHYSICS] | Vanilla player physics, requested vs effective sprint, smoothed input, velocity and applied displacement |
| [FRIEND_TRACE] | Position, movement input, grounded state, collision, health and connection state |
| [FRIEND_PICKUP] | Useful item target selection, distance progress and abandoned paths |
| [FRIEND_MINING] | Selected block, purpose, tool, break result and duration |
| [FRIEND_TOOL] | Selected tool and vanilla harvest requirement |
| [FRIEND_MOTION_STALLED] | Movement requested without measurable progress |
| [FRIEND_CONNECTION_ERROR] | Error while servicing the embedded player connection |

There is no active human-training archive. No player-input stream or demonstration JSONL is created by the current branch.

The most useful autonomous-learning fields are inside FRIEND_COGNITION_JSON:

- basalGanglia.transitions, lastReward, lastPredictionError, policyEntropy and per-action selection counts;
- cerebellum.transitions, lastPredictionError, averagePredictionError, outputs and observedChanges.

A rising transition count only means the agent has acted and observed the result. Improvement must be demonstrated by lower held-out prediction error and better task success.
