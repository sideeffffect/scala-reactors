# Relay: a "no-op" hop that does not break determinism

A relay between two reactors does not change the result. With actors, the same relay makes the result nondeterministic.

## Source

- Lohstroh, Menard, Bateni, Lee: "Toward a Lingua Franca for Deterministic Concurrent Systems",
  ACM TECS 20(4), 2021, <https://dl.acm.org/doi/10.1145/3448128>.
  Fig. 2 is the actor version. Fig. 7 and Fig. 8 are the reactor version (`Composite`).
- Local copy: [raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md](../../../../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md)
- Code: [Relay.scala](Relay.scala), test: [RelaySuite.scala](../../../test/src/literature/relay/RelaySuite.scala)

## What it teaches

- `Y` sends `dbl` and `inc(1)` at startup. Both events have the same tag `(0, 0)`.
- `dbl` goes through `Relay`. `inc` goes directly to `X`.
- In the actor version (Fig. 2), `X` can get `inc` first or `dbl` first. It prints 2 or 3.
- In the reactor version, a connection takes zero logical time. So both events reach `X` at the same tag.
- Two reactions of one reactor at the same tag run in declaration order. `X` declares `dbl` first.
  So `X` always computes `1 * 2 + 1 = 3`.
- The order does not depend on the thread schedule. With 4 workers the result is the same.
- `SwappedX` declares `inc` first. The result changes to `(1 + 1) * 2 = 4`. It is still deterministic.

## Structure

```mermaid
flowchart LR
  startup(("startup")) --> yR
  subgraph Composite
    subgraph Y
      yR["reaction 1"]
    end
    subgraph Relay
      rR["reaction 1"]
    end
    subgraph X
      xD["reaction 1: dbl"]
      xI["reaction 2: inc"]
      count[("count = 1")]
    end
    yR -- "dbl" --> rR
    rR -- "out to dbl" --> xD
    yR -- "inc = 1" --> xI
    xD -.- count
    xI -.- count
    xI -- "log" --> logOut(["x.log"])
  end
```

`SwappedComposite` is the same graph with `SwappedX`. In `SwappedX`, `inc` is reaction 1 and `dbl` is reaction 2. Both reactions write `log`.

## Execution at tag (0, 0)

```mermaid
sequenceDiagram
  participant Y
  participant R as Relay
  participant X
  Note over Y,X: tag (0, 0), one logical instant
  Y->>R: dbl
  Y->>X: inc(1)
  R->>X: dbl
  Note over X: reaction 1 (dbl): count = 1 * 2 = 2
  Note over X: reaction 2 (inc): count = 2 + 1 = 3, log 3
```

## Expected behaviour

The test reads `main.x.log` with `RunResult.valuesOf`.

| Program | Workers | Tag | `x.log` |
| --- | --- | --- | --- |
| `Composite` | 1 | (0, 0) | 3 |
| `Composite`, 50 runs | 4 | (0, 0) | 3 (all 50 runs equal) |
| `SwappedComposite` | 1 | (0, 0) | 2, then 4 |

## Why it is implemented this way

- `X` writes the count to a `log` output port. It does not call `println`.
  The test reads the trace with `RunResult.valuesOf("main.x.log")` and compares exact values.
- The program uses fast mode (`Run.fast`). It has no timers, so physical time does not matter.
  Fast mode makes the test quick.
- The 4-worker test runs 50 times. One run cannot show a race. 50 equal runs give evidence that the result does not depend on the thread schedule.
- `SwappedX` is a separate class. The only change is the order of the two `reaction` calls.
  This isolates the claim "declaration order is the priority".

## Deviations from the source

- The paper prints the count with `printf`. Here `X` writes it to the `log` port.
- `SwappedX` and `SwappedComposite` are not in the paper. They show that the order comes from the declaration order.
- In `SwappedX`, both reactions write `log` at tag `(0, 0)`. The trace records both writes (2 and 4).
  In LF, a port has one value per tag, so a downstream reactor would see only the last value, 4.

## How to run

```sh
./mill literature-zio.runMain literature.relay.relayMain
./mill literature-zio.test.testOnly literature.relay.RelaySuite
```
