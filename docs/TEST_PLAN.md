# Test Plan

## Automated cognitive tests

- A first direct observation creates entity memory and a discovery episode.
- An entity not currently visible remains remembered with declining confidence.
- Player relationship records and the active goal survive entity NBT save/load.
- Directly observed blocks survive NBT save/load and retain their block identifiers.
- Block memory stays bounded and confidence decays with time since the last observation.
- Attention prefers a nearby hostile over a distant passive entity.
- Attention inertia prevents equal-salience targets from causing rapid focus oscillation.
- Direct observations outrank equally distant peripheral observations.
- Targets outside the directional visual field are not presented to the brain.
- Ambient gaze waits for a dwell interval and does not shift continuously.
- A nearby hostile creates an emergency ESCAPE goal.
- A visible player can create an APPROACH_PLAYER or SOCIALIZE goal.
- A plan executor emits movement input when the target is aligned.
- A brain with a visible player eventually activates an approach plan after its reaction delay.
- A stalled movement plan is abandoned and recorded.

## Automated motor tests

- Angular wrap across -180/180 follows the shortest path.
- The motor accelerates and brakes instead of snapping.
- Mouse deltas are one-shot inputs.
- Held movement buttons remain held until changed.
- Jump is edge-triggered.

## In-game validation

1. Spawn the agent in a flat, safe area and verify it looks and moves like an ordinary player model.
2. Stand nearby and check that it approaches without colliding into the player.
3. Move behind an obstruction and verify the agent loses direct perception rather than tracking through the wall.
4. Introduce a hostile at a safe test distance and verify it prioritises creating distance.
5. Introduce a passive entity and verify that attention is stable rather than jittering.
6. Observe the agent for several minutes. It should not twitch, rotate randomly, or switch goals every tick.
7. Place an obstacle in its movement direction. The current prototype should eventually abandon the stalled plan; full obstacle recovery is a later milestone.
8. Restart the world and document the current memory-reset limitation.

## Verification levels

Compilation proves only that the code is syntactically and structurally valid. Unit tests validate deterministic policy pieces. The final standard is repeated in-game observation across terrain, weather, time, and multiplayer situations.
