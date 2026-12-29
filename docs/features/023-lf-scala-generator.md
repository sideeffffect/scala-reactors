# LF to Scala Generator

`lfs gen-scala` turns an LF file with `target Scala` into Scala source. The source uses the
runtime DSL of this project. Each LF reactor class becomes a Scala class; the main reactor gets a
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
  src --> main["PipelineMain.main →<br/>runtime.LfMain.run(program(), config, args)"]
```

```lf
target Scala
reactor Src { output out: int  reaction(startup) -> out {= (s, _) => (s, out := 1) =} }
reactor Dst { input in: int  reaction(in) {= (s, _) => (s, Effects.none) =} }
main reactor Pipeline { s = new Src()  d = new Dst()  s.out -> d.in }
```

```scala
package my.pkg
class Src() extends Reactor, Src.Body
object Src:
  type Shape[S] = reactors.Rec
  trait Body extends Reactor:
    type S <: Src.Shape[S]
    val out = Output.named[Int]("out", "int")
    override def initial: S = reactors.Rec.of[S]()
    override def outputs: Vector[reactors.PortDecl[?]] = super.outputs ++ Vector(out)
    override def reactions: Vector[reactors.Reaction[S]] = super.reactions ++ Vector(
      reactors.Reaction.of[S](Vector(startup), Vector(), Vector(out), None, None,
        reactors.Body.Pure[S]({ (s, _) => (s, out := 1) }, " (s, _) => (s, out := 1) "))
    )
class Pipeline() extends Reactor, Pipeline.Body
object PipelineMain:
  def program(): Pipeline = Pipeline()
  def main(args: Array[String]): Unit = my.runtime.LfMain.run(program(), config, args)
```

## Rules

- **NonScalaTargetIsRejected**: only `target Scala` is generated. `target C` is an error.
- **ScalaSourceIsEmitted**: with `target Scala` and no errors, the source has the package of the
  request, one class per reactor class and the main object. With any error there is no source.
- **FederatedReactorBecomesFederation**: `federated reactor X at host { }` becomes
  `class X() extends Federation(Coordination.Y, Host(...))`. The target property `coordination`
  gives `Y`; it is not written again as a target property.
- **CoordinationDefaultsToCentralized**: without the property, `Y` is `Centralized`, as upstream LF.
- **FederateKeepsHostAndMaxwait**: `@maxwait(10 ms) s = new Src() at user@10.0.0.2:15101;`
  becomes `reactors.Federate.named("s", Src(), Host("10.0.0.2", 15101), Some(10.ms))`. The user part is
  ignored. `@maxwait(forever)` and no `@maxwait` give `None`; no `at` gives `Host.local`.
- **FederateKeepsUnhandledFaultPolicy**: `@on_unhandled_fault("fail_federate") a = new A()` in a
  federated reactor becomes `reactors.Federate.named("a", A(), Host.local, None, onUnhandledFault =
  OnUnhandledFault.FailFederate)` ([019](019-feature-interplay.md)). `"stop_federation"` and no
  attribute leave the argument out (the default).
- **EmptyBodyIsIdentity**: an empty body (`{= =}`, only white space inside) of a reaction, a
  deadline handler or a tardy handler becomes the identity
  `reactors.Body.Pure[S]({ (s, _) => (s, reactors.Effects.none) }, " ")`: the state is unchanged
  and there are no effects. An empty mutation body becomes `(s, _) => (s, reactors.Mutation.unit)`.
  The source string keeps the LF text. Upstream, an empty body is a reaction that does nothing; a
  literal `{ }` would not type-check as a body.
- **TardyHandlerIsGenerated**: `tardy {= h =}` after a reaction body becomes
  `.withTardy(reactors.Body.Pure[S]({ h }, ...))`.
- **StpHandlerIsTardy**: `STP(v) {= h =}` and `STAA(v) {= h =}` (upstream keeps them for backward
  compatibility) also become `.withTardy(...)` with `h`. The value `v` goes to the links (below).
- **FederationHoldsOnlyFederates**: a federated reactor holds federates, connections, preambles
  and methods. A reaction, port, state, timer or action there is an error.
- **BankOfFederatesIsError**: `a = new[2] A()` in a federated reactor is an error.
- **EnclaveMaxwaitIsGenerated**: `@enclave @maxwait(20 ms) a = new A()` becomes
  `reactors.Child.named("a", A(), enclave = true, maxwait = Some(Duration.nanos(20000000L)))`; a
  bank becomes `reactors.Bank.named("b", 2, enclave = true, maxwait = ...)`.
- **SuperviseIsGenerated**: `@supervise(...)` on a logical action becomes
  `reactors.Supervisor.named("sup", a.members ++ b.members, reactors.Strategy(...))` (listed in
  `supervisors`; the action `sup` is its `faults`). A bad attribute is an error.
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

### Execution time: `@wcet`

A body is pure: it cannot sleep (the functional DSL has no `sleep`,
[proposal](../../wiki/project/functional-dsl-proposal.md) D6). Execution time is a cost of the
platform. In LF it is the reaction attribute `@wcet`:

- **WcetIsBodyCost**: `@wcet(5 ms)` or `@wcet(work)` (`work` a time parameter of the class)
  records its source on the reaction (`.withLfSource("wcet", "work")`). The main object gets
  `cost(main)`: for each reaction with `@wcet`, by fully qualified name, the time, or the value of
  the parameter in that instance (so a command-line override reaches it). The generated `main`
  runs with `BodyTime.Virtual(cost(program))`: the driver waits the cost after the body, in real
  time, and `physicalNow` in the body is its start plus the cost. Programs without `@wcet` get no
  `cost` and run with `BodyTime.Real`.
- **BadWcetIsError**: `@wcet` without one time or the name of a time parameter is an error.

```mermaid
flowchart LR
  lf["@wcet(execution_time)<br/>reaction(startup) -> out"] --> r["Reaction ... .withLfSource(&quot;wcet&quot;, &quot;execution_time&quot;)"]
  lf --> c["Main.cost(main):<br/>main.s.reaction_1 → s.execution_time"]
  c --> m["LfMain.run(p, config, args,<br/>BodyTime.Virtual(cost(p)))"]
  m --> d["driver: body, then waits the cost"]
```

The feature steps run LF programs as their generated `main` does (`Examples.bodyTimeOf`).
Examples: `LogicalExecutionTime.lf` (`@wcet(work)`), `inheritance/InheritedDeadline.lf`,
`parameters/CommandLineDeadline.lf` (`@wcet(execution_time)`), `generator/StpFallback.lf`
(`@wcet(300 ms)`), the two enclave conformance programs (`@wcet(10 ms)`).

## Warnings and `@allow`

A warning fails generation (exit code 1, no source): the generator's own warnings and the
validator's. An `@allow("id", ...)` on the statement allows it. The assembly kinds of an `@allow`
on a connection go to the runtime, because the runtime assembles the program again:

```lf
@allow("width-mismatch")
a.o -> b.i
```

```scala
(a.reactor.o ~> b.reactor.i).allowing(Warning.WidthMismatch)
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
- `@wcet(t)` is the execution time of the body on the platform: the generated main waits `t`
  after the pure body. Upstream `@wcet` is a worst-case execution time for timing analysis and does
  not change a run; there the body itself takes the time (`lf_sleep`). The functional DSL has no
  sleep (D6), so the time moves to the platform. `@wcet(p)` with a time parameter is an own
  extension (upstream takes a string literal).
- In-memory programs without a file name (`LfProgram.fromString` with its default name) give an
  unnamed main reactor the class name `<input>`, which is not valid Scala. Real files have a name.
