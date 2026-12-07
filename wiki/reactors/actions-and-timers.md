# Actions and Timers

> Sources: Lingua Franca handbook (lf-lang.org/docs), snapshot 2026-11-13; lf-lang/reactor-c lib/schedule.c, 2026-11-13; lf-lang/lingua-franca test/C/src/LastTimeUpdate.lf and LFValidator.java, commit f98cfbe, 2026-11-25; lingua-franca GeneratorUtils.java and Target.java at 804bb6f, 2026-12-06
> Raw: [Actions](../../raw/lingua-franca/lf-handbook-actions.md); [Time and timers](../../raw/lingua-franca/lf-handbook-time-and-timers.md); [Superdense time](../../raw/lingua-franca/lf-handbook-superdense-time.md); [reactor-c schedule excerpt](../../raw/lingua-franca/reactor-c-schedule-trigger.md); [C target details](../../raw/lingua-franca/lf-handbook-target-language-details.md); [LF grammar](../../raw/lingua-franca/lf-grammar-xtext.md); [lfc keepalive accommodation](../../raw/lingua-franca/2026-12-06-lfc-keepalive-accommodation.md)

## Overview

Timers and actions are the only sources of new tags inside a reactor program. A timer makes
periodic or one-shot events at fixed logical times. A logical action lets a reaction schedule an
event at a future logical tag. A physical action lets any thread (an interrupt, a callback, a
socket reader) inject an event whose tag comes from the physical clock. Physical actions are the
main entry point for nondeterminism from the outside world. The tag of an action event depends on
the delay argument, the declared `min_delay` and `min_spacing`, and a spacing policy
(`defer`, `drop`, `replace`, `update`). This article gives the exact rules, taken from the handbook
and checked against the reactor-c source.

## Timers

```lf
timer t(offset, period)
```

- `offset`: logical time from start to the first event. Optional. Default 0.
- `period`: interval between events. Optional. If absent, the timer fires once. A period of 0
  also fires once: reactor-c reschedules a timer only if `period > 0`.
- An offset after the timeout queues no event at all (`_lf_initialize_timer` checks the stop
  tag). With no other event the run starves at (0, 1); it does not wait until the timeout
  (fixed in the engine 2026-12-06, feature 005; [raw](../../raw/runtimes/2026-12-06-reactor-c-timers-deadlines-next-tag.md)).
- `timer t` with no arguments fires once at start, simultaneous with `startup`.
- Two timers with the same offset and period are logically simultaneous.
- Timer events have microstep 0 (they are at (start + offset + k·period, 0)).
- Example:

```lf
main reactor Timer {
  timer t(0, 1 sec)
  reaction(t) {= printf("Logical time is %lld.\n", lf_time_logical()); =}
}
```

Inside modes, timers follow mode-local time. See [LF Advanced Features](lf-advanced-features.md).

## Action declaration

```lf
logical action  a(min_delay, min_spacing, "policy"): T
physical action p(min_delay, min_spacing, "policy"): T
```

- All three arguments are optional. One argument means `min_delay`. Two mean `min_delay`,
  `min_spacing`.
- `T` is the payload type. Without a type the action carries no value.
- The policy string needs quotes. The validator accepts `"defer"` (default), `"drop"`,
  `"replace"`, `"update"` (`SPACING_VIOLATION_POLICIES` in LFValidator.java). The handbook
  documents only the first three and says that C++, TypeScript and Rust do not support the policy.
- An action is visible only inside the reactor that declares it. It is not a port.
- A reaction must declare the action as an effect to schedule it, and as a trigger to react to it.
  Without the effect declaration the C code does not compile.
- uC (micro-LF) target: `@max_pending_events(n)` sets the queue capacity for the action. Default 1.
  If full, the policy applies, and `defer` behaves as `drop`. (Unverified: not in any `raw/`
  source.)

C API: `lf_schedule(a, delay)`, `lf_schedule_int(a, delay, v)`, `lf_schedule_copy(a, delay, &v, n)`,
`lf_schedule_token(...)`. Time macros: `NSEC`, `USEC`, `MSEC`, `SEC`, `MINUTE`, `HOUR`, `DAY`, `WEEK`.
`a->is_present`, `a->value` inside a reaction.

## Logical actions

- Scheduled only from a reaction of the declaring reactor (asynchronous use of a logical action
  is a bug; reactor-c only warns in debug builds).
- If a reaction at tag (t, m) schedules `a` with extra delay d, the event time is
  t + min_delay + d.
- If the total delay is 0, the event is at (t, m+1): **one microstep later**, never at the current
  tag. So a reaction can trigger itself at the same logical time, but strictly later in superdense
  time.
- Example: self-scheduling with zero delay prints microsteps 0, 1, 2, 3, 4 at one logical time.

```lf
main reactor {
  state count: int = 1
  logical action a
  reaction(startup, a) -> a {=
    if (self->count++ < 5) lf_schedule(a, 0);
  =}
}
```

## Physical actions

- Can be scheduled from any thread, also outside LF (callbacks, interrupt handlers, threads
  started in `startup`). The C runtime takes a lock around the event queue and wakes the
  scheduler (`lf_notify_of_event`).
- Event time = T + min_delay + d, where T is the **physical** time at the `schedule` call.
  Microstep 0. If the result equals the current tag, the microstep is incremented.
- Inside a reaction, T is read at the call, not at the start or end of the reaction (reactor-c
  `lf_time_physical`). This runtime did it after the reaction until 2026-12-06 (feature 007,
  `Ctx.physicalNow`).
- Since logical time normally lags physical time (t < T), the event is in the logical future.
  In fast mode this is not true. Then reactor-c clamps a too-early time to the current time only
  in debug builds (otherwise `get_next_event_tag` exits on an event before the current tag).
  This runtime always moves a tag at or before the current tag to its next microstep, in real
  time and in fast mode.
- Edge case (verified by feature 007, rule `PhysicalTagNotInPast`): a call at the start instant with min delay 0
  gives `(start, 1)`, because the start tag `(start, 0)` has already run (rule 5 above).
- The tag of a physical action event is a measurement of when the external event happened. This
  is the bridge from the physical world into logical time.
- A program with physical actions needs `keepalive: true`, otherwise it stops on an empty event
  queue (starvation). The handbook's Termination page says starvation needs "no physical
  actions". That is done by lfc, not by the runtime: `GeneratorUtils.
  accommodatePhysicalActionsIfPresent` sets `keepalive` when the property is not set (warning
  "Setting keepalive to true because of the physical action a."), for every target except C++ and Rust (C, CCpp, Python, TS, uC)
  (`Target.setsKeepAliveOptionAutomatically`); reactor-c's `_lf_next_locked` reads only the queue
  and `keepalive` ([lfc keepalive source](../../raw/lingua-franca/2026-12-06-lfc-keepalive-physical-actions.md)). Decision (2026-12-06): the Scala DSL is
  explicit (as reactor-cpp/rs); the LF to Scala generator (`ScalaGenerator.mainObject`) follows
  lfc (features 007, 008, 023).

```lf
target C { keepalive: true }
main reactor {
  physical action a(100 msec): int
  reaction(startup) -> a {= /* start a thread that calls lf_schedule(a, 0) */ =}
  reaction(a) {= printf("%lld\n", lf_time_logical_elapsed()); =}
}
```

## Tag assignment and min_spacing (exact rules)

From `lf_schedule_trigger` in [reactor-c](../../raw/lingua-franca/reactor-c-schedule-trigger.md):

1. A negative extra delay is replaced by 0 (with a warning).
2. delay = extra delay + min_delay. Preliminary tag = `lf_delay_tag(current_tag, delay)` for
   logical actions; (T + delay, 0) for physical actions.
3. **No min_spacing declared**: if an event for the same action already has that tag, add
   microsteps until the tag is free. Events pile up in superdense time. Nothing is dropped.
4. **min_spacing declared** and a previous event exists (`last_tag`): earliest = last_tag.time +
   min_spacing. If the preliminary time < earliest (or equal and min_spacing is 0), apply the policy:
   - `defer` (default): move the event to (earliest, 0). Thesis Algorithm 2 line 26 (and this
     project): max((earliest, 0), L + (0, 1)), so with min_spacing 0 the event goes one microstep
     after the previous one. A tag at or before the current tag then moves to the current tag's
     next microstep (specs 006/007 `TagAfterCurrent`, `TagMovedAfterCurrent`).
   - `drop`: discard the new event. `schedule` returns 0.
   - `replace`: if the previous event is still in the event queue, replace its payload; do not add
     a new event; keep `last_tag`. If the previous event was already processed, behave like `defer`.
   - `update`: if the previous event is still in the queue, remove it; then insert the new event at
     its own preliminary tag (spacing is not enforced against the removed event). Test
     `LastTimeUpdate.lf`: action `a(101 ms, 300 ms, "update")` scheduled at 0, 100 and 200 ms gives
     a single event at 301 ms with the third payload. This project (since 2026-12-07): after the
     removal, the new event is deferred against the event before L if it is too close to it; with
     L already processed, as `defer`. So min_spacing holds under every policy
     ([Action Collision Semantics](action-collision-semantics.md)).
5. If the final tag equals the current tag, increment the microstep.
6. If the tag is after the stop tag, discard the event.
7. Store the tag as `last_tag`. Insert into the event queue.

Notes:

- "Previously scheduled" means the last call to `schedule` for this action, not the last event
  processed.
- min_spacing = 0 differs from no min_spacing: tags still increase monotonically, but may be equal
  in time.
- `defer` never loses events, but the queue can grow without bound. Exception in reactor-c:
  step 4 `defer` uses `(earliest, 0)` without a collision check, so with min_spacing 0 the event
  can merge with the previous one and lose a value. The thesis (Algorithm 2) and this project
  move it one microstep later. Details and a cross-runtime comparison:
  [Action Collision Semantics](action-collision-semantics.md).
- Handbook example: min_spacing 10 ms, `defer`, schedule with delays 100, 99, 101 ms in one
  reaction gives events at 100, 110, 120 ms.

## Startup and shutdown triggers

- `startup`: first tag. Equivalent to `timer t` without arguments. In a mode: first entry of the mode.
- `shutdown`: final tag. See termination in [Reactor Model](reactor-model.md).
- `reset`: entry of a mode via a reset transition. See [LF Advanced Features](lf-advanced-features.md).

## Notes for a Scala 3 embedded DSL

Design observations, not LF facts.

- `schedule` from a reaction must only append to an event queue; it must not run reactions.
  A pure API could return "scheduled events" as part of a reaction result instead of mutating a
  queue. The runtime then applies the tag rules above.
- Physical actions are the only thread-safe entry point. In cats-effect terms this could be a
  `Queue`/`Ref` plus a wake-up signal for the scheduler fiber. Logical actions need no locks.
- The four spacing policies are small pure functions of (preliminary tag, last tag, pending event).
  They are easy to unit-test against the reactor-c behavior above.
- Fast mode equals running the scheduler with a virtual clock. cats-effect `TestControl` is a
  natural fit for tests. See [JVM Reactor Landscape](../scala/jvm-reactor-landscape.md).

## See Also

- [Reactor Model](reactor-model.md)
- [Action Collision Semantics](action-collision-semantics.md)
- [Precedence Graph](precedence-graph.md)
- [LF Advanced Features](lf-advanced-features.md)
- [Logical Time](../determinism/logical-time.md)
- [Reactor Runtimes](../scheduling/reactor-runtimes.md)
