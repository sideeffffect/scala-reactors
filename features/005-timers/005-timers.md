# Timers

A timer is a source of events at fixed logical times. It fires first at its **offset**, then once
per **period**. Without a period it fires once. Timers are deterministic: their tags depend only
on the program, never on the physical clock.

| Artefact | Path |
|---|---|
| Spec | [`features/005-timers/005-timers.allium`](005-timers.allium) |
| Scenarios | [`features/005-timers/timers.feature`](timers.feature) |
| Code | `modules/core/src/reactors/Model.scala` (`Timer`, `Reactor.timers`), `Engine.scala` (timer events) |
| Wiki | [Actions and Timers](../../wiki/reactors/actions-and-timers.md) |

## Declaring a timer

```scala
final class Blink extends Stateless:
  val t: Timer = Timer(30.ms, 100.ms) // offset 30 ms, period 100 ms
  val at: Output[Tag] = Output[Tag]
  override def timers = Vector(t)
  override def outputs = Vector(at)
  override def reactions = Vector(
    Reaction[S].on(t).effects(at)((s, v) => (s, at := v.elapsedTag))
  )
```

```lf
timer t(30 ms, 100 ms)
```

| Form | Offset | Period | Fires |
|---|---|---|---|
| `timer t` / `Timer()` | 0 | none | once, at the tag of `startup` |
| `timer t(o)` / `Timer(o)` | o | none | once, at (o, 0) |
| `timer t(o, p)` / `Timer(o, p)` | o | p | at (o + k·p, 0) for k = 0, 1, 2, … |
| `timer t(o, 0)` / `Timer(o, 0)` | o | 0 | once, at (o, 0): a period of 0 is one-shot |

## When a timer fires

```mermaid
stateDiagram-v2
  [*] --> Armed: ProgramStarts\nnext_time = offset
  [*] --> Done: ProgramStarts\noffset > timeout
  Armed --> Armed: LogicalTimeReaches(next_time)\nperiod > 0: next_time += period
  Armed --> Done: LogicalTimeReaches(next_time)\nno period or period 0
  Armed --> Done: program stopped or\nnext_time > timeout
  Done --> [*]
```

Each event of a timer is at microstep 0. The timer is present only at that tag, so every
reaction it triggers runs at (offset + k·period, 0). At any other tag `t.isPresent` is false,
also in a reaction that another trigger starts (LF test `Rust/TimerIsPresent.lf`: timers
a(0, 5 ms), b(1 ms, 5 ms) and c(1 ms) present as "a", "b c", "a", "b" at 0, 1, 5, 6 ms).

```mermaid
gantt
  title timer(30 ms, 100 ms) with timeout 250 ms
  dateFormat x
  axisFormat %L ms
  section t
  event 1 :milestone, 30, 0
  event 2 :milestone, 130, 0
  event 3 :milestone, 230, 0
  section program
  timeout :milestone, 250, 0
```

## Rules

- **TimerArmsAtStart**: at start, the first event is at the offset. An offset after the timeout
  arms no event (reactor-c `_lf_initialize_timer` checks the stop tag): with no other event the
  run starves at (0, 1), it does not wait until the timeout.
- **TimerFires**: when logical time reaches the next event, the timer is present at
  (time, 0). A periodic timer then arms the next event one period later.
- A timer fires no more when the program has stopped, or when the event is after the timeout.
  An event exactly at the timeout tag still fires: the timeout tag is the last tag of the run
  (LF semantics; see [Startup, shutdown and stop](../008-startup-shutdown-stop/008-startup-shutdown-stop.md)).

Invariants:

- **AtMicrostepZero**: every timer event is at microstep 0.
- **NoEventBeforeOffset**: no event is before the offset.
- **SameScheduleSameTags**: two timers with the same offset and period are logically
  simultaneous.

## Real time and fast mode

In fast mode the runtime does not wait for the physical clock. In real time it waits until the
physical time reaches the tag. The tags are the same in both modes: a scenario checks this.

## Deviations from upstream

None. The rules match the LF handbook and reactor-c (`_lf_initialize_timer`,
`_lf_trigger_timer`; a timer is rescheduled only if its period is > 0). Timers inside modes follow mode-local time: see
[Modes](../010-modes/010-modes.md).
