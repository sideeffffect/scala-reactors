# Scala to LF Exporter

`lfs gen-lf <class>` writes an assembled Scala reactor program as an LF file with `target Scala`.
The parser, the validator and the Scala generator accept the result again. So a program written
in the Scala DSL can be read, checked and drawn with the LF tools. LF has no exporter from a host
language upstream: this is own work. The LF it writes follows the upstream grammar.

| Artefact | Path |
|---|---|
| Spec | [`specs/024-lf-exporter.allium`](../../specs/024-lf-exporter.allium) |
| Scenarios | [`features/024-lf-exporter/`](../../features/024-lf-exporter/) |
| Code | `modules/lf/src/reactors/tools/LfExporter.scala` (`LfExporter.toLf`, `exportModel`), `SupervisionLf.scala` (`specOf`, `attribute`) |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Federation Implementation](../../wiki/project/federation-implementation.md) |

## The round trip

```mermaid
sequenceDiagram
  participant S as Scala DSL program
  participant E as LfExporter.toLf
  participant P as LfParser
  participant V as Validator / Elaborator
  participant G as ScalaGenerator
  S->>E: assembled Reactor or Federation
  E-->>P: LF text (target Scala)
  P-->>V: AST
  V-->>V: no errors, same levels as the Scala program
  P-->>G: AST
  G-->>S: Scala source again
```

```scala
final class Hello extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(Duration.Zero, 10.ms)
  val n: State.Of[Int, this.type]^ = state(0)
  reaction(t).effects(out).writes(n) {
    n.update(_ + 1)
    out.set(n.get)
  }
final class Top extends Reactor:
  val h: Hello^ = child(Hello())
```

```lf
target Scala
reactor Hello {
  output out: Int
  timer t(0, 10 ms)
  state n: Int = 0
  reaction(t) -> out {=
    n.update(_ + 1)
    out.set(n.get)
  =}
}
main reactor Top { h = new Hello() }
```

Reaction bodies come from the source text that a macro captures. Recorded LF expressions
(`lfSource`) win over values. A generated reaction whose Scala text differs from its LF code
records the LF code (`withLfSource("code" | "deadlineCode" | "tardyCode", ...)`,
[LF to Scala Generator](023-lf-scala-generator.md)); export uses it.

## Rules

- **FederationExportsAsFederatedReactor**: a `Federation` exports as `federated reactor X at host`
  with `at host;` per federate, `@maxwait(d)`, `@absent_after(d)`, `after d` and `tardy {= =}`.
- **ReactorExportsAsMainReactor**: a plain reactor exports as `main reactor`; there is no
  `coordination`.
- **FederationExportsNoKeepalive**: a federation's export writes no `keepalive`, also when the
  run config has it: lfc and the Scala generator run every federate with keepalive
  ([023 FederatedProgramKeepsAlive](023-lf-scala-generator.md)). A plain reactor writes
  `keepalive: true` when its run config has it.
- **FailingFederatePolicyIsExported**: `federate(One(), onUnhandledFault =
  OnUnhandledFault.FailFederate)` exports as `@on_unhandled_fault("fail_federate") a = new One()`.
  The Scala generator generates it back with the same policy.
- **DefaultFederatePolicyIsNotExported**: a federate with the default policy (`StopFederation`)
  writes no attribute and generates back with the default.
- **WatchdogIsExported**: `watchdog(5.ms, a)(...)` exports as `watchdog w(5 ms) -> a {= ... =}`.
- **EnclaveIsExported**: `enclave(Leaf())` exports as `@enclave`; with a maxwait also
  `@maxwait(20 ms)`.
- **PhysicalReactionIsExported**: a reaction built with `withPhysicalTime` or `physicalReaction`
  exports as `@physical reaction(...)`, which 023 reads back as `withPhysicalTime`.
- **DeadlineFaultIsExported**: `.deadlineFault(3.ms)` exports as `@deadline_fault` on the
  reaction; a plain deadline has no attribute.
- **SupervisorIsExported**: `supervise(r)` exports as `@supervise(children = "r")` on the fault
  action. Parameters with default values are left out.

Invariants:

- **CoordinationIsExplicit**: every exported federation writes `coordination`, `centralized` too.
- **ExportRoundTrips**: for every Scala program of the scenarios, the exported LF parses back to
  the model that the exporter built (compared in normal form, `examples.Canon`: classes and
  target), validates without errors, and generates back.
- **ExportKeepsLevels**: for any random network, the exported LF elaborates to the levels of the
  Scala network (300 cases per family).

```mermaid
flowchart TB
  fed["Federation(Centralized, Host(10.0.0.1, 15100))"] --> lf1["target Scala { coordination: centralized }<br/>federated reactor Fed at 10.0.0.1:15100"]
  fs["federate(Src(), at = Host(10.0.0.2, 15101), maxwait = Some(10.ms))"] --> lf2["@maxwait(10 ms) s = new Src() at 10.0.0.2:15101;"]
  lk["link(..., Some(5.ms), absentAfter = 2.ms)"] --> lf3["@absent_after(2 ms) s.out -> d.in after 5 ms"]
  td[".tardy(...)"] --> lf4["tardy {= ... =}"]
  ff["federate(One(), onUnhandledFault = FailFederate)"] --> lf5["@on_unhandled_fault(#quot;fail_federate#quot;) a = new One()"]
```

## Allowed warnings

A DSL connection with `allow = Set(Warning.WidthMismatch)` is exported with
`@allow("width-mismatch")` on its statement, so the LF tools accept it too
([Warnings](033-warnings.md), rule **ExporterWritesAllow**).

## Limits

- Inheritance is flattened: a subclass exports all inherited members, without `extends`.
- One LF class per Scala class: the first instance defines it.
- A reference to one bank member cannot be written in LF: it is an error.
- A DSL federation without keepalive (it may starve, see
  [016](016-federation-decentralized.md)) exports to LF that runs with keepalive: LF cannot say
  `keepalive: false` for federates.

## Deviations from upstream

- `@physical` is an attribute of this project (034: physical time is opt-in).
- `coordination` is always written for a federation, although both this project (since
  2026-12-07) and upstream LF default to centralized. The file then states its coordination, and
  it means the same for versions of this project that defaulted to decentralized.
- `@supervise`, `@deadline_fault` and `@maxwait` on an enclave are own extensions.
- `@on_unhandled_fault("fail_federate")` on a federate is an own extension: LF has no syntax for
  the DSL's per-federate `OnUnhandledFault` ([019](019-feature-interplay.md)). Before
  2026-12-06 the exporter dropped the policy, so a `FailFederate` federate came back as
  `StopFederation`.
