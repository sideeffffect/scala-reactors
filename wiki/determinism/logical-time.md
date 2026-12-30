# Logical Time, Tags and Superdense Time

> Sources: Lohstroh, Lee, Edwards, Broman, 2023-05-09; Lohstroh et al. (TECS), 2024-08; Lohstroh, PhD thesis, 2020-12-21; Lohstroh et al. (CyPhy), 2019-10-17; Lohstroh et al. (TECS), 2021-05; Lee & Zheng, 2005-03-09; Lee & Lohstroh, "Generalizing LET", 2023; reactor-c core/tag.c, 2026-08-07
> Raw: [Logical Time for Reactive Software](../../raw/papers/2023-05-09-lohstroh-lee-edwards-broman-logical-time-reactive-software.md); [Multiple Timelines (TECS)](../../raw/papers/2024-08-01-lohstroh-deterministic-coordination-multiple-timelines-tecs.md); [PhD thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [CyPhy 2019](../../raw/papers/2019-10-17-lohstroh-reactors-deterministic-model-cyphy.md); [Toward a Lingua Franca](../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md); [Lee & Zheng 2005](../../raw/papers/2005-03-09-lee-zheng-operational-semantics-hybrid-systems.md); [Generalizing LET](../../raw/papers/lee-lohstroh-generalizing-logical-execution-time.md); [reactor-c tag arithmetic](../../raw/runtimes/2026-12-06-reactor-c-tag-arithmetic.md)

## Overview

The reactor model uses two kinds of time. **Physical time** is a reading of a clock. **Logical
time** is a semantic order of events, given by **tags**. A tag is a pair `(t, m)`: a time value
`t` and a **microstep** `m`. Tags are totally ordered (lexicographic order). Events with equal
tags are **logically simultaneous**. Logical time does not advance during a reaction. The runtime
relates the two timelines only at well-chosen points: start-up, physical actions (sensors),
timers, deadlines and network interfaces. The papers argue that logical time is an
**engineering model**, not a scientific model of physics. It gives a correctness criterion
("every observer sees events in tag order") that does not depend on how the clocks behave.

## Why a semantic notion of time

- In physics, the order of two separated events is not defined. It depends on the observer
  (relativity). A distributed system therefore has no well-defined "current state"
  ([Lohstroh et al. 2023](../../raw/papers/2023-05-09-lohstroh-lee-edwards-broman-logical-time-reactive-software.md), [TECS 2024](../../raw/papers/2024-08-01-lohstroh-deterministic-coordination-multiple-timelines-tecs.md) §3.1).
- Actors, publish-subscribe and service-oriented models pick the **receiver** as the observer
  that defines "before". Two messages from the same origin can then arrive out of order. The
  aircraft-door example (`disarm` then `open`) shows the danger.
- Timestamps drawn from a totally ordered set define one global order. Rule: every component
  handles events in timestamp order, and events with equal timestamps in a predefined order.
  Then any two components that see the same events agree on their order.
- This is **not** a claim about physical truth. It is a model that an implementation can
  realize faithfully. Clock quality (NTP, PTP, GPS) affects utility, not correctness.
- Timing in common languages is an emergent property of the implementation. The papers want
  timing to be part of program semantics, like program logic is.

## Formal definitions

From "Logical Time for Reactive Software" (2023) and TECS 2024 §3.2:

| Concept | Definition |
|---------|-----------|
| Physical time | A clock `c` maps the unknowable Newtonian instant `τ ∈ ℝ` to `P_c(τ) ∈ T`. `T` is totally ordered. Clocks are imperfect, quantized, and can even jump back (NTP). |
| Time interval | `i = T1 − T2`, an element of a group `I` with `+∞`, `−∞`. Addition is associative and saturates at the infinities. |
| Tag | Element `g` of a totally ordered set `G`, with a monotone map `T : G → T` (the **timestamp** of the tag). |
| Logical simultaneity | Two events are logically simultaneous iff their tags are equal. |
| Tagging an external input | Choose `g` with `T(g) = P_c(τ)` from the local clock. In LF: `g = (T, 0)`. |
| Consistency | At logical time `t`, every component that computes `x(t)` gets the same value. |

Earlier formalizations ([CyPhy 2019](../../raw/papers/2019-10-17-lohstroh-reactors-deterministic-model-cyphy.md) §3.1, [thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md) §2.5):

- Tag set `G = T × ℕ`, with `T` order-isomorphic to the natural numbers.
- Order: `(t, m) < (t', m')` iff `t < t'` or (`t = t'` and `m < m'`).
- Addition is element-wise. Integer time keeps addition associative; floating point does not.
- `π1(g) = t` (time value), `π2(g) = m` (microstep). Microsteps have no unit.
- Logical time is a monotonically increasing sequence of tags.
- Physical time `T` can be put on the logical timeline as the tag `(T, 0)`.

## Superdense time

Origin: hybrid-systems semantics ([Lee & Zheng 2005](../../raw/papers/2005-03-09-lee-zheng-operational-semantics-hybrid-systems.md) §5; also Maler/Manna/Pnueli, cited there).

- A signal is `x : T × ℕ → V`. At one time `t`, a signal can have several ordered values
  `x(t,0), x(t,1), …`.
- Motivation: a discontinuity (e.g. a collision) is "two values at one time". With only
  `x : T → V` sampled at discrete points, a discontinuity cannot be told apart from a fast change.
- No **chattering Zeno**: for each `t` there is an `m` such that `x(t, n) = x(t, m)` for all
  `n > m`. The least such `m` is the **final index**. `x(t,0)` is the initial value.
- Example used by Lee et al.: Newton's cradle. Momentum passes through the middle balls as a
  sequence of events at one time value: `(t,0), (t,1), (t,2)`.

In reactors:

- A logical action with zero delay schedules its event at `(t, m+1)`. So causally related events
  at the same time value are **not** simultaneous.
- An action with delay `d > 0` schedules at `(t + d, 0)`: the microstep resets.
  (CyPhy 2019, Algorithm 2.) The current LF handbook confirms the zero-delay rule: "every call to
  `schedule()` advances the tag by at least one microstep"
  ([handbook: superdense time](../../raw/lingua-franca/lf-handbook-superdense-time.md)). If an
  event with the same tag already exists, LF adds microsteps again
  ([handbook: actions](../../raw/lingua-franca/lf-handbook-actions.md)). The 2019 algorithm
  instead overwrites the earlier event.
- A feedback loop in the reaction graph needs at least one microstep (or time) delay. Otherwise
  it is a causality loop (thesis §3.8).
- Zeno behavior (time advances only in microsteps forever) is possible and undecidable to detect.
  Lickly's example: a program that is Zeno iff the Collatz conjecture is false (thesis
  Listing 3.22). The thesis determinism proof assumes non-Zeno programs (Thesis 2020 assumption. Lee's 2026 Matsikoudis–Lee procedure handles Zeno with transfinite iteration; see [Fixed-Point Semantics](fixed-point-semantics.md).)

## Representation in Lingua Franca

- C target: time value is a 64-bit signed integer of nanoseconds since the Unix epoch. It
  overflows in 2262. Microstep is a 32-bit unsigned integer
  ([2023 paper](../../raw/papers/2023-05-09-lohstroh-lee-edwards-broman-logical-time-reactive-software.md), [TECS 2024](../../raw/papers/2024-08-01-lohstroh-deterministic-coordination-multiple-timelines-tecs.md)).
- TECS 2024 notes: 64-bit integers are finite, so saturating addition is not associative near
  overflow. This only matters near the year 2262/2270.
- LF only requires that time is order-isomorphic to a subset of ℕ ([TECS 2021](../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md) §3.3).
- Logical time starts at `(T_start, 0)`. By default, the runtime does not process tag `g` before
  the local physical clock reaches `T(g)`. This aligns logical time with physical time on a
  best-effort basis.
- The runtime makes successive physical-time readings strictly increasing.

## Multiple timelines

The TECS 2024 paper (journal version of FDL 2020) states: a reactive system always has at least
two timelines, one logical and one physical, and possibly several of each (for example one
physical clock per federate).

- Logical and physical time align only at specific points, and only imperfectly.
- A **physical action** takes its tag from the physical clock. The tag (not only the value) is then
  an **input** to the program. This is how nondeterminism of the outside world enters, in a
  controlled place.
- A **deadline** `D` on a reaction: invoke the reaction to a tag `g` only if physical time
  `T ≤ T(g) + D`. Else run the deadline-miss handler. If `g` came from a physical action, `D`
  bounds sensor-to-actuator latency.
- Distributed execution adds bounds: clock synchronization error `E`, network latency `L`,
  execution time `X`. A receiver may process a message with timestamp `t` when its local clock
  passes `t + E + L` (CyPhy 2019 §4, Ptides). A message that arrives later than that reveals a
  broken assumption: violations are **detectable**. Details: [federated execution](../scheduling/federated-execution.md), [CAL theorem](cal-theorem.md).

## Logical execution time (LET) and its generalization

From [Generalizing LET](../../raw/papers/lee-lohstroh-generalizing-logical-execution-time.md) and TECS 2024 §5:

- LET (Henzinger, Kirsch; Giotto): a task reads inputs atomically at the start of its period and
  writes outputs atomically after a fixed logical time. This gives deterministic concurrency and
  more deterministic timing at sensors and actuators. It separates "reactivity" (what) from
  "schedulability" (how).
- Synchronous languages use a zero-execution-time hypothesis instead.
- LF covers both: zero and non-zero logical execution times, plus event-triggered
  (non-periodic) actions, like xGiotto.
- Key claim: for software-to-software interaction, what matters is **determinism, not timing**.
  Physical timing matters only at timers, sensors and actuators. LF therefore keeps the logical
  and physical timelines more distinct than LET does.
- System-level LET (SL-LET) gives communication a logical duration. Federated LF gets the same
  effect with logical delays (`after`) on connections.

## Relation to other notions of time

- Synchronous languages: `G = ℕ` counts instants; the map to physical time is irrelevant to
  correctness. Discrete-event (DE) systems add a quantitative time between ticks; DE is a
  generalization of synchronous-reactive (SR), also called "sparse synchronous" (Edwards & Hui).
- Lamport clocks give a partial "happens-before" order. Reactor tags give a total order and
  connect to physical clocks. (My summary, not a claim of the sources.)
- Google Spanner uses physical-clock timestamps with bounded uncertainty to order transactions.
  The papers cite it as an existence proof that the technique scales.

## Notes for a Scala 3 implementation

- Model `Tag` as an opaque type over `(Long, Int)` with lexicographic `Ordering`. Use integer
  nanoseconds, never `Double`.
- Provide `delay(d)`: `d == 0` gives microstep + 1; `d > 0` gives `(t + d, 0)`. This matches current
  reactor-c (see Open questions, resolved 2026-12-02).
- Saturate at `Long.MaxValue` ("forever") and `Long.MinValue` ("never"), as LF does.
- Keep the physical clock behind an interface (cats-effect `Clock`, or a test clock). With a
  virtual clock, the same program runs as a deterministic simulation. (Conjecture: this gives
  deterministic simulation testing for free.)
- As built (`modules/core/src/reactors/Time.scala`): `Tag(time: Long, microstep: Long)` is a case
  class (not opaque); `Tag.delay` maps a delay `<= 0` to the next microstep (an LF program cannot
  write a negative delay), `forever` or an overflow past `Long.MaxValue` to `Tag.Forever`; a delay
  keeps `Tag.Forever` and `Tag.Never` (`Long.MinValue`, microstep 0). `Duration` is an opaque
  `Long`; `+` and `-` saturate like reactor-c `lf_time_add` / `lf_time_subtract` (`never` wins
  over `forever`, overflow gives `forever`, underflow `never`)
  ([raw](../../raw/runtimes/2026-12-06-reactor-c-tag-arithmetic.md)). LF units with all aliases,
  and `show` with the largest unit that divides the value. Specified and tested as feature 001
  ([features/001-logical-time/001-logical-time.md](../../features/001-logical-time/001-logical-time.md)).
- Until 2026-12-06 `+` and `Tag.delay` wrapped on overflow (a tag near `Long.MaxValue` plus a
  delay became a tag in the past). The property generators stayed far from the limits, so no test
  could see it. Lesson: a property generator must reach the boundaries of the domain (limits,
  `forever`, `never`), or the property proves nothing there.
- Saturating addition is commutative, but associative only without mixed signs:
  `(max − 1 + 5) − 10` is `forever`, `max − 1 + (5 − 10)` is finite. Feature 001 states
  associativity for non-negative values and `never`.

## Open questions

- Resolved (2026-12-02): current reactor-c also resets the microstep to 0 after a non-zero delay.
  It increments the microstep only when the computed tag equals the current tag. See
  [Actions and Timers](../reactors/actions-and-timers.md) (tag rules, from the reactor-c source).
- How should a JVM runtime tag physical actions: `System.nanoTime` (monotonic, arbitrary origin)
  or epoch time (comparable across hosts, can jump)? LF uses epoch time made monotonic.

## See Also

- [Deterministic Concurrency](deterministic-concurrency.md)
- [Reactor Formalization](reactor-formalization.md)
- [Fixed-Point Semantics of Reactors](fixed-point-semantics.md)
- [Determinism as a Property of Models](determinism-as-model-property.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Actions and Timers](../reactors/actions-and-timers.md)
- [Federated Execution](../scheduling/federated-execution.md)
- [CAL Theorem](cal-theorem.md)
- [Models of Computation](../concurrency/models-of-computation.md)
- [Logical Execution Time (LET) and Giotto](../concurrency/logical-execution-time.md)
- [Tagged Signal Model](../concurrency/tagged-signal-model.md)
- [Synchronous Languages](../concurrency/synchronous-languages.md)
- [PTIDES and Spanner](../scheduling/ptides.md)
- [Reactor Papers (bibliography)](reactor-papers.md)
