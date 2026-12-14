# Diagnostics

FRIEND writes structured server log records:

| Tag | Meaning |
|---|---|
| `[FRIEND_SPAWN]` | Generated identity, dimension, spawn position, game mode, cached skin state, and connection status |
| `[FRIEND_SKIN]` | Skin lookup outcome, source account, or default-skin fallback |
| `[FRIEND_DECISION]` | Changes to active goal, focus, action rationale, movement target, and requested inputs |
| `[FRIEND_PHYSICS]` | The velocity produced by the normal player tick and the displacement applied after the server's player-position snap-back |
| `[FRIEND_TRACE]` | Periodic position, velocity, movement input, grounded state, fall distance, gravity, collision, health, and connection listener |
| `[FRIEND_MOTION_STALLED]` | The brain is requesting movement, but position is not changing measurably |
| `[FRIEND_DAMAGE]` | Damage source, amount, whether the hit was accepted, and health before/after |
| `[FRIEND_CONNECTION_ERROR]` | Exception while ticking the fake server connection |

The logs intentionally record the selected goal and action rationale. They do not attempt to print a fabricated private monologue. The trace interval is one second rather than every tick to keep the server log readable.

For an in-game diagnosis, attach the relevant section from `logs/latest.log`, especially `FRIEND_TRACE`, `FRIEND_DAMAGE`, and `FRIEND_MOTION_STALLED`.
