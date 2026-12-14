# FRIEND

**Working title:** Silent Player  
**Platform:** Minecraft 1.20.1 / Forge 47.4.28 / Java 17  
**Status:** Initial project scaffold

FRIEND is a Minecraft mod project for one autonomous, human-controlled-in-spirit player presence. The first visible body is the ordinary classic Steve model with a normal player-style name. It is not a creature, pet, custom humanoid species, or chat companion.

The defining requirement is not unusual animation. It is ordinary player behaviour performed convincingly: natural camera movement, head/body orientation, movement, stopping, aiming, interactions, and human-scale delays before actions.

## Non-negotiable direction

- One logical agent per world.
- Spawn once near the first real player, approximately 30 blocks away, at a safe position.
- Ordinary Steve appearance and an ordinary player-style name.
- No spawn egg or public summon as the product identity.
- No chat or voice output by default.
- The agent must not react instantaneously to every stimulus.
- Reaction delay, attention, movement preparation, motor execution, and animation are separate concerns.
- Human-like motion is the core technology, not cosmetic random movement.
- No teleporting to destinations, no wall knowledge, no perfect rail movement, and no creative-flight shortcuts.
- The local body and safety systems must continue operating if an optional AI provider is unavailable.

## Repository map

- [Architecture](docs/ARCHITECTURE.md)
- [Human motor specification](docs/HUMAN_MOTOR.md)
- [Reaction and timing model](docs/REACTION_MODEL.md)
- [Implementation roadmap](docs/ROADMAP.md)
- [Test plan](docs/TEST_PLAN.md)
- [Decision log](docs/DECISIONS.md)

## Current implementation

The repository starts from an empty project. The first implementation milestone is a Forge project scaffold with a registered Steve-like entity, safe first-join spawn, world-level identity record, player model renderer, and a testable motion-control core.

Features described in the documents are design requirements unless explicitly marked as implemented. A successful build is not proof of in-game behavioural quality.

## Build

Requires JDK 17 and Gradle 8.1.1. Import the repository as a Gradle project in IntelliJ IDEA, or run:

```powershell
gradle --no-daemon build
```

The GitHub Actions workflow builds on Windows Server 2022 with Java 17.
