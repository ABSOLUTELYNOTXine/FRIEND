# Implementation roadmap

The roadmap describes one integrated autonomous player, not disconnected demo modules.

## M0 — Player presence

- Forge 1.20.1 / Java 17.
- Stable agent UUID and player profile.
- ServerPlayer registration in the player list.
- Classic Steve appearance.
- No summonable custom entity.
- Safe spawn and real survival physics.

Status: implemented in code; TAB, name targeting and real-client lifecycle still need manual validation.

## M1 — Embodied cognitive controller

- Bounded entity and local block-ray perception.
- Entity, world, episodic and relationship memory.
- Self-model, homeostatic motivation and bounded working workspace.
- Basal-ganglia-style action selection and reward learning.
- Separate head gaze and body movement heading.
- Context-dependent reaction timing and smooth motor output.

Status: implemented as an initial integrated architecture; in-game behaviour still requires validation.

## M2 — Reliable navigation

- Local collision-aware waypoint search.
- Better terrain sensing.
- Jump, swim, fall avoidance, stairs, doors and doorway handling.
- Replanning from movement outcomes.
- Longer route memory without omniscient world access.

Status: partial. Local steering and obstacle handling exist; full pathfinding does not.

## M3 — Autonomous player skills

- Runtime inventory and registry/recipe knowledge.
- Useful item pickup and recipe-derived resource needs.
- Tool selection based on vanilla harvest rules.
- Mining with actual Minecraft block destruction/loot rules.
- Recipe-backed crafting and workstation placement.
- Equipment, food, lighting, shelter and real container logistics.

Status: partial. Grounded executors exist for a subset of progression actions. Menu-driven crafting/containers, robust equipment/food policy and autonomous shelter construction remain incomplete.

## M4 — Social and language

- Player chat perception with directed conversation.
- A separately configured language provider for open-ended answers.
- Asynchronous requests, timeouts and structured intents validated by the server.
- No default spam or constant chat.

Status: not implemented.

## M5 — Autonomous learning

- Start with bounded reaction and motor priors; do not require owner demonstrations.
- Learn predicted physical outcomes from FRIEND's actual motor output and next observation.
- Learn action values from FRIEND's own reward/outcome transitions.
- Store episodic successes, failures and uncertainty.
- Evaluate learning curves in unseen worlds and preserve model state across saves/restarts.

Status: initial self-observation and actor-critic loops are implemented. Long-run learning quality has not yet been validated in gameplay.

## M6 — Lifecycle and survival

- Death and delayed body restoration.
- Dimension migration and duplicate-body reconciliation.
- Persistent inventory and long-term memory.
- More robust food, health, shelter and survival policy.

Status: partial; lifecycle support exists but needs repeated in-game verification.

## Build discipline

- Keep Windows Server 2022 GitHub Actions.
- Use Java 17 and Forge 1.20.1.
- A successful build only verifies compile/tests, not in-game behaviour.
- Every milestone needs a reproducible in-game test in fresh and previously used worlds.
