# Modal: reset and history transitions pause or restart mode-local time

A modal reactor has modes. Timers and actions of an inactive mode do not fire. A reset transition restarts them. A history transition resumes them.

## Source

- lfc test `test/C/src/modal_models/ModalActions.lf`:
  <https://github.com/lf-lang/lingua-franca/blob/0d84d3a/test/C/src/modal_models/ModalActions.lf>.
  It is the executable form of the timing example on the handbook page "Modal Reactors":
  <https://www.lf-lang.org/docs/writing-reactors/modal-models>.
- Schulz-Rosengarten et al.: "Modal Reactors", 2023, <https://arxiv.org/abs/2301.09597>.
- Local copies:
  [raw/lingua-franca/2026-12-19-lfc-test-modal-actions.md](../../../../../raw/lingua-franca/2026-12-19-lfc-test-modal-actions.md),
  [raw/lingua-franca/lf-handbook-modal-models.md](../../../../../raw/lingua-franca/lf-handbook-modal-models.md),
  [raw/papers/2023-01-23-schulz-rosengarten-et-al-modal-reactors.md](../../../../../raw/papers/2023-01-23-schulz-rosengarten-et-al-modal-reactors.md)
- Code: [Modal.scala](Modal.scala), test: [ModalSuite.scala](../../../test/src/literature/modal/ModalSuite.scala)

## What it teaches

- Each mode has its own local time. It advances only while the mode is active.
- Mode `One` has timer `t1` (0, 750 ms) and action `delay1` (500 ms). Mode `Two` has `t2` and `delay2` with the same values.
- `ModalActions` sends `next` every second, from 1 s. Each `next` switches the mode.
- `One -> Two` is a **reset** transition. `Two` starts from local time 0: its timer fires at once (one microstep later), and pending events of `Two` are dropped.
- `Two -> One` is a **history** transition. `One` continues where it stopped. Pending timers and actions keep their remaining delay.
- A mode switch takes effect at the next microstep. So `t2` fires at (1000 ms, 1), not at (1000 ms, 0).

## Structure

```mermaid
flowchart LR
  subgraph ModalActions
    stepper(["timer stepper (1 s, 1 s)"]) --> sr["reaction 1"]
    sr -- "modal.next" --> nextIn
    subgraph modal ["modal: Modal"]
      nextIn(["input next"])
      subgraph One ["mode One (initial)"]
        t1(["timer t1 (0, 750 ms)"]) --> o1["reaction 1"]
        o1 -- "schedule" --> d1{{"logical action delay1 (500 ms)"}}
        d1 --> o2["reaction 2"]
        o3["reaction 3: next"]
      end
      subgraph Two ["mode Two"]
        t2(["timer t2 (0, 750 ms)"]) --> w1["reaction 1"]
        w1 -- "schedule" --> d2{{"logical action delay2 (500 ms)"}}
        d2 --> w2["reaction 2"]
        w3["reaction 3: next"]
      end
      nextIn --> o3
      nextIn --> w3
      logOut(["output log"])
      o1 --> logOut
      o2 --> logOut
      o3 --> logOut
      w1 --> logOut
      w2 --> logOut
      w3 --> logOut
    end
  end
```

## Modes

```mermaid
stateDiagram-v2
  [*] --> One
  One --> Two: next, reset(Two)
  Two --> One: next, history(One)
```

## Mode-local time

```mermaid
sequenceDiagram
  participant S as stepper
  participant O as mode One
  participant T as mode Two
  Note over O: 0: a1 scheduled. 500: a1 executed. 750: a1 scheduled
  S->>O: next at 1000
  Note over O: One pauses. delay1 has 250 ms left, t1 has 500 ms left
  O->>T: reset
  Note over T: (1000, 1): a2 scheduled. 1500: executed. 1750: scheduled
  S->>T: next at 2000
  Note over T: Two pauses. delay2 has 250 ms left
  T->>O: history
  Note over O: 2250: a1 executed. 2500: a1 scheduled. 3000: a1 executed
  S->>O: next at 3000
  O->>T: reset
  Note over T: old delay2 dropped. (3000, 1): a2 scheduled. 3500: executed. 3750: scheduled
  S->>T: next at 4000
  T->>O: history
```

## Expected behaviour

The test reads `main.modal.log`. It must equal the lfc trace: 16 events until the 4 s timeout.

| Tag (ms, microstep) | `modal.log` |
| --- | --- |
| (0, 0) | a1 scheduled |
| (500, 0) | a1 executed |
| (750, 0) | a1 scheduled |
| (1000, 0) | switch to Two (reset) |
| (1000, 1) | a2 scheduled |
| (1500, 0) | a2 executed |
| (1750, 0) | a2 scheduled |
| (2000, 0) | switch to One (history) |
| (2250, 0) | a1 executed |
| (2500, 0) | a1 scheduled |
| (3000, 0) | a1 executed |
| (3000, 0) | switch to Two (reset) |
| (3000, 1) | a2 scheduled |
| (3500, 0) | a2 executed |
| (3750, 0) | a2 scheduled |
| (4000, 0) | switch to One (history) |

At (3000, 0), `a1 executed` comes before the switch. Both reactions are in mode `One`, and `delay1` is declared before `next`.

## Why it is implemented this way

- The lfc test has five `int` outputs and a `TraceTesting` reactor. Here one `log: String` port carries all events.
  The test reads it with `RunResult.valuesOf("main.modal.log")` and compares the full trace.
- The test uses fast mode (`Run.fast`). The lfc test has `fast: false`, but the trace has only logical tags, so fast mode gives the same trace in milliseconds.
- Each timer, action and reaction of a mode names it: `mode = Some(one)`. This matches `mode One { ... }` in LF.
- A reaction declares the transition among its effects: `two.reset` or `one.history`. Its body returns `two.reset.effect`. This matches `-> reset(Two)` and `lf_set_mode(Two)`.

## Deviations from the source

- Five `int` outputs became one `log` port with text events. The order of events within one tag follows reaction order. The lfc trace has one row per tag.
- The lfc test checks delta times between rows. Here the test checks absolute tags, including the microstep.
- The lfc test prints with `printf`. Here nothing prints, except `Run.print` in `modalMain`.

## How to run

```sh
./mill literature-zio.runMain literature.modal.modalMain
./mill literature-zio.test.testOnly literature.modal.ModalSuite
```
