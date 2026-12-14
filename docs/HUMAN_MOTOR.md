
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

Minecraft still resolves normal player movement and collisions. No teleport or direct position interpolation is used.

## Turning

Angular controllers retain velocity and acceleration limits. Head and pitch can react more quickly than the body. The body turns toward the locomotion heading rather than blindly following gaze.

## Limitations

This is a first motor model, not a measured human-motion imitation system. It does not yet include animation-phase matching, mouse micro-corrections learned from recordings, realistic jump timing, inventory hand motion, mining cadence, or full recovery from obstacles. Those should be tuned from actual in-game comparisons rather than guessed into the controller.
