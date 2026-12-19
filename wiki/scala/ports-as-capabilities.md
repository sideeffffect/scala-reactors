# Ports as Capabilities (research prototype `capports`)

> Sources: first-hand compile experiments (3.10.1), 2026-12-19; Scala 3 Reference capture checking (basics, classes, polymorphism, advanced, checked exceptions), 2026-12; Boruch-Gruszecki et al., "Capturing Types", TOPLAS 2023; Xu, Boruch-Gruszecki, Odersky, "Degrees of Separation", OOPSLA 2024; "What's in the Box" (System Capless), 2025; "System Capybara", 2026-07; scala3 compiler tests on path capabilities, 2026-12
> Raw: [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md); [Experiments E80–E95](../../raw/scala/2026-12-19-ports-as-capabilities-experiments.md); [Nightly compiler probes N1–N9](../../raw/scala/2026-12-19-nightly-compiler-probes.md); [cc basics](../../raw/scala/2026-12-19-scala3-ref-cc-basics.md); [cc classes](../../raw/scala/2026-12-19-scala3-ref-cc-classes.md); [cc polymorphism, members](../../raw/scala/2026-12-19-scala3-ref-cc-polymorphism-members.md); [cc advanced](../../raw/scala/2026-12-19-scala3-ref-cc-advanced.md); [cc checked exceptions](../../raw/scala/2026-12-19-scala3-ref-cc-checked-exceptions.md); [mutability delta](../../raw/scala/2026-12-19-scala3-ref-cc-mutability-delta.md); [path capability tests](../../raw/scala/2026-12-19-scala3-tests-path-capabilities.md); [Capturing Types](../../raw/scala/2023-11-01-toplas-capturing-types.md); [Degrees of Separation](../../raw/scala/2024-04-29-oopsla-degrees-of-separation.md); [What's in the Box](../../raw/scala/2025-09-09-arxiv-whats-in-the-box-capless.md); [System Capybara](../../raw/scala/2026-07-10-arxiv-system-capybara-separation.md)

## Overview

> **Historical (2026-12-19).** The prototype became the core DSL `reactors.cap`
> ([Capability DSL](capability-dsl.md)); `modules/capports` and the old `Ctx[E]` DSL were deleted
> in phase 3 of the [capability redesign](../project/capability-redesign.md). The paths below
> (`modules/capports/...`) are in git history (before the phase 3 step 5 commit). The text describes
> the prototype as it was.

Idea: each port, action and timer of a reactor is a capability; a reaction body is a closure
whose **capture set** is the declared effect set; an undeclared access is a capture-checking
error. Today's core DSL ([Safe Scala for scala-reactors](../project/safe-scala-for-reactors.md))
uses a phantom type instead: the body gets `Ctx[E]`, `E` an intersection of singleton types, and
an undeclared write is "No given instance of type reactors.Ctx[...]"; undeclared reads need the
`BodyCheck` macro.

**Overall verdict: partial go.** Scala 3.10.1 can express it, with better error messages, no
macro for reads, and no compile-time penalty. The costs are ergonomic: explicit capturing field
types across files, no calls to the reactor's own methods in bodies, `Mutable`/`update`
ceremony in the library, and an `unsafeAssumePure` at the engine boundary. Keep it as a research
module; do not replace the core DSL yet.

## The design that works (E89)

- An element is `Mutable`; reading is a normal method, writing an `update` method.
- Triggers and sources go into the allowed set as read-only capabilities (`t.rd`), effects as full
  capabilities. So **one capture set encodes three roles**: `rd` vs full is checked by cc;
  trigger vs source only matters to the engine, which gets the lists.
- The allowed set is a **capture-set parameter of the builder, given explicitly** from dependent
  parameters: `reaction(t1: Element^): ReactionBuilder[{t1.rd, local}]`,
  `.effects(e1: Port[?]^): ReactionBuilder[{C, e1}]`, `.apply(body: Ctx ?->{C} Unit)`. One
  overload per arity, as in core.
- Do **not** infer capture-set parameters (`def r[T^, E^](ts: List[Port^{T}], ...)(body: ...{T,
  E})`): cc solves them with the body's constraints, so the set widens to whatever the body uses
  and nothing is rejected (E87, E88; same lesson as E25 for type parameters).
- A `Ctx` capability is still needed: it carries the engine context and stops use outside a
  reaction ("No given instance of type Ctx"); as a `?->` parameter it cannot escape.
- State: a plain class captured by a reactor-wide `local: Local^`; every builder adds `local`, so
  state needs no declaration (as LF) but another reactor's state is rejected (E84).
- Engine adapter: the builder passes the declared lists to `Reactor.addReaction` (a private
  `Shell extends Reactor` forwards the protected factories; package `reactors.capports` reaches
  `private[reactors]`), so **no change to core** was needed.

## Side by side

Current core DSL (`modules/core`):

```scala
final class Doubler extends Reactor:
  val in = input[Int]
  val out = output[Int]
  val n = state(0)
  reaction(in).effects(out) {
    n.update(_ + 1)
    out.set(in.get * 2)
  }
// undeclared write: No given instance of type reactors.Ctx[(R.this.y : R.this.Out[Int]) & R.this.y.Group]
// undeclared read:  BodyCheck macro error
```

Capability style (`modules/capports`, `Examples.scala`):

```scala
final class CapDoubler extends CapReactor:
  val in: Port[Int]^ = input[Int]
  val out: Port[Int]^ = output[Int]
  val n: State[Int]^{local} = state(0)
  reaction(in).effects(out) {
    n.set(n.get + 1)
    out.set(in.get * 2)
  }
// undeclared write: Reference `R.this.y` is not included in the allowed capture set
//                   {R.this.a.rd, R.this.local, R.this.x}
// undeclared read:  Reference `R.this.b.rd` is not included in the allowed capture set {...}
```

## Verdicts per question

| # | Question | Verdict | Evidence |
|---|----------|---------|----------|
| 1a | Path-dependent capture sets on reactor fields | go | E80, E83: `R.this.out1`, `Parent.this.c.in` |
| 1b | `caps.Pure` base class (no capability fields) | no-go for core `Reactor`; solved with a new base `CapReactor extends caps.Mutable` | E93 |
| 1c | `this` capturing `any` in non-final classes | go for ports (paths, not `this`); **no-go for own methods in bodies** ("Reference `R.this.rd` is not included"): helpers go to an `object` | E81, E93 |
| 1d | Builders with N ports | go with explicit capture-set arguments from dependent parameters; no-go with inferred `C^` | E87–E89 |
| 1e | Multiports, banks | partial: a multiport or bank port group is one capability field; member ports `ws(i).out` are rejected with a vague message ("Reference `any` ...") | E92 |
| 1f | Inheritance (030) | go: inherited ports are paths | E83 |
| 1g | Parameters (031) | go: pure `val`s and class parameters need no declaration | E83 |
| 1h | Mutations, dynamic creation | partial: `MutCtx ?->{C}` works; created reactors' ports are local; structural operations must not be methods of the reactor | E92 |
| 1i | Triggers vs sources vs effects | go: `.rd` for triggers and sources, full for effects; trigger vs source from the lists | E82 |
| 1j | `.throws[X]` / `CanThrow` | go: `Ctx ?->{C} CanThrow[X] ?-> Unit` | E90 |
| 1k | Separation checking, exclusive `Out` | go: two reactions writing one port are accepted (LF allows it); the same capability twice in one call is a separation failure (harmless) | E90 |
| 2 | Error messages | go: one error naming the port and the declared set, vs a spurious extra error in core; vague for bank members; noisy `Ctx{val rc: ...}` in the expected type | E91, E93 |
| 3 | Precedence graph | go: the engine gets the declared lists from the same arguments that form the capture set, so declaration and check cannot diverge; levels verified | E95 |
| 4 | Compile-time cost | go: ~20% less CPU than core for 100 reactors (no `BodyCheck` inlining) | E94 |

## What it does not give

- **Determinism checks** (`println`, `Random`, clocks) are not capture-set questions: they need
  safe mode (or `BodyCheck`). The prototype relies on safe mode; the snippet test compiles in safe
  mode.
- **The engine boundary is unchecked**: `Body.Imperative` holds `ReactionContext -> Unit`, so the
  adapter asserts purity with `unsafeAssumePure`.
- **Not done in the prototype**: physical time (`PhysicalCtx`), modes, watchdogs, deadlines,
  mutations, banks, multiports, `.throws` on the module builder (probed only, E90/E92), LF
  generation.

## Decision: research module, not a feature

`capports` is research code. It is **not** a project feature, so it has no Allium spec, feature
document or Gherkin scenarios (AGENTS.md 1:1:1 rule). Reason: it does not change the semantics of
any feature; it is an alternative surface syntax for the same reaction declarations, tested by its
own munit suites (`CapPortsSuite`, `CapCompileSuite`). If it ever replaces the core DSL, the
change goes into feature 034 (safe DSL): its spec, document and scenarios.

## Migration sketch (if adopted)

1. Keep the engine and `Reaction` unchanged; add `capports`' `Ctx`/elements as the DSL surface
   (the `Shell` adapter shows it needs only `addReaction` and the protected factories).
2. Port the remaining builder features: physical time (`PhysicalCtx` in the `?->`), deadlines and
   tardy handlers (same `C`), modes (`setMode` needs the mode's capability), watchdogs, mutations
   (`MutCtx`), `.throws`.
3. Banks and multiports: one capability per port group (`bank.ports(_.out)` as a field).
4. LF generator: emit explicit field types (`Port[T]^`, `State[T]^{local}`, `Child^`) — it does
   already for `Vector` reasons (E30) — and move LF methods called from bodies into a companion
   object.
5. Drop `BodyCheck`'s read check (cc covers it); keep its determinism checks until safe mode is
   always on.
6. Update feature 034 (spec, doc, scenarios) in the same commit.

Open: whether `Ctx` can be printed without its refinement.

## Status on the nightly compiler (3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY)

From [N4–N9](../../raw/scala/2026-12-19-nightly-compiler-probes.md), probes in
`modules/capports/probes/` (`run.sh <version> <probe>`):

- Own methods in bodies: still "Reference `R.this.rd` is not included", also for a method that
  uses only declared ports; a self type `this: R^{local} =>` fails (port fields capture `any`).
  `inline def` worked on 3.10.1 and **fails** on the nightly. What works on both: a pure function
  `val` (`val twice: Int -> Int`), a field of a helper class, or an `object` outside the reactor.
- Bank member ports `ws(i).out`: still the vague "Reference `any`"; a `val w0: Worker^ = ws(0)`
  alias works on both.
- Inferred capture-set parameters still widen to the body (unsound): keep explicit arguments.
- Lambdas over read-only `Mutable` values: fixed (see
  [Separation Checking in the Engine](engine-separation-checking.md)).
- The `capports` module itself compiles unchanged on the nightly and its suites
  (`CapCompileSuite`, 11 tests) pass (phase 1, [port](../../raw/scala/2026-12-19-nightly-port-of-core.md)).

## Gotchas (3.10.1)

- A class with `X^` fields must extend a capability; field classifiers must conform
  (`SharedCapability` cannot hold `Mutable` fields), so the base class is `Mutable` and its
  methods that touch `local` are `update def`.
- `child[R](r: R): R` returns a read-only `R^{any.rd}`; use `r: R^` and result `R^{r}`.
- Typer errors (missing `Ctx`, missing `CanThrow`) hide all capture errors of the file.
- A type parameter `A <: AnyRef^` "cannot be tracked since its capture set is empty"; use a term
  parameter `a: AnyRef^`.

## Code

- `modules/capports/src/reactors/capports/CapPorts.scala`: `Ctx`, `Local`, `Element`, `Port`,
  `LogicalAction`, `Trigger`, `State`, `Shell`, `ReactionBuilder`, `CapReactor`.
- `modules/capports/src/reactors/capports/Run.scala`: `Run` (synchronous driver on `Engine`).
- `modules/capports/test/src/reactors/capports/`: `Examples.scala`, `CapPortsSuite`,
  `CapCompileSuite`.

## See Also

- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Safe Scala for scala-reactors](../project/safe-scala-for-reactors.md)
- [Precedence Graph](../reactors/precedence-graph.md)
