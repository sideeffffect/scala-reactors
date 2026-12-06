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
| Code | `modules/core/src/reactors/Model.scala` (`Reaction.deadline`, `deadlineHint`, `deadlineFault`), `Engine.scala` (`Scheduler.runOne`), `Assembly.scala` (`inferDeadlines`, `ReactionInfo.inferredDeadline`), `lfs-common` `Lfs.scala` (shows inferred deadlines) |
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

## The check

The check is lazy: just before the reaction starts at tag time t and physical time T.

```mermaid
flowchart TD
  start["reaction about to start<br/>tag time t, physical time T"] --> has{"deadline d?"}
  has -- no --> body["body runs"]
  has -- yes --> late{"T - t > d?"}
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

- **Fast mode**: logical time runs ahead of physical time, so the lag is negative for tags in
  the future and a deadline holds. (At the very first tags the lag can be a few microseconds.)
- **Real time with a runtime that keeps up**: under a virtual clock the lag is 0, so no deadline
  is ever violated and deadlines change nothing in the trace. A property checks this for any
  random network with a deadline on every reaction (150 cases per family).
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

- **DeadlineHandlerRuns**: a deadline, a lag larger than it, and a handler: the handler runs.
- **ReactionBodyRuns**: no deadline, a lag within it, or a hint only: the body runs.
- **DeadlinePassesUpstream**: inference along dependencies without a logical delay.
- **InferredNotLonger** (invariant): an inferred deadline is never longer than the reaction's own.
- **NeverLateWithoutLag** (invariant): with zero lag no handler runs.

Scenarios that need a real violation use the real clock with a large margin (a 1 ns deadline,
or a reaction that blocks 20 ms before a 10 ms deadline).

## Deviations from upstream

- **No deadline priority.** reactor-c's GEDF_NP scheduler orders the reactions of one level by
  inferred deadline. Here every reaction of a level runs in reaction order, or in parallel with
  `workers > 1`. The inferred deadline is computed and shown, not used for scheduling. This
  changes only physical timing, never tags or values.
- `lf_check_deadline` (checking during a reaction, C only) is not implemented.
