# Human Player Motor Specification

## Visual baseline

The first body is ordinary classic Steve:
- vanilla player proportions and silhouette;
- default Steve skin;
- no custom anatomy, creature details, glow, particles, idle theatrics, or special visual identity;
- ordinary player-style name;
- vanilla player animation language.

The goal is not to invent a more expressive Minecraft humanoid. The goal is to make an ordinary player body respond like a person at the controls.

## Control model

The motor consumes input frames rather than teleport commands.

A frame contains:
- forward axis;
- strafe axis;
- jump pressed/held state;
- sneak state;
- sprint state;
- attack and use;
- selected hotbar slot;
- mouse-derived yaw/pitch delta.

The movement axes are relative to the current view direction. The server applies them through normal entity movement and collision handling. The motor may not directly write a target position to make the entity appear to have walked there.

Mouse deltas are one-frame impulses and are consumed once. Key states are held states and remain active across frames until explicitly released. Re-applying the same mouse delta every server tick would create an unintended continuous turn.

## Three directions must remain distinct

1. View direction: the direction controlled by mouse input.
2. Body direction: the orientation of the visible Steve model.
3. Movement direction: the result of forward/strafe input relative to view direction.

They often align, but they are not interchangeable. A player can strafe, walk backward while looking forward, keep moving while looking aside, or turn the view before starting to walk.

## Camera and mouse movement

The brain chooses a look target. It does not set yaw/pitch instantly.

The mouse-motion planner converts the difference between current view and target into a time series of small look deltas. The server motor then:
- limits angular speed;
- limits angular acceleration;
- brakes before the target;
- avoids overshoot and oscillation;
- handles the -180/180 degree boundary;
- clamps pitch to the valid looking range.

A large view change must take multiple frames. A small aim correction should be slower and more controlled than a broad scan. A correction to an ongoing movement may be faster than initiating a new action.

The current AngularMotionController implements acceleration-limited, stopping-distance-aware angle movement. Its values are initial tuning constants, not measured human constants. They must be calibrated against recorded human gameplay traces.

## Head and body

The view/head yaw follows the virtual mouse. The visible body follows it with a delay and a limited turning rate. During movement the body is allowed to align with the view, but the view must remain free to move independently.

The vanilla BodyRotationControl must not compete with the custom motor. There must be one authoritative writer for body yaw, head yaw, and camera yaw. The initial implementation reapplies motor output after the mob tick; future work must verify interpolation and all vanilla rotation edge cases.

## Locomotion

Use ordinary Minecraft player-like movement and physics:
- walking;
- sprinting;
- sneaking;
- strafing;
- backward movement;
- jump;
- fall and landing;
- swimming;
- ladder movement.

Do not add a bespoke creature gait. Let the vanilla player model animate the ordinary actions where possible.

The walk cycle must be driven by actual displacement, not merely by a held forward key. If the agent is blocked, it must not show uninterrupted forward progress. When motion stops, limb animation must settle with it.

## Timing and imperfect control

No sensory event should directly change the body in the same code path that detects it.

An event is perceived, evaluated for attention and urgency, and turned into a scheduled response. The mouse trajectory or key sequence then begins. This creates separate, inspectable delays instead of hiding everything in one arbitrary wait.

The motor must not add fake mistakes. Natural imperfection comes from bounded input precision, delayed observation, collision feedback, and corrections after the world result differs from the intended result.

## Input ownership

The input arbiter is the sole owner of the active frame. A new plan cannot silently overwrite an unfinished action. It must:
- continue the current input;
- release keys that are no longer needed;
- interrupt the current action explicitly; or
- schedule a replacement after the current action reaches a safe interruption point.

Jump is edge-triggered in the initial implementation. Holding jump must not cause an accidental jump call every server tick.

Attack/use are represented in InputFrame but are not yet wired to world interactions.

## Rendering

Server state is authoritative. The client interpolates between received body/head rotations and uses vanilla player animation state. Do not send a new custom packet for every tiny limb movement unless profiling proves vanilla entity synchronization insufficient.

## Calibration

The motor must be calibrated using recorded human input and resulting entity motion:
- mouse delta over time;
- view yaw/pitch;
- key press and release times;
- displacement and velocity;
- time from stimulus to first input;
- correction count and correction size.

The first tuning profile is provisional. No single fixed delay or angular speed should be claimed to represent all humans.
