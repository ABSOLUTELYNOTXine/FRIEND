# Implementation Roadmap

The roadmap is organised around one integrated product. Milestones are internal validation gates, not separate reduced public products.

## M0 — Project and presence shell

- Forge 1.20.1 / Java 17 build.
- Register one custom entity.
- Render ordinary classic Steve with default skin.
- Use an ordinary display name.
- Attempt one safe spawn about 30 blocks from the first joining player.
- Persist one logical world identity and refuse duplicate login spawns.
- Add a basic human motor core and automated unit tests.

Current status: scaffold committed; build verification pending.

## M0.5 — Human motor validation

- Verify view yaw/pitch control.
- Verify independent body yaw and camera direction.
- Verify bounded angular acceleration and braking.
- Apply forward/strafe input through ordinary collision and movement physics.
- Verify jump press edges, sneak, and sprint.
- Compare movement traces against a real player.
- Confirm body/head interpolation on a remote client.

Exit condition: ordinary movement and view changes no longer look like a pathfinding mob.

## M1 — Complete perception

- Human-constrained FOV and occlusion.
- Visible entities and observed block changes.
- Full server-side hearing adapter catalogue.
- Known-world model with UNKNOWN / KNOWN / REMEMBERED data.
- No hidden inventory or wall knowledge.

Exit condition: every decision is based on a recorded observation or the agent's own state.

## M2 — Player action system

- Hotbar and inventory.
- Item use and eating.
- Block breaking and placing.
- Picking up and dropping items.
- Containers and crafting through server-side action controllers.
- Interaction validation and result feedback.

Exit condition: actions cause real world changes and can fail naturally.

## M3 — Independent behaviour and relationships

- Goal prioritisation.
- Working and episodic memory.
- Friend / neutral / enemy relationship settings.
- Body-language responses using ordinary player controls.
- Quarrels and item provenance.
- Camp building and independent activities.

Exit condition: the agent can continue its own activities without being a simple follower.

## M4 — Persistence and lifecycle

- Body UUID distinct from logical AgentId.
- Death and delayed body restoration.
- Dimension changes.
- Chunk simulation ticket ownership and release.
- Duplicate-body reconciliation.
- Memory and inventory persistence.

Exit condition: one continuous logical personality survives ordinary world lifecycle events.

## M5 — AI pilot

- Provider interface.
- Local and optional remote providers.
- Structured intents only.
- Strict intent validation.
- Timeouts, stale-result rejection, and local fallback.
- No blocking calls on the server thread.

Exit condition: model failure does not freeze or immobilise the agent.

## M6+ — Behaviour expansion

Expand the policy corpus, planning depth, memory, object interactions, and long-term autonomous activity without weakening the motor and perception constraints.

## Build discipline

- Keep Windows Server 2022 GitHub Actions.
- Use Java 17 and Forge 1.20.1.
- Do not create intermediate builds without a concrete reason.
- Every milestone needs a reproducible in-game test.
- Do not call a system complete because it compiles.
