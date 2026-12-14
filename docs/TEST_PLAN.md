# Test Plan

## Build and packaging

- Gradle resolves Forge 1.20.1 / 47.4.28 on Java 17.
- Main source compiles.
- Unit tests pass.
- Packaged jar contains mods.toml, language resources, and registered classes.
- Dedicated server starts without loading client-only classes.

## Spawn and identity

1. Create a new world and join.
2. Verify exactly one agent appears at a safe position roughly 30 blocks away.
3. Leave and rejoin.
4. Verify no second agent appears.
5. Join with a second player while the first agent exists.
6. Verify no second logical agent is created.
7. Save, stop, and reload the world.
8. Verify the world identity record persists.

Current limitation: death recovery and missing-body reconciliation are not implemented in the scaffold. The persistent initialized flag prevents accidental duplicate spawns but does not yet restore a dead body.

## Appearance

- Verify classic Steve proportions.
- Verify the default Steve skin, not a random creature texture.
- Verify shadow and scale.
- Verify ordinary name rendering rules.
- Verify the entity does not appear as an egg-spawned pet.

## Motor unit tests

- Shortest-angle turn across -180/180.
- Maximum angular speed remains bounded.
- Angular acceleration remains bounded.
- Motion brakes before target and settles without oscillation.
- Pitch does not wrap through the vertical axis.
- Reaction sampler is bounded, seeded, and responds to attention/workload.

## Motor in-game tests

- Rotate view by a small amount, medium amount, and near 180 degrees.
- Turn view while holding forward.
- Walk while looking sideways.
- Walk backward while looking forward.
- Strafe without forcing the view to rotate.
- Stop at an obstacle and ensure the walk animation does not imply movement.
- Release forward and verify normal game friction settles movement.
- Press jump once and verify it is not repeated every server tick.
- Hold sneak/sprint and verify the expected movement mode.

## Human timing tests

Record real input traces and compare:
- time from visible cue to first look input;
- time from sound cue to first look input;
- time from decision to movement initiation;
- time and shape of mouse movement;
- correction latency during an ongoing movement;
- time from key release to physical stop.

Do not optimise for a single mean. Compare distributions and context groups.

## Perception and knowledge tests

- Invisible entities are not available to decision-making.
- Occluded blocks are not reported as seen.
- A lost target becomes remembered at its last known position, not tracked at its live position.
- Hearing direction contains uncertainty.
- A sound source is not identified unless the sensory evidence supports it.
- Unknown terrain is not exposed to the planner.

## Long-session tests

- Multiple save/reload cycles.
- Low server TPS.
- Chunk boundary crossings.
- Dimension transitions.
- Client disconnect/reconnect.
- Optional AI unavailable.
- Memory and sensor queue remain bounded.
- No persistent chunk ticket leaks.

## Visual evaluation

Use recordings of real players performing matched tasks. Review clips without a label indicating which one is the agent. The aim is to identify visible mechanical differences, not to claim perfect indistinguishability from one successful scene.
