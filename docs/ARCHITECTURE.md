# Architecture

FRIEND is built around a server-side `ServerPlayer` body, a perception-and-memory stack, a symbolic goal planner, a recurrent neural bias layer, and a smoothed human-scale motor controller.

## Player body and server lifecycle

The body is registered in the vanilla server player list and is not a summonable mob. Its profile UUID is stable per world, while a readable random nickname is generated once and persisted. A fake serverbound connection uses an embedded channel. The channel's packet listener is explicitly ticked at the end of each server tick because it is not part of the server's regular socket connection listener.

The player's game mode and abilities are forced to survival defaults. The fake connection runs the normal player tick, but vanilla's server packet listener deliberately snaps a ServerPlayer back to its last accepted position after simulating physics because it expects a real client movement packet. FRIEND therefore applies the computed velocity once more after that snap-back, using vanilla Entity.move. This preserves the server's collision resolution, gravity and knockback while allowing the resulting position to become the starting position for the next tick. Fall checks run through the server-side damage path. The connection discards its own outbound packets after completing send callbacks, preventing an unread outgoing queue from growing indefinitely.

## Cognition

Perception constructs a bounded observation frame. Memory stores observed entities, blocks, and events. Attention chooses a focus, motivation tracks social/curiosity/fatigue/competence signals, and relationships persist familiarity, trust, and avoidance. The recurrent neural policy biases candidate actions; the symbolic goal selector and planner retain authority over plan selection and validation.

When no stronger safety, social, or observation goal is active, the selector schedules short exploratory walks after variable delays. The wait schedule is persisted with the brain state. Player approach/social goals are revalidated continuously: the target must remain in FRIEND's field of view and line of sight, and a player moving away without looking back causes the social engagement to expire after a short grace period.

## Appearance

The displayed player name is chosen from readable adjective/noun pairs and checked against online names. A skin source is selected from a small list of public profile names. The mod requests the account profile and its signed `textures` property from Mojang asynchronously, then refreshes the player info entry for connected clients. The signed property is cached in world data. If the remote profile cannot be resolved, the default Steve texture remains.

The source list is associated with classic skin uploads from around 2016, but Mojang only provides the source account's current skin, not a historical snapshot. Exact historical texture recovery is not claimed.

## Observability

The mod emits structured log records for spawn, skin lookup, goal/action changes, periodic movement and physics state, stalled movement, damage attempts, and connection errors. These records are intended to make the next in-game test diagnosable without enabling log spam on every server tick.

## Current limitations

The two hidden neural layers contain 64 neurons each, but their weights remain hand-authored and untrained. Movement still lacks global pathfinding. Full survival actions, sound perception, and natural-language conversation are not implemented. CI checks compilation and unit tests, not in-game behavior.
