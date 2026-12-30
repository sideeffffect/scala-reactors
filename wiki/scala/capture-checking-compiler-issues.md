# Capture-Checking Compiler Issues and Upstream Status

> Sources: first-hand compile probes on Scala 3.10.1, 3.10.2-RC3 and nightlies 2026-11-19 to 2026-12-18 (pinned 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY); read-only search of scala/scala3 issues and PRs, 2026-12-19; step 2 probes in `core` (S2-1–S2-10) and search, 2026-12-30; step 3a separation-checking probes (S3-1), 2026-12-30; step 6 migration probes (S6-1–S6-7) and search, 2026-12-30
> Raw: [S3-1 Array signatures and file order](../../raw/scala/2026-12-30-separation-checking-array-order.md); [Upstream search, phases 1 and 2a](../../raw/scala/2026-12-19-upstream-cc-issue-search.md); [Phase 2b compiler findings F1–F7](../../raw/scala/2026-12-19-phase2b-cap-dsl.md); [Phase 3 port, P3-F8–P3-F14](../../raw/scala/2026-12-19-phase3-port.md); [Phase 4 features, P4-F1–P4-F2](../../raw/scala/2026-12-19-phase4-features.md); [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md); [Phase 2a probes](../../raw/scala/2026-12-19-phase2a-cap-dsl.md); [Nightly compiler probes](../../raw/scala/2026-12-19-nightly-compiler-probes.md); [Step 6 migration](../../raw/scala/2026-12-30-step6-handwritten-migration.md)

## Overview

One register of every bug and obvious gap in capture checking, separation checking and safe
mode that the [capability redesign](../project/capability-redesign.md) hit. Each row has the
upstream issue or PR (or "none found" with the search terms in the raw file), our workaround and
the place of the minimal repro.

Rule (owner, 2026-12-19): document every such bug or gap here and link the upstream reports and
PRs. **Do not file or comment upstream** unless the owner asks; the owner chose "document only"
for the items without an upstream issue.

How to add a row: write a minimal repro in a `raw/scala/` file, compile it on the pinned nightly
and on 3.10.1 (command in the upstream-search raw file), search `gh search issues --repo
scala/scala3` and `gh search prs` with error fragments and concept names, read the candidates,
then add the row with the state and the date.

## Bugs (wrong result, no upstream issue)

| Id | What | Versions | Upstream (2026-12-19) | Workaround |
|----|------|----------|-----------------------|------------|
| Q6 | **Soundness:** a closure over a context from a `(Ctx & Io) ?-> Unit` body is accepted as pure, so the context escapes | 3.10.1 rejects; 3.10.2-RC3 and nightlies from 2026-11-19 accept | none for the escape; probable cause [#27532](https://github.com/scala/scala3/pull/27532) and [#27541](https://github.com/scala/scala3/pull/27541) (merged 2026-11-10, fixes for [#27393](https://github.com/scala/scala3/issues/27393)) | One body parameter per context, never an intersection ([Capability DSL](capability-dsl.md)) |
| I10 | A by-name block in a `Mutable` class body sees the fields read-only; the same code in a lambda compiles | 3.10.1 and nightly 12-14 compile; nightly 12-18 rejects | none; suspects [#27643](https://github.com/scala/scala3/pull/27643), [#27872](https://github.com/scala/scala3/pull/27872) | Statement form `inMode(m)` … `noMode()` |
| F1 | Separation errors appear only when capture checking has no errors | nightly | none found | One misuse per compile-fail snippet |
| F5 | The same field of two instances is reported as overlapping (false positive) | nightly | none found | Split views or banks; the assembly still runs disjoint reactions in parallel |
| P8 | A closure for a context parameter of a match type (`CtxOf[K, E]`) in a generic class gets a fresh `any` | 3.10.1 and nightly | none exact; related [#27724](https://github.com/scala/scala3/issues/27724) (open), [#27145](https://github.com/scala/scala3/issues/27145) (closed) | `CtxOf[K, E] & Ctx[E]` in the old DSL; one `Context[K]` class in `reactors.cap` |

## Intended changes (not bugs)

| Id | What | Upstream | Effect on us |
|----|------|----------|--------------|
| A3 | A call of an `inline def` is now checked against its signature (3.10.1 did not check it) | [#27643](https://github.com/scala/scala3/pull/27643) "Move up CC phases to after PostTyper", merged 2026-12-14 | Inline helpers no longer bypass the own-method rule (A1); helpers go to the companion object |
| P7a | A curried context-function literal `C ?-> CanThrow[X] ?-> Unit` is rejected (fails from nightly 12-14) | probable cause [#27775](https://github.com/scala/scala3/pull/27775), merged 2026-12-10; 3.10.1 probably accepted it unsoundly | Body types are uncurried: `(C, CanThrow[X]) ?-> Unit` |

## Known gaps (open upstream or by design)

| Id | What | Upstream | Workaround |
|----|------|----------|------------|
| P7b | A curried context function cannot capture its outer parameter; the dependent form `(c: C) ?-> String ?->{c} Unit` is "not yet supported" | [#26679](https://github.com/scala/scala3/issues/26679) (open, needs SIP) | Uncurried body types |
| Q7 | A capability type as a type argument (`P = Ctx`) gets a fresh root; every body then captures `any` | related [#27772](https://github.com/scala/scala3/issues/27772), [#27861](https://github.com/scala/scala3/issues/27861) (open) | One capability class `Context[K]` with marker type arguments |
| Q1–Q4 | No classifier for global capabilities; global objects need a class-level `uses` | [#27332](https://github.com/scala/scala3/issues/27332), [#27196](https://github.com/scala/scala3/issues/27196), [#26544](https://github.com/scala/scala3/issues/26544), [#27843](https://github.com/scala/scala3/issues/27843) (open); [#24857](https://github.com/scala/scala3/pull/24857) (merged) | `Uses[U]` with marker types |
| A1/A6 | A call of an own method is charged `this.rd`, not the method's real use set; no method-level `uses` clause | related [#21387](https://github.com/scala/scala3/issues/21387) (open); by design | Helpers in the companion object or as pure function values |
| N5 | `ws(i).in` (element of a `Vector[Worker^]`) is not a capability path; vague "any … Unscoped" message | related [#22723](https://github.com/scala/scala3/issues/22723) (open); by design | Split views (`split2..4`), banks with a macro selector |
| C3 | Storing a read-only parameter in a field: "Local any … leaks into capture scope" | related [#23889](https://github.com/scala/scala3/issues/23889), [#26584](https://github.com/scala/scala3/issues/26584) (open) | Capset variable, or effects as data ([engine article](engine-separation-checking.md)) |
| F2 | An explicit capture-set type argument gives a spurious "hidden by the previous definition" | [#26586](https://github.com/scala/scala3/issues/26586) (open) | The builder accumulates the set |
| F3 | A field cannot be consumed in a class body | related [#26665](https://github.com/scala/scala3/issues/26665) (open) | Split where the multiport is made; `Mut.deleteChild` (run-time check) |
| F4 | A non-path (`def`) argument loses interference | none exact; related [#27331](https://github.com/scala/scala3/issues/27331) (open) | `all` is a `val` |
| F6 | A `Mutable` type argument becomes read-only (`R^{any.rd}`) | [#22613](https://github.com/scala/scala3/issues/22613) (open, item "type variables") | Non-generic `Bank`, macro selector |
| F7 | A second `consume def` that passes `this` on fails | [#27533](https://github.com/scala/scala3/issues/27533) (open) | Extension methods with a `consume` parameter |
| P3-F8 | A lambda whose parameter type holds a `Mutable` type argument taken from a field (`cur.get.foreach(w => ...)`, `State.Of[Option[W], ...]`) fails: "any² … cannot flow into {any.rd}" | none exact; related [#27566](https://github.com/scala/scala3/issues/27566) (open), [#22613](https://github.com/scala/scala3/issues/22613) | `match` and loops in LF target code |
| P3-F9 | `Vector(field)` passed to a capture-set-variable parameter `[S^](xs: Vector[X^{S}])`: "Illegal access to any of value t which is hidden by the previous definition" | none exact; related [#26586](https://github.com/scala/scala3/issues/26586) (open) | Read-only element type `Vector[X]` plus a cast inside; single-element builder calls |
| P3-F10 | A public `val` of a generic result with a `Mutable` type argument (`federateNamed(...): Federate[R]`, `childNamed`) needs an explicit type and an explicit type argument | none exact; related [#27566](https://github.com/scala/scala3/issues/27566) (open) | `val s: Federate[Src] = federateNamed[Src](...)`, `val c: C^ = childNamed(...)` |
| P3-F11 | Crash `CyclicReference: Cyclic reference involving trait Async` in the cc phase while it rechecks `IO.asyncForIO`, for `Resource.pure[IO, Int](1).use(IO.pure)` in a capture-checked file (cats-effect 3) | none found (queries in the raw file) | Call `Resource.use` from files without capture checking (`bench/ReactionBench.scala`) |
| P3-F12 | A lambda `Job(_)` (fresh reactor) does not conform to a class parameter `I -> Responder[O]^` ("`fresh` cannot flow into capture set {any}"); with `I => ...` the class fails "not included in the allowed capture set {any} of the self type" | none found | Private constructor plus companion `apply(make: I => R^)` that passes `make.unsafeAssumePure` (`cap/DynamicBank.scala`) |
| P3-F13 | A class `ZB[C^]` with `def add(x: AnyRef^): ZB[{C, x}]`, used from a source of the same compilation run: "Reference `C` is not included in the allowed capture set {} ... uses C". From another module (TASTy) it compiles; incremental builds hide it | none exact; related [#27843](https://github.com/scala/scala3/issues/27843) (open), [#26544](https://github.com/scala/scala3/issues/26544) (open) | Reactors built with the DSL live in the module `library`, after `core` (`modules/library/src/reactors/cap/DynamicBank.scala`) |
| P3-F14 | Not capture checking: a method called through an `export` of an opaque type's companion (`reactors.cap.*` exports `Duration`) returns a value on which the companion's extension methods are not found: `Duration.nanos(x).show` fails "value show is not a member of reactors.Duration" (also on 3.9.0). `(physicalNow - tag).toNanos` fails the same way | none exact; related [#24014](https://github.com/scala/scala3/issues/24014) (open, givens of an exported opaque type) | Fixed by the alias of P3-F16 (cause). Before: ascribe: `val d: Duration = Duration.nanos(x); d.show`, or use `physicalNow.toNanos - tag.time` |
| P3-F15 | `lag.set(physicalNow - physicalTime)` (`lag: Output[Duration]`) fails "Found: reactors.Duration Required: reactors.Duration^{}"; `val d = ...; lag.set(d)` compiles | caused by P3-F16 | Fixed by the alias of P3-F16 |
| P3-F16 | Not capture checking: `export a.P` of an opaque type forwards the companion's extension methods with the underlying type: `p - 5L` compiles for `extension (t: P) def -(o: P)`, so `physicalNow - tag.time` compiled | none exact (queries in the raw file); related [#26614](https://github.com/scala/scala3/issues/26614) (open), [#24014](https://github.com/scala/scala3/issues/24014) (open) | `type Duration = reactors.Duration` plus `val Duration: reactors.Duration.type = reactors.Duration` in `cap/Dsl.scala`, not `export` |
| P4-F1 | A named argument (out of order) is lifted to a `val` whose type is inferred before the lower bound is checked: `Strategy(..., watched = Vector(a.wd) ++ b.watchdogsNamed("wd"))` fails "Type argument Watchdog^'s1 does not conform to lower bound Watchdog^{Top.this.a.wd}"; positional compiles | [#27565](https://github.com/scala/scala3/issues/27565) (open, 2026-12-20; same mechanism with `val l2 = File() :: l`) | Positional arguments (the LF generator's form) or `Strategy(...).watch(a.wd)` |
| P4-F2 | A `match` statement in a class body whose arms differ in a capture-set type argument takes the first arm's type: "Found: Box[CapSet^{G.this.f2}] Required: Box[CapSet^{G.this.f1}]"; the same match in a `def`, or an `if`, compiles | none found (queries in the raw file, 2026-12-20) | Each arm `val _ = ...` (`KeptEdge` in `PrecedenceStepsPrograms.scala`) |
| S2-1 | A new instance of a `SharedCapability` class returned by a lambda does not conform to `Int => C^` ("`any` cannot flow into {any²}"); a plain class does | none exact; related [#27579](https://github.com/scala/scala3/issues/27579) (open) | Result type `R^{caps.fresh}` (`Bank(n)(make: Int => R^{caps.fresh})`) |
| S2-2 | Capability-class elements in kernel collections (`Map[Port[?]^, ...]`, case-class `copy`) give ~190 errors: roots `any` vs `any²`, "Type variable B cannot be instantiated" | none exact; related [#27557](https://github.com/scala/scala3/issues/27557) (open) | Solved 2026-12-30 (step 3a): the kernel stores pure views `X^{}` everywhere and converts once (`Members.of`, `Untracked`); lookups take `X^` |
| S2-3 | A default argument whose type has a capability in a type argument (`effects: Vector[EffectRef] = Vector.empty`) gets its own root; call sites fail | [#27561](https://github.com/scala/scala3/issues/27561) (open) | Pure-view type and typed default: `Vector[EffectRef^{}] = Vector.empty[EffectRef^{}]` |
| S2-4 | `R^{}` on a type parameter bounded by a capability class keeps `^{any}`; `Untracked(r)` with `[A](a: A^): A^{}` fails for such `R` | none exact; related [#27574](https://github.com/scala/scala3/issues/27574) (open) | `r.asInstanceOf[Reactor^{}]` in the library (`Child.named`, `Mutation.create`) |
| S2-5 | `override def children = Vector(c)` against `Vector[Child[Reactor]]`: the capability type argument gets a root per definition ("boxed", "`any²` cannot flow into {any}") | none exact; related [#27557](https://github.com/scala/scala3/issues/27557), [#23422](https://github.com/scala/scala3/issues/23422) (closed) | `Reactor.children: Vector[Child[?]]`; a mix of `Child.One` and `Bank` needs `Vector[Child[?]](...)` |
| S2-6 | The selector `c(_.in)` through a pure-view field (`reactor: R^{}`) fails in capture-checked user code. Correction 2026-12-30: a plain write `c.reactor.in := 1` is **not** charged at all; it compiles without a declared effect (probe, see S5-3) | by design (a pure view is not a path) | Keep the child reactor in a field (`val sub: Sub = Sub(); Child.named("c", sub)`) and use `sub.out` |
| S2-7 | Inside a class with capture-set parameters `[C^, E^]`, an explicit capture-set type argument (`f[S, C, E](...)`) fails, and a call on a field typed with `C`/`E` counts as a use of `C, E` | related [#26586](https://github.com/scala/scala3/issues/26586) (open, = F2) | Casts in one private method per class; store plain data (names) separately |
| S2-8 | Under capture checking the warning "Catching Throwable" is not reported, so its `@nowarn` becomes an unused-`@nowarn` error; `@caps.assumeSafe` in a file without capture checking is "experimental"; a top-level `import language.experimental.saferExceptions` makes every definition of the file experimental | none found | Remove the `@nowarn`; annotate only capture-checked files; `ThrowingBuilder` in its own file (`Throwing.scala`), `throws` is `@experimental` |
| S2-9 | A function that returns a new capability instance cannot be stored in a collection or returned from a `flatMap` lambda: `Vector("x" -> (() => C()))` with `() -> C^{caps.fresh}` fails "Capability `fresh` outlives its scope"; so does `for _ <- del; k <- Mutation.create(..) yield k` | none exact; related [#27579](https://github.com/scala/scala3/issues/27579) (open) | Keep such tables (`deterministic`) and such mutations in a file without capture checking; create first, then delete |
| S2-10 | A capture-set type parameter (`ReactionBuilder[S, F, C^, E^]`) makes the builder unusable from a file without capture checking: "trait CapSet is marked @experimental" | by design (`CapSet` is experimental) | Code without capture checking keeps the old API (`Reaction(on = Vector(..))(body)`) |
| S3-1 | **File-order dependent:** after a separation-checked file that has an enum or generic array code (`def init[A](a: Array[A]^)`), a cc-only file of the same run fails on synthesized array trees: enum `$values`/`Array.apply` ("Found: Array[Color]^{any} Required: Array[Color]"), `.toArray`, a `Codec` override with `Array[Byte]`. Each file alone compiles; Mill's order failed where `find` order passed | none for the order effect; related [#24649](https://github.com/scala/scala3/pull/24649) (merged, arrays are mutable under separation checking), [#26527](https://github.com/scala/scala3/issues/26527) (open) | One mode per module: every capture-checked file of `core` is also separation-checked; checked in three file orders ([raw](../../raw/scala/2026-12-30-separation-checking-array-order.md)) |
| S5-1 | A dependent selector `(r: R^) -> PortSet[T]^{r}` as a **member** of `Bank[+R]` (or `Federate[+R]`) fails for `b.ports(_.out)`: the class type argument `R` carries the field's own root, so the result is not `PortSet^{r}`. The same method as an **extension** in the companion compiles | none exact; related [#27566](https://github.com/scala/scala3/issues/27566), [#22613](https://github.com/scala/scala3/issues/22613) (open) | `extension [R <: Reactor](b: Bank[R]) def ports[T](f: (r: R^) -> PortSet[T]^{r})` (`Model.scala`, step 5) |
| S5-2 | A field of a pure reference is not pure: for `x: R^{}`, `{x.f}` is not a subset of `{}` (a class field `f: P^` keeps its own root) | by design (a member's capture set is its own) | Do not expect `R^{}` to make member paths pure; keep the child in a field and use the path `c.p` |
| S5-3 | **DSL hole, not a compiler bug:** `c.reactor.p` and `b(i).p` go through our `Untracked` pure views (`reactor: R^{}`), so a body that writes them is not charged: undeclared writes through them compile | ours (`Untracked` is a commented `unsafeAssumePure`) | Generated code uses `val c: C` fields (`c.p` is tracked). Bank members: a write through a named member (`b.views.map(m => m.in := v)`) is tracked (S6-2); `b(i).p` stays a run-time check (elaboration) |
| S5-4 | Safe mode rejects `java.lang.AssertionError` (Java, not compiled in safe mode) but accepts `RuntimeException`, `IllegalStateException` and `assert`; `@caps.assumeSafe` cannot be written in a safe-mode file, and `reactors.Federation` needed it to be usable from one | by design (safe mode) | LF bodies throw `IllegalStateException`; `@caps.assumeSafe` on `Federation` (`Federation.scala`) |
| S5-5 | A `Mutation.create(name, fresh)` result used in a `for` over `Mutation` leaks the fresh capability ("`fresh` outlives its scope"), like S2-9 | none exact; related S2-9 | `create` returns a pure handle `Mutation[R^{}]` (`Mutation.scala`) |
| S6-1 | `members` of a field of type `Bank[R]` has the field's root in `R`: `test.members.map(_.in := 1)` fails "Required: (Cell^{any})^{} => Effects" | none exact; related S5-1 | Extension `Bank.views: Vector[R^{}]` (`Model.scala`, step 6) |
| S6-2 | What is tracked on a pure view: a selection on a named value (lambda parameter, local `val`) is a path (`m.in` is charged); a selection on a call or field result (`test(0).in`, `test.views(0).in`, `c.reactor.in`) is not | by design (only paths are tracked) | Declare a bank port held in a field (`val testIn: BankPorts[Int] = test.ports(_.in)`) and write `testIn.channels`; feature 011's compile-fail scenario uses the tracked form |
| S6-3 | `foldLeft((s, Effects.none))` and `collect { ... => out := v }` fix their type argument without the capture set (`Effects`, pure); the lambda's `Effects^{out}` then fails | none exact; related [#22808](https://github.com/scala/scala3/issues/22808) (closed) | Explicit type arguments: `foldLeft[(S, Effects^{out, log})]`, `collect[Effects^{out}]`, `Effects.all[{out}]` |
| S6-4 | `(if c then a else b).reset.effect` has the effect `{a, b}`, not `{a.reset, b.reset}`: the `if` is not a path | by design | `.reset.effect` in each branch |
| S6-5 | A `Child.One[R]` or `Federate[R]` returned by a lambda gets a fresh root in `R` | none exact; related S2-1, S2-9 | Ascribe `Child[?]` / `Federate[?]` in the lambda |
| S6-6 | A fold over the builder (`foldLeft(Reaction[S].effects(out))((b, x) => b.on(x))`): the lambda parameter gets a fresh root | none exact; related S2-9 | `type B = ReactionBuilder[S, S, {out}, {out}]`; `(b: B, x) => b.on(x): B` |
| S6-7 | A private helper method of a reactor (`send`, `say`) used in a body is charged `this` | by design (= A1/A6) | Companion function that takes the elements as capability parameters: `def send(out: MultiPort[M]^, ...): Effects^{out}` |

## Tooling

| What | Upstream | Workaround |
|------|----------|------------|
| Zinc misses inline-macro call sites; false enum `Array[...]^{any}` errors after an edit (probably S3-1: an incremental run has another file order) | [sbt/zinc#1478](https://github.com/sbt/zinc/issues/1478) (open), [sbt/zinc#1574](https://github.com/sbt/zinc/issues/1574) (closed); enum errors: see S3-1 | `./mill clean` before a full check |
| After an edit, "class assumeSafe is marked @experimental" with no position (incremental only) | none found (2026-12-30) | `./mill clean <module>` |
| `-Wunused:imports` reports a renamed import of an `export` forwarder (`import FedPrograms.{Pipeline as FedPipeline}`) as unused although it is used | none exact found (2026-12-30) | Import from the object that defines the member |
| scalafmt sometimes writes `X^{}` as `X ^ {}` | not searched (both forms parse) | None needed |

## Recheck on each nightly bump

1. Compile the probes of the raw files on the new nightly (command in the upstream-search raw file).
2. For each row: is it fixed, changed or still there? Update the row and the date.
3. Check the linked issues and PRs for a new state (`gh issue view N --repo scala/scala3`).
4. Q6 and I10 first: they are regressions and could be fixed quickly upstream.

## See Also

- [Capability Redesign](../project/capability-redesign.md)
- [The Capability DSL (`reactors.cap`)](capability-dsl.md)
- [Separation Checking in the Engine](engine-separation-checking.md)
- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Scala Project Setup](project-setup.md)
