# Train door: order commands in logical time, and enforce the order in physical time

The door must be locked while the train moves. Two versions: the simplest controller sends both commands at one tag. The second version orders them with `after` delays and enforces the order with deadlines.

## Source

- LF playground, `train-door/` (`TrainDoorSimplest.lf`, `TrainDoorWithDeadlines.lf`, which imports its `Controller` from `TrainDoorAsymmetric.lf`):
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/train-door>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-train-door.md](../../../../../raw/lingua-franca/2026-12-19-playground-train-door.md)
- The verification problem: Sirjani, Lee, Khamespanah, "Verification of Cyberphysical Systems", Mathematics 8(7):1068, 2020, <https://doi.org/10.3390/math8071068>.
  Local copy: [raw/concurrency/sirjani-lee-khamespanah-verification-of-cps-2020.md](../../../../../raw/concurrency/sirjani-lee-khamespanah-verification-of-cps-2020.md)
- Code: [TrainDoor.scala](TrainDoor.scala), test: [TrainDoorSuite.scala](../../../test/src/literature/traindoor/TrainDoorSuite.scala)

## What it teaches

- Commands come from an operator. They enter the program as a physical action.
- `TrainDoorSimplest`: one command sets `lock` and `move` at one tag. Door and train react at the same logical time. In physical time, they can react in either order. The model does not say that the door locks before the train moves.
- `TrainDoorWithDeadlines`: the controller sends `lock` now and `move` 51 ms later (`after = 51.ms`). It sends `stop` now and `unlock` 51 ms later. Now the order is logical: lock before move, stop before unlock.
- A logical order is not yet a physical order. The deadlines close the gap.
- Locking has a 50 ms deadline. So the door locks before physical time reaches the tag of `move`, 51 ms later. The same applies to stop (50 ms) and unlock.
- If a deadline is missed, the handler logs a warning and ignores the command.

## Structure

```mermaid
flowchart LR
  op(["operator or test"]) -. "run.schedule" .-> cmd
  subgraph TrainDoorWithDeadlines
    subgraph controller
      cmd{{"physical action command"}} --> cR["Go: lock, move. Stop: unlock, stop"]
    end
    subgraph door
      dL["lock, deadline 50 ms"]
      dU["unlock"]
    end
    subgraph train
      tS["stop, deadline 50 ms"]
      tM["move, deadline 48 ms"]
    end
    cR -- "lock" --> dL
    cR -- "unlock, after 51 ms" --> dU
    cR -- "move, after 51 ms" --> tM
    cR -- "stop" --> tS
  end
  dL --> dlog(["door.log"])
  dU --> dlog
  tS --> tlog(["train.log"])
  tM --> tlog
```

`TrainDoorSimplest` has one `lock` and one `move` connection, both without `after`. A Boolean value says lock or unlock, move or stop.

## Timeline of the version with deadlines

```mermaid
sequenceDiagram
  participant C as controller
  participant D as door
  participant T as train
  Note over C: tag T0: Go
  C->>D: tag T0: lock
  Note over D: Locking the door. Must start before T0 + 50 ms
  C->>T: tag T0 + 51 ms: move
  Note over T: Train moving.
  Note over C: tag T1, 200 ms later: Stop
  C->>T: tag T1: stop
  Note over T: Train stopped. Must start before T1 + 50 ms
  C->>D: tag T1 + 51 ms: unlock
  Note over D: Door unlocked.
```

## Expected behaviour

The test sends Go, waits 200 ms, sends Stop, waits 200 ms, and stops. It collects every write to a port that ends in `.log`, in trace order.

| Program | Log, in order | Tags |
| --- | --- | --- |
| `TrainDoorSimplest` | `Door locked.`, `Train moving.`, `Door unlocked.`, `Train stopped.` | entries 1 and 2 at one tag, entries 3 and 4 at one tag |
| `TrainDoorWithDeadlines` | `Locking the door.`, `Train moving.`, `Train stopped.`, `Door unlocked.` | entry 2 is 51 ms after entry 1, entry 4 is 51 ms after entry 3 |

## Why it is implemented this way

- The command is an `enum Command` (`Go`, `Stop`), which `derives CanEqual` for `==` under `strictEquality`. The source uses an `int` (1 or 0).
- `trainDoorMain` reads stdin on the driver thread of `Run.interactive` and calls `run.schedule`. No thread in a startup reaction is necessary.
- `Run.interactive` runs in real time with `keepalive`. A command can come at any time, and deadlines need physical time.
- Door and train write to `log` output ports, also from the deadline handlers. The test reads the trace, so it sees a missed deadline as a different message.
- The test checks the gap between tags, not physical times. The gap is exact: 51 ms.
- `beforeAll` runs one short game first. On a cold JVM, the first tag can be later than the 48 ms deadline.

## Deviations from the source

- The source `Controller` starts a thread that reads stdin in a startup reaction. Here the driver of `Run.interactive` reads stdin.
- The source `Door` of `TrainDoorWithDeadlines` has a physical action `external_open`, an `open` state, a startup placeholder, and an "unlock" branch in the `lock` reaction. In the source, nothing triggers them: no code schedules `external_open`, and the controller always sends `lock = true`. They are left out here.
- The source marks `Train` and `Door` as `realtime reactor`. The DSL has no such keyword. The deadlines give the real-time requirement.
- The source prints with `lf_print` and `lf_print_warning`. Here the messages go to `log` ports.
- `TrainDoor.lf`, `TrainDoorAsymmetric.lf` (100 ms `after`) and `TrainDoorWithOpen.lf` are not implemented.

## How to run

```sh
./mill literature-zio.runMain literature.traindoor.trainDoorMain
./mill literature-zio.test.testOnly literature.traindoor.TrainDoorSuite
```
