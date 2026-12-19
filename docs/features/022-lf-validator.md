# LF Validator and Elaborator

The validator checks an LF program before it runs or becomes Scala. It follows upstream
`LFValidator.java` (lf-lang f98cfbe) and uses its messages where they fit. It finds a missing or
unknown target, duplicate and reserved names, unknown names, wrong kinds of triggers, sources and
effects, wrong connection directions, ports with two writers, width mismatches, causality loops,
instantiation cycles, bad times, bad modes, unreset mode state, unused imports, bad watchdogs and
bad supervision attributes. The elaborator turns the reactor classes into reactor instances. Then the
runtime's own `Assembly` computes levels and finds loops. So the tools and the runtime cannot
disagree: they run the same code.

| Artefact | Path |
|---|---|
| Spec | [`specs/022-lf-validator.allium`](../../specs/022-lf-validator.allium) |
| Scenarios | [`features/022-lf-validator/`](../../features/022-lf-validator/) |
| Code | `modules/lf/src/reactors/tools/Validator.scala` (`Validator.validate`), `Elaborator.scala` (`Elaborator.assemble`, `Elaborator.maxwaitOf`, `Elaborator.onUnhandledFaultOf`), `SupervisionLf.scala` (`SupervisionLf.parse`), `modules/core/src/reactors/Assembly.scala` (`Assembly.of`) |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Precedence Graph](../../wiki/reactors/precedence-graph.md), [Deterministic Supervision](../../wiki/project/deterministic-supervision.md) |
| Upstream | [`LFValidator.java` excerpts](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md) |

## The pipeline

```mermaid
flowchart LR
  text["LF text"] -->|LfParser| ast["AST (LfProgram)"]
  ast --> checks["Validator: names, directions,<br/>time units, modes, watchdogs,<br/>@supervise, @maxwait,<br/>@on_unhandled_fault"]
  ast --> elab["Elaborator: instances,<br/>banks, enclaves, supervisors"]
  elab --> asm["Assembly.of<br/>(runtime code)"]
  asm --> levels["levels, causality loops,<br/>widths"]
  checks --> diags["Diagnostics<br/>(error | warning)"]
  levels --> diags
```

A `Diagnostic` has a severity, a message, the file and the position. The `lfs check` command
prints them.

## Validation rules

The checks run in this order. A cycle in the instantiation graph stops the checks before
elaboration (elaboration would not end); any error stops them before the assembly.

```mermaid
flowchart TB
  file["file: target, main reactors,<br/>class names"] --> imports["imports: unused classes,<br/>imported cycles"]
  imports --> cycles["instantiation graph:<br/>cycles"]
  cycles --> cls["per class: ports of main, parameters,<br/>names, instances, times, actions,<br/>reactions, connections, modes"]
  cls -->|no error, no cycle| elab["elaboration + Assembly.of:<br/>causality loops, widths"]
```

File and classes (upstream `checkModel`, `checkTargetDecl`, `checkReactor`):

- **MissingTargetIsError**: `Target declaration is required in .lf files.`
- **UnknownTargetIsError**: `Unrecognized target: Fortran`. Known: the upstream targets and
  `Scala`.
- **MultipleMainReactorsIsError**: `Multiple definitions of main or federated reactor.`
- **DuplicateReactorClassIsError**: `Duplicate Reactor 'A'`.
- **UnnamedReactorIsError**: `Reactor must be named.` (only a main or federated reactor may be
  unnamed).
- **MainReactorHasNoPorts**: `Main reactor cannot have inputs.` / `... outputs.`

Names (Xtext NamesAreUnique, upstream `checkName` and `checkMode*Namespace`):

- **DuplicateNameIsError**: every named declaration of a class (inputs, outputs, timers,
  actions, parameters, instances, state variables, watchdogs, methods, modes), mode members
  included, has its own name. `Duplicate Variable 'x' in Reactor 'R'`; in a mode
  `Duplicate state variable 's'. (State variables are currently scoped on reactor level not
  modes)` (also for timers, actions, instantiations); a clash with a base class
  `Cannot extend B due to the following conflicts: x.`
- **ReservedNameIsError**: no name starts with `__`; with `target Scala`, no name is a member of
  `Reactor` (`name`, `parent`, `fqn`, ...).

Parameters and instances (upstream `checkParameter`, `checkInstantiation`):

- **ParameterNeedsDefault**, **ParameterDefaultIsNotParameter**: `Parameter must have a default
  value`, `Parameter cannot be initialized using parameter`.
- **UnknownReactorClassIsError**, **UnknownArgumentIsError**: `unknown reactor class Nope`,
  `A has no parameter q`.
- **MainReactorCannotBeInstantiated**: `Cannot instantiate a main (or federated) reactor: Lib`.
- **InstantiationCycleIsError**: `Instantiation is part of a cycle: A, B.` A class that contains
  itself, directly or through other classes or base classes.

Imports (upstream `checkImport`, `checkImportedReactor`):

- **ImportedCycleIsError**: `Imported reactor 'A' has cyclic instantiation in it.`
- **UnusedImportedClassIsWarning**, **UnusedImportIsWarning**: warnings `Unused reactor class: B`
  and, when no class of the import is used, `Unused import.`

Times (upstream `checkExpressionIsTime`, `checkConnection`):

- **BadTimeUnitIsError**: a time needs a known LF unit (`ns` … `weeks`, with `wk` as upstream
  `TimeUnit.WEEK`). `10 parsecs` is an error.
- **TimeNeedsUnit**: `Missing time unit` for a non-zero integer; `0` needs no unit.
- **UnknownTimeParameterIsError**, **TimeParameterMustBeTime**: a parameter used as a time
  exists and has the type `time`.
- **InvalidTimeValueIsError**: a string, a float or a list is no time.
- **AfterDelayNeedsTimeOrParameter**: `after {= ... =}` is an error.

Actions and state (upstream `checkAction`, `checkStateResetWithoutInitialValue`):

- **ActionNeedsOrigin**: ``Action must have modifier `logical` or `physical`.``
- **UnknownSpacingPolicyIsError**: `Unrecognized spacing violation policy: skip. Available
  policies are: defer, drop, replace, update.`
- **ResetStateNeedsInitialValue**: `reset state s: Int` without a value is an error.

Reactions (upstream `checkReaction`, `checkUnspecifiedTransitionType`):

- **ReactionWithoutTriggerIsWarning**: warning `Reaction has no trigger.`
- **ResetTriggerOutsideModeIsWarning**: `reaction(reset)` in a class that has no modes and is not
  instantiated in a mode.
- **MutationTargetIsWarning**: mutations run only on TypeScript and Scala.
- **UnknownReactionRefIsError**: `unknown trigger nope`, `unknown source nope`,
  `unknown effect nope`, `unknown mode Gone`.
- **ReactionRefKindIsChecked**: triggers are inputs, outputs of children, timers and actions;
  sources are inputs and outputs of children; effects are outputs, inputs of children, actions
  and modes. Upstream messages, for example `Cannot have an output of this reactor as a
  trigger: o`, `Cannot have an input of a contained reactor as a source: c.i`.
- **SourceAlreadyTriggerIsError**: `Source is already listed as a trigger: i`.
- **UnspecifiedTransitionIsWarning**: `-> M` without `reset(M)` or `history(M)`, to a mode where
  the two differ (state, timers, actions, delayed connections, or instances that have them).

Connections (upstream `checkConnection`):

- **UnknownPortIsError**: a connection end must name a port of this reactor or of a child.
  `a.nope -> b.out` gives `unknown port a.nope`.
- **ConnectionDirectionIsChecked**: data flows from left to right. The left side is an input of
  this reactor or an output of a child. The right side is an output of this reactor or an input
  of a child. `a.out -> b.out` is an error.
- **WidthMismatchIsWarning**, **IteratedWidthMustDivide**: warnings `Left width 2 does not match
  right width 3` and, for `(a)+ -> b`, `Left width 2 does not divide right width 3`. The widths
  come from literals, the instance's arguments and parameter defaults; an unknown width gives no
  warning. (The runtime rejects an iterated connection whose right width is not a multiple; see
  [Banks and Multiports](011-banks-and-multiports.md).) The warnings have the kinds
  `width-mismatch` and `width-not-multiple` ([Warnings](033-warnings.md)).
- **WidthWarningReportedOnce**: the width check and the assembly of the elaborated program find
  the same mismatch, also once per elaborated class that contains it. The validator reports it
  once, at the connection: the first diagnostic of a kind at one position stays.
- **PortAlreadyEffectIsError**, **PortDrivenTwiceIsError**: a port has one writer.
  `Cannot connect: Port named 'out' is already effect of a reaction.` and `... may only appear
  once on the right side of a connection.` Writers in two different modes of the reactor do not
  conflict: only one mode is active.
- **UnknownSerializerIsError**: `serializer "json"` gives `Serializer can be [NATIVE, ROS2,
  PROTO, CUSTOM]` (any case; Python accepts any name). Which serializers the Scala generator
  supports: [LF to Scala Generator](023-lf-scala-generator.md).
- **CausalityLoopIsError**: a cycle of reactions and ports without delay is a causality loop.
  An `after` delay on the cycle breaks it.

```mermaid
flowchart LR
  subgraph Box
    in(["in"])
    subgraph A["initial mode A"]
      c1["in -> sink.in"]
    end
    subgraph B["mode B"]
      c2["src.out -> sink.in"]
    end
  end
  in --> c1 --> sk(["sink.in"])
  c2 --> sk
  note["one writer per active mode: valid"] -.- sk
```

Modes (upstream `checkInitialMode`, `checkMissingStateResetInMode`):

- **InitialModeCountIsChecked**: `Every modal reactor requires one initial mode.`, `A modal
  reactor can only have one initial mode.`
- **StateNotResetIsError**: a mode entered with `reset` (or `-> M`) resets its state: each
  state variable is `reset state`, or the mode has a `reaction(reset)`. A history entry needs
  nothing.
- **ContainedStateNotResetIsError**: the same for the state of instances in the mode, through
  all contained classes: `This reactor contains state variables that are not reset upon mode
  entry: s in R.`

Watchdogs and attributes:

- **WatchdogEffectMustBeAction**: a watchdog handler may only schedule actions.
- **BadSuperviseAttributeIsError**: each problem of `@supervise(...)` is an error: unknown child,
  unknown directive, unknown scope, unknown mode, missing `children`, bad `max_restarts`.
- **MaxwaitNeedsEnclaveOrFederate**: `@maxwait(d)` needs `@enclave`, or an instance in a
  `federated reactor`.
- **UnhandledFaultPolicyNeedsFederate**: `@on_unhandled_fault(...)` on an instance outside a
  `federated reactor` is an error: `@on_unhandled_fault needs a federate`.
- **UnknownUnhandledFaultPolicyIsError**: on a federate the value is `"stop_federation"` (the
  default) or `"fail_federate"` ([019](019-feature-interplay.md)). Any other value, or a value
  that is not one string, is an error:
  `@on_unhandled_fault: unknown policy "fail"; expected "fail_federate" or "stop_federation"`.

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
final class W extends Reactor:
  val wd: Watchdog^ = watchdog(10.ms)(())
  reaction(startup).effects(wd)(wd.start())

final class Top extends Reactor:
  val a: W^ = child(W())
  val b: Bank^ = bank(2)(_ => W())
  val up: Mode^ = initialMode
  val down: Mode^ = mode
  val sup: LogicalAction[Vector[Fault]]^ = superviseNamed(
    "sup",
    Vector(a) ++ b.members, // banks expand to their members, in order
    Strategy(
      RestartScope.RestForOne,
      rules = Vector(
        FaultKind.WatchdogExpired -> Directive.Switch(down.reset),
        FaultKind.Crashed -> Directive.Resume
      ),
      restartDelay = 5.ms,
      maxRestarts = 3,
      within = 1.sec,
      watched = b.watchdogsNamed("wd")
    ).watch(a.wd)
  ).faults
```

## Invariants

- **LevelsFollowDataPath**: an undelayed dependency goes to a higher level. For any random
  network (300 cases per family), a reaction that writes a port has a lower level than every
  reaction that reads a port reached from it over undelayed connections.
- **LoopVerdictAgreesWithDsl**: for any random network, the validator finds a causality loop
  exactly when the Scala DSL assembly of the same network does (300 cases per family). Both
  sides use the runtime's `Assembly`, so the verdict is also compared with an oracle that does
  not: a cycle of the precedence graph built from the network spec
  (`RandomNetworks.expectedLevels`).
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
- `@on_unhandled_fault("stop_federation" | "fail_federate")` on a federate is an own extension
  with no upstream equivalent. It carries the DSL's per-federate `OnUnhandledFault`
  ([019](019-feature-interplay.md)). Upstream has no choice: a reactor-c federate with a fatal
  error always fails alone (`fail_federate`).
- Upstream `checkReactor` rejects enclaves in federated programs (C targets). This validator does
  not; the Scala runtime runs them (see [Enclaves](015-enclaves.md)).
- Names: upstream (Xtext NamesAreUnique) has two clusters per reactor: "Variable" (inputs,
  outputs, timers, actions, parameters, instances) and the rest (state variables, watchdogs,
  methods, modes); a state variable and an input may share a name upstream. Here all named
  declarations of a class share one scope: the Scala target makes one member of one class for
  each of them, so a clash would not compile.
- Reserved names: upstream checks the reserved words of each target language. Here `target
  Scala` reserves the members of `Reactor` (the generator also rejects them); Scala keywords are
  allowed (the generator quotes them with backticks). The `__` prefix is checked for every target.
- Times: the time checks leave target code as a time (`timer t(0, {= 10.ms =})`) to the Scala
  compiler, as upstream does for C++; upstream rejects it for the other targets (`Invalid time
  value.`). But elaboration cannot evaluate it: **UnevaluatedTimeIsError** reports
  ``cannot evaluate `10.ms` as a time`` (owner decision 2026-12-19; it was a warning that used 0,
  which changes the timing). An `after` delay must still be a time or a parameter, as upstream.
- Widths: upstream infers widths with parameter defaults only, so an instance that sets a width
  parameter can get a false warning. Here the instance's literal arguments count too.
- `StateNotResetIsError` and `ContainedStateNotResetIsError` are errors, as upstream (not
  warnings).
- Not checked: the main reactor name against the file name (`LfProgram.fromString` texts have no
  file name), target properties, host addresses, preambles, missing types (`Input must have a
  type.`: Scala infers no port type, but the generator needs one), unknown attributes, and
  target-specific checks (C enclaves and types, C++ `preamble`, Python types, TypeScript
  `actions`).
- Ports in a mode: the grammar has no port among the members of a mode, so this is a parse error
  ([LF Parser](020-lf-parser.md)); the validator has no such check.
