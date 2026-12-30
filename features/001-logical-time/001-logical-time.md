# Logical time

Logical time orders the events of a reactor program. Every event has a **tag**: a time value in
nanoseconds and a **microstep**. Tags are ordered first by time, then by microstep. Logical time
does not advance while a reaction runs. A delay moves a tag forward: a delay of 0 gives the next
microstep, a positive delay gives a later time at microstep 0. Time arithmetic saturates at
`forever` and `never`, as in reactor-c: it never wraps around.

| Artefact | Path |
|---|---|
| Spec | [`features/001-logical-time/001-logical-time.allium`](001-logical-time.allium) |
| Scenarios | [`features/001-logical-time/logical-time.feature`](logical-time.feature) |
| Code | `modules/core/src/reactors/Time.scala` (`Tag`, `Tag.delay`, `Tag.Forever`, `Tag.Never`, `Ordering[Tag]`, `Duration`, `Duration.+`, `Duration.-`, `Duration.units`, `Duration.of`, `show`, time literals `10.ms`) |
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
  n["never"] --> a["(4 ms, 9)"] --> b["(5 ms, 2)"] --> c["(5 ms, 3)"] --> d["(6 ms, 0)"] --> f["forever"]
```

`never` (`Tag.Never`, reactor-c `NEVER_TAG`) is at time `Long.MinValue` and is before every
other tag. `forever` (`Tag.Forever`, `FOREVER_TAG`) is at time `Long.MaxValue` and is after every
other tag.

## Delay

`tag.delay(d)` is the tag of an event that is scheduled `d` after `tag`. It is the rule of
reactor-c `lf_delay_tag`, with its saturation at `never` and `forever`.

```mermaid
flowchart TD
  start["tag (t, m), delay d"] --> nv{"tag = never?"}
  nv -- yes --> never["never<br/>DelayOfNeverStaysNever"]
  nv -- no --> fv{"tag = forever?"}
  fv -- yes --> forever0["forever<br/>DelayOfForeverStaysForever"]
  fv -- no --> z{"d = 0?"}
  z -- yes --> next["(t, m + 1)<br/>ZeroDelayIsNextMicrostep"]
  z -- no --> f{"d = forever or t + d ≥ Long.MaxValue?"}
  f -- yes --> forever["forever<br/>ForeverDelayNeverArrives"]
  f -- no --> pos["(t + d, 0)<br/>PositiveDelayResetsMicrostep"]
```

| Tag | Delay | Result | Used by |
|---|---|---|---|
| finite | `0` | `(t, m + 1)` | `after 0`, `schedule(a, 0)`, `requestStop()` |
| finite | `d > 0`, `t + d < Long.MaxValue` | `(t + d, 0)` | `after d`, logical actions with a delay |
| finite | `forever`, or `t + d ≥ Long.MaxValue` | the tag `forever` | never reached |
| `forever` | any | the tag `forever` | no microstep after `forever` |
| `never` | any, also `forever` | the tag `never` | `never` wins over `forever` |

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

A time value (Scala `Duration`) is a number of nanoseconds, `forever` (`Long.MaxValue`) or `never`
(`Long.MinValue`). LF writes it as a number and a unit; `0` needs no unit. A non-zero number
without a unit is an error (LF validator: "Missing time unit.").

```lf
timer t(30 ms, 2 seconds)
a.out -> b.in after 1 week
```

```scala
val t = Timer(30.ms, 2.sec)
(a(_.out) ~> b(_.in)).after(1.weeks)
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
`2 min`, `90 s` stays `90 s`, `7 d` is `1 week`. Zero is `0`, `forever` is `forever` and `never`
is `never`. The LF parser reads the shown form as the same value.

Addition and subtraction saturate, as reactor-c `lf_time_add` and `lf_time_subtract`:

```mermaid
flowchart TD
  s["a + b"] --> n{"a or b is never?"}
  n -- yes --> never["never"]
  n -- no --> f{"a or b is forever?"}
  f -- yes --> forever["forever"]
  f -- no --> r{"exact sum"}
  r -- "≥ Long.MaxValue" --> forever2["forever"]
  r -- "≤ Long.MinValue" --> never2["never"]
  r -- else --> sum["the sum"]
```

Addition is commutative. Saturation is not associative when signs mix (for example
`(max − 1 + 5) − 10` is `forever`, `max − 1 + (5 − 10)` is not), so it is associative only for
values that are not negative (TECS 2024 makes the same remark).

## Rules

- **ZeroDelayIsNextMicrostep**: delay 0 of a finite tag gives `(t, m + 1)`.
- **PositiveDelayResetsMicrostep**: a positive finite delay of a finite tag gives `(t + d, 0)`
  when `t + d` is below `Long.MaxValue`.
- **ForeverDelayNeverArrives**: a delay of `forever`, or a delay past `Long.MaxValue`, gives the
  tag `forever`.
- **DelayOfForeverStaysForever**, **DelayOfNeverStaysNever**: a delay keeps `forever` and `never`.
- **TimeLiteralRead**: a literal is its number times its unit. An unknown unit is no time value;
  neither is a non-zero number without a unit.
- **BareZeroIsZero**: a bare `0` is zero.
- **TimeValueShown**: `show` uses the largest unit that divides the value (not for `0`,
  `forever` and `never`).

Config: `forever_nanos` = `Long.MaxValue`, `never_nanos` = `Long.MinValue`.

Invariants:

- **MicrostepNotNegative**: a delay never makes a negative microstep.
- **TagOrderIsTotal**, **TagOrderIsTransitive**: the tag order is the lexicographic order. It is
  total, transitive and agrees with equality.
- **DelayIncreasesTag**: every delay gives a strictly later tag, except at `forever` and `never`.
- **DelayIsMonotone**: a delay keeps the order of two events.
- **DelayGrowsWithDuration**: a longer delay never gives an earlier tag.
- **NeverAbsorbsAddition**, **ForeverAbsorbsAddition**, **AdditionSaturates**,
  **AdditionIsCommutativeAndAssociative**: saturating arithmetic of time values.
- **AliasesEqualCanonicalUnit**, **ScalaLiteralsEqualLfLiterals**, **ShowThenReadIsIdentity**:
  units, literals and `show` agree.

## Deviations from upstream

- A negative delay acts like delay 0 (next microstep); reactor-c `lf_delay_tag` returns the tag
  unchanged. LF requires `after` delays and action delays to be non-negative, so an LF program
  cannot write one. (Also a comment in the spec.)
- Microsteps are a `Long`; reactor-c uses an unsigned 32-bit microstep, which wraps in
  `lf_delay_tag`. Here a delay 0 at the largest microstep gives `forever`, as `lf_tag_add` does on
  microstep overflow. A program does not reach either limit.
- Otherwise none: the tag order, the delay rule and the saturation at `forever` and `never` are
  those of the thesis (§2.5) and reactor-c `lf_delay_tag`, `lf_time_add`, `lf_time_subtract`
  ([raw](../../raw/runtimes/2026-12-06-reactor-c-tag-arithmetic.md)); the units and the
  "Missing time unit." check are those of the LF grammar and validator
  ([raw](../../raw/lingua-franca/2026-12-06-lfvalidator-check-expression-is-time.md)).
