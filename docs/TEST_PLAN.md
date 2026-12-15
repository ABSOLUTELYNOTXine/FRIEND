# Test plan

## Automated cognitive tests

- Entity and world memory records discoveries and decays confidence.
- Memory and recurrent policy state survive NBT save/load.
- Attention prioritises visible threats and novel events.
- A visible player who is not engaging FRIEND does not automatically trigger following.
- Gaze and locomotion remain independent.
- Movement plans emit smooth forward/strafe input.
- Stalled plans are abandoned and recorded.
- Cognitive workspace broadcasts only a bounded number of salient contents.
- BasalGangliaSystem updates from the agent's own action/outcome transition.
- CerebellarForwardModel updates from the agent's own motor consequence.
- Legacy human-demonstration skill memory is ignored during migration.
- Reaction delay priors stay within their configured bounds.

## Starting-knowledge tests

- Registry indexing reads currently registered items, blocks, entity types, biomes and structures.
- Recipe indexing preserves output, recipe type, shaped dimensions and ingredient alternatives.
- Dependency planning works backwards through intermediate recipes.
- Existing inventory reduces the raw material requirements.
- Capability priorities react to current inventory and workstation availability.
- Item pickup purpose derives from current progression needs and hunger rather than recorded player pickups.

## In-game autonomous validation

1. Create a fresh world and spawn FRIEND without recording or demonstrating player actions.
2. Verify that its brain begins with nonzero runtime registry/recipe facts and configured reaction timing.
3. Leave the agent alone. Verify it can inspect its body state, local environment and inventory.
4. Observe whether it finds a useful resource based on a current capability goal.
5. Check that mining selects an appropriate tool and that vanilla decides whether loot is produced.
6. Verify that drops enter the real inventory before the active objective is marked complete.
7. Verify crafting-table/furnace placement and recipe progression.
8. Test food, equipment, shelter and lighting decisions separately.
9. Test new terrain, obstacles, caves, water, stairs and cliffs. Record failures rather than interpreting movement attempts as navigation success.
10. Restart the world. Confirm that learned autonomous model state persists and no owner demonstration archive is created.
11. Repeat in a second fresh world with different seed, biome and available modded recipes.

## Motor and human-timing validation

- Head yaw, pitch and body yaw remain separately controlled.
- Movement accelerates and brakes rather than snapping.
- The reaction scheduler samples once per accepted event, not every tick.
- Attention and cognitive load change delays in the expected direction.
- Urgent cues can pre-empt ordinary actions without bypassing motor physics.
- The cerebellar model records actual smoothed motor output and the next observed physical outcome.
- Prediction error is measured on held-out movement situations, not only the transitions used to update the model.

## Verification levels

Compilation verifies structure and type correctness. Unit tests validate deterministic policy pieces. Neither proves human-like behaviour. Acceptance requires repeated in-game tests across fresh worlds, terrain, weather, survival states and long-duration autonomous play.
