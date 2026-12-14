# Decision Log

## D-001 — Ordinary Steve is the visual baseline

Decision: Use the classic vanilla Steve model and default Steve skin for the initial body.

Reason: The product is a normal player presence, not a new character species. Do not introduce special models, glow, particles, idle theatrics, or creature-like animation.

## D-002 — The body is not a fake network connection by default

Decision: Start with a custom server entity rendered with PlayerModel. Investigate tab-list presence separately.

Reason: Player-like appearance and a real network player are different technical problems. Do not silently inject a fake connected player or build the body around protocol hacks.

## D-003 — Input frames, not teleport-to-goal

Decision: AI and planning systems emit key/mouse-like input frames. Normal Minecraft physics handles displacement.

Reason: This preserves collisions, friction, acceleration, and correction behaviour. Direct coordinate movement would undermine the core product requirement.

## D-004 — Separate camera, body, and movement directions

Decision: Maintain distinct view yaw/pitch, body yaw, and movement axes.

Reason: Players can look in one direction while moving in another. Combining these values makes the agent behave like a mob.

## D-005 — Human delay is explicit and contextual

Decision: Use a seeded bounded delay sampler influenced by reaction class, attention, and cognitive load. Schedule it once per accepted event.

Reason: A constant delay is robotic; per-tick random delays are noise. The implementation needs stable distributions and reproducible tests.

## D-006 — Reaction and motor execution are separate

Decision: The reaction scheduler determines when an action may begin; the motor determines the input sequence.

Reason: Human reaction, movement preparation, initiation, and movement duration are distinct processes.

## D-007 — Server is authoritative

Decision: All movement, world changes, inventory, and identity are server-side. Clients interpolate rendering.

Reason: Prevent client disagreement and make dedicated-server operation possible.

## D-008 — One world identity

Decision: AgentId is persistent and distinct from each physical body's Minecraft UUID.

Reason: Death or body replacement must not create a new personality.

## D-009 — Current scaffold limitations are explicit

Decision: The first commit does not claim tab-list integration, death recovery, chunk simulation, sensory completeness, or AI pilot support.

Reason: A clean scaffold is better than claiming untested systems are finished.


## D-010 — Survival mining must respect vanilla harvest rules

Decision: Autonomous block destruction must never force drops. The held item and block state determine harvest eligibility through vanilla rules; breaking a block, generating loot, and collecting loot are separate outcomes.

Reason: The first sustained in-game mining test exposed that forcing drops can make the agent obtain cobblestone while mining with an empty hand. The agent must not gain resources through an interaction that a real player could not perform.

## D-011 — Mining requires an explicit safe objective

Decision: The mining controller must not treat every nearby block of a previously demonstrated type as an equally valid target. Downward mining requires a planned, bounded, safe route.

Reason: The first sustained in-game test produced several separate holes, including a 1×2 shaft-like opening. Learning that a player breaks a block does not imply that the agent should dig that block wherever it finds one.
