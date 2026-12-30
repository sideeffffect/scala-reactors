# 0006. Run reactions with separate footprints in parallel

- Status: accepted
- Decided: 2026-12-29, project owner (recorded 2026-12-30)

## Decision

A reaction may declare the part of the state that it uses, its footprint (`.state[F]`). Two
reactions of one reactor may run at the same level, in parallel, when both declare a footprint and
their accesses are separate. The engine merges their field writes.

## Context

LF orders all reactions of one reactor by priority, so they never run in parallel. This order is
necessary only when one reaction can see what the other writes. With pure bodies
([ADR 0004](0004-define-reactors-as-immutable-values.md)) and declared, checked accesses
([ADR 0005](0005-check-reactions-with-capture-checking.md)) we know when it is not.

This is a deviation from LF. The argument: no write of one reaction meets a read or write of the
other (System Capybara, theorem 5.7). Port writes, schedules and mode requests still commit in
priority order. So the outputs equal those of LF.

## Alternatives

- **Keep the total order of LF.** Correct, but one reactor then uses one worker at a time.
- **State cells with `reads(s)` and `writes(s)`, and a `par` combinator.** Implemented in
  `reactors.cap` and removed with it.
- **Infer the footprint from the body's lambda.** The compiler fixes the type to all of `S` before
  it types the lambda, so the footprint must be written.

## Consequences

- One reactor with four heavy reactions runs about 3 times faster on 4 workers (`QuadBench`: 2.9×
  on Typelevel, 3.2× on ZIO).
- It is opt-in. A reaction without `.state[F]` keeps the order of LF.
- Reactions with a deadline, a tardy handler or `.throws`, and mutations, keep their order.
- The causality-loop check still uses the priority edges, so it rejects the same programs as LF.
- The body gets a record that hides other fields. Asking for a hidden field by name fails the run.

## Links

- Feature: [035 Footprint Parallelism](../../features/035-footprint-parallelism/035-footprint-parallelism.md)
- Wiki: [Level-Parallel Assembly](../../wiki/scheduling/level-parallel-footprints.md),
  [Functional DSL with a Capability Layer](../../wiki/project/functional-capability-layer.md)
  (decision E4)
- Code: `modules/core/src/reactors/Access.scala`, `Assembly.scala`
