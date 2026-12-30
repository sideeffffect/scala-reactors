# Warnings

A warning tells that a program is probably wrong, but the tool can go on. Each warning of the
runtime's assembly and of the LF tools has a **kind** with a stable kebab-case id. The message
shows the id:

```text
warning[width-mismatch]: Top.lf:7:3: Left width 2 does not match right width 3
info: Top.lf:3:3: Setting keepalive to true because of the physical action a.
```

A notice that is only information is an **info**: it has no kind.

A warning **fails** the tool that finds it: `Assembly.of`, `lfs check`, `lfs gen-scala`,
`lfs gen-lf`, the examples build. To accept one warning, allow its kind at its site, like Scala's
`@nowarn`: `@allow("id", ...)` on the LF statement, `.allowing(Warning.X)` on a DSL connection.
An allow that suppresses nothing is an error.

| Artefact | Path |
|---|---|
| Spec | [`features/033-warnings/033-warnings.allium`](033-warnings.allium) |
| Scenarios | [`features/033-warnings/warnings.feature`](warnings.feature) |
| Code | `modules/core/src/reactors/Warning.scala` (`Warning`, `AssemblyWarning`, `UnusedAllow`), `modules/core/src/reactors/Assembly.scala` (`Assembly.of`, `Assembly.lenient`), `modules/core/src/reactors/Model.scala` (`Connection.allow`), `modules/lf/src/reactors/tools/Allows.scala` (`Allows`), `modules/lf/src/reactors/tools/LfProgram.scala` (`Severity`, `Diagnostic`) |
| Steps | `modules/features/test/src/reactors/features/steps/WarningSteps.scala` (`WarningSteps`) |
| Wiki | [Fail on Warning, Allow per Site](../../wiki/project/fail-on-warning.md), [LF Tools](../../wiki/project/lf-tools.md) |

## Kinds

```mermaid
flowchart LR
  subgraph core["core: Assembly"]
    WM[width-mismatch]
    WN[width-not-multiple]
  end
  subgraph val["LF validator and elaborator"]
    PI[package-import]
    UC[unused-imported-class]
    UI[unused-import]
    RT[reaction-without-trigger]
    RM[reset-outside-mode]
    UT[unspecified-transition]
    MT[mutation-target]
    IL[interleaved-not-bank]
  end
  subgraph gen["LF to Scala generator"]
    HI[host-ignored]
    TA[type-args-ignored]
    EF[enclave-on-federate]
    SI[serializer-ignored]
    TB[tardy-without-body]
    TP[target-property-ignored]
  end
  val -. "also reports" .-> WM
  val -. "also reports" .-> WN
  gen -. "also reports" .-> PI
```

| Id | Who reports it | Message |
|---|---|---|
| `width-mismatch` | assembly, validator | `left width 2 != right width 3`; `Left width 2 does not match right width 3` |
| `width-not-multiple` | assembly, validator | `right width 3 is not a multiple of left width 2`; `Left width 2 does not divide right width 3` |
| `package-import` | loader, validator, generator | `package import <p> is not supported; its classes are unknown` |
| `unused-imported-class` | validator | `Unused reactor class: B` |
| `unused-import` | validator | `Unused import.` |
| `reaction-without-trigger` | validator | `Reaction has no trigger.` |
| `reset-outside-mode` | validator | `reset trigger outside a modal context` |
| `unspecified-transition` | validator | `You should specify a transition type! ...` |
| `mutation-target` | validator | `mutations are only supported by the TypeScript and Scala targets` |
| `interleaved-not-bank` | elaborator | `interleaved(p) has no effect: not a bank port` |
| `host-ignored` | generator | `` `at host` is ignored `` |
| `type-args-ignored` | generator | `B is not generic; type arguments are ignored` |
| `enclave-on-federate` | generator | `@enclave on a federate is ignored: a federate is one` |
| `serializer-ignored` | generator | `serializers are ignored` |
| `tardy-without-body` | generator | `a tardy clause without a body is ignored` |
| `target-property-ignored` | generator | `target property k is ignored` |

The validator reports one width problem of a connection once: its own width check and the
assembly of the elaborated program find the same connection (022 `WidthWarningReportedOnce`).

## Severities

```mermaid
flowchart TD
  F[finding] --> E{severity}
  E -- error --> ER["error: file:line:col: message"]
  E -- warning --> WA["warning[id]: file:line:col: message"]
  E -- info --> IN["info: file:line:col: message"]
```

- **error**: the tool fails.
- **warning**: has a kind; shown with its id. The tool fails, unless the site allows the kind.
- **info**: printed only; it never fails a tool (rule **InfoNeverFails**). The keepalive notice of the generator is the only info (023
  `PhysicalActionImpliesKeepalive`).

A time that elaboration cannot evaluate (`timer t({= 1.sec =})`) was a warning ("using 0"); it is
an error now (022 `UnevaluatedTimeIsError`): guessing 0 changes the timing.

## Fail by default, allow per site

```mermaid
flowchart TD
  W["warning of kind k<br/>at site s"] --> A{"s allows k?"}
  A -- no --> F["tool fails<br/>(AssemblyError, exit code 1)"]
  A -- yes --> P["dropped<br/>(Assembly.lenient: allowed = true)"]
  S["allow of k at s"] --> U{"s gives k?<br/>(tool checks k,<br/>no other error)"}
  U -- no --> UE["error: unused @allow"]
  U -- yes --> OK[used]
```

In LF, `@allow` is an attribute on the statement that gives the warning: a connection, an
instantiation, a reaction, a reactor, and also `target` and `import`:

```lf
@allow("target-property-ignored")
target Scala { build-type: Debug }
@allow("unused-imported-class", "unused-import")
import L from "Lib.lf"
main reactor {
  a = new A()
  b = new B()
  @allow("width-mismatch")   // b.i has 3 channels, a.o 2: the third stays unconnected
  a.o -> b.i
}
```

In the DSL, a connection (`a ~> b`, also `.asBroadcast`, `.asPhysical`) takes the allowed kinds
with `.allowing` (`Mutation.connect` takes `allow = Set(...)`):

```scala
(a.o ~> b.i).allowing(Warning.WidthMismatch)
```

`Assembly.of` fails with `AssemblyError` on every warning that the connection does not allow and
on every unused allow. `Assembly.lenient` reports them and does not fail: for tools and for tests
of a warning. A mutation that gives such a warning is rejected (`reassemble` is strict too).

Rules:

- **WarningFailsTool**: a warning that no allow allows fails the tool.
- **AllowSuppressesAtSite**: a site that allows the kinds of all its warnings passes.
- **UnusedAllowIsError**: an allow of a kind the tool checks, that its site does not give, is
  an error `unused @allow("id"): no id warning here`. Two details:
  - A DSL site is the connection declaration in its reactor class: all instances share it (as
    one `@nowarn` covers every run of its code). The allow is used when any instance warns.
  - Each tool checks its own kinds only (`lfs check` does not report `host-ignored`, so an
    `@allow("host-ignored")` is not unused for it), and only when it has no other error (a tool
    that failed may have skipped the check that would use the allow).
- **UnknownAllowIdIsError**: an unknown id is an error that lists the known ids.
- **GeneratorPassesAllow**: `gen-scala` writes the assembly kinds of an `@allow` on a
  connection into the generated `connect` (the runtime assembles again). The example
  `modules/examples-common/lf/generator/AllowedMismatch.lf` is generated, built and run.
- **ExporterWritesAllow**: `gen-lf` writes a DSL connection's `allow` as `@allow`.

`gen-scala` fails on the validator's warnings too (lfc validates before it generates), not on
its errors (it never did; see [lfs CLI](../026-lfs-cli/026-lfs-cli.md)).

## Deviations from upstream

- Upstream lfc has no warning ids. The messages keep the upstream text after the id.
- lfc prints "Setting keepalive to true because of the physical action X." as a warning. Here it
  is an info, as upstream means it: the program is fine.
- Upstream lfc and the runtimes print warnings and go on. Here a warning fails the tool (owner
  decision 2026-12-19): a width mismatch silently leaves channels unconnected, so accepting it
  must be a visible decision at its site.
- `@allow` does not exist upstream. It is an attribute, so the LF grammar does not change; only
  attributes on `target` and `import` are new ([LF parser](../020-lf-parser/020-lf-parser.md)).
