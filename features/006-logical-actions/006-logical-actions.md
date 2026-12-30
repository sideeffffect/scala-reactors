# Logical Actions

A logical action is an event source inside one reactor. A reaction of that reactor **schedules**
the action; the action is then **present** at a later tag, with the payload of the call. The tag
depends only on the tag of the reaction and the delays, never on the physical clock. So logical
actions are deterministic.

| Artefact | Path |
|---|---|
| Spec | [`features/006-logical-actions/006-logical-actions.allium`](006-logical-actions.allium) |
| Scenarios | [`features/006-logical-actions/logical-actions.feature`](logical-actions.feature) |
| Steps | `modules/features/test/src/reactors/features/steps/LogicalActionSteps.scala` |
| Code | `modules/core/src/reactors/Model.scala` (`Action`, `LogicalAction`, `Action.scheduled`, `Policy`), `Engine.scala` (`Scheduler.scheduleAction`, `pileUp`) |
| Wiki | [Actions and Timers](../../wiki/reactors/actions-and-timers.md), [Action Collision Semantics](../../wiki/reactors/action-collision-semantics.md) |

## Declaring and scheduling

```scala
final class Tick extends Stateless:
  // min_delay 0, min_spacing 10 ms, policy defer
  val a: Action[Int] = LogicalAction[Int](Duration.Zero, Some(10.ms), Policy.Defer)
  val out: Output[Int] = Output[Int]
  override def actions = Vector(a)
  override def outputs = Vector(out)
  override def reactions = Vector(
    // payload 1, extra delay 100 ms
    Reaction[S].on(startup).effects(a)((s, _) => (s, a.scheduled(1, 100.ms))),
    // reads the payload
    Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a)))
  )
```

```lf
logical action a(0, 10 ms, "defer"): int
reaction(startup) -> a {= lf_schedule_int(a, MSEC(100), 1); =}
reaction(a) -> out {= lf_set(out, a->value); =}
```

The reaction that schedules must declare the action as an **effect**. The reaction that reads
it must declare it as a **trigger**.

## How the tag is chosen

The runtime follows Algorithm 2 of Lohstroh's thesis (the `lf_schedule_trigger` rules of
reactor-c, with one difference, see the end).

```mermaid
flowchart TD
  call["ReactionSchedules(a, extra, payload)<br/>at current tag (t, m)"] --> delay{"delay = max(extra, 0) + min_delay<br/>delay = 0?"}
  delay -- yes --> p0["proposed (t, m + 1)"]
  delay -- no --> p1["proposed (t + delay, 0)"]
  p0 --> sp{"min_spacing set,<br/>a last event L exists,<br/>proposed time &lt; L.time + min_spacing?"}
  p1 --> sp
  sp -- no --> chosen["chosen tag = proposed"]
  sp -- yes --> pol{policy}
  pol -- defer --> d["max((L.time + min_spacing, 0), L + (0, 1))"]
  pol -- drop --> x["discard the new event"]
  pol -- "replace, L queued" --> r["L gets the new payload"]
  pol -- "replace, L gone" --> d
  pol -- "update, L queued" --> u["remove L;<br/>L := P (event before L)"]
  pol -- "update, L gone" --> d
  u --> up{"P exists and<br/>proposed too close to P?"}
  up -- yes --> dp["max((P.time + min_spacing, 0), P + (0, 1))"]
  up -- no --> chosen
  d --> chosen
  dp --> chosen
  chosen --> cur{"at or before<br/>the current tag?"}
  cur -- yes --> next["next microstep of the current tag"]
  cur -- no --> pile
  next --> pile["pile-up: first free microstep<br/>for this action"]
  pile --> fin{"after the final tag?"}
  fin -- yes --> x2["discard"]
  fin -- no --> q["ActionEvent queued; L = this event"]
```

- A **delay of 0** never gives the current tag: the event is one microstep later. A reaction can
  so trigger itself again at the same time, strictly later in superdense time.
- A **negative** extra delay counts as 0.
- An event is **never at or before the current tag**. Only a deferred event with min_spacing 0
  can get there: L ran at an earlier microstep of the current time, so L + (0, 1) has passed.
  It moves to the next microstep of the current tag (as reactor-c, which increments the
  microstep of a tag equal to the current tag).
- **Pile-up**: if the action already has an event at the chosen tag, the new event takes the next
  free microstep. Two events of one action never merge.
- An event **after the final tag** (timeout or stop) is discarded.

Example: min_spacing 10 ms, `defer`, three calls at startup with delays 100, 99 and 101 ms
(handbook example).

```mermaid
gantt
  title min_spacing 10 ms, defer: calls 100, 99, 101 ms
  dateFormat x
  axisFormat %L ms
  section proposed
  call 0 (100) :milestone, 100, 0
  call 1 (99)  :milestone, 99, 0
  call 2 (101) :milestone, 101, 0
  section events
  0@100 :milestone, 100, 0
  1@110 :milestone, 110, 0
  2@120 :milestone, 120, 0
```

## Policies

| Policy | When the call is too close to the last event L | Events lost? |
|---|---|---|
| `defer` (default) | moves to max((L.time + min_spacing, 0), L + (0, 1)), then pile-up | never |
| `drop` | the new event is discarded | the new one |
| `replace` | L still queued: L gets the new payload. L gone: as `defer` | the old payload |
| `update` | L still queued: L is removed; the new event keeps its tag, or is deferred against the event before L (P). L gone: as `defer` | the old one |

`update` (reactor-c, test `LastTimeUpdate.lf`): action `a(101 ms, 300 ms, "update")` scheduled at
0, 100 and 200 ms gives one event, at 301 ms, with the third payload. With min_spacing this is
the only policy that can move an event *earlier* than L: that is its purpose (newest value wins).
The fallback to P keeps min_spacing between the events that remain.

A min_spacing of 0 is not the same as no min_spacing: with 0, a call at the time of L is a
violation, and the policy applies.

## Same-tag collisions

The scenarios check all cases of the cross-runtime experiment of the wiki
(`delay→payload`, result `payload@(time, microstep)`):

| Case | Action | Calls | Events |
|---|---|---|---|
| A | default | 100→0, 100→1 | 0@(100, 0), 1@(100, 1) |
| B | (0, 0, defer) | 100→0, 100→1 | 0@(100, 0), 1@(100, 1) |
| C | (0, 0, drop) | 100→0, 100→1 | 0@(100, 0) |
| D | (0, 0, replace) | 100→0, 100→1 | 1@(100, 0) |
| E | (0, 10 ms, defer) | 100→0, 100→1 | 0@(100, 0), 1@(110, 0) |
| F | (0, 10 ms, update) | 20→0, 50→1, 20→2 | 0@(20, 0), 2@(30, 0) |
| G | (0, 0, update) | 100→0, 100→1 | 1@(100, 0) |
| H | (0, 0, defer) | 0→0, 0→1 | 0@(0, 1), 1@(0, 2) |
| I | default | 0→0, 0→1 | 0@(0, 1), 1@(0, 2) |

## Rules and invariants

- **ScheduleProposesTag**: tag = current time + max(extra, 0) + min_delay, microstep 0; with a
  total delay of 0, the next microstep.
- **SpacingRespected** / **SpacingViolated**: a conflict exists only with min_spacing, after a
  first event, when the proposed time is before L.time + min_spacing (or equal to L.time with
  min_spacing 0).
- **DeferMovesEvent**, **DropDiscardsEvent**, **ReplaceOverwritesQueued**,
  **ReplaceDefersWhenGone**, **UpdateRemovesPrevious**, **UpdateKeepsTag**,
  **UpdateDefersFromPrior**, **UpdateDefersWhenGone**: the policies above. A deferred event
  goes to max((L.time + min_spacing, 0), L + (0, 1)) (thesis Algorithm 2 line 26): with
  min_spacing 0, one microstep after L.
- **TagAfterCurrent** / **TagMovedAfterCurrent**: a chosen tag at or before the current tag
  moves to the next microstep of the current tag.
- **EventQueued**: pile-up; an event after the final tag is discarded.
- **ActionPresent**: at the tag of the event, the action is present and its reactions read the
  payload. At any other tag it is absent (`a.isPresent` is false; LF test `ActionIsPresent.lf`:
  a reaction to startup and `a` sees `a` absent at startup and present one nanosecond later).

Invariants (checked for any spacing, policy and list of delays against a model of the thesis
algorithm, 200 cases per family):

- **OneEventPerTag**: no two events of one action share a tag.
- **NoEventLost**: without min_spacing, or with `defer`, every call gives an event.
- **SpacingHolds**: under every policy, events are at least min_spacing apart (with 0: their
  tags increase).

## Deviations from upstream

- **Pile-up with min_spacing** (decision 2026-12-02,
  [Action Collision Semantics](../../wiki/reactors/action-collision-semantics.md)). The project
  follows the thesis: a deferred event that would take the tag of a queued event of the same
  action moves one microstep later. reactor-c and reactor-uc put it at (earliest, 0) without a
  check, and one value is lost silently (cases B and H). Reasons: the thesis is the only formal
  definition; the handbook says `defer` does not discard events; reactor-c itself piles up
  without min_spacing. reactor-cpp, reactor-rs and reactor-ts overwrite instead (last writer
  wins) in every case; that is a different language decision.
- **Deferred tag with min_spacing 0.** The project follows the thesis (Algorithm 2 line 26):
  the event goes to max((L.time + min_spacing, 0), L + (0, 1)), so with min_spacing 0 it is one
  microstep after L. reactor-c defers to (L.time, 0). If L ran at an earlier microstep of the
  current time, that tag has passed: reactor-c increments the microstep only for a tag equal
  to the current tag, so the event lands before the current tag and `get_next_event_tag` stops
  the program ("earlier than the current tag",
  [raw excerpt](../../raw/runtimes/2026-12-06-reactor-c-timers-deadlines-next-tag.md)). Here
  such a tag moves to the next microstep of the current tag (TagMovedAfterCurrent).
- **`update` keeps min_spacing** (decision 2026-12-07). `update` is not in the thesis.
  reactor-c removes L if still queued and puts the new event at its proposed tag: min_spacing
  then breaks against the event before L (case F: reactor-c merges the third call into the
  first event and loses its value) and against L when L has already run. Here `update` removes a
  queued L and defers against the event before it; with L gone it defers against L. min_spacing
  then holds for all four policies, as lsk567 proposes in lf-lang.github.io PR #327 ("fall back
  to defer"). `LastTimeUpdate.lf` and case G give the reactor-c result.
