# Modes

A modal reactor splits its contents into **modes**. Exactly one mode is active at a time. Only
the contents of the active mode (and the contents outside all modes) react. A reaction requests a
**transition** to another mode. The switch happens at the end of the tag, so the new mode can react
one microstep later. Timers and actions in a mode follow **mode-local time**: it stands still while
the mode is inactive.

| Artefact | Path |
|---|---|
| Spec | [`specs/010-modes.allium`](../../specs/010-modes.allium) |
| Scenarios | [`features/010-modes/`](../../features/010-modes/) |
| Code | `modules/core/src/reactors/Model.scala` (`Mode`, `ModeTransition`, `Reactor.modeNamed`, `Reactor.inMode`, `setMode`), `Engine.scala` (`transition`, `stashEvent`, `triggerBuiltin`), `Assembly.scala` (one initial mode, mode chains) |
| Wiki | [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md) (Modal reactors), [Runtime Implementation](../../wiki/project/runtime-implementation.md), [Skill: Property-Based Testing](../../wiki/skills/property-based-testing.md) |

## Declaring modes

```lf
reactor TwoModes {
  input next: bool
  initial mode One {
    timer t(0, 100 ms)
    reaction(next) -> reset(Two) {= lf_set_mode(Two); =}
  }
  mode Two {
    reset state count: int = 0
    reaction(next) -> history(One) {= lf_set_mode(One); =}
  }
}
```

```scala
final class TwoModes extends Reactor:
  val next = input[Unit]
  val one = initialMode
  val two = mode
  inMode(one) {
    val t = timer(Duration.Zero, 100.ms)
    reaction(next).effects(two.reset)(setMode(two))
  }
  inMode(two) {
    val count = state(0, reset = true)
    reaction(next).effects(one.history)(setMode(one))
  }
```

- A modal reactor has **exactly one initial mode**. Otherwise the program does not assemble.
- A mode holds timers, actions, state, reactions, child reactors and connections. Ports belong to
  the reactor, not to a mode. Modes do not nest directly: put a modal reactor inside a mode.
- A reaction lists the target as an effect: `reset(M)` (the default) or `history(M)`. Then it
  calls `lf_set_mode(M)` (`setMode(m)` in Scala). The target must be a mode of the same reactor.
- Several requests in one tag: the last one, in reaction order, wins.

## When the switch happens

```mermaid
sequenceDiagram
  participant O as mode One
  participant R as modal reactor
  participant T as mode Two
  Note over O,T: tag (t, m)
  O->>R: reaction calls setMode(Two)
  O->>O: other reactions of One still run at (t, m)
  R->>R: end of tag: One stops, its events are suspended
  Note over O,T: tag (t, m+1)
  R->>T: Two is active: reset or history entry
  T->>T: offset-0 timers, startup and reset reactions run
```

The old mode still reacts at `(t, m)`. No reaction of the new mode runs at `(t, m)`. The earliest
reaction of the new mode is at `(t, m+1)`.

## Reset and history entry

```mermaid
stateDiagram-v2
  [*] --> One: start (initial mode)
  One --> Two: reset(Two)\nfresh: timers from offset,\nreset state, reaction(reset)
  Two --> One: history(One)\nresume: events keep their\nremaining delay
  Two --> Two: reset(Two)\nrestart itself
```

| Entry | Pending events of the mode | Timers | `reset state` | `reaction(reset)` | Nested modal reactors |
|---|---|---|---|---|---|
| `reset(M)` | dropped | restart from their offset | initial value | runs | back to their initial mode |
| `history(M)`, mode ran before | resume with the delay that was left | resume | kept | does not run | keep their mode |
| `history(M)`, first entry | (none) | start from their offset | initial value | does not run | initial mode |

State that is not marked `reset` keeps its value, even on a reset entry. LF does this on purpose:
state often holds resources that `startup` allocated.

### Mode-local time

The LF handbook example: modes `One` (history) and `Two` (reset) each have a timer `T(100 ms,
750 ms)` that schedules an action with delay 500 ms. A top-level timer switches the mode every
second. A scenario runs exactly this program.

```mermaid
gantt
  title Mode-local time (handbook timing example)
  dateFormat x
  axisFormat %L
  section active mode
  One :0, 1000
  Two :1000, 2000
  One (history) :2000, 3000
  Two (reset) :3000, 4000
  section One
  T :milestone, 100, 0
  action :milestone, 600, 0
  T (schedules action for 1350) :milestone, 850, 0
  action resumed (350 ms left) :milestone, 2350, 0
  T resumed (600 ms left) :milestone, 2600, 0
  section Two
  T :milestone, 1100, 0
  action :milestone, 1600, 0
  T (action dropped by reset) :milestone, 1850, 0
  T restarted :milestone, 3100, 0
  action :milestone, 3600, 0
  T :milestone, 3850, 0
```

- At 1000 ms `One` stops. Its action (due at 1350 ms) and its timer (due at 1600 ms) are suspended
  with 350 ms and 600 ms left.
- At 2000 ms `One` is entered with history: the action fires at 2350 ms, the timer at 2600 ms.
- At 3000 ms `Two` is entered with reset: its suspended action (from 1850 ms) is dropped and its
  timer starts again from its offset (3100 ms).

## Startup and shutdown inside modes

- `startup` in a mode runs at the **first activation** of the mode, possibly in the middle of the
  run. It does not run again on a later entry.
- `reset` in a mode runs at **each reset entry**, also the first one.
- `shutdown` in a mode runs at the end of the program for **every mode that was ever active**,
  active now or not. A mode that never ran has no shutdown.

## Rules

- **ModalReactorStarts**: at start, the initial mode is active. Exactly one initial mode.
- **ReactionRequestsMode**: a reaction requests a mode of its own reactor that it declares as an
  effect. The last request of the tag wins.
- **ModeSwitchesAtEndOfTag**: after the tag, the old mode stops (its events are suspended with
  their remaining delay); the new mode is entered at the next microstep.
- **ResetEntry**: drop the events, restart the timers, reset `reset state`, reset nested modal
  reactors, run `reaction(reset)`.
- **HistoryEntry**: a mode that ran before resumes its events with the delay they had left.
- **StartupOnFirstActivation**: startup reactions run once, at the first activation.
- **ModeShutdown**: shutdown reactions run for every mode that was ever active.

Invariants:

- **OneActiveMode**: modes of one reactor are mutually exclusive in superdense time.
- **InactiveModesAreSuspended**: no event of an inactive mode happens.
- **SuspendedKeepsRemainingDelay**: a suspended event remembers the delay that was left.

Two "for any" scenarios check this on random networks (from the old property suite): a copy of
the network in the initial mode runs like the plain network up to the switch; a copy in the reset
target runs like a fresh run started at `(switch, 1)`; after a history return the old copy runs
like the plain run, shifted by the time it was away.

## Deviations from upstream

- **Fixed (2026-12-06)**: `reaction(reset)` did not run on the **first** reset entry of a mode,
  and `shutdown` ran only for the **active** mode. reactor-c (`modes.c`) runs reset reactions at
  every reset entry and shutdown reactions for every mode that had a startup. The runtime now does
  the same; scenarios cover both.
- A history entry gives a resumed event its old microstep when its remaining delay is positive;
  reactor-c uses microstep 0. Timer events and actions with a positive delay have microstep 0
  anyway, so the tags are the same for them.
- The handbook lists modes for the C and Python targets only. The Scala runtime supports them in
  both library families.
