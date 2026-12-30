# Opaque physical time: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

## E38. `PhysicalTime` as an opaque type

Before: `physicalNow: Long`, `physicalTime: Long`, `tag.time: Long`. The test programs computed the
lag as `physicalNow - tag.time` (a `Long`), which compiles whatever the operands mean.

Change: `opaque type PhysicalTime = Long` in `Time.scala`, with extension methods
`-(o: PhysicalTime): Duration`, `-(tag: Tag): Duration` (lag behind the tag), `+(d: Duration)`,
`<`, `<=`, `compare`, `toNanos`; `Ordering` and `CanEqual` givens. The DSL functions in `Dsl.scala`
return it; `PhysicalCtx` (engine side) keeps `Long`. New `physicalElapsed: Duration` (LF
`lf_time_physical_elapsed()`).

- Two `-` extension overloads are fine: they erase to `(Long, Long)` and `(Long, Tag)`.
- `physicalNow - tag.time` is rejected: no `-` alternative takes a `Long`; the message names
  `PhysicalTime`.
- Call sites changed: 3 in `SupervisionPrograms.scala` (`(physicalNow - tag).toNanos`), 1 in
  `ConnectionSteps.scala` (`physicalTime.toNanos - startTime`), compile-check snippets now use
  `output[Duration]` / `output[PhysicalTime]`. No LF example uses physical time in target code.
- Full suite green after the change.
