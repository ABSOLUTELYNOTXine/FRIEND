# FRIEND

FRIEND is an autonomous, player-shaped Minecraft agent for Forge 1.20.1 / Java 17. It uses a real server-side ServerPlayer body. The goal is an agent that perceives a bounded part of the world, maintains an internal state, remembers outcomes, chooses its own objectives and learns from the consequences of its own actions.

## Starts with knowledge

FRIEND does not need the owner to demonstrate how to play.

- At runtime, MinecraftKnowledgeBase indexes the active installation's item, block, entity, biome and structure registries, including registered mod content.
- It reads the loaded RecipeManager and builds a bidirectional recipe/dependency graph from the actual datapacks.
- MinecraftCompletionPlanner supplies starting survival priorities: workstation, basic tools, stone tools, furnace, food, lighting, defense, equipment and later progression capabilities.
- The reaction scheduler starts with bounded human-timing priors for visual acquisition, movement correction, complex decisions and urgent orientation. Attention and cognitive load affect the sampled delay.
- PlayerMotor starts with separate camera, body and movement control plus gradual acceleration and braking.

See [Starting knowledge and human timing](docs/STARTING_KNOWLEDGE.md).

## Autonomous learning

No player-input recorder, demonstration packet, demonstration-event archive, imitation-training model or external human-policy file is part of the active runtime.

Learning begins with the agent's own actions:

- BasalGangliaSystem updates an actor-critic from the agent's own goal/outcome transitions.
- CerebellarForwardModel receives the motor output after PlayerMotor smoothing, predicts the next physical outcome and learns from the difference between prediction and observation.
- EpisodicMemory groups actions and outcomes so later decisions can be biased by previously successful or failed experiences.
- CognitiveWorkspace lets current needs, threats, novelty, memories, intentions and prediction errors compete for limited attention.

Model state is saved with the agent. This is an engineering cognitive architecture inspired by biological organization, not a claim of proven subjective consciousness.

## Minecraft body and perception

- The body is a ServerPlayer registered through the server player list, not a summonable custom mob.
- The embedded serverbound connection is ticked explicitly by the server.
- Survival mode, gravity, collision, fall damage and ordinary player interaction rules remain enabled.
- The perception system uses self-state, nearby visible entities, inventory context and a bounded 63-ray local view. It is not an omniscient world map.
- Autonomous chunk retention is bounded to a 3×3 area around the agent.

## Current limits

A registry and recipe database is not the same as understanding every mod's mechanics. The planner has initial survival goals and several grounded executors, but full navigation, safe mining routes, real container-menu operation, autonomous shelter construction, complete combat, Nether/End progression and open-ended conversation are not complete. A successful build does not prove human-like behaviour. Those claims require in-game tests in unfamiliar worlds.

## Build

Requires JDK 17 and Gradle 8.1.1.

\`\`\`powershell
gradle --no-daemon build
\`\`\`

GitHub Actions uses Windows Server 2022, Temurin 17 and Gradle 8.1.1.

## Documentation

- [Brain-inspired architecture](docs/BRAIN_ARCHITECTURE.md)
- [Runtime architecture](docs/ARCHITECTURE.md)
- [Starting knowledge and human timing](docs/STARTING_KNOWLEDGE.md)
- [Autonomous learning and motor prediction](docs/NEURAL_POLICY.md)
- [Human motor and timing](docs/HUMAN_MOTOR.md)
- [Reaction model](docs/REACTION_MODEL.md)
- [Diagnostics](docs/DIAGNOSTICS.md)
- [Roadmap](docs/ROADMAP.md)
- [Test plan](docs/TEST_PLAN.md)
