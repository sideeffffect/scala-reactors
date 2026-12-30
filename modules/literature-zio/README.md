# literature-zio: reactor examples from the literature

This module holds 13 usage examples of the Reactor model. Each one comes from a paper, a talk, the
Lingua Franca handbook or the LF playground. Each one is written by hand with the Scala DSL
(`core`, package `reactors`) and runs on the zio-blocks runtime (`runtime-zio`).

Each example has:

- one package `literature.<name>` in `src/literature/<name>/`;
- a `README.md` with the source, the concept, Mermaid diagrams, the expected trace, and the
  reasons for each design choice;
- a munit suite in `test/src/literature/<name>/` that proves the expected trace;
- an `@main` that prints the trace.

## Run

```sh
./mill literature-zio.test                                          # all suites
./mill literature-zio.test.testOnly literature.relay.RelaySuite     # one suite
./mill literature-zio.runMain literature.relay.relayMain            # print one trace
```

## Reading order

Start with determinism and tags. Then add physical time. Then distribute.

```mermaid
flowchart LR
  subgraph L["Logical time"]
    relay --> bank --> simultaneity --> causality --> modal
  end
  subgraph P["Physical time"]
    reflex --> deadlines --> traindoor --> watchdog
  end
  subgraph F["Federations"]
    cal --> aircraftdoor --> carbrake
  end
  modal --> bully
  L --> P --> F
```

| # | Example | Source | Concept | Mode |
|---|---------|--------|---------|------|
| 1 | [relay](src/literature/relay/README.md) | TECS 2021, Fig. 2, 7, 8 | reaction order gives determinism | fast |
| 2 | [bank](src/literature/bank/README.md) | Menard et al., deterministic actors | logical delays order requests | fast, real time |
| 3 | [simultaneity](src/literature/simultaneity/README.md) | LF handbook, "Superdense Time" | tags, microsteps, starvation | fast |
| 4 | [causality](src/literature/causality/README.md) | LF handbook, "Causality Loops" | causality loops, `after` breaks them | fast |
| 5 | [modal](src/literature/modal/README.md) | lfc test `ModalActions` | modes, reset and history | fast |
| 6 | [bully](src/literature/bully/README.md) | LF playground `HeartbeatBully` | modes, banks, multiports, `interleaved` | fast |
| 7 | [reflex](src/literature/reflex/README.md) | LF playground `ReflexGame` | physical actions from another thread | interactive |
| 8 | [deadlines](src/literature/deadlines/README.md) | LF handbook, playground | deadlines and their handlers | real time |
| 9 | [traindoor](src/literature/traindoor/README.md) | LF playground `TrainDoor` | `after` orders, deadlines enforce | fast, real time |
| 10 | [watchdog](src/literature/watchdog/README.md) | Asch et al., Fig. 3 | watchdogs | federation |
| 11 | [cal](src/literature/cal/README.md) | CAL theorem, LF playground | latency, consistency, availability | federation |
| 12 | [aircraftdoor](src/literature/aircraftdoor/README.md) | decentralized coordination papers | `maxwait`, `tardy` handlers | federation |
| 13 | [carbrake](src/literature/carbrake/README.md) | LF playground `CarBrake` | logical, `after` and physical links | federation |

## Common choices

- **Output to a `log` port, not to stdout.** The test reads it from the trace with
  `RunResult.valuesOf("main.x.log")`. The `@main` prints the same trace.
- **Pure bodies; execution time is a cost of the run.** The LF sources model slow work with
  `lf_sleep`. Here a body cannot sleep: the slow reaction has a name, and the run gets its cost
  (`Run.costs("main.v.vision" -> 50.ms)`, a `BodyTime.Virtual`). The driver waits the cost after
  the body. Console output is the driver's job (`Run.interactive(..., watch)`).
- **Fast mode when physical time does not matter.** It is deterministic and quick.
- **Scaled times in real-time tests.** A deadline compares physical time with logical time. On a
  cold or loaded JVM, the first tag can be tens of milliseconds late. The suites scale the source
  times up (×4 or ×10) and do a warm-up run in `beforeAll`. Each README says by how much.
- **Federations in one JVM.** `Run.federation` runs all federates and the RTI in memory. The start
  tag is 1 s after the last federate is ready, as reactor-c's `DELAY_START`.

- **No assembly warnings.** `AssemblySuite` assembles every program and requires zero errors and
  zero warnings. A width mismatch is only a warning (as in lfc): its extra channels stay silently
  unconnected. The Scala types check value types only; assembly checks the reactor rules
  (causality loops, one driver per port, trigger, source and effect scopes, modes, watchdogs).

## Not a "feature"

The repository rule "1 feature = 1 Allium spec = 1 document = 1 Gherkin directory" applies to
features of the runtime. This module adds no runtime behaviour: it is documentation that uses
existing features. The features themselves are specified in `features/` and tested in
`modules/features`.

See also `wiki/project/literature-examples.md`.
