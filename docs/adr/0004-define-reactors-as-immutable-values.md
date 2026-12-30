# 0004. Define reactors as immutable values

- Status: accepted
- Decided: 2026-12-22, project owner (recorded 2026-12-30)

## Decision

A reactor is an immutable definition. Its members are values, and it lists its elements
explicitly (`inputs`, `outputs`, `reactions`, ...). A reaction body is a pure function
`(state, view) => (state, effects)`. An elaboration step turns the definitions into an immutable
instance tree. Only the scheduler kernel is mutable. There is no escape hatch.

## Context

In the old DSL a declaration such as `reaction(dbl)(count.update(_ * 2))` was a hidden side
effect. It added itself to a mutable buffer, and the order of the calls set the priority. The DSL
also had mutable builders, a dynamic scope in a `var` and code to undo changes.
The owner rule is "functional core, no magic": plain Scala values, and mutation only in a small
place with a stated reason.

## Alternatives

- **Keep the registration DSL.** It breaks the rule above.
- **One `State[T]` handle per variable.** Rejected for one immutable state record per reactor.
- **A type parameter `Reactor[S]`.** The final class then needs a concrete, nominal state type.
- **Named tuples as state.** They have no `withX` updaters, so no bounds.
- **`reflectiveSelectable` for the record.** 40 times slower in the benchmark.
- **A stack of pull requests with an adapter.** The owner chose one big change.

## Consequences

- Programs are data. They can be inspected, checked and tested without a run.
- Every module had to be migrated in one change.
- An element that is not in its list is found by elaboration, not by the compiler.
- A body cannot sleep or read a clock. Execution time is a platform cost (`BodyTime.Virtual`).
- Pure bodies make [ADR 0005](0005-check-reactions-with-capture-checking.md) and
  [ADR 0006](0006-run-separate-footprints-in-parallel.md) possible.

## Links

- Feature: [002 Reactions](../../features/002-reactions/002-reactions.md)
- Wiki: [Functional DSL and Model](../../wiki/project/functional-dsl-proposal.md) (decisions
  D1–D9), [Migration Guide](../../wiki/project/functional-dsl-migration.md)
- Pull request: https://github.com/sideeffffect/scala-reactors/pull/10
