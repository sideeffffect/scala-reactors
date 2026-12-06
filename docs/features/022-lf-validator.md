# LF Validator and Elaborator

The validator checks an LF program before it runs or becomes Scala. It finds unknown names,
wrong connection directions, causality loops, bad time units, bad modes, bad watchdogs and bad
supervision attributes. The elaborator turns the reactor classes into reactor instances. Then the
runtime's own `Assembly` computes levels and finds loops. So the tools and the runtime cannot
disagree: they run the same code.

| Artefact | Path |
|---|---|
| Spec | [`specs/022-lf-validator.allium`](../../specs/022-lf-validator.allium) |
| Scenarios | [`features/022-lf-validator/`](../../features/022-lf-validator/) |
| Code | `modules/lf/src/reactors/tools/Validator.scala` (`Validator.validate`), `Elaborator.scala` (`Elaborator.assemble`, `Elaborator.maxwaitOf`), `SupervisionLf.scala` (`SupervisionLf.parse`), `modules/core/src/reactors/Assembly.scala` (`Assembly.of`) |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Precedence Graph](../../wiki/reactors/precedence-graph.md), [Deterministic Supervision](../../wiki/project/deterministic-supervision.md) |
| Upstream | [`LFValidator.java` excerpts](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md) |

## The pipeline

```mermaid
flowchart LR
  text["LF text"] -->|LfParser| ast["AST (LfProgram)"]
  ast --> checks["Validator: names, directions,<br/>time units, modes, watchdogs,<br/>@supervise, @maxwait"]
  ast --> elab["Elaborator: instances,<br/>banks, enclaves, supervisors"]
  elab --> asm["Assembly.of<br/>(runtime code)"]
  asm --> levels["levels, causality loops,<br/>widths"]
  checks --> diags["Diagnostics<br/>(error | warning)"]
  levels --> diags
```

A `Diagnostic` has a severity, a message, the file and the position. The `lfs check` command
prints them.

## Validation rules

- **UnknownPortIsError**: a connection end must name a port of this reactor or of a child.
  `a.nope -> b.out` gives `unknown port a.nope`.
- **ConnectionDirectionIsChecked**: data flows from left to right. The left side is an input of
  this reactor or an output of a child. The right side is an output of this reactor or an input
  of a child. `a.out -> b.out` is an error.
- **CausalityLoopIsError**: a cycle of reactions and ports without delay is a causality loop.
  An `after` delay on the cycle breaks it.
- **BadTimeUnitIsError**: a time needs a known LF unit (`ns` … `weeks`). `10 parsecs` is an error.
- **InitialModeCountIsChecked**: a reactor with modes has exactly one initial mode.
- **WatchdogEffectMustBeAction**: a watchdog handler may only schedule actions.
- **BadSuperviseAttributeIsError**: each problem of `@supervise(...)` is an error: unknown child,
  unknown directive, unknown scope, unknown mode, missing `children`, bad `max_restarts`.
- **MaxwaitNeedsEnclaveOrFederate**: `@maxwait(d)` needs `@enclave`, or an instance in a
  `federated reactor`.

```lf
reactor P { input in: int  output out: int  reaction(in) -> out {= out.set(in.get) =} }
main reactor {
  a = new P()  b = new P()
  a.out -> b.in
  b.out -> a.in after 1 ms   // without `after`: causality loop
}
```

```mermaid
flowchart LR
  ar["a.reaction_1"] --> ao(["a.out"]) --> bi(["b.in"]) --> br["b.reaction_1"]
  br --> bo(["b.out"])
  bo -. "after 1 ms (breaks the loop)" .-> ai(["a.in"])
  ai --> ar
```

## Elaboration

- **InstanceElaborates**: `x = new X()` becomes one reactor `main.x`. With `@enclave` it is an
  enclave, and `@maxwait(d)` bounds its wait.
- **BankElaborates**: `x = new[n] X()` becomes `main.x[0]` … `main.x[n-1]`. `@enclave` marks every
  member.
- **DeadlineFaultMarksReaction**: `@deadline_fault` on a reaction makes a missed deadline a
  fault for the supervisor. The deadline then has no handler.
- **SuperviseBuildsSupervisor**: a valid `@supervise(...)` on a `logical action s: Vector<Fault>`
  builds a supervisor. Banks expand to their members, in order. The attribute gives the strategy:
  scope, default directive, rules per fault kind, `restart_after`, `max_restarts`, `within`,
  watched watchdogs.

```lf
main reactor {
  a = new W()
  b = new[2] W()
  initial mode Up { }
  mode Down { }
  @supervise(children = "a, b", scope = "rest_for_one", restart_after = 5 ms, max_restarts = 3,
    within = 1 sec, watch = "a.wd, b.wd", on_watchdog_expired = "reset(Down)", on_crashed = "resume")
  logical action sup: Vector<Fault>
}
```

```mermaid
flowchart TB
  sup["supervisor sup<br/>rest_for_one, 3 restarts / 1 sec"] --> a["main.a"]
  sup --> b0["main.b[0]"]
  sup --> b1["main.b[1]"]
  sup -. watches .-> wd["main.a.wd, main.b[0].wd, main.b[1].wd"]
```

The same program in the Scala DSL:

```scala
final class Top extends Reactor:
  val a = child(W())
  val b = bank(2)(_ => W())
  val sup = supervise(
    Strategy(RestartScope.RestForOne, restartDelay = 5.ms, maxRestarts = 3, within = 1.sec),
    (a +: b.members)*
  )
```

## Invariants

- **LevelsFollowDataPath**: an undelayed dependency goes to a higher level.
- **LoopVerdictAgreesWithDsl**: for any random network, the validator finds a causality loop
  exactly when the Scala DSL assembly of the same network does (300 cases per family).
- **ElaborationAgreesWithDsl**: for any random network, the elaborated LF and the Scala DSL give
  the same levels, precedence edges and connections (300 cases per family).

## Deviations from upstream

- Loops are found by assembling the elaborated program with the runtime's precedence graph.
  Upstream `checkConnection` uses a topology pass of `lfc`. The verdict is the same; the message
  differs (`causality loop`).
- A watchdog handler may only schedule actions. The upstream grammar allows outputs and mode
  transitions too. The Scala runtime runs a handler outside a tag, where only scheduling an
  action is safe.
- `@supervise`, `@deadline_fault` and `@maxwait` on an enclave are own extensions. Upstream LF
  has no supervision; its `@maxwait` exists only on federates.
- Upstream `checkReactor` rejects enclaves in federated programs (C targets). This validator does
  not; the Scala runtime runs them (see [Enclaves](015-enclaves.md)).
