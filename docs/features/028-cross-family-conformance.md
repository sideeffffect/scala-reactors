# Cross-Family Conformance

The project has two library families. **Typelevel**: the cats-parse LF parser and the
cats-effect runtime. **ZIO**: the hand-written LF parser and the zio-blocks runtime. Both must
behave the same: the same trace for a program, the same AST for an LF file, the same generated
Scala, the same accept/reject decision.

A Gherkin scenario runs on one family at a time (`features-typelevel`, `features-zio`). So the
scenarios do not compare the families with each other. They compare each family with a
**reference** that is stored in the repository. If both families equal the reference, they
equal each other.

| Artefact | Path |
|---|---|
| Spec | [`specs/028-cross-family-conformance.allium`](../../specs/028-cross-family-conformance.allium) |
| Scenarios | [`features/028-cross-family-conformance/`](../../features/028-cross-family-conformance/) |
| References | `features/028-cross-family-conformance/golden/traces/<group>/<program>.trace`, `features/028-cross-family-conformance/golden/parsers.tsv` |
| Steps | `modules/features/test/src/reactors/features/steps/ConformanceSteps.scala` (`Reference`, `ConformanceSteps`) |
| Programs | `modules/examples-common/lf/` (see [Examples](027-examples.md)); `modules/core/test/src/reactors/SupervisionPrograms.scala` and `InterplayPrograms.scala` (`deterministic`) |
| Wiki | [Runtime Implementation](../../wiki/project/runtime-implementation.md), [LF Tools](../../wiki/project/lf-tools.md), [Allium Features](../../wiki/project/allium-features.md) |

## Agreement through a reference

```mermaid
flowchart LR
  P["program / LF file"] --> T["Typelevel family<br/>(features-typelevel)"]
  P --> Z["ZIO family<br/>(features-zio)"]
  T -- "= ?" --> R[("reference<br/>golden/")]
  Z -- "= ?" --> R
  R -. "T = R and Z = R<br/>imply T = Z" .-> A["families agree"]
```

The reference is the behaviour that the model requires, not the output of one runtime. The
reactor model is deterministic: the trace of a program depends only on the program and its
inputs (Lohstroh 2020). So any correct runtime gives the reference trace. The first reference
was written by the Typelevel family; the ZIO family then gave the same results with no change.

## What is compared

| Reference | Content | Programs or files |
|---|---|---|
| `traces/conformance/<Name>.trace` | each executed reaction with its tag and the values it set, then the final tag | 73 deterministic conformance programs (86 minus 13 timing-dependent), with 1 and with 4 workers |
| `traces/examples/<Name>.trace` | same | 8 examples with a main reactor |
| `traces/supervision/<name>.trace` | same | 10 supervision programs, 1 and 4 workers |
| `traces/interplay/<name>.trace` | same | 9 interplay programs (mutations × supervision × enclaves × watchdogs), 1 and 4 workers |
| `parsers.tsv` | SHA-256 of the AST (`Model.toString`) and of the generated Scala | every LF file of the examples (101, the library files included) |

A trace line is `TraceEntry.toString`:

```text
(0, 0) main.g.reaction_1 [main.g.greeting=Hello World #1 at 0]
(1000000000, 0) main.g.reaction_1 [main.g.greeting=Hello World #2 at 1 s]
final (3000000000, 0)
```

The AST digest covers what AST equality covers: positions are in a second parameter list, so
they are not in `toString` and not compared. The generated Scala is generated with the runtime
package `rt` for both families, so the text does not depend on the family.

### Relaxed priority edges in a trace

The reference trace is the trace of this runtime, not of lfc. Since phase 3, two reactions of one
reactor that have separate footprints have no priority edge (004 `PriorityEdgeRelaxed`). They can
share a level and run in a different order than lfc's levels give. Example: `WatchdogAction` at
the shutdown tag.

```mermaid
flowchart LR
  subgraph lfc["lfc levels"]
    a1["main.reaction_1"] --> a2["main.w.reaction_3"]
  end
  subgraph here["this runtime (relaxed)"]
    b2["main.w.reaction_3"] --> b1["main.reaction_1"]
  end
```

The values and the final tag do not change, and the order inside a level is still fixed, so the
trace is still one function of the program. A reaction that must keep its LF place declares the
footprint that orders it: the `Worker` shutdown reaction declares `effects(out)`, so it does not
move before the startup of a worker created at the same tag.

## Timing-dependent programs

The 13 conformance programs with enclaves (`Enclave*.lf`) have no reference trace. In fast mode
an enclave runs free and the program stops at the largest tag that an enclave has started; this
tag depends on thread timing (see [Enclaves](015-enclaves.md)). Programs with physical actions
scheduled from other threads are timing-dependent too (none in the corpus now). A
timing-dependent program must still run without error: it checks its own results.

```mermaid
stateDiagram-v2
  [*] --> Classify: program text
  Classify --> Deterministic: no @enclave, no physical action
  Classify --> TimingDependent: @enclave or physical action
  Deterministic --> Compared: run fast, 1 (and 4) workers
  Compared --> [*]: trace + final tag = reference
  TimingDependent --> Ran: run fast
  Ran --> [*]: no error, no reference file
```

## Making and checking a reference

```mermaid
sequenceDiagram
  participant S as scenario step
  participant F as family runtime / parser
  participant G as golden/
  S->>F: run program (fast) or parse file
  F-->>S: trace text / digests
  alt CONFORMANCE_REFERENCE_UPDATE=1 and family = Typelevel
    S->>G: write the reference (only if it differs)
  else a check
    S->>G: read the reference
    alt the reference exists
      S->>S: compare; on a difference, fail with the first different line
    else no reference
      S->>S: fail: "no reference; regenerate with ..." (nothing is written)
    end
  end
```

A check never writes a reference (rule **MissingReferenceFails**). Before 2026-12-06 a missing
reference was written by the family under test, so the ZIO family could write its own reference
and later compare with it. Now a missing reference fails, and only an explicit regeneration
writes: `CONFORMANCE_REFERENCE_UPDATE=1 ./mill features-typelevel.test`. Only the Typelevel
family writes (it is the reference family, as for the parser reference of
[LF Parser](020-lf-parser.md)); with the variable set, the ZIO family still only compares. After
a regeneration, review the diff of `golden/`, then run `./mill features-zio.test`.

### Snapshot-only programs

A reference trace is a snapshot of a run, checked by review. For the 73 conformance programs it
is backed by an oracle: each program checks its own results (`throw AssertionError`), as in the
upstream LF test suite. The 8 examples, 10 supervision programs and 9 interplay programs have no
self-check of their full trace: their reference only pins the behaviour (a change of behaviour
fails), and its correctness rests on the review and on the scenarios of their own features
([Examples](027-examples.md), [Supervision](013-supervision.md),
[Feature Interplay](019-feature-interplay.md)).

## Rules and invariants

- **RunMatchesReference**: a deterministic program, run in fast mode on a family with any number
  of workers, gives the reference trace and final tag.
- **TimingDependentProgramRuns**: a timing-dependent program runs without error and has no
  reference.
- **ParserMatchesReference**: each family's parser gives the reference AST, and the Scala
  generated from it is the reference Scala.
- **ToolAcceptsLikeReference**: `lfs parse` gives code 0 for a file that parses and 1 for one that
  does not.
- **ReferenceForEachDeterministicProgram**: a reference exists exactly for the deterministic
  programs.
- **RuntimesAgree**: two runs of a deterministic program give the same trace, across families and
  worker counts (the conformance programs also run with 4 workers).
- **ParsersAgree**: two families give the same AST and Scala for a file.
- **MissingReferenceFails**: a check against a missing reference fails and writes nothing; only
  an explicit regeneration by the Typelevel family writes references.
- **MixedFederationMatchesTwin**: a federation split over both families (the RTI and federate 0
  on Typelevel, the other federates on ZIO, over TCP) gives the trace of its unfederated twin,
  for the `pipeline` and `bank` federations, with centralized and decentralized coordination.
- **FederatedExampleAgrees**: each federated example, run in memory, gives the same merged trace
  and final tag on both families.

## The `crosscheck` module and `@cross` scenarios

Most checks compare one family with a fixed reference, so they run in each family's runner. Two
rules need both families in one JVM: a federation whose federates run on different families
(**MixedFederationMatchesTwin**) and the comparison of the federated examples across families
(**FederatedExampleAgrees**). Their scenarios carry the tag `@cross`. The per-family runners skip
`@cross` (`FeatureRunner.tags = "not @cross"`); the `crosscheck` test module
(`modules/crosscheck/test/src/crosscheck/Cross.scala`, `CrossFeaturesSuite`) runs only the `@cross`
scenarios, with a glue that has both families. `crosscheck` is the only module that depends on
both families. The old suites `CrossRuntimeSuite`, `CrossParserSuite`, `ParserDifferentialSuite`
and `CrossFederationSuite` are ported to scenarios and deleted.

```mermaid
flowchart LR
  F["features/028-…/*.feature"] -->|"not @cross"| T["features-typelevel"]
  F -->|"not @cross"| Z["features-zio"]
  F -->|"@cross only"| C["crosscheck<br/>(both families)"]
  C --> M["MixedFederationMatchesTwin<br/>RTI + federate 0 on Typelevel,<br/>other federates on ZIO, TCP"]
  C --> E["FederatedExampleAgrees<br/>in memory, both families"]
```

## Deviations from upstream

Upstream Lingua Franca has one runtime per target language and checks them with the same
self-checking LF test suite per target; it has no cross-runtime trace comparison. The project
goes further: it compares full traces, not only the self-checks, because determinism makes the
whole trace a function of the program. Comparing traces as text (`TraceEntry.toString`) is
slightly weaker than value equality (an `Int 1` and a `Long 1` print the same); the
self-checking programs catch wrong values.

- **Reference traces follow this runtime's priority order.** Relaxed priority edges (004) can
  order two independent reactions of one reactor differently than lfc. Argument: their footprints
  are separate, so no reaction can see the difference in values; the order stays fixed, so both
  families and all worker counts still give one trace.
