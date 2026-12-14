# FRIEND

FRIEND is a Forge 1.20.1 / Java 17 project for a single ordinary Minecraft player presence. The initial presentation is the classic Steve model, default Steve skin, and a normal player-style name.

The goal is not to create a creature or a theatrical NPC. It is to build a deeply layered autonomous player whose decisions are expressed through ordinary player-like control, timing, movement, and interaction.

## Current system

The project now contains the first integrated cognitive loop:

1. Server-side perception of visible entities and the agent's own condition.
2. Entity memory with first-seen, last-seen, movement episodes, and confidence decay.
3. Attention selection with threat weighting, novelty weighting, and focus inertia.
4. Motivation values for safety, social contact, curiosity, fatigue, and competence.
5. Goal selection with emergency preemption and priority handling.
6. A small hierarchical planner that breaks goals into timed steps.
7. A plan executor that outputs control intentions, not teleport destinations.
8. A progress monitor that abandons a movement plan when it is stuck.
9. A human motor that turns gaze targets into bounded head, body, and pitch motion.
10. Seeded reaction delays between ordinary decisions.
11. UUID-based player relationships with slow familiarity and distinct encounter tracking.
12. NBT persistence for memories, motivations, relationship records, attention, working memory, and the current goal.
13. A directional visual field with weaker peripheral observations and no automatic vision behind the agent.
14. Occasional ambient gaze shifts during quiet periods, with long dwell times and bounded movement.
15. Visible-block ray sensing and a bounded, time-decaying local world memory.

The first integrated behaviours are cautious distance-making around nearby hostiles, approaching a visible player, quiet social presence, observing a newly noticed passive entity, and occasional exploration when no stronger goal exists.

## Important boundaries

This is an evolving prototype, not a finished or human-indistinguishable player. The entity is still a custom mob rendered with the vanilla player model, not a true ServerPlayer. Inventory, mining, placing, crafting, eating, combat, sound perception, full route navigation, chunk lifecycle, and persistent episodic memory are not complete.

The sensory layer currently records visible entities only. It does not know what is behind walls and does not infer hidden inventories or unseen terrain. Movement uses ordinary Minecraft entity physics, but the current planner has no full obstacle-aware route solver yet.

## Build

Requires JDK 17 and Gradle 8.1.1.

```powershell
gradle --no-daemon build
```

GitHub Actions uses Windows Server 2022, Temurin 17, and Gradle 8.1.1.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Cognitive system](docs/COGNITIVE_SYSTEM.md)
- [Human motor](docs/HUMAN_MOTOR.md)
- [Reaction model](docs/REACTION_MODEL.md)
- [Roadmap](docs/ROADMAP.md)
- [Test plan](docs/TEST_PLAN.md)
- [Decisions](docs/DECISIONS.md)
