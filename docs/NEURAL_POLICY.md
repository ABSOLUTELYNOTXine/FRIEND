# Autonomous learning and motor prediction

## No imitation training

The active FRIEND runtime does not collect the owner's key presses, camera movements, inventory operations or world interactions. There is no active training packet, client recorder, demonstration archive, supervised imitation network or external human-policy weight file. The old imitation components have been removed from the branch.

FRIEND starts with engineered priors and learns from its own actions and outcomes.

## Motor consequence model

CerebellarForwardModel encodes a 32-value internal state and a 10-value motor command. The command contains forward/strafe input, jump, sneak, sprint, movement-target state and look/body orientation targets.

It predicts nine outcomes:

1. X, Y and Z displacement;
2. X, Y and Z velocity change;
3. health change;
4. food-level change;
5. inventory-capability change.

After PlayerMotor has smoothed the command, FriendPlayer reports the actual motor output to the model. The next observation supplies the real transition. The model computes error and updates its readout using recursive least squares with a forgetting factor. It saves weights, covariance, transition count and prediction error in NBT.

After enough self-generated transitions have accumulated, the model evaluates a small set of nearby forward/strafe alternatives. It only applies a bounded correction when its own prediction model is sufficiently reliable and predicts a better result toward the current movement target. It never teleports the player or bypasses vanilla physics.

## Outcome-based goal learning

BasalGangliaSystem uses a 32-value state and eight broad action categories. Its actor and critic update from the difference between expected and observed outcome. The reward signal includes:

- health and food changes;
- inventory-capability advancement;
- progress toward the current target;
- new discoveries;
- movement and survival costs;
- explicit plan failure.

Eligibility traces carry credit across consecutive decisions. Model state, action counts and prediction statistics are persisted.

## Starting priors

ReactionDelayModel supplies bounded initial distributions for visual acquisition, movement correction, complex decisions and urgent orientation. Attention and cognitive load alter the sampled delay. PlayerMotor starts with separate camera/body controllers and gradual input acceleration/braking. The planner begins with runtime Minecraft registry knowledge and recipe-derived survival capability goals.

These priors are not claimed to reproduce every human player. They are a practical starting point that can be evaluated and improved through the agent's own experience.

## What the model does not imply

A lower one-step prediction error does not prove human-like behaviour. A structured action-value model is not a language model. Minecraft registry knowledge is not complete mod documentation. The final tests must measure unseen-route performance, safe resource gathering, survival progression and long-run adaptation rather than counting updates alone.
