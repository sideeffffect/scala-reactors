# Warnings

A warning tells that a program is probably wrong, but the tool can go on. Each warning of the
runtime's assembly and of the LF tools has a **kind** with a stable kebab-case id. The message
shows the id:

```text
warning[width-mismatch]: Top.lf:7:3: Left width 2 does not match right width 3
info: Top.lf:3:3: Setting keepalive to true because of the physical action a.
```

A notice that is only information is an **info**: it has no kind.

| Artefact | Path |
|---|---|
| Spec | [`specs/033-warnings.allium`](../../specs/033-warnings.allium) |
| Scenarios | [`features/033-warnings/`](../../features/033-warnings/) |
| Code | `modules/core/src/reactors/Warning.scala` (`Warning`, `AssemblyWarning`), `modules/lf/src/reactors/tools/LfProgram.scala` (`Severity`, `Diagnostic`) |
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
- **warning**: has a kind; shown with its id.
- **info**: printed only. The keepalive notice of the generator is the only info (023
  `PhysicalActionImpliesKeepalive`).

A time that elaboration cannot evaluate (`timer t({= 1.sec =})`) was a warning ("using 0"); it is
an error now (022 `UnevaluatedTimeIsError`): guessing 0 changes the timing.

## Deviations from upstream

- Upstream lfc has no warning ids. The messages keep the upstream text after the id.
- lfc prints "Setting keepalive to true because of the physical action X." as a warning. Here it
  is an info, as upstream means it: the program is fine.
