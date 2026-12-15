# Human-inspired motor system

## Purpose

Motor output should express an intention as ordinary player input rather than teleporting the player or snapping every rotation to a target. The brain chooses the goal; the reaction scheduler determines when a response may begin; PlayerMotor controls gaze, body heading and movement input.

## Separate head, body and movement

- Head yaw/pitch follows a selected visual target or an occasional attention shift.
- Body yaw follows the locomotion or interaction orientation.
- Movement direction and camera direction are distinct.
- Looking at a player must not automatically drag the entire body toward them.
- The body does not rotate continuously just because the head looked elsewhere.

## Movement dynamics

Forward and strafe inputs are approached gradually. Starting acceleration and braking are separate and bounded. Body rotation is slower than head rotation during ordinary movement; urgent orientation can use a separate higher-speed limit. The motor produces a smoothed PlayerMotor.Output every tick.

CerebellarForwardModel learns the consequences of the actual smoothed output, not the unsmoothed intention. After enough self-generated transitions, its predictions may apply small bounded corrections to the next forward/strafe command. Vanilla Minecraft physics remains authoritative.

## Human timing priors

ReactionDelayModel starts with distributions for visual acquisition, ongoing movement correction, complex decisions and urgent orientation. Attention and cognitive load change the sample. A response delay is sampled once per accepted event, not restarted every tick. This timing exists from the first run and is not learned by recording the owner.

See [Reaction Model](REACTION_MODEL.md) for the starting values and their limitations.

## Server-player simulation

The body is a ServerPlayer using an embedded serverbound connection. Since this channel is not in the server's regular network connection list, the mod services its packet listener during the server tick. The player is kept in survival mode, flight is disabled and gravity is enabled.

A server player normally receives fall-distance reports through movement packets sent by a real client. FRIEND routes fall checking through the server-side fall-damage method so the simulated player can be affected by ordinary falls as well.

## Diagnostics

Physics traces record requested input, actual smoothed input, position, velocity, grounded state, collision, sprint state, health and connection state. Cognition diagnostics include current goal, rationale, workspace, basal-ganglia statistics and forward-model predictions/errors.

## Limits

This is a hand-designed human-inspired motor prior, not a measured copy of one individual's motor behaviour. It does not yet reproduce detailed mouse micro-corrections, animation-phase timing, full hand animation, natural mining cadence or robust recovery on every terrain type. Those behaviours must be tested in-game rather than assumed from a successful compile.
