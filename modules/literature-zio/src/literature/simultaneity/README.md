# Simultaneity: tags, logical simultaneity and microsteps

Events are simultaneous only if they have the same tag: the same time and the same microstep.

## Source

- LF playground, `patterns/Simultaneity.lf`:
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/patterns>
- LF handbook, "Superdense Time": <https://www.lf-lang.org/docs/writing-reactors/superdense-time>
- Local copies:
  [raw/lingua-franca/2026-12-19-playground-simultaneity.md](../../../../../raw/lingua-franca/2026-12-19-playground-simultaneity.md),
  [raw/lingua-franca/lf-handbook-superdense-time.md](../../../../../raw/lingua-franca/lf-handbook-superdense-time.md)
- Shutdown tag on starvation (reactor-c): [raw/runtimes/2026-12-03-reactor-c-watchdog-starvation.md](../../../../../raw/runtimes/2026-12-03-reactor-c-watchdog-starvation.md)
- Code: [Simultaneity.scala](Simultaneity.scala), test: [SimultaneitySuite.scala](../../../test/src/literature/simultaneity/SimultaneitySuite.scala)

## What it teaches

- A tag is a pair (time, microstep).
- `Simultaneity`: `s1` fires every 100 ms, `s2` every 200 ms. Every 200 ms both fire at the same tag.
  The sink reaction is triggered by `in1` and `in2`. It runs once per tag and sees both inputs present.
- `Microsteps`: a logical action with zero delay fires at the same time, one microstep later.
  Five reactions run at time 0, at microsteps 0 to 4. Logical time does not advance.
- When the event queue is empty, the program stops. Shutdown runs one microstep after the last tag. So the final tag is (0, 5).
- `NotSimultaneous`: `x` is set at (0, 0), `y` at (0, 1). They have the same time but different tags.
  The destination never sees them together.

## Structure

```mermaid
flowchart LR
  subgraph Simultaneity
    subgraph s1 ["s1: Source(100 ms)"]
      t1(["timer t (0, 100 ms)"]) --> r1["reaction 1"]
    end
    subgraph s2 ["s2: Source(200 ms)"]
      t2(["timer t (0, 200 ms)"]) --> r2["reaction 1"]
    end
    subgraph s ["s: Sink"]
      sr["reaction 1: in1, in2"]
    end
    r1 -- "out to in1" --> sr
    r2 -- "out to in2" --> sr
    sr -- "log" --> sLog(["s.log"])
  end
```

```mermaid
flowchart LR
  subgraph Microsteps
    st(("startup")) --> mr["reaction 1: startup, a"]
    mr -- "schedule, delay 0" --> ma{{"logical action a"}}
    ma --> mr
    mr -- "log" --> mLog(["log"])
  end
  subgraph NotSimultaneous
    st2(("startup")) --> n1["reaction 1"]
    n1 -- "schedule, delay 0" --> rep{{"logical action repeat"}}
    rep --> n2["reaction 2"]
    n1 -- "d.x" --> dr["d: reaction 1: x, y"]
    n2 -- "d.y" --> dr
    dr -- "log" --> dLog(["d.log"])
  end
```

## Tags over superdense time

```mermaid
sequenceDiagram
  participant M as Microsteps
  participant N as NotSimultaneous
  participant D as Destination
  Note over M,D: tag (0, 0)
  Note over M: log 1, schedule a
  N->>D: x
  Note over D: log "x"
  Note over M,D: tag (0, 1)
  Note over M: log 2, schedule a
  N->>D: y
  Note over D: log "y"
  Note over M,D: tags (0, 2) to (0, 4)
  Note over M: log 3, 4, 5. At count 5, no schedule
  Note over M,D: tag (0, 5)
  Note over M: shutdown, final tag
```

The two programs run separately. The chart shows them on one time axis only to compare the tags.

## Expected behaviour

`Simultaneity` (`main.s.log`, value is (in1, in2)):

| Tag | `s.log` |
| --- | --- |
| (0 ms, 0) | (Some(0), Some(0)) |
| (100 ms, 0) | (Some(1), None) |
| (200 ms, 0) | (Some(2), Some(1)) |
| ... | ... |
| (k * 100 ms, 0) | (Some(k), Some(k / 2)) if k is even, else (Some(k), None) |
| (1000 ms, 0) | (Some(10), Some(5)) |

`Microsteps` (`main.log`) and `NotSimultaneous` (`main.d.log`):

| Program | Tag | Output |
| --- | --- | --- |
| `Microsteps` | (0, 0) ... (0, 4) | 1, 2, 3, 4, 5 |
| `Microsteps` | final tag | (0, 5) |
| `NotSimultaneous` | (0, 0) | "x" |
| `NotSimultaneous` | (0, 1) | "y" |

The timeout is 1 s. The timer events at 1000 ms are at the timeout tag, so they still run. This gives 11 sink outputs.

## Why it is implemented this way

- The sink writes `(Option[Int], Option[Int])` to a `log` port. `getOption` shows directly which inputs are present.
  The test reads the trace with `RunResult.valuesOf` and compares exact tags.
- The upstream sink prints lines. A typed `log` value is easier to compare than text.
- All three programs run in fast mode (`Run.fast`). Only logical time matters here.
- The test checks `RunResult.finalTag` for `Microsteps`. This pins the LF starvation rule: shutdown at the current microstep plus one.
- `NotSimultaneous` writes `d.x` from the container. A container reaction may set an input of a child.

## Deviations from the source

- The playground sink prints the elapsed time and the present inputs. Here it writes them to `log`.
- `Microsteps` and `NotSimultaneous` are not in `Simultaneity.lf`. They are the two examples of the "Superdense Time" handbook page.
- The handbook prints the absolute logical time and the microstep. Here the tag is in the trace, and `log` carries only the count or the present inputs.

## How to run

```sh
./mill literature-zio.runMain literature.simultaneity.simultaneityMain
./mill literature-zio.test.testOnly literature.simultaneity.SimultaneitySuite
```
