# 0005. Check reactions with capture checking on a pinned nightly

- Status: accepted
- Decided: 2026-12-19 (capture checking, nightly) and 2026-12-29 (as a layer of the functional
  DSL), project owner (recorded 2026-12-30)

## Decision

The compiler checks what a reaction body may use. Ports, actions, timers, watchdogs and mode
transitions are capabilities. The declared triggers, sources and effects are the capture set of
the pure body. Reactor code is compiled in safe mode. For this we build with one pinned Scala
nightly, and we change it only on purpose.

## Context

A body must use only its declared elements. The levels, and so determinism, depend on this.
LF gets this check from generated target code. The functional DSL
([ADR 0004](0004-define-reactors-as-immutable-values.md)) left typed effects for later and
checked effects at run time. The features that we need are experimental in Scala 3, and their
current form is only in the nightly compiler.

## Alternatives

- **Run-time checks only.** An error appears only when the reaction runs.
- **Phantom types (`Ctx[E]`).** The earlier safe DSL. Replaced, not kept beside the new one.
- **The imperative capability DSL `reactors.cap`.** It was built and worked, but it broke
  "functional core, no magic". It was deleted.
- **The stable compiler, 3.10.1.** It has an older form of capture checking.
- **Always the latest nightly.** The build would change without a commit.

## Consequences

- A body that uses an undeclared element does not compile. Where the compiler cannot see a path,
  the engine still checks at run time.
- Each compiler bump can need fixes, and gets a wiki note.
- Trivial reactions on the ZIO runtime became 5 % to 11 % slower. About half of this comes from the
  nightly compiler. Heavy bodies and the Typelevel runtime did not change.
- We meet compiler bugs and keep a register with upstream links.
- A body cannot call a method of its own reactor. Helpers go to the companion object.
- Public element fields need an explicit type.
- The libraries are compiled with a nightly. The effect on users with a stable compiler is not
  recorded.

## Links

- Feature: [034 Capability-Typed Reactions](../../features/034-capability-typed-reactions/034-capability-typed-reactions.md)
- Wiki: [Functional DSL with a Capability Layer](../../wiki/project/functional-capability-layer.md)
  (decisions E1–E8), [Capability Redesign](../../wiki/project/capability-redesign.md),
  [Compiler Issues](../../wiki/scala/capture-checking-compiler-issues.md),
  [Project Setup](../../wiki/scala/project-setup.md)
- Pull request: https://github.com/sideeffffect/scala-reactors/pull/8
