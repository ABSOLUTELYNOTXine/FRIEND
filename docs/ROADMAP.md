# Implementation Roadmap

The roadmap is organised around one integrated product. Milestones are internal validation gates, not separate reduced public products.

## M0 — Presence shell

- Forge 1.20.1 / Java 17 build.
- Register one custom entity and render classic Steve.
- Persist one logical world identity.
- Spawn once near the first player.
- Establish a player-like movement motor.

Status: scaffold exists. Initial compile errors were found in the first CI run and are being corrected.

## M1 — Integrated cognitive loop

- Bounded server-side perception of visible entities.
- Entity memory, discovery episodes, and confidence decay.
- Attention scoring with threat, novelty, distance, and focus inertia.
- Slow motivations for safety, social presence, curiosity, fatigue, and competence.
- Goal catalogue and priority preemption.
- Multi-step plans for escape, approaching players, observing, social presence, exploration, and idle.
- Ordinary movement and gaze input from the plan executor.
- Stalled-plan detection and reaction delays.

Status: first integrated implementation committed for CI verification. Behavioural validation in a real world remains required.

## M2 — Sensory and world model expansion

- Sound event catalogue with direction, distance, and uncertainty.
- Block, terrain, light, weather, and visibility observations.
- UNKNOWN / VISIBLE / REMEMBERED / INFERRED world knowledge.
- Persistent memory and event consolidation.
- Relationship history and recognition.

## M3 — Complete player actions

- Hotbar and inventory state.
- Item use, eating, dropping, and pickup.
- Block breaking and placing.
- Containers, crafting, and equipment.
- Server-side action validation and feedback.
- Failure recovery and resource accounting.

## M4 — Navigation and task planning

- Collision-aware local navigation.
- Waypoint generation from observed terrain.
- Jump, swim, climb, bridge, and obstacle recovery policies.
- Hierarchical tasks with prerequisites, deadlines, and interruption points.
- Expected outcomes and plan repair.
- Long-term exploration and return-to-safety behaviour.

## M5 — Social and independent behaviour

- Relationship states and persistent recognition.
- Context-sensitive body language and ordinary player actions.
- Shared tasks, helping, trading, and cooperation.
- Independent work and changing priorities.
- No default chat or voice theatrics.

## M6 — Lifecycle and model integration

- Death and delayed body restoration.
- Dimension changes and duplicate-body reconciliation.
- Persistent memories and inventory.
- Local AI provider and optional remote provider.
- Structured intents only, timeouts, stale-result rejection, and local fallback.
- No blocking model requests on the server thread.

## Build discipline

- Keep Windows Server 2022 GitHub Actions.
- Use Java 17 and Forge 1.20.1.
- Do not create intermediate builds without a concrete reason.
- Every milestone needs a reproducible in-game test.
- Do not call a system complete because it compiles.
