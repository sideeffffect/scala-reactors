# Logical time

Logical time orders the events of a reactor program. Every event has a **tag**: a time value in
nanoseconds and a **microstep**. Tags are ordered first by time, then by microstep. Logical time
does not advance while a reaction runs. A delay moves a tag forward: a delay of 0 gives the next
microstep, a positive delay gives a later time at microstep 0.

| Artefact | Path |
|---|---|
| Spec | [`specs/001-logical-time.allium`](../../specs/001-logical-time.allium) |
| Scenarios | [`features/001-logical-time/`](../../features/001-logical-time/) |
| Code | `modules/core/src/reactors/Time.scala` (`Tag`, `Tag.delay`, `Ordering[Tag]`, `Duration`, `Duration.units`, `Duration.of`, `show`, time literals `10.ms`) |
| Wiki | [Logical Time, Tags and Superdense Time](../../wiki/determinism/logical-time.md), [Reactor Model](../../wiki/reactors/reactor-model.md) |

## Tags

A tag is a pair `(t, m)`. `t` is a time in nanoseconds. `m` is the microstep. Two events are
logically simultaneous only when both parts are equal.

```scala
val a = Tag(5_000_000L, 2) // (5 ms, 2)
val b = Tag(5_000_000L, 3) // (5 ms, 3)
Ordering[Tag].lt(a, b)     // true: same time, smaller microstep
```

The order is lexicographic. It is total: of two different tags, exactly one comes first.

```mermaid
flowchart LR
  a["(4 ms, 9)"] --> b["(5 ms, 2)"] --> c["(5 ms, 3)"] --> d["(6 ms, 0)"] --> f["forever"]
```

## Delay

`tag.delay(d)` is the tag of an event that is scheduled `d` after `tag`. It is the rule of
reactor-c `lf_delay_tag`.

```mermaid
flowchart TD
  start["tag (t, m), delay d"] --> z{"d = 0?"}
  z -- yes --> next["(t, m + 1)<br/>ZeroDelayIsNextMicrostep"]
  z -- no --> f{"d = forever?"}
  f -- yes --> forever["forever<br/>ForeverDelayNeverArrives"]
  f -- no --> pos["(t + d, 0)<br/>PositiveDelayResetsMicrostep"]
```

| Delay | Result | Used by |
|---|---|---|
| `0` | `(t, m + 1)` | `after 0`, `schedule(a, 0)`, `requestStop()` |
| `d > 0` | `(t + d, 0)` | `after d`, logical actions with a delay |
| `forever` | the tag `forever` | never reached |

Because of the microstep, an effect is never at the tag of its cause, even with delay 0. This is
superdense time: several ordered events at one time value.

```mermaid
gantt
  title Events at one time value: (5 ms, 0), (5 ms, 1), (5 ms, 2)
  dateFormat x
  axisFormat %L
  section microsteps
  m = 0 :milestone, 0, 0
  m = 1 (after 0) :milestone, 1, 0
  m = 2 (after 0 again) :milestone, 2, 0
```

## Time values

A time value (Scala `Duration`) is a number of nanoseconds, or `forever`. LF writes it as a number
and a unit; `0` needs no unit.

```lf
timer t(30 ms, 2 seconds)
a.out -> b.in after 1 week
```

```scala
val t = timer(30.ms, 2.sec)
connect(a.out, b.in, 1.weeks)
Duration.of(30, "msec") // Some(30.ms)
```

| Unit | Aliases | Nanoseconds |
|---|---|---|
| `ns` | `nsec`, `nsecs` | 1 |
| `us` | `usec`, `usecs` | 1 000 |
| `ms` | `msec`, `msecs` | 1 000 000 |
| `s` | `sec`, `secs`, `second`, `seconds` | 10⁹ |
| `min` | `mins`, `minute`, `minutes` | 6·10¹⁰ |
| `h` | `hour`, `hours` | 3.6·10¹² |
| `d` | `day`, `days` | 8.64·10¹³ |
| `week` | `wk`, `weeks` | 6.048·10¹⁴ |

`show` prints the LF source form with the largest unit that divides the value: `120 s` is
`2 min`, `90 s` stays `90 s`, `7 d` is `1 week`. Zero is `0`, and `forever` is `forever`.
Reading the shown form gives the same value.

## Rules

- **ZeroDelayIsNextMicrostep**: delay 0 gives `(t, m + 1)`.
- **PositiveDelayResetsMicrostep**: a positive finite delay gives `(t + d, 0)`.
- **ForeverDelayNeverArrives**: a delay of `forever` gives the tag `forever`.
- **TimeLiteralRead**: a literal is its number times its unit. An unknown unit is no time value.
- **TimeValueShown**: `show` uses the largest unit that divides the value (not for `0` and
  `forever`).

Invariants:

- **MicrostepNotNegative**: a delay never makes a negative microstep.
- **TagOrderIsTotal**, **TagOrderIsTransitive**: the tag order is the lexicographic order. It is
  total, transitive and agrees with equality.
- **DelayIncreasesTag**: every delay gives a strictly later tag.
- **DelayIsMonotone**: a delay keeps the order of two events.
- **DelayGrowsWithDuration**: a longer delay never gives an earlier tag.
- **ForeverAbsorbsAddition**, **AdditionIsCommutativeAndAssociative**: arithmetic of time values.
- **AliasesEqualCanonicalUnit**, **ScalaLiteralsEqualLfLiterals**, **ShowThenReadIsIdentity**:
  units, literals and `show` agree.

## Deviations from upstream

- A negative delay acts like delay 0 (next microstep). LF requires `after` delays and action
  delays to be non-negative, so an LF program cannot write one.
- Microsteps are a `Long`; reactor-c uses an unsigned 32-bit microstep. A program does not reach
  either limit.
- Otherwise none: the tag order and the delay rule are those of the thesis (§2.5) and reactor-c
  `lf_delay_tag`; the units are those of the LF grammar.
