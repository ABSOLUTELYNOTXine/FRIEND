# Human Motor

## Purpose

The motor should make an intention look like ordinary player input rather than an entity snapping to a target. The brain chooses a goal; the motor controls gaze, body heading, and the duration/strength of movement input.

## Separate head and body

Gaze and locomotion are separate:
- Head yaw/pitch follows a look target or an occasional ambient glance.
- Body yaw follows a movement heading.
- A glance should not drag the entire body around to keep a player centered.
- When the agent is not moving, it does not automatically rotate its body just because the head looked elsewhere.

## Movement input

Forward and strafe values are approached gradually. Acceleration when starting and braking when releasing are separate, with bounded rates. The current values are provisional and require in-game calibration.

The movement intention chooses a heading. The plan executor can keep a small amount of forward movement while turning moderately, then increase movement when aligned. Neural obstacle modulation can reduce forward motion and introduce a side-step from visible block-ray evidence.

When social and safety goals are quiet, the planner schedules a short random walk after a variable pause, then waits for another variable interval. This keeps the player from standing motionless forever without turning it into a constantly roaming mob.

Minecraft resolves normal player movement and collisions. The motor does not teleport or directly interpolate the position.

## Server-player simulation

The body is a server player using an embedded serverbound connection. Since this channel is not part of the server's regular network connection list, the mod ticks its packet listener during the server tick. The player is kept in survival mode, flight is disabled, and gravity is enabled.

A server player normally receives fall-distance reports through movement packets sent by a real client. FRIEND routes fall checking through the server-side fall-damage method so the fake player can be affected by ordinary falls as well.

## Diagnostics

Every periodic trace records input, position, velocity, grounded state, fall distance, gravity flags, collision flags, health, and the active packet listener. A separate decision line records the active goal, focus target, decision reason, and requested movement input. Damage attempts are also logged.

## Limitations

This is a first motor model, not a measured human-motion imitation system. It does not yet include animation-phase matching, mouse micro-corrections learned from recordings, realistic jump timing, inventory hand motion, mining cadence, or full recovery from obstacles. Those should be tuned from actual in-game comparisons rather than guessed into the controller.
