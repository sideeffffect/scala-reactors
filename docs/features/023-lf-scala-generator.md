# LF to Scala Generator

`lfs gen-scala` turns an LF file with `target Scala` into Scala source. The source uses the
capability DSL of this project (`reactors.cap`, [Safe DSL](034-safe-dsl.md)). Each LF reactor class becomes a Scala class; the main reactor gets a
`<Name>Main` object with a `main` method. Federations, enclaves and supervisors have their own
forms. LF has no Scala target upstream: this generator and its conventions are own work.

| Artefact | Path |
|---|---|
| Spec | [`specs/023-lf-scala-generator.allium`](../../specs/023-lf-scala-generator.allium) |
| Scenarios | [`features/023-lf-scala-generator/`](../../features/023-lf-scala-generator/) |
| Code | `modules/lf/src/reactors/tools/ScalaGenerator.scala` (`ScalaGenerator.generate`, `Options`), `SupervisionLf.scala` |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Federation Implementation](../../wiki/project/federation-implementation.md), [Deterministic Supervision](../../wiki/project/deterministic-supervision.md) |

## What is generated

```mermaid
flowchart LR
  lf["Pipeline.lf<br/>target Scala"] --> gen["ScalaGenerator.generate<br/>(Options: runtime, package)"]
  gen -->|errors| diags["Diagnostics"]
  gen -->|no errors| src["package p<br/>class Src, class Dst<br/>class Pipeline<br/>object PipelineMain"]
  src --> main["PipelineMain.main →<br/>runtime.LfMain.run(program(), config, args.toList)"]
```

```lf
target Scala
reactor Src { output out: Int  reaction(startup) -> out {= out.set(1) =} }
reactor Dst { input in: Int  reaction(in) {= () =} }
main reactor Pipeline { s = new Src()  d = new Dst()  s.out -> d.in }
```

```scala
// Generated from <input>.lf by reactors-lf. Do not edit.
package my.pkg

import language.experimental.safe
import language.experimental.separationChecking
import language.experimental.saferExceptions
import reactors.cap.*

class Src() extends Reactor, Src.Body

object Src:
  trait Body extends Reactor:
    val out: Output[Int]^ = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(1)
    }

class Dst() extends Reactor, Dst.Body

object Dst:
  trait Body extends Reactor:
    val in: Input[Int]^ = inputNamed[Int]("in", "Int")
    reaction(in) {
      ()
    }

class Pipeline() extends Reactor, Pipeline.Body

object Pipeline:
  trait Body extends Reactor:
    val s: Src^ = childNamed("s", Src())
    val d: Dst^ = childNamed("d", Dst())
    connect(s.out, d.in)

object PipelineMain:
  val config: RunConfig = RunConfig()
  def program(): Pipeline = Pipeline()
  def main(args: Array[String]): Unit = my.runtime.LfMain.run(program(), config, args.toList)
```

Every generated file is compiled in safe mode (feature 033): no casts, no I/O, no hidden mutable
state, and a reaction body that keeps its context does not compile. Each port, action, state and
supervisor field has an explicit type (`Output[Int]^`, `State.Of[T, this.type]^`): safe mode cannot
infer some of them (a `Vector` element type gives "needs an explicit type"), and a child or a
federate needs one too (the inferred type has its own root capability:
[compiler issues](../../wiki/scala/capture-checking-compiler-issues.md) P3-F10). The `main` method passes `args.toList`:
an `Array` is mutable, so safe code cannot pass it on.
Each file also imports `language.experimental.separationChecking`: a received message is
read-only; `in.take` copies it and `out.give(v)` sends without a copy (034).
It also imports `language.experimental.saferExceptions`: a body cannot throw a checked exception
(LF has no `throws`), unless it catches it itself (034 `UndeclaredThrowRejected`).

### The capability DSL in generated code

The compiler checks each reaction against what it declares; then the engine skips the run-time
checks for it ([Safe DSL](034-safe-dsl.md)). The generator fills in what LF does not say:

- **State**: LF has no state declarations on reactions. The generator infers them from the body:
  `s.set`, `s.update`, `s.modify` and `s := v` are writes; any other use of the name is a read
  (`.reads(s)`, `.writes(s)`). A local that shadows a state name counts (over-approximation).
- **Channels**: a channel view `x(i)` is read-only. `x(i).set(v)` becomes `x.set(i, v)`. A bank
  port `b.p` is one view `` `b.p` `` (declared once, before its first use); `b(i).p.set(v)`
  becomes `` `b.p`.set(i, v) ``, `b(i).p(j).set(v)` becomes `` `b.p`.set(i, j, v) ``, `b(i).p`
  becomes `` `b.p`(i) `` (or `` `b.p`.member(i) `` for a multiport), and `b.width` becomes a plain
  `Int` field `` `b#width` ``. `setMode(M)` becomes `M.reset.set()` (`M.history.set()` for a
  history transition).
- **Methods and preambles**: a body cannot call a method of its own reactor (the call needs the
  whole reactor). LF methods and reactor preambles go to the companion object of the class; the
  class imports their names.
- **Mutations** are dynamic reactions (`dynamicReaction().trigger(t).write(s).mutation { }`):
  what they create and connect is known at run time only, so the engine checks them.
- **The same field of two children** in one declaration (`-> r1.in, r2.in`): one call each
  (`.effects(r1.in).effects(r2.in)`); in one call the separation checker reports them as
  overlapping (a false positive, compiler issue F5).
- **LF export**: when the Scala body text differs from the LF code, the reaction records the LF
  code (`.withLfSource("code", ...)`), so `gen-lf` gives back the LF code
  ([LF Exporter](024-lf-exporter.md)).

## Rules

- **NonScalaTargetIsRejected**: only `target Scala` is generated. `target C` is an error.
- **ScalaSourceIsEmitted**: with `target Scala` and no errors, the source has the package of the
  request, one class per reactor class and the main object. With any error there is no source.
- **FederatedReactorBecomesFederation**: `federated reactor X at host { }` becomes
  `class X() extends Federation(Coordination.Y, Host(...))`. The target property `coordination`
  gives `Y`; it is not written again as a target property.
- **CoordinationDefaultsToCentralized**: without the property, `Y` is `Centralized`, as upstream LF.
- **FederateKeepsHostAndMaxwait**: `@maxwait(10 ms) s = new Src() at user@10.0.0.2:15101;`
  becomes `val s: Federate[Src] = federateNamed[Src]("s", Src(), Host("10.0.0.2", 15101),
  Some(10.ms))`. The user part is
  ignored. `@maxwait(forever)` and no `@maxwait` give `None`; no `at` gives `Host.local`.
- **FederateKeepsUnhandledFaultPolicy**: `@on_unhandled_fault("fail_federate") a = new A()` in a
  federated reactor becomes `federateNamed[A]("a", A(), Host.local, None, onUnhandledFault =
  OnUnhandledFault.FailFederate)` ([019](019-feature-interplay.md)). `"stop_federation"` and no
  attribute leave the argument out (the default).
- **TardyHandlerIsGenerated**: `tardy {= =}` after a reaction body becomes `.tardy { }`.
- **PhysicalAttributeGivesPhysicalTime**: `@physical reaction(t)` becomes
  `reaction(t).withPhysicalTime`; its body may call `physicalNow`, `sleep`, `checkDeadline`.
- **StpHandlerIsTardy**: `STP(v) {= h =}` and `STAA(v) {= h =}` (upstream keeps them for backward
  compatibility) also become `.tardy { h }`. The value `v` goes to the links (below).
- **FederationHoldsOnlyFederates**: a federated reactor holds federates, connections, preambles
  and methods. A reaction, port, state, timer or action there is an error.
- **BankOfFederatesIsError**: `a = new[2] A()` in a federated reactor is an error.
- **EnclaveMaxwaitIsGenerated**: `@enclave @maxwait(20 ms) a = new A()` becomes
  `enclaveNamed("a", A(), Some(Duration.nanos(20000000L)))`; a bank becomes `enclaveBankNamed`.
- **SuperviseIsGenerated**: `@supervise(...)` on a logical action becomes
  `superviseNamed("sup", Vector(a) ++ b.members, Strategy(...))`; the watched watchdogs of a bank
  are `b.watchdogsNamed("wd")`. A bad attribute is an error.
- **PhysicalActionImpliesKeepalive**: a physical action anywhere in the program (also in an
  imported file or a mode) and no `keepalive` target property: the config gets
  `keepalive = true` and the generator reports the info (not a warning, see
  [Warnings](033-warnings.md))
  `Setting keepalive to true because of the physical action a.` (as lfc,
  `GeneratorUtils.accommodatePhysicalActionsIfPresent`, for the C, Python and TS targets).
  A connection between enclaves does not count, as in lfc: lfc runs this check before
  `CEnclavedReactorTransformation` adds the library reactor `_EnclaveConnection` and its
  physical action ([raw](../../raw/lingua-franca/2026-12-06-lfc-generator-order-keepalive-enclaves.md);
  [Enclaves](015-enclaves.md)).
- **KeepaliveFromTarget**: an explicit `keepalive` property is kept as it is, also `false`,
  and there is no warning (not in a federated program).
- **FederatedProgramKeepsAlive**: a federated program always gets `keepalive = true`, also over
  an explicit `keepalive: false`, without a warning (lfc `FedGenerator.doGenerate`: "otherwise a
  federate could exit simply because it hasn't received any messages";
  [raw](../../raw/lingua-franca/2026-12-06-lfc-federated-keepalive.md)). A federate then never
  starves: it ends at the timeout or a stop, as in reactor-c (see
  [Decentralized Federation](016-federation-decentralized.md)).

```mermaid
flowchart TD
  f{"federated<br/>reactor?"} -- yes --> fed["RunConfig(keepalive = true)<br/>no warning, as lfc"]
  f -- no --> k
  k{"target property<br/>keepalive?"} -- set --> keep["RunConfig(keepalive = value)<br/>no warning"]
  k -- not set --> p{"physical action<br/>in the program?<br/>(an enclave connection<br/>does not count)"}
  p -- yes --> auto["RunConfig(keepalive = true)<br/>info (lfc: a warning)"]
  p -- no --> off["RunConfig()<br/>keepalive off"]
```

The runtime DSL does not do this: a Scala program sets `RunConfig(keepalive = true)` itself, as
in reactor-cpp and reactor-rs (see [Physical Actions](007-physical-actions.md)).

Invariant **SourceUsesRequestedPackage**: the source declares the package of the request.

## Warnings and `@allow`

A warning fails generation (exit code 1, no source): the generator's own warnings and the
validator's. An `@allow("id", ...)` on the statement allows it. The assembly kinds of an `@allow`
on a connection go to the runtime, because the runtime assembles the program again:

```lf
@allow("width-mismatch")
a.o -> b.i
```

```scala
connect(a.o, b.i, allow = Set(Warning.WidthMismatch))
```

See [Warnings](033-warnings.md) (rules **WarningFailsTool**, **GeneratorPassesAllow**).

## Federations

```lf
target Scala { coordination: decentralized }  // without it: centralized, as LF

federated reactor Fed at 10.0.0.1:15100 {
  @maxwait(10 ms) s = new Src() at user@10.0.0.2:15101;
  @maxwait(forever) d = new Dst() at [::1]:15102;
  @absent_after(forever) s.out -> d.in after 5 ms
}
```

```mermaid
flowchart LR
  subgraph Fed["Fed: Federation(Decentralized, Host(10.0.0.1, 15100))"]
    s["s: Src<br/>Host(10.0.0.2, 15101)<br/>maxwait 10 ms"]
    d["d: Dst<br/>Host(::1, 15102)<br/>maxwait None"]
  end
  s -- "link(after 5 ms,<br/>absentAfter = Forever)" --> d
```

### Links between federates

- **PhysicalLinkKeepsAfter**: `s.out ~> d.in after 100 ms` becomes
  `linkPhysical(s.out(_.out), d.in(_.in), Some(100.ms))`. The receiver tags the value with its
  physical time plus 100 ms (`Engine.deliverRemote`).
- **AbsentAfterOnPhysicalLinkIsError**: `@absent_after` on a physical link is an error: the
  receiver never waits for a physical link.
- **ExplicitAbsentAfterIsKept**: `@absent_after(7 ms)` gives `absentAfter = 7.ms`.
  `@absent_after(0)` counts as no attribute, as upstream.
- **StpValueIsAbsentAfterFallback**: without `@absent_after` and with decentralized
  coordination, the link gets the largest STP/STAA value of the reactions that trigger on or
  read its destination port, in the federate and in the children that the port feeds (upstream
  `FedASTUtils.findMaxSTAA`). A parameter takes the instance's argument, else its default.
- **UnsupportedSerializerIsError**: a link uses the `Codec` in scope, which is upstream's
  `native` (or `custom`) serializer. `serializer "proto"` and `"ros2"` are errors. A serializer on
  a connection inside a federate is a warning (upstream ignores it).

```mermaid
flowchart LR
  s["s: Slow<br/>sends at tag 0<br/>after 300 ms"]
  w["w: Waits<br/>@maxwait(0)<br/>reaction(in) STP(2 s)"]
  n["n: NoWait<br/>@maxwait(0)<br/>reaction(in) STAA(0)"]
  s -- "link(absentAfter = 2 s)<br/>value on time" --> w
  s -- "link(absentAfter = 0)<br/>value tardy: handler runs" --> n
```

The scenarios also run generated programs: `modules/examples-common/lf/generator/*.lf` are built
by each family's examples module, like the programs of [Examples](027-examples.md).
`PhysicalLinkAfter.lf` checks that the value of a physical link gets the tag of its arrival plus
100 ms (at least 100 ms, before the 1 s timeout); `StpFallback.lf` is the program in the chart:
`w` waits for the slow sender, `n` does not and runs its STAA handler. Both depend on physical
time by nature. Their margins (900 ms for the arrival, 300 ms for `n` to pass tag 0, 1.7 s for
`w`) are wide because a cold JVM under CPU load lagged more than the first margins (200 ms and
50 ms) on 2026-12-06.
`FailingFederate.lf` runs in fast mode: `f` (with `@on_unhandled_fault("fail_federate")`) throws at
10 ms and fails alone, while `c` counts to the 50 ms timeout. With `"stop_federation"` the run
stops at the fault, so the scenario fails (checked 2026-12-06).

The generated `main` calls `LfMain.runFederation`: without flags all federates run in one process
(in memory); `--rti` or `--federate <i|name>` runs one node over TCP at the `at` addresses.

## Deviations from upstream

- LF methods cannot read or write the reactor's state: they go to the companion object (a body
  cannot call a method of its own reactor under capture checking). Upstream methods may use state.
- Target code changes where the capability DSL needs it: no `Mutation.` (it is `Mut.`), a reactor
  held in state is deleted with `Mut.deleteChild`, and a lambda over a value whose type holds a
  reactor does not compile (`match` and loops instead; compiler issue P3-F8).
- `@physical` on a reaction is an attribute of this project. A reaction without it cannot read
  physical time or sleep (034): upstream lets every reaction do that.
- A bank of federates is an error. Upstream allows it (test `C/federated/DistributedBank.lf`).
- A federated reactor holds only federates and connections. Upstream
  (`FedValidator.validateFederatedReactor`) also allows top-level reactions that touch the ports
  of one federate. A Scala `Federation` has no reactions, so they are an error.
- Multiports and banks on a link between federates are errors; upstream allows them.
- `@supervise`, `@deadline_fault` and `@maxwait` on an enclave are own extensions.
- `@on_unhandled_fault("fail_federate")` on a federate is an own extension with no upstream
  equivalent. It gives the DSL's `OnUnhandledFault.FailFederate`; upstream federates always fail
  alone.
- Serializers: the runtime has one serialization, the `Codec` in scope; it stands for upstream
  `native` and `custom`. `proto` and `ros2` are errors. Upstream ignores a serializer on a
  connection that is not between federates; here it is a warning.
- The keepalive notice is an info, not a warning as in lfc (owner decision 2026-12-19,
  [Warnings](033-warnings.md)).
- `@absent_after` on a physical link is an error. Upstream ignores it: a physical link does not
  hold back the receiver.
- In-memory programs without a file name (`LfProgram.fromString` with its default name) give an
  unnamed main reactor the class name `<input>`, which is not valid Scala. Real files have a name.
