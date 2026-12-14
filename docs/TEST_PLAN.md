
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


## Field observation — 2026-12-14, Build 58

Player-reported in-game result:

- FRIEND autonomously broke several trees; multiple log blocks were left nearby.
- It independently dug a roughly 2×1-block vertical entrance downward, reached an underground area, and was actively excavating a larger horizontal/irregular chamber from inside it. The first screenshot shows the agent standing inside the cavity it had excavated; the visible damaged block and dropped block items are consistent with active mining.
- On the surface it had also cut some tree trunks but left parts of the trees standing, and it made a separate small ground hole. The tree work was incomplete rather than full-tree felling.
- The observed result is sustained autonomous excavation, not merely movement through a pre-existing cave. The agent appears to chain nearby block-breaking actions into a larger excavation without a user-specified mining plan.
- The player reports that stone was mined by hand and cobblestone dropped. This remains consistent with the forced-drop defect documented below.

### Confirmed implementation issue: forced block drops

The current mining completion path calls `ServerLevel.destroyBlock(target, true, actor)`. The `true` argument forces block drops rather than asking whether the held tool is allowed to harvest that block. This can make stone yield cobblestone even when FRIEND is mining bare-handed or with an unsuitable tool.

Required fix:
- Do not force drops.
- Determine harvest eligibility from the actual held item and block state using vanilla harvest rules.
- Let vanilla loot/harvest logic decide whether a drop should exist.
- Track block destruction separately from successful drops and subsequent pickup.
- Add regression coverage: bare-hand stone breaking may damage/break the block according to vanilla rules, but must not produce cobblestone; a correct pickaxe must produce the expected drop.

### Target-selection issue: uncontrolled downward digging

The current mining controller searches nearby blocks by block types previously demonstrated by the human player. It ranks nearby matching blocks mostly by distance and can repeatedly select exposed terrain below or around the agent. It has no resource objective, depth budget, support/roof awareness, or safe mining policy.

Required fix:
- Avoid selecting the block directly beneath the agent or a block whose removal can leave it falling into a shaft.
- Do not begin downward digging without an explicit mining objective and a safe staircase/shaft plan.
- Prefer exposed resource clusters and demonstrated resource targets over arbitrary terrain of a familiar block type.
- Add a bounded depth and hole/shaft policy; stop and re-evaluate when the route becomes unsafe.
- Record the chosen target, block ID, selected hotbar slot, held item ID, harvest eligibility, break result, drop result, and pickup result.

### Follow-up validation

1. Observe FRIEND near trees and confirm only logs it actually targets are broken.
2. Observe it near stone with an empty hand and check that no cobblestone is generated.
3. Give it a suitable pickaxe and verify a normal stone drop.
4. Check whether it continues enlarging the same 2×1 entrance into an unplanned cavity, and whether it can stop, leave and return safely.
5. Check whether it completes tree felling or repeatedly leaves upper logs behind.
5. Verify that `npcMine` distinguishes successful block breaking from successful item drops and pickups.


## Inventory and survival progression validation

- Confirm the native 41-slot Player inventory preserves hotbar, main inventory, armor and offhand.
- Confirm the default player inventory menu exposes the standard 2×2 crafting grid and result slot.
- Craft a 2×2 recipe through its actual result slot and verify ingredient consumption and output insertion.
- Verify 3×3 recipes require a crafting table.
- Verify armor and offhand items occupy their correct slots.
- Verify hunger and saturation are monitored and the agent eats available food at a sensible threshold.
- Give the agent wood but no stone: it should derive the missing prerequisite chain and craft a wooden pickaxe before seeking stone.
- Remove the pickaxe after the wooden-tool stage: it must not obtain cobblestone from stone with an empty hand.
- Place stone below and around the agent: it must not mine directly beneath itself or create exploratory shafts.
- Record active goal, missing resources, target block, selected tool, break result, loot result and inventory delta for every autonomous task.


## Sprint and combat regression tests

- Explicit sprint from the planner must not be cancelled solely because recurrent movementDrive is low.
- Sprint must still be false without forward input.
- PVE hostile mobs should create a combat/defense decision, not an endless unqualified retreat.
- Passive animals must not be attacked outside an explicit food/resource goal.
- PVP players remain neutral by default; merely approaching or looking must not initiate combat.
- A confirmed attacker may trigger defensive PVP only when the world/server permits it.
- Combat success is measured by accepted damage, not by swing animation.
- Repeated attacks during vanilla invulnerability frames must not be counted as successful hits.
