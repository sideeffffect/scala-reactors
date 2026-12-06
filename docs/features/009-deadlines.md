# Deadlines

A deadline bounds the **lag** of physical time behind the tag when a reaction starts. If the
reaction starts too late, its **deadline handler** runs instead of its body. Deadlines are the
bridge from logical time back to physical time: they detect that the runtime does not keep up.
A deadline also passes upstream to the reactions the reaction depends on (**inferred deadline**).

| Artefact | Path |
|---|---|
| Spec | [`specs/009-deadlines.allium`](../../specs/009-deadlines.allium) |
| Scenarios | [`features/009-deadlines/`](../../features/009-deadlines/) |
| Steps | `modules/features/test/src/reactors/features/steps/DeadlineSteps.scala` |
| Code | `modules/core/src/reactors/Model.scala` (`Reaction.deadline`, `deadlineHint`, `deadlineFault`), `Engine.scala` (`Scheduler.runOne`, `Ctx.checkDeadline`, `Ctx.updateDeadline`), `Context.scala` (`checkDeadline`, `updateDeadline`, `sleep`, `physicalNow`), `Assembly.scala` (`inferDeadlines`, `ReactionInfo.inferredDeadline`), `lfs-common` `Lfs.scala` (shows inferred deadlines) |
| Wiki | [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md) (deadlines), [Precedence Graph](../../wiki/reactors/precedence-graph.md) (deadline inference) |

## Declaring a deadline

```scala
final class Control extends Reactor:
  val t = timer(Duration.Zero, 10.ms)
  val out = output[String]
  reaction(t).effects(out)(out.set("on time"))
    .deadline(5.ms)(out.set("late")) // handler: same triggers, sources and effects
  reaction(t)(()).deadlineHint(5.ms)   // no handler: a scheduling hint only
```

```lf
reaction(t) -> out {= lf_set(out, "on time"); =} deadline(5 ms) {= lf_set(out, "late"); =}
```

`deadlineFault(d)` makes a violation a fault for a supervisor; see 013-supervision.

Inside a body (LF C API names in the comments):

```scala
reaction(t).effects(out) {
  updateDeadline(50.ms)            // lf_update_deadline: from now on, also at later tags
  sleep(60.ms)                     // lf_sleep: the body takes 60 ms more physical time
  if checkDeadline() then ()       // lf_check_deadline(self, true): late now? runs the handler
  out.set(physicalNow.toString)    // lf_time_physical
}.deadline(100.ms)(out.set("late"))
```

## The check

The check is lazy: just before the reaction starts at tag time t and physical time T.

```mermaid
flowchart TD
  start["reaction about to start<br/>tag time t, physical time T"] --> has{"deadline d?"}
  has -- no --> body["body runs"]
  has -- yes --> late{"d = 0 or T - t > d?"}
  late -- no --> body
  late -- yes --> kind{kind}
  kind -- handler --> handler["handler runs instead of the body"]
  kind -- hint --> body
  kind -- fault --> fault["fault for the supervisor<br/>(013-supervision)"]
```

```mermaid
sequenceDiagram
  participant C as Physical clock
  participant R as Runtime
  Note over R: tag t = 0 ms
  R->>R: reaction "slow" blocks 20 ms
  C-->>R: T = 20 ms
  R->>R: reaction "r", deadline 10 ms: T - t = 20 ms > 10 ms
  R->>R: handler of "r" runs ("late")
```

- The check is **strict**: a lag equal to the deadline is on time. A **deadline of 0** is always
  violated, even without lag (reactor-c checks `deadline == 0 || T > t + deadline`; LF test
  `DeadlineZero.lf`).
- The physical time T is read when **each reaction** starts. A slow reaction delays every
  reaction that runs after it in the same tag, also in another reactor.
- **Fast mode**: logical time runs ahead of physical time, so the lag is negative for tags in
  the future and a deadline is met. (At the very first tags the lag can be a few microseconds.)
- **Real time with a runtime that keeps up**: under a virtual clock the lag is 0, so no positive
  deadline is ever violated and deadlines change nothing in the trace. A property checks this
  for any random network with a deadline on every reaction (150 cases per family). A second
  property makes the lag with a reaction that sleeps (`sleep`, exact under a virtual clock) and
  checks that the handler runs exactly when lag > deadline (100 cases per family).

## Checking and changing the deadline inside a body

- `checkDeadline(invokeHandler = true)` (LF `lf_check_deadline`): true if physical time now is
  past the tag plus the deadline (strict; 0 is not special here, as in reactor-c). With
  `invokeHandler`, the handler runs at once, inside the body; then the body goes on. LF test
  `DeadlineAnytime.lf`: a body checks in a loop until the deadline passes.
- `updateDeadline(d)` (LF `lf_update_deadline`): the reaction has deadline d from now on, inside
  this body and at later tags. Inferred deadlines do not change (as reactor-c, which changes
  only `reaction->deadline`). LF test `DeadlineUpdateDecrease.lf`: the deadline drops from 100
  to 50 ms; at the next tag the reaction starts 70 ms late and its handler runs.
- `sleep(d)` (LF `lf_sleep`) and `physicalNow` (LF `lf_time_physical`) give bodies a physical
  clock; see [Physical Actions](007-physical-actions.md) for how they behave under a virtual
  clock.
- A violated deadline makes the program **nondeterministic**: the result depends on timing.
  That is its purpose.

## Deadline inference

A reaction gets the minimum of its own deadline and the deadlines of the reactions that depend
on it without a logical delay (lfc `assignInferredDeadlines`).

```mermaid
flowchart LR
  a["src.a<br/>own: 20 ms<br/>inferred: 10 ms"] -->|out → in| b["dst.b<br/>deadline 10 ms"]
  a2["src.a<br/>no inferred deadline"] -->|"after 5 ms"| b2["dst.b<br/>deadline 10 ms"]
```

`lfs` shows the inferred deadline of each reaction.

## Rules and invariants

- **DeadlineHandlerRuns**: a deadline, a lag larger than it (or a deadline of 0), and a
  handler: the handler runs.
- **ReactionBodyRuns**: no deadline, a lag within a positive deadline, or a hint only: the body
  runs.
- **DeadlineCheckedInBody**: `checkDeadline` with a violated deadline runs the handler.
- **DeadlineUpdated**: `updateDeadline` changes the deadline of the reaction.
- **DeadlinePassesUpstream**: inference along dependencies without a logical delay.
- **InferredNotLonger** (invariant): an inferred deadline is never longer than the reaction's own.
- **NeverLateWithoutLag** (invariant): with zero lag no handler of a positive deadline runs.

Some scenarios use the real clock with a large margin (a 1 ns deadline, or a reaction that
blocks 20 ms before a 10 ms deadline). The others make the lag with `sleep` under a virtual
clock, so the boundary (9, 10, 11 ms against 10 ms) is exact.

## Deviations from upstream

- **No deadline priority.** reactor-c sorts the reaction queue by deadline, then level
  (`lf_combine_deadline_and_level`), in the single-threaded scheduler and in GEDF_NP. LF tests
  `DeadlinePriority.lf`, `DeadlineInherited.lf` and `DeadlineWithAfterDelay.lf` check that a
  reaction with a (possibly inherited) deadline runs before an independent reaction without
  one; they observe the order through a global C variable shared by two reactors. Here every
  reaction of a level runs in reaction order, or in parallel with `workers > 1`. The inferred
  deadline is computed and shown, not used for scheduling. This changes only physical timing,
  never tags or values. These three tests are not ported.
