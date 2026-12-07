# Project-wide safety flags and capture checking in core: experiments

> Source: first-hand compile experiments on the whole Mill build (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-07
> Published: 2026-12-07

Setup: `./mill -k __.compile` with the flag added to `Common.scalacOptions`; errors counted per
module. Leak probes compiled with `dotty.tools.dotc.Driver` against the test classpath
(`SAFE_CLASSPATH`), options `-experimental`, source with
`import language.experimental.captureChecking` and `import reactors.*`.

## E18. `-language:strictEquality` on all modules

- Main code: 6 errors in `core` (`ids(n) != ids(old)` on tuples of ports, `Reactor != Reactor`,
  two private enums, `structureLogRef == null`, `declBuf.toVector != mine`), then 9 in `lf`
  (enums `ReactorKind`, `TransitionKind`, `Severity`, `SupervisionLf.Dir`, `Directive`; case
  classes `Pos`, `Host`, `ClassRef`). Fix at the definition: `derives CanEqual`, or
  `given CanEqual[Element, Element] = CanEqual.derived` in the companion of a reference type
  (contravariance makes it cover `Port[?]`); `x eq null` instead of `x == null`.
- Tests: many errors; traces are `Vector[(String, Any)]` and steps compare `Any` with `Int`.
- Generated LF code: `in.get != expected` with a generic `T` (`GenericTypeCheck.lf`). LF target
  code is user code; requiring `CanEqual[T, T]` would reject valid LF programs.
- Result: on for hand-written main code only; `CommonTests` and `ExamplesModule` filter it out.

## E19. `-Wvalue-discard` on all modules (rejected)

- 11 warnings in `core` (`queue.remove(t)` in `if`, `wake += to` as last statement of a `Unit`
  lambda); `expr: Unit` ascription silences each.
- Then 24 in `lf` (`err(...)` returns a value), 7 in `core` tests, 1 in `runtime-zio`.
- False positive for DSL users: `if u >= 0 then connect(a, b)` in a constructor warns ("discarded
  non-Unit value of type reactors.Connection"); so does `reaction(...)(...)` as an `if` branch.
- Result: not enabled. The `out := v` case it would catch is rare in imperative bodies.

## E20. Capture checking on all of `core` (rejected) vs on the DSL files

- `-language:experimental.captureChecking` for the whole module: 50 errors, nearly all in
  `Engine.scala` (callbacks `() => Unit` in buffers, `Runnable`s for threads, `PhysicalHandle`
  closures) and `FederateLink.scala`. They need `@untrackedCaptures` everywhere; no gain.
- `import language.experimental.captureChecking` only in `Context.scala` and `Model.scala` (the
  DSL), with `trait ReactionContext extends caps.SharedCapability`: 32 errors, all in
  `Model.scala`:
  - `Reactor.this : Reactor^{any}`: a non-final class's `this` captures `any`. Fix:
    `abstract class Reactor extends caps.Pure` (subclasses then cannot hold capabilities).
  - `ArrayBuffer` and `IdentityHashMap` fields: `@caps.unsafe.untrackedCaptures` (internal).
  - `State.init: () => T` made `State^{init}`: use `() -> T` (and in `stateNamed`).
  - `Body.Imperative(run: ReactionContext => Unit)` made `Body^{run}` in the safe module: the
    `Body` cases take pure functions (`->`); the builders take pure bodies (`?->`).
- The engine (`Engine.scala`, no cc import) implements `ReactionContext` and builds bodies without
  checks. `core` needs `-experimental`, which spreads to every module (now in `Common`).

## E21. Core bodies as inline parameters: leaks not caught

- Probe (cc user file, core DSL): `reaction(in) { box.set(Some(summon[ReactionContext])) }`, a
  `var` that keeps the context, and a closure kept in a state: all compiled (0 errors). Same cause
  as E11: inline arguments from another compilation unit are not capture-checked.
- Fix: by-value body parameters of the inline builders (`apply`, `pure`, `deadline`, `tardy`,
  `watchdog`, mutation `apply`) and `SourceText.ofValue`, which follows the `$proxy` val to the
  argument tree for LF export. Then all three are rejected:
  `Found: Some[reactors.ReactionContext^{contextual$1}]^'s1 ... cannot flow`.
- `watchdog` forwarded its handler to the inline `watchdogNamed`; a by-value argument passed on to
  a second inline method is a proxy of a proxy, so each builder builds its `Body` itself.

## E22. Declared reads checked by a macro on the builder expression

- `BodyCheck.inspect(body, this)` inside `inline def apply` of a builder: `this` is bound by the
  inliner to a local val (`Effects1_this`, synthetic) whose rhs is the user's expression
  `reaction(a).uses(b).effects(out)`. Following such vals (`symbol.tree`) gives the declared
  elements; for `.deadline` the prefix is the inlined `apply`, whose `register` call has the same
  binding as qualifier.
- Paths of symbols (`in`, `child.out`) identify elements; `Select(This(_), x)` counts as `x`.
- A `q.isInstanceOf[This]` test on a reflect tree warns ("cannot be checked at runtime"); match
  `Select(This(_), _)` instead. Printing a tree with capture-checked types can throw; use names.

## E23. Passing a by-value context function on: eta-expansion hides the proxy

- `SourceText.ofValue[ReactionContext ?-> Unit](body)` inside the inline builder gave the source
  text `a$proxy1`. The macro saw `Inlined(None, Nil, Ident("a$proxy1"))`; `symbol.tree` of that
  proxy has no rhs, and the `Inlined` has no bindings.
- Cause: an argument of context-function type where a context function is expected is wrapped in
  a new closure (`(c) ?=> body$proxy1.apply(c)`), which the inliner binds to a new proxy.
- Fix: an `inline` parameter for the source macro (no proxy for it), and in the macro follow a
  closure whose body is `Select(Inlined(None, Nil, Ident(body$proxyN)), "apply")` to
  `body$proxyN`'s `symbol.tree` rhs. The safe module's `BodyCheck` needed the same for its source
  text (its checks already worked: the traverser follows the proxy ident).

## E24. Generated LF code under capture checking

- With `import language.experimental.captureChecking` in every generated file, all 100+ example
  programs compile except `GenericParameterAsArgument.lf`: a reactor parameter of type
  `In => Out` is a capability ("Reference `Child.this.f` is not included in the allowed capture
  set {} of the self type"), because `Reactor extends caps.Pure`. The Scala-target LF now says
  `In -> Out`.
