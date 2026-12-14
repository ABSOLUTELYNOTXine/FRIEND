# Reaction and Human Timing Model

## Requirement

The agent must not behave like a synchronous function: observe event, immediately execute a perfect response.

Human timing has separate components:
1. perception;
2. attention selection;
3. interpretation and decision;
4. movement preparation;
5. movement initiation;
6. movement execution;
7. feedback and correction.

The implementation must model these stages separately so they can be tested and calibrated.

## Research starting point

A peer-reviewed study describes typical visually guided reaching reaction times around 200–300 ms and reports faster corrections to ongoing movement, around 150 ms in the discussed tasks. These are study-specific measurements, not universal constants for every person, mouse movement, or Minecraft action.

Reference: Haith, Pakpoor & Krakauer, Independence of Movement Preparation and Movement Initiation, Journal of Neuroscience (2016), DOI: https://doi.org/10.1523/JNEUROSCI.3245-15.2016  
PubMed: https://pubmed.ncbi.nlm.nih.gov/26961954/

The code's initial mean values are engineering starting points informed by this literature. They must be tuned against human Minecraft input traces, not treated as biological truth.

## Initial reaction categories

| Event/action class | Initial mean | Purpose |
|---|---:|---|
| Visual acquisition | 250 ms | First response to a newly attended visual target |
| Ongoing movement correction | 150 ms | Correct a movement or aim already underway |
| Complex decision | 520 ms | Choose between multiple actions or interpret a more complex situation |
| Urgent orientation | 210 ms | Turn toward an important unexpected cue |

Each category has a bounded distribution. The sampler also accounts for attention and cognitive load.

These are not fixed waits. Individual samples vary, and the same event class does not produce the same delay every time.

## Attention and workload

Delay increases when:
- the event is peripheral rather than already attended;
- the agent is busy executing another action;
- the decision requires several checks;
- the target is ambiguous;
- a previous action must be safely interrupted.

Delay decreases when:
- the agent is already looking at the relevant area;
- the event is a correction to an ongoing movement;
- the action is simple and prepared;
- the cue is urgent.

Urgency may change priority, but must not make the body move before the motor can execute a plausible input sequence.

## Scheduling rules

- Sample a response delay once when a meaningful event is accepted, not every tick.
- Coalesce duplicate events from the same source and time window.
- A higher-priority event may pre-empt a pending response, but it must do so explicitly.
- Do not reset a pending timer every tick because the same sound or visual cue remains present.
- Store deadlines using monotonic elapsed time, not wall-clock calendar time.
- The server executes a response on the first tick after its deadline. Under low TPS, the actual response may be later.
- Do not make the agent respond to every insignificant particle or ambient event.

## Timing layers

A response can contain more than one delay, but the system must avoid blindly stacking every maximum:
- reaction/attention delay;
- action preparation;
- mouse trajectory or key sequence;
- physical movement;
- verification and correction.

The planner owns the intended sequence. The motor owns the per-frame input. The reaction scheduler owns when the sequence may begin.

## No fake personality jitter

Do not create human timing by generating random idle waits or random head movements. Variation belongs to meaningful choices, attention, action duration, and motor execution.

The sampler is seeded for reproducible tests. A production agent seed should be stored with its persistent identity.
