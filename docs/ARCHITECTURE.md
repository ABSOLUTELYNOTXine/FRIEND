# MOTUS architecture

MOTUS is a server-side Minecraft player agent. Its body remains a real ServerPlayer, so movement, collisions, block breaking, item use, and interactions are validated by ordinary Minecraft server mechanics.

## Perception and experience stream

The human demonstration recorder samples input every client tick (20 Hz). It records forward/strafe input, jump, sneak, sprint, attack/use, yaw and pitch deltas, hotbar transitions, a snapshot of the 41 player inventory slots, durability, cursor stack, menu type and slot count, UI click button and coordinates, and a key mask for drop, offhand swap, inventory, chat, pick-block, player list, and perspective.

Server-side observation adds nearby visible entities, self state, health, hunger, armour, velocity, dimension, biome, day time and weather. Visible dropped-item entities retain their concrete item ID and stack count, allowing the skill executor to distinguish useful resources from unrelated drops. Block perception casts a 9-by-7 grid of 63 view rays from the demonstrator's exact client camera yaw and pitch. Every ray records a hit or a measured miss, angular offset, range, hit face, block identity, hardness, tool requirement, collision/fluid state and block light. This is a structured view sample, not a pixel-perfect screenshot or an omniscient world scan.

World events are timestamped and attached to consecutive observation/action records: block placement and breaking, block clicks, crafting, smelting, item pickup/use, entity interaction, combat hits and kills, container open/close, and dimension changes. Placement records retain block ID, item ID and exact coordinates. The archive is JSONL format version 3 and preserves the next observation/action as the transition target.

## Temporal policy

TemporalPolicy is the learned motor and action policy. It uses a 64-unit fast recurrent state and a 32-unit leaky slow state. Its 1,482 input features encode self position and velocity, camera/body orientation, environment context, all 41 player inventory slots, nearby entities, 63 directional block-ray observations, menu state, and recent interaction-event categories.

A 30-channel action head predicts movement, camera deltas, attack/use, hotbar selection, UI/key actions, and other recorded controls. The learned camera deltas are applied as a confidence-scaled gaze bias during movement without an explicit entity target, or during pauses; per-tick changes are capped to keep head motion smooth, while precise target tracking remains with the planner. The action-conditioned dynamics head receives the recurrent representation concatenated with the demonstrated or selected action and predicts the next observation vector. The recurrent reservoir is fixed during online learning; action and dynamics readouts use recursive least squares with a forgetting factor. This avoids changing recurrent matrices with an approximate gradient that is not backpropagation through time, and avoids cloning the full input/state vectors every tick. The model learns from human demonstrations and also updates its next-state predictor from its own consecutive observations.

The recurrent matrices, readout weights, covariance matrices, counters, and hidden states are persisted with the agent's saved brain. Legacy imitation weights remain loadable as a compatibility fallback. A temporal policy is used when it has enough valid gameplay demonstrations and consecutive transitions.

## Decision and execution

The symbolic planner still provides candidate goals, attention, memory, emergency handling and validation. SurvivalTaskController is an active grounded skill executor: it uses demonstrated drop/tool/recipe links and observed construction layouts for useful pickup, mining, crafting, station placement and building. It only takes control when a concrete task is available and yields to emergency escape. Learned attack/use actions are context-gated, and an active survival task retains authority over its required hotbar tool. Learned motor commands are applied through PlayerMotor; attacks and item/block interactions use vanilla player/game-mode methods and normal reach, collision and item rules.

The older fixed-weight NeuralPolicy still contributes goal/motivation bias. SurvivalTaskController is the grounded skill executor: it composes demonstrated resource/drop links, learned tool preferences, recipe knowledge, and observed construction layouts into validated mining, crafting, station-placement, and building tasks. The learned policy may provide motor preferences, but it cannot issue ungrounded mining or item-use commands. MOTUS is therefore a hybrid cognitive system, not a language model or a claim of machine consciousness. The learned temporal policy is a predictive action model whose behaviour must be evaluated in actual gameplay.

## Observability and validation

Diagnostics include perception, cognition, legacy neural traces and temporal-policy sample counts/losses. CI verifies Java compilation and unit tests on Windows; it does not prove human-like behaviour. Real acceptance still requires tests in unseen worlds, held-out movement sequences, survival tasks and social interactions.
