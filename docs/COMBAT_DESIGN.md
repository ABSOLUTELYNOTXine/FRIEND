# PVE and PVP behavior design

The current FRIEND build does not contain a combat executor. Its current behavior is:
- Visible hostile mobs inside the emergency radius can create an ESCAPE goal.
- Damage from an entity creates another temporary ESCAPE goal.
- Visible players are handled by the social/familiarity system.
- No goal selects a combat target, chooses a weapon, raises a shield, or issues an attack.

This document defines the intended combat behavior. It does not claim those features are already implemented.

## Shared combat state

Every active encounter needs a persistent, observable state:
- target UUID and entity type;
- encounter type: PVE, defensive PVP or approved sparring;
- why the target became hostile;
- last seen position and time;
- distance, line of sight, reach and whether the target can currently be hit;
- current weapon/offhand, durability, armor, health, food level and movement state;
- attack cooldown and recent incoming/outgoing damage;
- decision: observe, keep distance, approach, attack, block, retreat, disengage.

A hostile entity seen through the perception system is not automatically a legal target in every context. The controller must verify actual hostility and current intent.

## PVE: fight or disengage

PVE should be defensive and survival-aware.

1. Detect hostile entities and distinguish active attackers from merely nearby entities.
2. Prioritize the hostile that is attacking FRIEND or posing the most immediate threat.
3. Check health, armor, weapon, durability, food, terrain, nearby threats and escape routes.
4. Fight only when the equipment and situation make engagement reasonable.
5. Select an appropriate weapon from the hotbar and account for Minecraft's attack cooldown.
6. Close distance with ordinary player movement, maintain valid line of sight and attack only inside legal reach.
7. Use a shield when available and useful; do not hold block forever or interrupt every attack.
8. Reposition around obstacles and hazards instead of walking directly into a mob.
9. Retreat when health is low, equipment is broken/unsuitable, several threats surround the agent, or the route is unsafe.
10. Resume survival goals only after the encounter has actually ended.

Passive animals should not be attacked just because they are visible. Hunting must be a separate food/resource goal, with a verified need and a safe target.

## PVP: neutral by default, defensive when attacked

A player is not a hostile mob. PVP must not begin simply because another player is visible, approaches, looks at FRIEND, or touches its hitbox.

Default policy:
- Neutral toward ordinary players.
- Never initiate damage against an unknown or friendly player.
- If a player deliberately damages FRIEND, enter defensive PVP: create distance, seek cover, use shield/armor, and retaliate only when PVP is enabled for the world/server and the attacker is confirmed.
- Keep relationship trust/avoidance separate from the PVP permission. A social relationship must not silently authorize or prohibit combat.
- Approved sparring/training targets must be explicitly marked by a server command or configuration. End sparring when either side disengages.
- Never pursue a player indefinitely after line of sight is lost or the player leaves the encounter.

## Attack execution

Combat must use the normal ServerPlayer attack path, not custom damage application:
- respect attack-strength cooldown and weapon attributes;
- respect reach, line of sight, collision and target invulnerability frames;
- validate the target immediately before attack;
- apply ordinary durability and enchantment behavior;
- verify damage was actually accepted before recording a successful hit.

A swing animation is not a successful hit. The outcome ledger must distinguish attempted attack, hit accepted, damage dealt, target defeated and item durability lost.

## Movement and combat integration

- Sprint is a locomotion decision; the recurrent neural drive must not cancel an explicit valid sprint request.
- Sprint only while moving forward, when grounded/eligible and when the route is clear.
- Do not use full-speed sprint into a melee target if closing more slowly is tactically better.
- The look target may track the opponent while the body maintains a movement/strafe direction.
- Keep escape, approach, survival gathering and combat goals mutually prioritized so two controllers do not overwrite each other every tick.

## Validation criteria

### PVE
- A zombie that attacks FRIEND becomes a target; a passive animal does not.
- FRIEND equips a suitable weapon, approaches within valid reach and attacks on cooldown.
- Damage is recorded only when Minecraft accepts it.
- A shield is used when incoming damage is expected and the shield is available.
- Low health or overwhelming threats trigger retreat.
- After the threat dies or disengages, FRIEND resumes its previous survival goal.

### PVP
- A neutral player can approach, look at or bump FRIEND without being attacked.
- A player who deliberately damages FRIEND triggers defensive PVP only when enabled.
- FRIEND does not confuse ordinary vanilla damage cooldown with permanent immunity.
- FRIEND can disengage and does not pursue indefinitely.
- Sparring only works for explicitly approved targets.

### Sprint
- Unit test: an explicit sprint command survives low neural movement-drive output.
- Unit test: no sprint without forward input.
- In-game test: flat, unobstructed 12–18 block route causes visible sprinting; obstacle, water, low hunger or invalid movement state cancels sprint for a reason recorded in diagnostics.
