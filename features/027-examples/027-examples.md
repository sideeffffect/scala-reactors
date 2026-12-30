# Example and Conformance Programs

The repository has two sets of LF programs in `modules/examples-common/lf/`:

- **Examples** (`lf/<Name>.lf`): small programs that show the features of the runtime. Each has
  a documented result, listed below.
- **Conformance programs** (`lf/conformance/*.lf`): LF tests of the C target, ported to
  `target Scala`. Each program checks its own results: a reaction throws when it sees a wrong
  value. The library files in `lf/conformance/lib/` have no main reactor.

The Scala code of these programs is **not** in the repository. Each library family generates it
at build time with its own `lfs` tool and runs it on its own runtime. So every program is a test
of the parser, the generator and the runtime of both families.

| Artefact | Path |
|---|---|
| Spec | [`features/027-examples/027-examples.allium`](027-examples.allium) |
| Scenarios | [`features/027-examples/examples.feature`](examples.feature) |
| Code | `modules/examples-common/lf/*.lf`; `build.mill` (`ExamplesModule.generatedSources`); `modules/examples-common/test/src/examples/Examples.scala` (`Examples.example`, `Examples.mainOf`, `Examples.conformance`); `modules/examples-common/test/src/examples/ResilientDsl.scala` (DSL twin) |
| Steps | `modules/features/test/src/reactors/features/steps/ExampleSteps.scala` (`ExampleSteps`) |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md) (Conformance suite), [Feature Interplay](../../wiki/project/feature-interplay.md), [Deterministic Supervision](../../wiki/project/deterministic-supervision.md) |

## How a program gets from LF to a run

```mermaid
flowchart LR
  lf["modules/examples-common/lf/**.lf"] --> tl["lfs-typelevel<br/>gen-scala --tree"]
  lf --> zio["lfs-zio<br/>gen-scala --tree"]
  tl --> gtl["examples-typelevel<br/>package examples.pipeline, ..."]
  zio --> gzio["examples-zio<br/>package examples.pipeline, ..."]
  gtl --> ftl["features-typelevel.test<br/>cats-effect runtime"]
  gzio --> fzio["features-zio.test<br/>zio-blocks runtime"]
  steps["ExampleSteps<br/>Examples.example(name)"] --> ftl
  steps --> fzio
```

`gen-scala --tree` puts each file in its own package: `Pipeline.lf` → `examples.pipeline`,
`conformance/lib/Count.lf` → `examples.conformance.lib.count`. A file with a main reactor `X`
gets an object `XMain` with `program()` and `config` (from the target properties). The steps
load that object by name (`Examples.mainOf`, by reflection), so the shared step code in
`features.test` runs the programs that the family under test generated. No family seam is
needed: each `features-*` module has exactly one `examples-*` module on its class path.

## The examples

| Example | Shows | Documented result |
|---|---|---|
| `HelloWorld` | timer, state, `fast`, `timeout` | `Hello World #1 at 0` … `#4 at 3 s` |
| `Count` | a library reactor with a parameter | no main reactor; `Pipeline` imports it |
| `Pipeline` | import, parameters, `after` delay | 10 lines, the first `(10000000, 0) 3` |
| `Modes` | `reset` and `history` transitions | see the chart below |
| `BankMesh` | bank, multiports, `interleaved`, broadcast `(x)+` | `nodes[0].got = 0,10,20`, `nodes[2].got = 2,12,22`, `sum.total = 21` |
| `Spacing` | `min_spacing` (defer), deadline, shutdown at starvation | `out` = 1, 2, 3 at 100, 110, 120 ms; `done at 120 ms` |
| `Sieve` | mutations: a filter per prime, made at run time | 26 primes (2 … 101), filter `f97` ran |
| `ActorCreation` | mutations: create, connect, delete; `requestStop` | `sink.total = 45`; actor `a<i>` answers `i` once |
| `PrimaryBackup` | supervision: restart, watchdog, `reset(Degraded)` | see the chart below |
| `FederatedPipeline` | federation: `at`, `@maxwait`, `@absent_after`, `after`, `tardy` | `sink.seen = 3(k+1)` at `10k + 5` ms; no `late` |
| `ResilientFederation` | all together: federation, mutations, supervision, watchdog, modes | see the scenarios; a Scala DSL twin gives the same trace |

### Modes: reset and history

`m.next` arrives at 250, 500 and 750 ms. `reset(Two)` enters mode Two at its start: its timer
fires at the entry tag (250 ms, 1), then every 100 ms. `history(One)` resumes mode One where it
stopped: its timer had 50 ms left at 250 ms, so it fires at 550 ms.

```mermaid
gantt
  title Modes: main.m.out (ms)
  dateFormat x
  axisFormat %L
  section One
  one :milestone, 0, 0
  one :milestone, 100, 0
  one :milestone, 200, 0
  one (history) :milestone, 550, 0
  one :milestone, 650, 0
  one :milestone, 750, 0
  section Two
  two (reset, µ1) :milestone, 250, 0
  two :milestone, 350, 0
  two :milestone, 450, 0
  two (reset, µ1) :milestone, 750, 0
```

### PrimaryBackup: restart, then fall back

```mermaid
sequenceDiagram
  participant S as Sensor (every 10 ms)
  participant P as Primary
  participant Sup as supervisor (main.sup)
  participant A as Actuator
  S->>P: reading 1..4
  P->>A: 2 x reading (0..30 ms)
  S->>P: reading -1 at 40 ms
  P--xSup: Crashed (40 ms, µ1): restart p
  S->>P: readings at 50..110 ms
  P->>A: 2 x reading
  Note over P: hangs from 120 ms
  Sup->>Sup: watchdog p.alive expires (135 ms, µ1)
  Sup->>A: reset(Degraded): Backup drives the actuator
  S->>A: 1 x reading via Backup (140..200 ms)
```

## Conformance programs

86 programs (status 2026-12-06): banks and multiports (all C `multiport/` tests except
`BankInitialization`), inheritance, generics, watchdogs and enclaves. A scenario runs each in fast
mode on the family's runtime; any exception fails it with the program's name. The wiki lists what
was not ported and why ([LF Tools](../../wiki/project/lf-tools.md)).

```mermaid
stateDiagram-v2
  [*] --> Loaded: Examples.mainOf(file, main)
  Loaded --> Running: family.runSync(program, fast)
  Running --> Passed: run ends, no exception
  Running --> Failed: a reaction throws (wrong value)
  Passed --> [*]
  Failed --> [*]: scenario fails, names the program
```

## Rules and invariants

- **ExampleRuns**: an example with a `main reactor` runs in one process and gives its documented
  outputs. It does not apply to `Count` (no main reactor) or to a federated example.
- **FederatedExampleRuns**: a federated example runs all federates in one process (in memory)
  and gives its documented outputs. `FederatedPipeline` also has the documented hosts, `@maxwait`
  and `@absent_after`.
- **ConformanceProgramPasses**: a conformance program runs to its end without error. The library
  files are not programs.
- **ExampleFormatRoundTrip**: format → parse gives the same program (normal form: `Canon`).
- **ExampleExportRoundTrip**: the generated program, exported to LF and parsed, gives the whole
  model of the source in normal form: exactly the classes the program uses (no class lost, none
  added), the target and the preambles.
- **DslTwinAgrees**: the Scala DSL twin of `ResilientFederation` (with the library
  `DynamicBank`) gives the same trace as the generated program.
- **EveryLfFileValidates** (no error and no warning: a width mismatch only warns, and its extra
  channels stay unconnected), **CorporaComplete** (at least 90 LF files, at least 80 conformance
  programs), **FederatedExamplesHaveMain**.

## Deviations from upstream

- The conformance programs are upstream C tests, ported to `target Scala`: reaction bodies are
  Scala; checks throw `IllegalStateException` (safe mode rejects `AssertionError`) instead of calling `lf_print_error_and_exit`. The logic
  and the expected values are the upstream ones.
- `PrimaryBackup` and `ResilientFederation` use this project's supervision extension
  (`@supervise`, faults as events; see [Supervision](../013-supervision/013-supervision.md)). Upstream LF has no
  supervision, so these two examples have no upstream counterpart.
- `Sieve`, `ActorCreation` and `ResilientFederation` use `mutation` reactions, which upstream has
  only in the TypeScript target ([Mutations](../012-mutations/012-mutations.md)).
