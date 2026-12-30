# Scala 3 Reactor Runtime: Design Options

> Sources: first-hand design work and compile experiments (Scala 3.10.1), 2026-12-02; reactor-cpp example `examples/hello/main.cc`, Unknown; GitHub search for JVM LF ports, 2026-12-02; Scala 3 Reference, Unknown; cats-effect Test Runtime docs, Unknown
> Raw: [reactor-cpp hello example](../../raw/scala/reactor-cpp-hello-example.md); [GitHub search for JVM LF ports](../../raw/scala/2026-12-02-github-search-jvm-lf-ports.md); [Context functions](../../raw/scala/scala3-ref-context-functions.md); [Match types](../../raw/scala/scala3-ref-match-types.md); [Named tuples](../../raw/scala/scala3-ref-named-tuples.md); [Capture checking overview](../../raw/scala/scala3-ref-capture-checking-overview.md); [Macros](../../raw/scala/scala3-ref-macros.md); [cats-effect Test Runtime](../../raw/scala/cats-effect-test-runtime-docs.md)

## Overview

Four architecture options for a Scala 3 implementation of LF reactors: **A** an embedded DSL
with run-time graph analysis (like reactor-cpp and reactor-ts); **B** the same DSL plus
compile-time checks (macros, capture checking); **C** pure reactions (state and outputs as
values) on a cats-effect substrate; **D** a Scala code-generator target for the LF compiler.
They are layers more than rivals. Recommendation (conjecture): build **C's pure reaction
interface on A's run-time graph**, with a single-threaded reference scheduler first, cats-effect
only at the physical-time boundary, cc checks (B) as an opt-in module, and D last. Open
questions for the project owner are at the end.

## Constraints from This Repository

- Scala 3.10.1, flags `-deprecation -feature -unchecked -Wunused:all -Werror`. When this
  article was written: Scala CLI, munit only. Now: Mill, cats-effect, fs2, cats-parse
  ([project setup](../scala/project-setup.md)).
- AGENTS.md: pure functional style preferred; follow nrinaudo's Scala best practices.
- Capture checking needs `-experimental`, which marks **all** top-level definitions
  `@experimental`; dependents must be experimental too. So it must live in a separate
  module, not in the core. Scala CLI had no modules; the build is now Mill
  ([build tool decision](build-tool-decision.md)).
- No existing JVM LF runtime to reuse ([landscape](../scala/jvm-reactor-landscape.md)).

## What Every Option Must Provide (from the reactor model)

See [reactor model](../reactors/reactor-model.md), [precedence graph](../reactors/precedence-graph.md) and [LF schedulers](../scheduling/lf-schedulers.md).

1. Reactors with typed input/output ports, state, timers, logical and physical actions,
   startup/shutdown triggers; hierarchy and connections (incl. `after` delays).
2. Reactions with declared triggers, uses (read-only sources) and effects; declaration order =
   priority inside a reactor.
3. A precedence graph (APG) built at assembly; cycle check (a cycle without a logical delay is an
   error); levels for parallel execution.
4. An event queue ordered by tag `(time, microstep)`; at each tag, run triggered reactions in
   level order; ports are cleared after each tag.
5. Physical time interface: wait until physical time >= tag time (unless fast mode); deadlines.

## Option A: Embedded DSL, Run-Time Graph Analysis

Like reactor-cpp (`Reaction r{"r", 1, this, [this]{...}}` plus `assemble()` with
`declare_trigger`) and reactor-ts. The graph is built and checked at program start.

```scala
// Handle, ports and reaction(...) compiled with Scala 3.10.1 and the repo's flags (scratch
// experiment; the compiled named-tuple variant was the extension this.reactionN(...)).
// child(...) and connect(...) are uncompiled sketches. Superseded 2026-12-29 by the functional
// DSL (see functional-dsl-migration.md); kept as the design record.
type Handle[P] = P match
  case InPort[a]        => Read[a]
  case OutPort[a]       => Write[a]
  case LogicalAction[a] => Schedule[a]

final class Doubler extends Reactor("doubler"):
  val in: InPort[Int]      = input("in")
  val out: OutPort[Int]    = output("out")
  val log: OutPort[String] = output("log")

  reaction((in = in), (out = out, log = log)) { (t, e) =>   // ReactionContext ?=> ...
    t.in.get.foreach { x =>
      e.out.set(x * 2)
      e.log.set(s"at $logicalTime got $x")
    }
  }

final class Main extends Reactor("main"):
  val a = child(Doubler())
  val b = child(Doubler())
  connect(a.out, b.in, after = Duration.millis(10))
```

- Pros: simple; no macros; mirrors two proven runtimes; supports dynamic structure (banks with
  run-time widths, parameters, future mutations). Typed handles stop writes to undeclared ports
  at compile time (an `OutPort` has no `set`).
- Cons: graph errors (cycles, double connection of an input) appear at start-up, not at compile
  time. Reaction bodies use mutable state (`var`s in the reactor) by default: not pure. A body
  can capture a handle and use it later (only B prevents this).
- Effort: small. Good first milestone.

## Option B: Compile-Time Checks (macros and capture checking)

> Update 2026-12-07: a layered plan (stable lints, a safe-mode facade, a cc-compiled DSL,
> separation checking) is in [Safe Scala for scala-reactors](safe-scala-for-reactors.md).

Same API as A, plus static guarantees.

```scala
// B1: capture checking (separate module, -experimental). Tested: the leak is rejected.
final class Write[A](sink: A => Unit) extends caps.ExclusiveCapability:
  def set(a: A): Unit = sink(a)
def invoke[A, R](sink: A => Unit)(body: Write[A]^ => R): R = body(Write[A](sink))
invoke[Int, () => Unit](println) { w => () => w.set(1) }   // error: `w` not in capture set

// B2: macro that checks a whole program (conjecture, not tried).
inline def program(inline assemble: Assembly ?=> Unit): Program = ${ Checks.graph('assemble) }
```

- Pros: B1 enforces "write only declared effects, only during this invocation". B2 could reject
  causality cycles at compile time for static topologies.
- Cons: B1 is experimental and contagious (`-experimental`); syntax still changes
  (`Mutable` vs `Stateful` in current docs). B2 cannot see run-time parameters (bank widths,
  conditionals), so it can only cover a subset; macros are costly to maintain; quoted classes
  cannot add members the user can name.
- Verdict (conjecture): B1 as an optional checker module; B2 not worth it early.

## Option C: Pure Reactions on a cats-effect Substrate

A reaction is a pure function of `(tag, state, present inputs)` to `(new state, outputs)`.
`None` = absent. The runtime owns state and applies results. cats-effect (or plain threads)
provides workers, timers and physical actions.

```scala
// Compiled with Scala 3.10.1 (scratch experiment).
type Present[P] = P match
  case InPort[a]  => Option[a]
  case OutPort[a] => Option[a]

final case class PureReaction[S, T <: Tuple, E <: Tuple](
    triggers: T, effects: E,
    body: (Tag, S, Tuple.Map[T, Present]) => (S, Tuple.Map[E, Present]))

val count = PureReaction.of(0L, Tuple1(in), (out, log)) { (tag, n, ins) =>
  val doubled = ins.head.map(_ * 2)
  (n + doubled.size, (doubled, doubled.map(d => s"$tag $d")))
}

// Boundary (uncompiled sketch):
trait Runtime[F[_]]:
  def run(top: Reactor, mode: Mode /* Fast | RealTime */): F[Unit]
  def physical[A](a: PhysicalAction[A]): A => F[Unit]   // tags with current physical time
```

- Pros: matches the repo's FP rule. Reactions are trivially testable and replayable.
  Determinism of the scheduler can be tested by property tests: same trace for many
  `TestControl` seeds (see [TestControl](../scala/cats-effect-testcontrol.md)). State the observer:
  compare tagged port values (determinacy) and (tag, reaction) traces; seeds test the runtime, not
  the semantics ([Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)). Physical time
  through `Temporal[F]` gives virtual time in tests. Fits
  [deterministic simulation testing](../concurrency/deterministic-simulation-testing.md).
- Cons: allocation per reaction (tuples, Options, new state); possibly slower than mutable
  reactor-cpp style (needs a benchmark, see [LF performance](../scheduling/lf-performance.md)).
  Actions scheduled from a reaction need one more output channel (for example a list of
  `(action, value, delay)`). cats-effect is a large dependency; its work-stealing pool is not
  real-time.
- Gotchas found: (1) a custom `apply` in a case-class companion with the same erased signature
  as the synthetic one fails ("Conflicting definitions"); name it `of`. (2) With inferred type
  arguments, `ins.head match { case Some(x) => x * 2 }` types `x` as `Any`, while
  `ins.head.map(_ * 2)` works; give explicit type arguments or use member calls.

## Option D: LF Code-Generator Target for Scala

Add `target Scala` to `lfc`. The generator (Kotlin, like `RustGenerator.kt`) emits Scala code
on top of runtime A or C.

```
target Scala { workers: 4 }
reactor Doubler {
  input in: Int
  output out: Int
  reaction(in) -> out {= out.set(in.get * 2) =}
}
```

- Pros: reuse LF syntax, diagrams, validator, VS Code tooling, federations, test suite; programs
  are portable between targets.
- Cons: needs a stable runtime first; must track the LF compiler's evolution; generated code +
  target code blocks are harder to type-check than native Scala; upstream acceptance unknown.
- Verdict (conjecture): later, after A/C stabilize. The LF test suite (`test/<Target>/src`; exists for C, Cpp, Python, Rust, TypeScript, Polyglot, checked 2026-12-02) would
  then be a strong conformance check.

## Comparison

| Criterion | A | B | C | D |
|-----------|---|---|---|---|
| Effort to first demo | Low | Medium-High | Medium | High |
| Compile-time safety | Typed handles | Highest | Typed values | LF validator |
| Purity (repo rule) | No | No | Yes | Depends on runtime |
| Dynamic topology | Yes | Partial | Yes | As LF allows |
| Testability of determinism | Good | Good | Best | Via LF tests |
| Dependencies | None | `-experimental` module | cats-effect (boundary) | LF compiler fork |

## Recommendation (conjecture)

1. Core module, no dependencies: tags, time, ports, reactions with typed handles, assembly,
   APG with cycle check and levels, single-threaded reference scheduler, fast mode (no
   physical-time waits). Pure reaction form (C) as the primary API; a mutable-state form (A) as
   an escape hatch only if benchmarks demand it.
2. Effect module: cats-effect runtime for real-time mode, physical actions, timers, worker
   fibers per level; test with `TestControl` seeds.
3. Checker module (`-experimental`): capture-checked handles (B1).
4. Later: parallel scheduler tuning, federation, LF target (D).

## Open Questions for the Project Owner

1. Is purity a hard requirement for reaction bodies, or is mutable reactor state acceptable
   (like all other LF targets)?
2. Is cats-effect acceptable as a dependency (core or only a separate module)? Or ZIO, or none?
3. Platforms: JVM only, or also Scala.js / Scala Native (cats-effect supports all three)?
4. Is real-time (deadlines, low jitter) a goal on the JVM, given GC pauses? Or is the focus
   determinism and simulation?
5. Is LF syntax compatibility (option D) a goal, or is a Scala-native DSL enough?
6. May the project use experimental features (`-experimental`), and only in an isolated module?
7. Are federated (distributed) execution and mutations in scope?
8. What performance target: compare against Akka/Pekko on Savina, or against reactor-cpp?

## Owner Answers (2026-12-02)

Answers given in the implementation interview. The result is in
[Runtime Implementation](runtime-implementation.md) and [LF Tools](lf-tools.md).

- Reactions: **both** forms; the pure form (C) is primary, the imperative form (A) is allowed.
- Dependencies: **cats-effect + fs2** in the core, **cats-parse** for the LF parser.
- LF scope: the **full LF grammar** (parse and format), and an LF→Scala generator.
- Scala→LF input: the **assembled DSL graph**, with reaction bodies captured by a macro.
- Non-Scala targets: the LF→Scala generator **rejects** them.
- Runtime extras: parallel level scheduler, real-time mode with physical actions,
  banks/multiports, modes.
- Tools: LF formatter, diagram export, validator, CLI.
- Build: switch to **Mill** now (see [Build Tool Decision](build-tool-decision.md)).
- Not answered yet: Scala.js/Native, federation, mutations, capture checking (B), performance
  target.

## See Also

- [Reactor model](../reactors/reactor-model.md)
- [Lingua Franca](../reactors/lingua-franca.md)
- [LF advanced features](../reactors/lf-advanced-features.md)
- [Reactor runtimes](../scheduling/reactor-runtimes.md)
- [reactor-cpp runtime](../scheduling/reactor-cpp-runtime.md)
- [reactor-ts runtime](../scheduling/reactor-ts-runtime.md)
- [Precedence graph](../reactors/precedence-graph.md)
- [Actions and timers](../reactors/actions-and-timers.md)
- [LF schedulers](../scheduling/lf-schedulers.md)
- [Scala 3 features for a reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
- [JVM reactor landscape](../scala/jvm-reactor-landscape.md)
- [Safe Scala for scala-reactors](safe-scala-for-reactors.md)
- [Reactors.IO (Prokopec)](../concurrency/reactors-io-prokopec.md)
- [Research plan](research-plan.md)
- [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)
- [Embedded Reactor APIs](../scheduling/embedded-reactor-apis.md)
- [Cats Effect TestControl](../scala/cats-effect-testcontrol.md)
- [Build Tool Decision](build-tool-decision.md)
