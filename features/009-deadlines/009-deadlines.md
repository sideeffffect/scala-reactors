# Deadlines

A deadline bounds the **lag** of physical time behind the tag when a reaction starts. If the
reaction starts too late, its **deadline handler** runs instead of its body. Deadlines are the
bridge from logical time back to physical time: they detect that the runtime does not keep up.
A deadline also passes upstream to the reactions the reaction depends on (**inferred deadline**),
and the inferred deadline gives a reaction **priority** over independent reactions of the same tag.

| Artefact | Path |
|---|---|
| Spec | [`features/009-deadlines/009-deadlines.allium`](009-deadlines.allium) |
| Scenarios | [`features/009-deadlines/deadlines.feature`](deadlines.feature) |
| Steps | `modules/features/test/src/reactors/features/steps/DeadlineSteps.scala` |
| Code | `modules/core/src/reactors/Builder.scala` (`ReactionBuilder.deadline`, `deadlineHint`, `deadlineFault`), `Engine.scala` (`Scheduler.runOne`, `Scheduler.Priority`, `nextBatch`, `commit`, `deadlineOf`, `BodyTime.Virtual`), `Context.scala` (`View.deadlineMissed`, `View.physicalNow`, `Effects.updateDeadline`), `Assembly.scala` (`inferDeadlines`, `ReactionInfo.inferredDeadline`), `lfs-common` `Lfs.scala` (shows inferred deadlines) |
| Wiki | [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md) (deadlines), [Precedence Graph](../../wiki/reactors/precedence-graph.md) (deadline inference), [LF Schedulers](../../wiki/scheduling/lf-schedulers.md) (deadline priority) |
| Upstream | [reactor-c and lfc deadline priority](../../raw/runtimes/2026-12-06-reactor-c-deadline-priority.md) (LF tests `DeadlinePriority.lf`, `DeadlineInherited.lf`, `DeadlineWithAfterDelay.lf`, `DeadlineWithBanks.lf`) |

## Declaring a deadline

```scala
final class Control extends Stateless:
  val t: Timer = Timer(Duration.Zero, 10.ms)
  val out: Output[String] = Output[String]
  override def timers = Vector(t)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S]
      .on(t)
      .effects(out)
      .deadline(5.ms)((s, _) => (s, out := "late")) // handler: same triggers, sources, effects
      .apply((s, _) => (s, out := "on time")),
    Reaction[S].on(t).deadlineHint(5.ms)((s, _) => (s, Effects.none)) // a hint only
  )
```

```lf
reaction(t) -> out {= lf_set(out, "on time"); =} deadline(5 ms) {= lf_set(out, "late"); =}
```

`deadlineFault(d)` makes a violation a fault for a supervisor; see 013-supervision.

Inside a body (LF C API names in the comments). A body is pure: it reads a `View` and returns
the new state and its effects.

```scala
Reaction[S]
  .on(t)
  .effects(out)
  .deadline(100.ms)((s, _) => (s, out := "late")) { (s, v) =>
    val es = if v.deadlineMissed then out := "late" // lf_check_deadline(self, true): late now?
             else Effects.none                      //   the body does the handler's work itself
    (s, es ++ (out := v.physicalNow.toString) ++    // lf_time_physical
      Effects.updateDeadline(50.ms))                // lf_update_deadline: from the next run on
  }
```

A body cannot sleep (LF `lf_sleep`): its run time is a property of the platform. Under a virtual
clock, `BodyTime.Virtual(cost)` gives each reaction (by name and tag) a cost; the driver waits
that long after the body, and `physicalNow` is the start of the body plus its cost.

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
  R->>R: reaction "slow" takes 20 ms (its cost)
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
  property makes the lag with the cost of an earlier reaction (exact under a virtual clock) and
  checks that the handler runs exactly when lag > deadline (100 cases per family).

## Checking and changing the deadline inside a body

- `v.deadlineMissed` (LF `lf_check_deadline`): true if physical time now (`physicalNow`) is
  past the tag plus the deadline (strict; 0 is not special here, as in reactor-c). LF
  `invoke = true`: the body calls the handler's function and goes on with its result. LF test
  `DeadlineAnytime.lf`: a body checks in a loop until the deadline passes; here the body takes
  the first multiple of its check period past the deadline (its cost), then its check invokes
  the handler.
- `Effects.updateDeadline(d)` (LF `lf_update_deadline`): the reaction has deadline d from the
  next run on, also at later tags. It is an effect, so it applies when the body returns: a body
  that checks after its update compares with d itself. Inferred deadlines do not change (as
  reactor-c, which changes only `reaction->deadline`). LF test `DeadlineUpdateDecrease.lf`: the
  deadline drops from 100 to 50 ms; the body checks against 50 ms after 60 ms of work and
  invokes the handler; the handler's 60 ms are the cost of a second reaction at that tag; at the
  next tag the reaction starts 70 ms late and its handler runs.
- `physicalNow` (LF `lf_time_physical`) gives bodies a physical clock; see
  [Physical Actions](../007-physical-actions/007-physical-actions.md) for how it behaves under a virtual clock.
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

## Deadline priority

Of the reactions triggered at one tag, the reaction with the **shortest inferred deadline** starts
first. A reaction without a deadline counts as infinite. Equal deadlines: the lower level first,
then the reaction order. This is reactor-c's reaction index `(inferred deadline << 16) | level`
(`lf_combine_deadline_and_level`), used by the single-threaded scheduler and by GEDF_NP. LF test
`DeadlinePriority.lf`:

```mermaid
flowchart LR
  subgraph tag["one tag (timer t every 100 ms)"]
    b["b.r<br/>deadline 100 sec<br/>level 0"] -->|"1st"| a["a.r<br/>no deadline<br/>level 0"]
  end
  trace[("trace at the tag:<br/>b.r, a.r")]
  a -.-> trace
```

Priority goes **across levels**. In `DeadlineInherited.lf` the deadline reaction of `b` is at
level 1, after a reaction of `b` without a deadline; that reaction inherits the deadline, so both
run before `a.r` at level 0:

```mermaid
sequenceDiagram
  participant E as engine (one worker)
  Note over E: triggered: a.r (∞, level 0), b.first (100 s, level 0), b.r (100 s, level 1)
  E->>E: batch b.first (100 s, level 0)
  E->>E: batch b.r (100 s, level 1)
  E->>E: batch a.r (∞, level 0)
  Note over E: trace at the tag: b.first, b.r, a.r
```

- **Precedence is kept.** Inference gives a reaction a deadline no longer than the reactions
  downstream of it, and its level is lower. So a reaction never runs before one it depends on, and
  priority changes only the order of **independent** reactions. Every reaction sees the same inputs
  and writes the same values; a property checks this on random networks with random deadline
  hints (150 cases per family).
- **How it shows.** Priority changes the order in which bodies run. The trace lists the reactions
  of a tag in the order of execution; it is deterministic, since the priority is fixed at
  assembly. The scenarios check this order in the trace. It also shows through physical time: a
  slow reaction without a deadline no longer makes an independent reaction with a deadline late,
  because the reaction with the deadline runs first.
- **Batches.** The engine takes the triggered reactions in priority order and runs, as one batch,
  the run of that order that has the level of its head. A batch holds only reactions of one level,
  so they are independent and `workers > 1` may run them in parallel (as GEDF_NP runs only heads of
  the current level). With one worker the bodies run in priority order. Without deadlines a batch is
  the whole lowest triggered level, as before.
- **Logical delays stop inheritance**, but not priority: in `DeadlineWithAfterDelay.lf` the source
  of `a.out -> b.in after 100 ms` has no inferred deadline, so at each tag from 100 ms the sink
  (deadline 100 sec) runs before the source's next reaction.
- **Banks.** In `DeadlineWithBanks.lf` each bank member sends to its own sink (deadlines 14, 12,
  11 and 13 ms) and inherits that deadline, so the members run in the order 2, 1, 3, 0.
- `updateDeadline` does not change the priority (reactor-c changes `reaction->deadline`, not the
  index).

## Rules and invariants

- **DeadlineHandlerRuns**: a deadline, a lag larger than it (or a deadline of 0), and a
  handler: the handler runs.
- **ReactionBodyRuns**: no deadline, a lag within a positive deadline, or a hint only: the body
  runs.
- **DeadlineCheckedInBody**: `v.deadlineMissed` with a violated deadline; with invoke the body
  runs the handler.
- **DeadlineUpdated**: `Effects.updateDeadline` changes the deadline of the reaction from its next
  run on.
- **DeadlinePassesUpstream**: inference along dependencies without a logical delay.
- **DeadlinePriority**: of two reactions triggered at one tag, the shorter inferred deadline starts
  first (no deadline: infinite).
- **LevelBreaksTie**: equal inferred deadlines (or none): the lower level, then reaction order.
- **PriorityKeepsPrecedence** (invariant): an upstream reaction has an inferred deadline no longer
  than the downstream one and a lower level, so priority only reorders independent reactions.
- **InferredNotLonger** (invariant): an inferred deadline is never longer than the reaction's own.
- **NeverLateWithoutLag** (invariant): with zero lag no handler of a positive deadline runs.

Some scenarios use the real clock with a large margin (a 1 ns or a 1 s deadline, where no reaction
is slow). The others make the lag with the cost of a reaction under a virtual clock (the step
"a reaction ... takes d"), so the boundary (9, 10, 11 ms against 10 ms) is exact.

## Deviations from upstream

- **Ties.** Equal inferred deadline and level: reactor-c leaves the order to its binary heap; here
  the reaction order decides, so the order is fixed.
- **Mutations.** In a program with mutations (012-mutations), priority orders only the reactions of
  one level; levels still run one after the other. No upstream runtime has both (reactor-c has no
  mutations; reactor-ts has mutations but no deadline priority), and a mutation reassembles the
  program between levels.
- **Pure bodies (Scala DSL).** A body cannot sleep (LF `lf_sleep`): a scenario that needs "the body
  takes d" gives the reaction a virtual cost (`BodyTime.Virtual`); `physicalNow` is the start of
  the body plus its cost, so a check in a body sees the end of the body. `lf_update_deadline` is
  an effect that applies when the body returns, not in the rest of the body: the body that
  updates and then checks compares with the new value itself. In the port of
  `DeadlineUpdateDecrease.lf`, the time the invoked handler takes is the cost of a second
  reaction to the same timer.
- **No shared counter.** The LF tests `DeadlinePriority.lf`, `DeadlineInherited.lf`,
  `DeadlineWithAfterDelay.lf` and `DeadlineWithBanks.lf` show the order of independent reactions
  with a C global `global_cnt` that the bodies read and write. A pure body has no global state, so
  the scenarios check the order of the reactions in the trace instead.
- **Other runtimes.** reactor-cpp, reactor-rs, reactor-ts and reactor-uc have no deadline priority
  (level or topological order only). This project follows reactor-c, the reference target, whose
  tests check it.
