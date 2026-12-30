# Action Collision Semantics

> Sources: Marten Lohstroh, PhD thesis UCB/EECS-2020-235, 2020-12-21; Lingua Franca handbook, versions 0.5.0-0.9.0 and current (56292aa); lf-lang reactor-c PR #318 (2023-12) and PR #536 (2025-07); lf-lang/lingua-franca issue #1464 (2022-11, open) and PR #2527; lf-lang.github.io PR #327 (2026-02, open); reactor-c abbf0aa, reactor-cpp 836f22e, reactor-ts 93af511, reactor-rs e567654, reactor-uc a189629, all 2026-12-02; own experiment with lfc 0.13.0, 2026-12-02
> Raw: [Lohstroh thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [Handbook: Actions](../../raw/lingua-franca/lf-handbook-actions.md); [Handbook versions, issues and PRs](../../raw/lingua-franca/2026-12-02-min-spacing-collision-discussions.md); [Runtime code](../../raw/runtimes/2026-12-02-action-collision-runtime-code.md); [Cross-target experiment](../../raw/runtimes/2026-12-02-action-collision-experiment.md)

## Overview

A **collision** occurs when one action gets two events with the same tag. Without
`min_spacing`, all sources agree for reactor-c: the second event moves to the next free microstep
("pile-up"). With `min_spacing`, the sources disagree. The formal definition (Lohstroh's thesis,
Algorithm 2) never lets a `defer` event take the tag of the previous event: it moves one microstep
later. reactor-c and reactor-uc put the deferred event at `(earliest, 0)`, which can be the tag
of the previous event. The two events then merge and one value is lost silently. The C++, Rust
and TypeScript runtimes ignore `min_spacing` and always overwrite (last writer wins). This
project's runtime follows the thesis. Decision (2026-12-02): keep pile-up.

## The formal definition (thesis, Section 2.5)

- Definition 10: `s(a)` is "the non-negative minimum distance between the tags of any two
  subsequently scheduled events on a. If s(a) = 0 then the minimum distance is one microstep."
- Definition 11: policies `{Defer, Drop, Replace}` ("update" does not exist in the thesis).
- Algorithm 2 (schedule), lines 13-26:
  - `s(a) = ⊥` (no min_spacing): find conflicts (same action, same time), then
    `tag ← max({tag} ∪ conflicts) + (0, 1)`.
  - else, if `tag < g(L(a)) + s(a)` or `tag = g(L(a)) ∧ s(a) = 0` (L = last scheduled event):
    `Drop` returns; `Replace` updates the value of L if L is still queued; otherwise (Defer, or
    Replace with L gone) `tag ← max(g(L(a)) + (s(a), 0), g(L(a)) + (0, 1))`.
- The text says: "specifying a minimum spacing also forces monotonicity, reducing the detection
  of conflicts to an O(1) operation". With min_spacing, every new tag is later than L, so the
  only possible collision is with L, and line 26 avoids it.

So the thesis has **no** collision with min_spacing under Defer. For `s = 0` its result is the
same as pile-up.

## The handbook

- Versions 0.5.0-0.9.0: pile-up without min_spacing "is equvalent to specifying a
  `<min_spacing>` of 0 with a `"defer"` policy".
- Current (after reactor-c PR #536, Edward A. Lee, 2025-07): that sentence is removed. New text:
  with min_spacing, "events will have monotically increasing tags"; "A `<min_spacing>` of 0 is
  not quite the same as no `<min_spacing>` declared ... the difference between the times of two
  successive tags can be 0".
- Internal contradiction: the same page says `defer` gives "_t_prev_ + `<min_spacing>`". With
  `s = 0` that is the tag of the previous event, which is not "monotonically increasing".
- Only `defer`, `drop`, `replace` are documented. "The `<policy>` argument is currently not
  supported by cpp, ts, or rs."
- Open PR #327 (2026-02) adds `update` and a caution: `replace` and `update` do not guarantee
  min_spacing. Lee's review: "This is incredibly subtle. It feels like we need a lawyer to write
  the docs!" and suggests "A `min_spacing` of 0 with a `"defer"` policy is the same as having no
  `min_spacing` declaration at all" (the opposite of his PR #536). lsk567's TODO: make `update`
  "fall back to defer, so that `min_spacing` stays as an invariant across four policies".
- Papers (TECS 2024, CAL 2023, Generalizing LET, CAP 2021): min_spacing is a minimum interval
  between tags; no paper covers collisions.

## The design discussion

- lingua-franca #1464 (2022-11, still open): three ways to give a tag to a future event:
  "elementwise addition" `(t+d, m)`, "weird addition" `(t+d, 0)` with replacement (C++, Rust),
  "queueing" (C pile-up). cmnrd prefers replacement: the tag is then predictable from the call
  alone, not from the state of the event queue. lhstrh (2023-11): "everybody agrees that
  'replace' should be the default (and not 'defer')". Never implemented.
- reactor-c #318 (2023-12): Lee refuses `replace` as default: it does "time travel" (a value
  asked for at 1000 appears at 500). The alternative (move the event) can starve a system.
  Proposed rename of `replace` to `update`.
- lingua-franca PR #2527 test `DelayedActionDuplicate.lf`: "Default should be the same as
  a(0, 0, "defer")" and "Receiver should get both". It tests only the default action. An explicit
  `a(0, 0, "defer")` loses the second event in reactor-c (case B below), so the test comment is
  false for reactor-c today.

## Implementations (code reading)

| Runtime | No min_spacing | min_spacing + collision | Code |
|---|---|---|---|
| Thesis | pile-up | impossible (Defer: L + one microstep) | Algorithm 2 |
| reactor-c (C, Python) | pile-up (`min_spacing < 0`) | `defer` to `(earliest, 0)`; no conflict check; duplicate event, reaction runs once, one value lost | `lib/schedule.c` |
| reactor-c `_lf_schedule_at_tag` | | drop → drop, replace → replace value, else one microstep later | `core/reactor_common.c` (federated input, mode history) |
| reactor-uc | no pile-up (default min_spacing is 0, defer) | like reactor-c; warns "already present at this tag. Its value was overwritten" | `src/action.c` |
| reactor-cpp | overwrite (`events_[tag] = value`) | lfc rejects min_spacing on logical actions | `action_impl.hh` |
| reactor-ts | overwrite (`updateIfDuplicateOf`) | min_spacing accepted, never stored (`defaultMIT` 1 ns, "FIXME") | `event.ts`, `action.ts` |
| reactor-rs | overwrite ("Value overwritten in an action for tag") | min_spacing accepted, ignored | `actions.rs` |
| This project | pile-up | policy, then pile-up | `modules/core/src/reactors/Engine.scala`, `scheduleAction` |

## Experiment (lfc 0.13.0, reactor-uc a189629)

Calls from `startup`, written `delay→value`; result `value@(ms, microstep)`. "lost" = a value
that never reaches a reaction. Full programs and output: [raw](../../raw/runtimes/2026-12-02-action-collision-experiment.md).

| Case | Thesis | reactor-c (C, Python) | reactor-uc | TS, Rust | This project |
|---|---|---|---|---|---|
| A default; 100→0, 100→1 | 0@(100,0) 1@(100,1) | same as thesis | 0@(100,0), **1 lost** | 1@(100,0), **0 lost** (C++ too) | same as thesis |
| B (0, 0, defer); same calls | 0@(100,0) 1@(100,1) | 0@(100,0), **1 lost** | 0@(100,0), **1 lost** | 1@(100,0) | same as thesis |
| C (0, 0, drop) | 0@(100,0) | same | same | 1@(100,0) | same |
| D (0, 0, replace) | 1@(100,0) | same | same | same | same |
| E (0, 10 ms, defer) | 0@100 1@110 | same | same | 1@(100,0) | same |
| F (0, 10 ms, update); 20→0, 50→1, 20→2 | not defined | 0@(20,0), **2 lost** | 0@(20,0), **2 lost** | 2@(20,0) 1@(50,0) | 0@(20,0) 2@(30,0) (was 2@(20,1) until 2026-12-07) |
| G (0, 0, update) | not defined | 1@(100,0) | same | same | same |
| H (0, 0, defer), delay 0; 0→0, 0→1 | 0@(0,1) 1@(0,2) | 1@(0,1), **0 lost** | 1@(0,1), **0 lost** | 1@(0,1) | same as thesis |
| I default, delay 0 | 0@(0,1) 1@(0,2) | same as thesis | 1@(0,1), **0 lost** | 1@(0,1) (C++ too) | same as thesis |

Observations:

- reactor-c's `defer` code differs from the thesis in one detail: it sets `(earliest_time, 0)`
  and drops the `max(..., g(L) + (0, 1))` part of line 26. PR #536 added the `s = 0` check
  (thesis line 17) but not this part. That is the source of every "lost" value with
  min_spacing.
- reactor-c and reactor-uc keep a *different* value (first vs last) in the same situation, and
  reactor-uc keeps different values in cases A and I. A merged duplicate is not a designed
  policy, it is a side effect.
- No runtime matches another on all cases. Only the thesis and this project agree with
  each other on every case they both define.

## Decision for this project

Keep pile-up (thesis semantics). Reasons:

1. It is the only formal definition (Algorithm 2), and the handbook's "monotonically increasing
   tags" needs it.
2. `defer` "does not discard events" (handbook). A merged duplicate breaks that.
3. reactor-c itself piles up in `_lf_schedule_at_tag` and without min_spacing; the C test intent
   (PR #2527) is "Receiver should get both".
4. The other option, last writer wins (C++, Rust, TS, #1464), applies with **or** without
   min_spacing. It would change case A too, so it is a different language decision, not a
   min_spacing fix.

`update` is not in the thesis. Until 2026-12-07 this project followed reactor-c and then piled
up: case F kept both events, but 0 ms apart, so min_spacing did not hold. **Decision
2026-12-07** (owner): `update` removes a queued L, then defers the new event against the event
before L (P) if it is too close to P; with L already processed it acts as `defer`. This is
lsk567's TODO ("fall back to defer", lf-lang.github.io PR #327) made precise: the newest value
still wins, and min_spacing holds for all four policies (`SpacingHolds` in spec 006 has no
exception any more). `LastTimeUpdate.lf` and case G are unchanged. Rejected: full fallback to
`defer` (then `update` never removes L and equals `defer`); a cascade that removes every queued
event too close to the new one (removes more than reactor-c, no source asks for it). The engine
keeps a second tag per action (`priorTag` in `Engine.scala` `Scheduler.scheduleAction`).
Tests: feature `features/006-logical-actions` (spec `features/006-logical-actions/006-logical-actions.allium`): the
"for any" scenario (model of Algorithm 2 plus `update`, `min_spacing` none, 0 or 1-10 ms, both
families) and the scenario outline "same-tag collisions follow the thesis algorithm" (cases B-H;
A and I as rule scenarios). A mutation that removes pile-up for actions with min_spacing (the
reactor-c behaviour) fails both. The model had a gap until 2026-12-06: a deferred event with
min_spacing 0 went to (L.time, 0), not L + (0, 1); the engine was right, and the property
failed only for rare random cases. `LogicalActionSteps.edgeCalls` now checks those cases first,
and a scenario has an action handler that schedules itself with delay 0 under defer.

## See Also

- [Reactor Theory: Gaps, Inconsistencies and Contradictions](../determinism/reactor-theory-gaps.md)
- [Actions and Timers](actions-and-timers.md)
- [Logical Time](../determinism/logical-time.md)
- [Runtime Implementation](../project/runtime-implementation.md)
- [Reactor Runtimes](../scheduling/reactor-runtimes.md)
- [Property-Based Testing](../skills/property-based-testing.md)
