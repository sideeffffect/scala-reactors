# Car brake: consistency, availability, and a bounded `after` delay

A driver presses the brake pedal while a vision federate analyses a frame. Three wirings show
what that analysis does to the pedal deadline.

## Source

- LF playground `car-brake/` (`CarBrake.lf`, `CarBrake2.lf`, `CarBrake3.lf`; Christian Menard,
  Edward A. Lee), <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/car-brake>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-car-brake.md](../../../../../raw/lingua-franca/2026-12-19-playground-car-brake.md)
- Lee, Akella, Bateni, Lin, Lohstroh, Menard: "Consistency vs. Availability in Distributed
  Cyber-Physical Systems", ACM TECS (EMSOFT 2023). Earlier version: <https://arxiv.org/abs/2109.07771>.
- Code: [CarBrake.scala](CarBrake.scala), test: [CarBrakeSuite.scala](../../../test/src/literature/carbrake/CarBrakeSuite.scala)

## What it teaches

- `Vision` makes a frame every 33 ms. The assistant analyses each frame for 10 ms of physical time.
  It asks to brake on every tenth frame.
- `Braking` reacts to the pedal (a physical action, deadline 3 ms) and to the assistant (deadline 25 ms).
- **Logical** (`->`): consistent. A pedal tag can only run when braking knows all assistant inputs
  up to that tag. The assistant is busy, so braking waits, and the pedal deadline is missed.
- **After** (`-> after 20 ms`): a bounded inconsistency. An assistant message gets its tag + 20 ms.
  The analysis (10 ms) is shorter than 20 ms, so braking never waits for it. Still deterministic.
- **Physical** (`~>`): available. The message gets a new tag from physical time at arrival.
  Braking never waits, but the automatic tag is nondeterministic.

## Structure

```mermaid
flowchart LR
  subgraph CarBrake ["CarBrake (centralized federation)"]
    subgraph vision ["vision: Vision"]
      t(("timer t (firstFrame, framePeriod)"))
      camR["Camera reaction: frame"]
      asR["BrakingAssistant reaction analyse (analysis time)"]
      t --> camR
      camR -- "frame" --> asR
    end
    subgraph braking ["braking: Braking"]
      st(("startup"))
      ped(("physical action pedal"))
      thr["startup: thread presses pedal"]
      manR["reaction: manual (deadline pedalDeadline)"]
      autoR["reaction: automatic (deadline autoDeadline)"]
      st --> thr
      thr -. "schedule" .-> ped
      ped --> manR
    end
    asR -- "triggerBrake: Logical ->, After -> after, Physical ~>" --> autoR
    manR -- "log" --> logOut(["braking.log"])
    autoR -- "log" --> logOut
  end
```

## Pedal pressed during an analysis (test times)

```mermaid
sequenceDiagram
  participant V as Vision
  participant B as Braking
  participant P as Pedal thread
  Note over V: frame k at tag T, analysis 100 ms of physical time
  P->>B: pedal at physical T + 10 ms
  alt Logical connection
    Note over B: wait: vision may still send at a tag up to T + 10 ms
    V->>B: analysis done near T + 100 ms
    B->>B: "manual: DEADLINE MISSED" (lag about 90 ms > 30 ms)
  else After connection, delay 200 ms
    Note over B: vision cannot send a tag below T + 200 ms
    B->>B: "manual" at once (lag < 30 ms)
  else Physical connection
    Note over B: no wait for vision
    B->>B: "manual" at once
  end
```

## Expected behaviour

The test uses `Timing.source.scaled(10)`: frames every 330 ms from 200 ms, analysis 100 ms, pedal
deadline 30 ms, automatic deadline 250 ms, after 200 ms. The pedal is pressed 10 ms into the
analysis of frames 1, 2 and 3 (at 540, 870 and 1200 ms). The run lasts 1500 ms.

| Wiring | Manual entries in `braking.log` | Automatic entries |
|---|---|---|
| `Logical` | 3 × `manual: DEADLINE MISSED` | `automatic` at `(200 ms, 0)` |
| `After` | 3 × `manual` | `automatic` at `(400 ms, 0)` |
| `Physical` | 3 × `manual` | one `automatic` (deadline met), tag time ≥ 300 ms |

Frame 0 (counter 0) is the only frame in the run that asks to brake.

## Why it is implemented this way

- Two federates, as in the LF source: the wirings only differ when vision and braking do not share
  one event queue. `Run.federation` runs them in one JVM in real time.
- `Wiring` picks `link`, `link(after = ...)` or `linkPhysical`. One class covers the three LF files.
- The pedal is a `PhysicalAction` whose source is a parameter: `CarBrake(wiring, pedalPresses(presses), tm)`. `pedalPresses` is in the driver file `CarBrakeMain.scala`, because the reactor file is in safe mode and cannot start threads. The engine starts
  the source with the reactor; its daemon thread schedules the action at fixed physical offsets
  from the start time (`PhysicalHandle.startTime`). This replaces the source's keyboard thread, so the test is repeatable.
- The body of the assistant's reaction `analyse` is pure. The analysis time is a cost of the
  platform, given with the run: `CarBrakeCosts.analysis(tm)` (`BodyTime.Virtual`). The driver waits
  `tm.analysis` of physical time after the body, as the vision algorithm takes.
- `Timing.scaled(10)`: the source pedal deadline is 3 ms. That is too small for JVM jitter. Each
  time ×10 keeps the behaviour and gives each deadline at least 30 ms of slack.
- Braking writes to a `log` output port, not to `println`. The test reads it with
  `RunResult.valuesOf("main.braking.log")`.

## Deviations from the source

- The source presses the pedal in a thread every 1005 ms (`lf_sleep(MSEC(1005))`). The main does the
  same (9 presses in 10 s). The test presses at chosen times instead.
- The source prints messages with physical times. Here the reactions write short strings to `log`.
- The playground README says `after` adds 10 ms; `CarBrake3.lf` uses 20 ms. This code uses 20 ms.
- The test uses times ×10 of the source (see above).

## How to run

```sh
./mill literature-zio.runMain literature.carbrake.carBrakeMain
./mill literature-zio.test.testOnly literature.carbrake.CarBrakeSuite
```

The main runs the three wirings with source times for 10 s each.
