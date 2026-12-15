# MOTUS diagnostics

Detailed diagnostics are emitted at debug level. The ordinary info log retains compact decision and physics records.

| Tag | Contents |
|---|---|
| [FRIEND_PERCEPTION_JSON] | Self state, view cone, nearby entities, 63 directional view-ray observations, including misses and block interaction properties, biome, dimension, weather and time |
| [FRIEND_COGNITION_JSON] | Motivation, relationships, attention/focus, candidate and active goals, plan status, item identity/count and final motor command |
| [FRIEND_NEURAL_JSON] | Legacy fixed-weight goal/motivation policy trace |
| [FRIEND_TEMPORAL_JSON] | Temporal model readiness, action/gameplay/interface/transition counts, self-transition count and action/next-state prediction loss |
| [FRIEND_DECISION] | Goal/action transition marker |
| [FRIEND_PHYSICS] | Vanilla player physics, requested vs effective sprint, velocity and applied displacement |
| [FRIEND_TRACE] | Position, movement input, grounded state, collision, health and connection state |
| [FRIEND_PICKUP] | Useful item target selection, distance progress and abandoned paths |
| [FRIEND_MOTION_STALLED] | Movement requested without measurable progress |
| [FRIEND_TRAINING_ARCHIVE] | Path of the JSONL demonstration archive |
| [FRIEND_TRAINING_ERROR] | Rejected/failed training sample or exception |

Training archives use JSONL version 3. Each record links a perception snapshot and action to the next snapshot/action, timestamp deltas, a continuity flag, and server-observed interaction events. Block placement/break records include the block and item identifiers and exact world coordinates. The archive's legacy `trainingLoss` field belongs to the 88-feature fallback model. The `[FRIEND_LEARNING]` log and `/friend training status` report it separately from the main temporal policy's action loss and next-state prediction loss.

To inspect a training session, enable debug logging for temporal/perception details and locate the archive path from [FRIEND_TRAINING_ARCHIVE] in the server log. The archive is written under the world directory at friend-training/<owner UUID>/.
