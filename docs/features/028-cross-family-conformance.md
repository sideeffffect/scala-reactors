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
(0, 0) main.reaction_1 [main.greeting=Hello World #1 at 0]
(1000000000, 0) main.reaction_1 [main.greeting=Hello World #2 at 1 s]
final (3000000000, 0)
```

The AST digest covers what AST equality covers: positions are in a second parameter list, so
they are not in `toString` and not compared. The generated Scala is generated with the runtime
package `rt` for both families, so the text does not depend on the family.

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
  S->>G: read the reference
  alt the reference exists
    S->>S: compare; on a difference, fail with the first different line
  else no reference
    S->>G: write it from this run
    S->>S: fail: "no reference; written, run again"
  end
```

A missing reference fails the scenario, so a new reference always shows up in a review. To
renew a reference after an intended change (for example a new trace format): delete the file,
run `./mill features-typelevel.test` twice, review the diff, then run `./mill features-zio.test`.
A scenario also checks that every reference file belongs to a deterministic program, so stale
references fail.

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

## The `crosscheck` module

`crosscheck` ran both families in one JVM and compared them directly. Its runtime and parser
checks (`CrossRuntimeSuite`, `CrossParserSuite`) are now these scenarios, and the files are
deleted. No check here needs both families in one JVM: every comparison has a fixed input, so it
has a reference. Two other suites of `crosscheck` belong to other features:
`ParserDifferentialSuite` (to [LF Parser](020-lf-parser.md)) and `CrossFederationSuite` (to the
federation features). A differential check on **random** inputs (fuzzing) has no stored
reference; it needs both parsers in one JVM, or a fixed seed with stored digests. When those
suites are ported, the `crosscheck` module can go.

## Deviations from upstream

Upstream Lingua Franca has one runtime per target language and checks them with the same
self-checking LF test suite per target; it has no cross-runtime trace comparison. The project
goes further: it compares full traces, not only the self-checks, because determinism makes the
whole trace a function of the program. Comparing traces as text (`TraceEntry.toString`) is
slightly weaker than value equality (an `Int 1` and a `Long 1` print the same); the
self-checking programs catch wrong values.
