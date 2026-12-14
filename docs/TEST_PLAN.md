
# Test Plan

## Automated cognitive tests

- Entity memory records discovery and ages confidence.
- Block memory survives NBT save/load and remains bounded.
- Relationship and recurrent policy state survive save/load.
- Attention prefers nearby threats over distant passive entities.
- A visible player who is not attending to FRIEND does not automatically trigger following.
- An engaged player can create an approach/social goal.
- Movement plans emit a locomotion heading independently from gaze.
- Waiting steps do not keep the head locked on a player.
- The motor eases into and out of forward/strafe input.
- A stalled plan is abandoned and recorded.

## Automated motor tests

- Angular wrap across -180/180 follows the shortest path.
- The motor accelerates and brakes instead of snapping.
- Body heading follows a movement target, not every gaze target.
- Forward and strafe inputs change gradually.
- Mouse deltas are one-shot inputs.
- Jump is edge-triggered.

## In-game validation

1. Create a new test world and join. Verify Steve appears once at a safe distance.
2. Verify Steve appears in TAB and that name-based player targeting works, e.g. `/tp <your-name> Steve`.
3. Verify `/summon friend:silent_player` is rejected because the old entity type is no longer registered.
4. Stand still without looking at Steve. He should not stare continuously or automatically chase.
5. Look toward Steve and check whether he notices the social cue without instantly snapping his whole body.
6. Walk past him and verify head gaze and body movement remain independent.
7. Walk in front of him with open ground ahead. Verify he can move rather than only rotate.
8. Put a single obstacle in his path. Check whether local steering helps; note that full route planning is not implemented.
9. Restart the world. Verify exactly one profile returns and observe whether its saved location/state is restored correctly.
10. Test in both single-player integrated server and a dedicated multiplayer server. Record crashes, tab-list behavior, and movement separately.

## Verification levels

Compilation proves only that the code is syntactically and structurally valid. Unit tests validate deterministic policy pieces. The final standard is repeated in-game observation across terrain, weather, time, and multiplayer situations.
