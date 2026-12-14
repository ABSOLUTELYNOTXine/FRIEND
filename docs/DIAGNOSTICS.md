# Diagnostics

FRIEND writes structured JSON snapshots into the normal Minecraft server log once per second. These records are generated for offline analysis and are not intended as player-facing text.

| Tag | Contents |
|---|---|
| `[FRIEND_PERCEPTION_JSON]` | Observer position/rotation, visible entities, nearby players rejected by the view cone, yaw/pitch offsets, line of sight, peripheral status, entity velocity, and rejection reason |
| `[FRIEND_COGNITION_JSON]` | Motivation values, visible entities and relationships, focus, candidate and active goals, rationale/expiry, player-engagement status, reaction wait, plan step, neural outputs, and planned/final motor commands |
| `[FRIEND_NEURAL_JSON]` | Full 26→64→64→8 evaluation: input signals, each first-layer neuron's sensory/recurrent connections, weights and contributions, previous membrane, potentials, candidate activation, gate, final activation, every second-layer incoming connection, and every output contribution |
| `[FRIEND_DECISION]` | Compact goal/action transition marker |
| `[FRIEND_PHYSICS]` | Velocity produced by the normal player tick and displacement applied after the server's position correction |
| `[FRIEND_TRACE]` | Position, velocity, movement input, grounded state, collision, health, and connection state |
| `[FRIEND_MOTION_STALLED]` | Movement requested without measurable progress |
| `[FRIEND_DAMAGE]` | Damage source, amount, acceptance, and health before/after |
| `[FRIEND_CONNECTION_ERROR]` | Exceptions during fake-connection ticking |

Detailed JSON records are emitted once per second. Zero-weight connections are omitted; every non-zero connection is included with its actual weight and contribution. All 64 neurons in both hidden layers are included, even when their activation is close to zero.

Player perception uses a 90-degree maximum yaw difference on either side of FRIEND's head direction, a 60-degree maximum pitch difference, and vanilla line-of-sight. The cognition snapshot separately records familiarity, trust, avoidance, outward velocity, and whether a player passes the social-engagement rule.

The relevant records are in `logs/latest.log` and `logs/debug.log`. Matching timestamps and game ticks connect perception, cognition, and neural activation.
