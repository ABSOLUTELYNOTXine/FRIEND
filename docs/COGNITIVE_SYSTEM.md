# Cognitive System

## Design target

FRIEND should not behave as a mob with a destination. The internal system is deliberately layered so that perception, attention, memory, motivation, planning, action, and motor control are separate systems with explicit contracts.

The agent is not given a script such as "walk to the player every tick". It maintains a current interpretation of the situation, chooses one relevant goal, constructs a short plan, executes that plan through control inputs, and checks whether the world responded as expected.

## Processing cycle

A server tick feeds an observation frame into the cognitive loop. The motor still runs at 20 Hz, but high-level planning can be expanded to slower scheduled updates later.

1. **Perception** creates a bounded observation of the agent's body, visible entities, and environment.
2. **World memory** compares the new frame with past observations. It records first encounters, last known positions, repeated observations, and notable movement.
3. **Attention** ranks visible candidates. Nearby threats, players, novelty, distance, and focus inertia compete for limited attention.
4. **Motivation** maintains slowly changing drives. Safety responds to health and visible threats; social need changes with nearby players; curiosity rises after discovery; fatigue responds to movement and rest.
5. **Executive goal selection** compares candidate goals and assigns priority. A safety goal preempts ordinary activity.
6. **Planning** expands a goal into ordered steps. A plan can include movement, looking, and waiting.
7. **Action execution** converts the current step into movement and gaze intentions.
8. **Outcome monitoring** checks whether movement makes measurable progress. A stalled plan is abandoned and remembered rather than repeated forever.
9. **Human motor** turns the chosen gaze into bounded angular movement and turns movement intentions into ordinary entity travel.

## Perception and uncertainty

The initial sensor adapter records entities inside a 24-block observation volume only when direct line of sight exists. It also applies a directional field of view: targets in the forward region are treated as direct observations, targets near the edge are peripheral with reduced salience, and entities behind the agent are not silently added to visual awareness. The angular boundaries are engineering approximations, not claims of exact biological vision. It records entity type, display name, category, position, velocity, approximate distance, and observation tick.

The agent's own state includes health, position, yaw, pitch, whether it is grounded, whether it is in water, and its dimension.

Unseen entities are absent from the current observation frame. Previously seen entities may remain in memory with an aging confidence value, but remembered data is never treated as current visibility. A remembered position is a clue, not a live coordinate feed.

The first adapter does not yet include sound, block-state inspection, light-level sensing, or a ray-based visual field. Those sensors must be added as separate sources with timestamps and confidence, not by allowing the planner to query arbitrary world state.

## Local world model

The perception adapter samples a small set of rays from the eye position in the current gaze direction and nearby peripheral directions. It records only the first collidable block hit on each ray. The resulting block observations are stored separately from entity memory, keyed by packed block position.

World memory tracks block identity, first-seen tick, last-seen tick, and observation count. It is bounded to 512 entries and old entries lose confidence and are eventually pruned. The data is persisted with the entity. This is a sparse visual sample, not a full map: it cannot claim knowledge of unobserved space behind a wall or beyond the ray range.

The current path planner still does not consume this map to route around obstacles. The map is a sensory and memory foundation, not finished navigation.

## Memory

The MemorySystem currently has two layers:

- Entity memory: identity, type, name, kind, first-seen tick, last-seen tick, last known position, and observation count.
- Block memory: directly observed block identity, packed position, first-seen tick, last-seen tick, and observation count.
- Episodic memory: a bounded queue of discoveries, notable movement, and failed/stalled movement plans.

Entity confidence decays with time since last direct observation. Old memories are pruned after 24,000 ticks. Episodic memory is bounded so the world does not accumulate unbounded history.

Entity, episode, relationship, motivation, attention, working-memory, and current-goal state are now serialized into the entity's NBT. The active plan is reconstructed from the saved goal when the entity is loaded, so its current step restarts rather than resuming at the exact sub-step. This survives ordinary chunk/entity saves, but it is not yet a separate world-level personality archive for recovery after body death or replacement.

## Relationships

Player relationships are tracked by UUID rather than username, so a name change does not create a new person. The current record stores the last known name, first meeting tick, last observation tick, number of distinct encounters, familiarity, trust, and avoidance. Familiarity grows slowly from repeated direct observations and is weighted by proximity. Merely being nearby does not automatically increase trust. Trust and avoidance are explicit values intended to be changed by future validated social events, not guessed from a player's position.

Relationship records are bounded and persisted with the agent. The current system does not yet infer friendliness, hostility, consent, or intent from chat or movement alone.

## Attention

Attention is a competition, not a fixed target lock. Hostile entities receive a high base score, with a stronger urgency bonus at close range. Players are meaningful social targets. Newly seen entities receive a novelty bonus. Distance contributes to salience, while a small inertia bonus prevents the head from snapping between equally interesting objects.

The selected focus can change when another object becomes meaningfully more important. This avoids arbitrary per-tick gaze switching.

When no object or goal occupies attention, the ambient gaze system schedules occasional small glances. Each glance has a long dwell interval and is passed through the same bounded motor controller. It does not add per-tick random jitter.

## Motivation

Motivation values are slow variables in the range 0 to 1:

- Safety: rises with low health and close visible hostiles.
- Social: slowly rises when no player is nearby and falls around a visible player.
- Curiosity: rises after new observations and slowly decays.
- Fatigue: rises while the entity is moving and falls while still.
- Competence: a placeholder drive for future learning and task mastery.

Minecraft's current custom mob body does not have a player hunger or stamina model. The system does not fabricate hunger values. Food, shelter, equipment, and rest decisions require the relevant inventory and survival sensors first.

## Goals and priorities

The first goal catalogue is intentionally small:

| Goal | Meaning | Priority |
|---|---|---:|
| ESCAPE | Create distance from a nearby hostile or serious safety condition | 100 |
| APPROACH_PLAYER | Move toward a visible player and stop at a conversational distance | 46 |
| SOCIALIZE | Face a nearby player and remain quietly present | 38 |
| OBSERVE | Look at a newly discovered non-hostile entity | 29 |
| EXPLORE | Visit a nearby point when curiosity is high and stronger goals are absent | 12 |
| IDLE | Wait when nothing warrants movement | 1 |

The list is not a hard-coded personality. It is the first usable policy vocabulary. Future goals will include obtaining resources, building, eating, defending, helping, trading, exploring structures, and returning to a known safe location.

## Planning and execution

Goals are decomposed into short sequences of plan steps. The current step types are MOVE_TO, LOOK_AT_ENTITY, and WAIT.

Movement targets are intentions. The executor produces forward input and a gaze target. It does not call setPos, set velocity toward the goal, or teleport the entity.

The present movement planner is deliberately incomplete: it does not calculate a full path around walls, cliffs, lava, or water. The progress monitor detects sustained lack of progress and abandons a stalled plan. A real navigation layer must later provide collision-aware waypoints while retaining player-like motor execution.

## Reaction timing and interruption

Ordinary goal changes pass through a seeded reaction scheduler. The same pending event does not restart its timer every tick. Higher-priority events can preempt lower-priority decisions. The ESCAPE goal activates immediately.

This creates a separation between detecting a situation, attending to it, deciding to act, and physically moving. The delay values remain provisional and require calibration against real player traces.

## No omniscience rule

Every future sensor must answer:

- What did the agent directly observe?
- When did it observe it?
- Was the observation occluded or uncertain?
- Is the information current, remembered, or inferred?
- What confidence should the memory have now?

The planner must never read hidden inventory, unseen block contents, or remote entities merely because the server can access them.

## Next expansions

1. Sound events with distance, direction, category, and uncertainty.
2. Block and terrain observations with visible/remembered/unknown states.
3. Persistent memory with event consolidation and relationship history.
4. Route planning with collision-aware waypoints and local obstacle recovery.
5. Inventory, survival, crafting, and world-editing action controllers.
6. Multi-step task planning with prerequisites, expected outcomes, and recovery branches.
7. Learning from repeated success and failure without destabilising the human motor.
