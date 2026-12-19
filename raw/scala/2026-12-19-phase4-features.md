# Phase 4: features 1:1:1 for the capability DSL: decisions, test infrastructure, compiler notes

> Source: first-hand implementation on scala-reactors (branch docs/safe-scala-capture-checking-research), Scala 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, Mill 1.4.0, session log; probes with temporary scenarios (`features/999-probe`, deleted) through `reactors.Compile.errors`; upstream search with `gh search issues --repo scala/scala3` (read only)
> Collected: 2026-12-19
> Published: 2026-12-19

Phase 4 puts the phase 2b/3 changes of the capability DSL into the specs (Allium), the documents
and the Gherkin scenarios, 1:1:1, on both families.

## Where each new concept went (no new feature number)

Each concept refines an existing feature, so no new `NNN-name` was made:

| Concept | Feature | New rules / invariants |
|---|---|---|
| State per reaction (`reads`/`writes`, owner type) | 002 | `StaticAccessCheckedAtCompileTime`, `ReadOnlyStateWriteRejected`, `ForeignStateDeclarationRejected` |
| Relaxed priority edges, `par`, level-parallel assembly | 004 | `PriorityEdgeRelaxed`, `ParOverlapRejected`, `ParOverlapRejectedAtAssembly`, invariant `LevelsAreSeparate` |
| Split views, bank views | 011 | `SplitGivesChannelViews`, `SplitConsumesMultiport`, `ChannelViewIsReadOnly`, `BankViewSelectsPort`, `OneViewPerBankPort` |
| `Mut`, consume on delete | 012 | `StaticMutationChangesDeclared`, `DeletedReactorConsumed` |
| Static watchdog use | 014 | `StaticWatchdogUseChecked` |
| Reference traces under relaxed edges | 028 | comment on `RunMatchesReference`, deviation |
| Federate connections, `Program.of` freeze, context kinds | 034 | `FederateConnectionRejected` (split from `ConnectionLevelRejected`), `ProgramFrozenByOf`, `ContextKindRejected` |
| Cast to an undeclared `Uses` in safe mode | 035 | `CapabilityCastRejected` |

Pattern for a rule whose proof moved from run time to compile time: the spec keeps the run-time
rule (for `dynamicReaction`, dynamic mutations and code without safe mode) and adds a static rule
`when: Compiled(source)` that creates a `Compilation` with the error fragment. The scenario of the
static rule compiles a source in the step (`the capture-checked source:` / `the safe source:` /
`the separation-checked source:`, then `When the source is compiled`).

## Compile-time scenarios use the dotty Driver, not `typeCheckErrors`

The brief proposed `scala.compiletime.testing.typeCheckErrors`. It stops after the typer, so it
misses every capture-checking and separation-checking error (they come from the `cc` phase,
after typer). The steps use `reactors.Compile.errors` (in `core.test`), which runs the dotty
`Driver` with `StoreReporter` through all phases on the test classpath (`COMPILE_CLASSPATH`).

Caution: the compiler stops at the first phase with errors. A source with a typer error shows no
capture error. When fixing a document example, new capture errors can appear after the typer
errors are gone (seen with 022 and 024).

## `DocExamplesSuite` and `DocGeneratedExamplesSuite`

- `features.test` `DocExamplesSuite` compiles every ```scala block of `docs/features` that has
  `extends Reactor`, no `// error:`, no `...`, and does not start with `package` (after `//`
  lines). Blocks of one document share a package `docs_NNN`, so a later block can use a reactor of
  an earlier one. It adds `import language.experimental.captureChecking` and
  `import reactors.cap.*`. The `pending` list is empty since phase 4.
- `DocGeneratedExamplesSuite` (abstract in `features.test`, one subclass per family in the
  family's `Glue.scala`, because the LF parser is per family): a ```scala block that starts with
  `package` is generated code and must equal `ScalaGenerator.generate` of the ```lf block before
  it (runtime package `my.runtime`). The runtime is not on the `features.test` classpath, so the
  check is equality, not compilation; the `examples-*` modules compile generated code.

## Compiler notes (capture inference)

### N1: a named argument is lifted to a `val` and loses the lower bound (upstream #27565)

```scala
// fails: Type argument reactors.cap.Watchdog^'s1 does not conform to lower bound
//        reactors.cap.Watchdog^{Top.this.a.wd}
Strategy(RestartScope.RestForOne, maxRestarts = 3,
  watched = Vector(a.wd) ++ b.watchdogsNamed("wd"))
// compiles: the same expression as a positional argument (the generator's form)
Strategy(RestartScope.OneForOne, Directive.Restart, Vector(), Duration.nanos(0L), 1,
  Duration.nanos(5000000000L), Vector(a.wd) ++ b.watchdogsNamed("wd"))
```

Cause: with named arguments out of order, the compiler lifts each argument into a local `val`.
The `val`'s type is inferred before the lower bound `B >: A` of `++` is checked, so it lacks
`a.wd`. Same mechanism as scala/scala3#27565 (open, 2026-12-19): `val l2 = File() :: l` is
rejected for `l: List[File^{x}]`. Workaround in docs/features/022: `Strategy(...).watch(a.wd)`.
The LF generator emits positional arguments, so generated code is not affected.

### N2: a `match` statement in a class body takes the first arm's capture-set type argument

```scala
import language.experimental.captureChecking
class F
class Box[C^](val x: Int)
def mk(f: F^): Box[{f}]^{f} = Box[{f}](1)
class G(k: Int):
  val f1: F^ = F()
  val f2: F^ = F()
  k match            // error: Found: Box[CapSet^{G.this.f2}]^{G.this.f2}
    case 1 => mk(f1) //        Required: Box[CapSet^{G.this.f1}]^{G.this.f1}
    case _ => mk(f2)
```

- The same `match` in a `def` body compiles. An `if`/`else` with the same arms in the class body
  compiles. So only a `match` that is a statement of a class body (template) is affected.
- In the project: `KeptEdge` (`PrecedenceStepsPrograms.scala`) picks one of several
  `reaction(startup)...` declarations by `kind match`; each arm has another
  `Reaction[CapSet^{...}, Any]` type. Workaround: each arm is `val _ = reaction(...)`, so the
  arms are `Unit`.
- Upstream search (read only, 2026-12-20): `gh search issues --repo scala/scala3` with "capture
  checking class body statement match", "CC: template statement", "capture set type argument
  match arms", "match in class body capture", "CC: match expression in class body", "capture
  checking match" (open), "CC: match type mismatch" (open), "capture checking statement position";
  `gh search prs` "capture checking match". None found that matches; nearest: #27724 (match type
  does not reduce, unrelated), #27738 (extractor binder types, unrelated).
