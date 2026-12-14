
# Implementation Roadmap

The roadmap describes one integrated autonomous player, not a set of disconnected demo modules.

## M0 — Player presence

- Forge 1.20.1 / Java 17.
- Stable agent UUID and player profile.
- ServerPlayer registration in the player list.
- Classic Steve appearance.
- No summonable custom entity.
- First safe spawn near the first human player.

Status: implemented in code; TAB, name targeting, and real-client lifecycle still need manual validation.

## M1 — Recurrent cognitive controller

- Bounded entity and local block-ray perception.
- Entity, world, episodic and relationship memory.
- Attention and slow motivation state.
- Fixed-size recurrent neural policy with persistent hidden state.
- Goal preemption, reaction scheduling and short plans.
- Separate head gaze and body movement heading.
- Smoothed forward/strafe input and ordinary player physics.

Status: first recurrent controller committed for compilation, tests and in-game iteration. The weights are initial hand-authored priors, not trained.

## M2 — Real navigation

- Local collision-aware waypoint search.
- Better obstacle and terrain sensing.
- Jump, swim, fall avoidance and doorway handling.
- Replanning from movement outcomes instead of repeatedly pressing forward.
- Longer route memory without omniscient world access.

## M3 — Complete player actions

- Inventory and hotbar state.
- Item pickup, use, eating and dropping.
- Block breaking and placing.
- Containers, crafting and equipment.
- Interaction feedback, resource accounting and action recovery.
- Harvest correctness: never force block drops; follow vanilla tool/harvest requirements.
- Intentional mining targets and safe routes; no uncontrolled digging beneath the agent.
- Track block-break success, valid loot generation, and item pickup as separate outcomes.

## M4 — Social and language

- Player chat perception with directed conversation.
- A separately configured language model provider for open-ended answers.
- Asynchronous requests, timeouts, local fallback and prompt/context limits.
- Structured action proposals validated by the server before execution.
- No default roleplay, spam, or constant chat.

## M5 — Learning from behaviour

- Capture controlled human movement traces.
- Train recurrent policy weights offline.
- Evaluate on held-out routes, turning, obstacle handling and social tasks.
- Compare motor statistics and task success, not subjective claims alone.
- Version model weights and provide deterministic fallbacks.

## M6 — Lifecycle and survival

- Death and delayed body restoration.
- Dimension migration and duplicate-body reconciliation.
- Persistent inventory and long-term memory.
- Better survival decisions, health/food awareness and safe shelter.

## Build discipline

- Keep Windows Server 2022 GitHub Actions.
- Use Java 17 and Forge 1.20.1.
- A successful build only verifies compile/tests, not in-game behaviour.
- Each milestone needs a reproducible in-game test.


## M3 — Complete player actions and survival inventory

Keep and use the native ServerPlayer inventory. Do not create a parallel fake inventory.

- Preserve and reason about all 41 vanilla inventory slots: main inventory, hotbar, armor and offhand.
- Use the standard 2×2 player crafting grid and result slot for recipes that fit it.
- Use a crafting table and its 3×3 grid only when a recipe requires it.
- Resolve recipes through Minecraft's RecipeManager and verify results before consuming resources.
- Equip armor according to protection, durability and slot value; use offhand for a shield or utility item when appropriate.
- Read food level and saturation; find, select and eat safe food at sensible thresholds.
- Keep slot moves, crafting, equipment and item use inside vanilla container rules.

## M3.5 — Goal-driven survival progression

Progression is a dependency-driven planner, not a fixed script and not a list of blocks that the player once broke.

- Maintain a persistent inventory/resource ledger and current progression stage.
- Derive goals from actual needs: basic tools, crafting table, stone tools, furnace, fuel, food, shelter, lighting, armor and later materials.
- Plan backwards from a chosen goal to its recipe, missing ingredients and safe resource targets.
- Gather only what the active goal requires, then verify that the expected items entered inventory.
- Choose tools by block and harvest requirements; never force drops.
- Do not mine the block below the agent or create vertical shafts as a side effect. Downward mining stays disabled until a deliberate safe mine-route task exists.
- Prioritize food and safety when hunger, health, time or threats demand it.
- Persist active goal, progression stage and recovery state across saves and respawns.

## M3.6 — Verified outcomes

Track block destruction, valid loot generation, item pickup, crafting result, armor equip and eating as separate outcomes. Low-level imitation learns player input; a symbolic task planner handles long-term survival dependencies and safety.


## M4 — PVE/PVP combat

- Implement a dedicated combat state and executor; current hostile behavior only escapes.
- PVE: classify active threats, evaluate equipment/health/escape route, equip weapons, attack using vanilla cooldown/reach and block with an available shield.
- PVP: neutral by default; defensive response only after confirmed hostile damage and when world PVP is enabled; sparring requires an explicitly approved target.
- Keep combat outcomes separate: attempt, accepted hit, damage, kill and durability loss.
- Integrate combat priority with escape, hunger, gathering and social behavior.
