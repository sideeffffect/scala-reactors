# Aircraft door: consistency or availability, set by `maxwait`

A door must disarm before it opens. With decentralized coordination, `maxwait` decides if the door waits for the slow camera.

## Source

- Paladino, Lee, Akella: "Consistency with decentralized coordination", Lingua Franca blog,
  2025-10-14, <https://www.lf-lang.org/blog/decentralized-consistency>. The `AircraftDoor` program.
  Local copy: [raw/distributed/2025-10-14-lf-blog-decentralized-consistency.md](../../../../../raw/distributed/2025-10-14-lf-blog-decentralized-consistency.md)
- Lohstroh, Bateni, Menard, Schulz-Rosengarten, Castrillon, Lee: "Deterministic Coordination across
  Multiple Timelines", ACM TECS 23(5), 2024, <https://doi.org/10.1145/3615357>. Sec. 1 states the
  door problem. Local copy: [raw/papers/2024-08-01-lohstroh-deterministic-coordination-multiple-timelines-tecs.md](../../../../../raw/papers/2024-08-01-lohstroh-deterministic-coordination-multiple-timelines-tecs.md)
- Paladino, Li, Lee: "Maxwait", 2026, <https://arxiv.org/abs/2601.21146>, Fig. 1.
  Local copy: [raw/distributed/2026-01-29-paladino-maxwait.md](../../../../../raw/distributed/2026-01-29-paladino-maxwait.md)
- Code: [AircraftDoor.scala](AircraftDoor.scala), test: [AircraftDoorSuite.scala](../../../test/src/literature/aircraftdoor/AircraftDoorSuite.scala)

## What it teaches

- The door has two services: `disarm` and `open`. Two different senders call them.
- If both commands have the same tag, `disarm` must run first. Else the escape slide deploys.
- Reactions of one reactor at one tag run in declaration order. `Door` declares `disarm` first.
- The two messages have the same tag, but not the same arrival time. The camera is slow.
- With decentralized coordination, each federate decides alone when to advance its tag.
  `maxwait` is how long the door waits for unknown inputs past the tag in physical time.
- `maxwait = forever` gives consistency: the order is always correct, but the door can wait long.
- A small `maxwait` gives availability: the door does not wait, but a late message is out of order.
  It is a safe-to-process (STP) violation. The `tardy` handler runs for it.

## Structure

```mermaid
flowchart LR
  subgraph AircraftDoor ["AircraftDoor (decentralized federation)"]
    subgraph c ["c: Cockpit"]
      press(("timer press (100 ms)"))
      cR["reaction: open = true"]
    end
    subgraph v ["v: Camera"]
      vR["reaction vision (50 ms): rampPresent = true"]
    end
    subgraph d ["d: Door (maxwait)"]
      dDis["reaction 1: disarm (tardy)"]
      dOpen["reaction 2: open (tardy)"]
      st[("disarmed")]
    end
    press --> cR
    cR -- "open" --> dOpen
    cR -- "open to checkRamp" --> vR
    vR -- "rampPresent to disarm" --> dDis
    dDis -.- st
    dOpen -.- st
    dDis -- "log" --> logOut(["d.log"])
    dOpen -- "log" --> logOut
  end
```

## Execution over physical time

```mermaid
sequenceDiagram
  participant C as Cockpit
  participant V as Camera
  participant D as Door
  Note over C,D: logical tag (100 ms, 0)
  C->>D: open (arrives at once)
  C->>V: checkRamp
  Note over V: vision takes 50 ms
  alt maxwait = None (forever)
    Note over D: wait: disarm is not known at 100 ms
    V->>D: disarm, tag (100 ms, 0)
    D->>D: reaction 1: "Door disarmed"
    D->>D: reaction 2: "Door open"
  else maxwait = 10 ms
    Note over D: 10 ms pass: assume disarm absent
    D->>D: reaction 2: "Door open: ESCAPE SLIDE DEPLOYED"
    V->>D: disarm, tag (100 ms, 0), now in the past
    D->>D: tardy: "STP violation on disarm"
  end
```

## Expected behaviour

The test reads `main.d.log` with `RunResult.valuesOf`. Vision time is 50 ms.

| `maxwait` | `d.log` | Tag |
|---|---|---|
| `None` (forever) | `Door disarmed`, then `Door open` | both `(100 ms, 0)` |
| `Some(10.ms)` | `Door open: ESCAPE SLIDE DEPLOYED`, then `STP violation on disarm` | first at `(100 ms, 0)` |

The test does not check the tag of the tardy entry. In LF, a tardy handler runs at a tag later
than the intended tag of the message.

## Why it is implemented this way

- `Federation(Coordination.Decentralized)`: `maxwait` is a decentralized feature. With centralized
  coordination the RTI gives the assurance, and the door always waits.
- `Federate(Door(), maxwait = maxwait)` is LF `@maxwait(...) d = new Door()`. `None` is `forever`.
- The body of the camera's reaction `vision` is pure. Its execution time is a cost of the platform,
  given with the run: `AircraftDoorCosts.vision(50.ms)` is `BodyTime.Virtual` with 50 ms for
  `main.v.vision`. The driver waits that long after the body, as the vision algorithm takes. The DSL
  has no `sleep`. The run must be real time: `Run.federation`, not fast mode.
- `.tardy(...)` is the LF `tardy {= ... =}` handler of a reaction.
- The door writes to a `log` output port, not to `println`. The test reads the trace with
  `RunResult.valuesOf("main.d.log")` and checks values and tags.
- Vision time (50 ms) is 5 times `maxwait` (10 ms). So physical jitter does not change the result.

## Deviations from the source

- The blog's `open` reaction prints `Door open` or `Door closed` from the input value. Here the
  open message reports if the slide deploys. This makes the failure visible in the log.
- The blog prints the intended and the current tag in the tardy handler. Here it logs one string.
- The blog does not give the cockpit and camera code. Here the cockpit presses at 100 ms, and the
  camera takes 50 ms and always sees the ramp.

## How to run

```sh
./mill literature-zio.runMain literature.aircraftdoor.aircraftDoorMain
./mill literature-zio.test.testOnly literature.aircraftdoor.AircraftDoorSuite
```

The main runs both cases and prints the trace of each.
