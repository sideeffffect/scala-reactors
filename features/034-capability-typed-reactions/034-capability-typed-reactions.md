# Capability-Typed Reactions

The compiler checks what a reaction body may use. Ports, actions, timers, watchdogs and mode
transitions are **capabilities**. The builder `Reaction[S].on(..).uses(..).effects(..)` makes the
declared elements the **capture set** of the body, so a body that uses anything else does not
compile. Reactor code is compiled in **safe mode**, which rejects unsafe operations. Where the
compiler cannot see a path, the engine checks the write at run time.

| Artefact | Path |
|---|---|
| Spec | [`features/034-capability-typed-reactions/034-capability-typed-reactions.allium`](034-capability-typed-reactions.allium) |
| Scenarios | [`features/034-capability-typed-reactions/capability-typed-reactions.feature`](capability-typed-reactions.feature) |
| Code | `modules/core/src/reactors/Builder.scala` (`ReactionBuilder`); `Model.scala` (`Effects`, elements as `caps.SharedCapability`, `Untracked`); `Engine.scala` (run-time effect check in `Ctx`); `Instance.scala` (`tree`: "used at more than one place") |
| ADR | [0005 Check reactions with capture checking](../../docs/adr/0005-check-reactions-with-capture-checking.md) |
| Wiki | [Functional DSL with a Capability Layer](../../wiki/project/functional-capability-layer.md) (owner decisions E2, E3, E5, E7; section "Cleanup and E2 status"), [Safe Mode and Capture Checking](../../wiki/scala/safe-mode-and-capture-checking.md), [Compiler issues](../../wiki/scala/capture-checking-compiler-issues.md) |
| Steps | `modules/features/test/src/reactors/features/steps/CapabilitySteps.scala`, `CapabilityReactors.scala` |

## A reaction and its capture set

```scala
import language.experimental.captureChecking
import language.experimental.safe          // reactor code (E3)
import reactors.*

object Helpers:
  // A helper takes the element as a capability parameter: the caller is charged for it.
  def send(out: Output[Int]^, v: Int): Effects^{out} = out := v

final class X extends Stateless:
  val in: Input[Int] = Input[Int]          // public element fields need an explicit type
  val out: Output[Int] = Output[Int]
  val log: Output[Int] = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out, log)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out, log) { (s, v) =>
      (s, Helpers.send(out, v.get(in)) ++ (log := 1))   // Effects^{out, log}
    }
  )
```

Each step of the builder returns a new builder whose capture-set type parameter grows by exactly
its arguments. The body has the type `(S, View) ->{in, out, log} (S, Effects^{out, log})`.

```mermaid
flowchart LR
  b0["Reaction[S]"] -->|".on(in)"| b1["C = {in}"]
  b1 -->|".effects(out, log)"| b2["C = {in, out, log}<br/>E = {out, log}"]
  b2 -->|"body"| t["(S, View) ->{C} (S, Effects^{E})"]
  t --> ok{"body uses only C,<br/>result within E?"}
  ok -- yes --> c["compiles"]
  ok -- no --> e["compile error:<br/>is not included in the allowed capture set"]
```

## What does not compile

| Body | Error (fragment) | Why |
|---|---|---|
| captures a local `var` | `->{n}` | a mutable variable is not a declaration |
| calls a method of its reactor | `->{X.this.out, X.this}` | the call captures `this` (register S6-7); helpers go to the companion |
| gives an undeclared port to a helper | `Effects^{X.this.out}` | the helper's result is charged to the caller |
| joins an undeclared effect with `++` | `X.this.out2` | `a ++ b` has the union of both capture sets |
| writes `c.reactor.p` of an undeclared child | `Effects^{X.this.c}` | a child is a capability; so is a bank (`b(i).p`) |
| returns `Mutation.effects(out := 1)` | `Mutation[Unit]^{X.this.out}` | a mutation carries the capture set of its effects |
| deletes a static child without `.deletes(c)` | `X.this.c` | the child is not declared |
| sends its view to a port | ``capability `v` cannot flow into`` | the view is valid only in the body |
| calls `println` in safe mode | `method println` | not safe code (`@rejectSafe`) |
| calls `asInstanceOf` in safe mode | `Cannot use asInstanceOf in safe mode` | an unchecked cast |

**Declare a child's port** with its path: `.effects(c.reactor.in)`. **Declare a bank's port** with
`.on(b)(_.p)`, `.uses(b)(_.p)` or `.effects(b)(_.p)`; the body may then use `b(i).p`.

**The state is data.** `Rec.of` rejects a field that can hold a capability. Write the pure type:

| Rejected | Write |
|---|---|
| `Option[Worker]` (a reactor) | `Option[Worker^{}]` |
| `() => Int` | `() -> Int` |
| `Option[View]` | a value from the view, for example `Option[Tag]` |

Feature 002 has the undeclared read and write, 010 the undeclared mode transition, 012 the
undeclared connection in a mutation, 013 the undeclared checked exception, 014 the undeclared
watchdog start and stop, 035 the footprint.

## Whole programs in safe mode

You can write a whole program in safe mode, `main` included:

```scala
import language.experimental.safe
import reactors.*

final class Hello extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(Reaction[S].on(startup).effects(out)((s, v) => (s, out := 1)))

@main def hello(): Unit =
  reactors.typelevel.LfMain.run(Hello(), RunConfig(fast = true), Array.empty[String])
```

`RunConfig`, `BodyTime`, `Assembly.of`, `Runtime` and `LfMain` are usable from safe code, on both
runtimes. A reaction body may not use a runtime: that does not compile.

Three limits:

- **Other libraries.** Safe mode rejects the functions of a library that does not support it. So
  `IOApp` (cats-effect) and `.block` (zio-blocks) need a small file without safe mode, or use `LfMain`.
- **Printing and threads.** `println` and threads need a file without safe mode.
- **The compiler.** Safe mode needs the Scala nightly that built the library. The zio runtime also
  needs the flag `-experimental`, because zio-blocks does.

## Static holes and the run-time check

A few ways to reach an element are not tracked by the compiler, and the reactions built from data
have no typed body. For them the engine's run-time check stays (E2):
a write of a port that is not among the reaction's effects fails the run. The full list, with
its reasons and the tests, is in the design article, section "Cleanup and E2 status"
([Functional DSL with a Capability Layer](../../wiki/project/functional-capability-layer.md)):

- elements made from data (`Elements.map`, `Elements.tabulate`): they are pure views (S2-9);
- another port of a declared bank: `.effects(b)(_.in)` gives the body all of `b`;
- reactions built from data by the LF `Elaborator` (`Reaction.of`, S7-3);
- a mutation's `.connects(out)` of an own output (S7-2);
- a hidden state field by its name, `s.selectDynamic("b")` (feature 035).

Safe mode also accepts a `LazyList`, which hides what it captures
([scala/scala3#27947](https://github.com/scala/scala3/issues/27947)). The engine closes the view
when the body returns, so a lazy list that reads the view later fails the run. Use `.force`, or a
strict collection.

Two more gaps of safe mode in the standard library would make a run nondeterministic. The macros of
the DSL close them at compile time:

- **Clocks and randomness** ([scala/scala3#27877](https://github.com/scala/scala3/issues/27877)): a
  body that calls `java.time.Instant.now()`, a system `Clock`, `math.random()` or `scala.util.Random`
  without a seed does not compile. Use the view (`v.tag`, `v.physicalNow`) or a physical action.
- **Mutable and lazy values**: a port, an action or a state field of the type `ArrayBuffer`,
  `LazyList`, `Iterator` and so on does not compile. The check looks into type arguments, case
  classes and enum cases.

What these two checks do **not** see: a clock call in a helper that the body calls, a mutable value
behind a type parameter, a trait or a private field, and bodies of generated LF code.

```mermaid
sequenceDiagram
  participant P as parent reaction
  participant K as engine (Ctx)
  participant C as child c
  Note over P: body: views(0).in := 5<br/>(a pure view: compiles)
  P->>K: write c.in
  alt c.in among the effects
    K->>C: c.in present at the tag
  else not declared
    K-->>P: ReactorError: writes main.c.in, which is not among its effects
  end
```

## One reactor object at one place

A reactor object may be a child at one place only. `consume` on `Child`, `Bank` and `Federate`
cannot reject a second use at compile time: a `Reactor` is a `SharedCapability`, and separation
checking tracks only exclusive capabilities (register S3-2, owner decision E7). So elaboration
rejects it: "reactor ... is used at more than one place".

## The kernel

The scheduler kernel is capture- and separation-checked (`caps.Mutable`, `update def`, owner
decision E5; [Engine Separation Checking](../../wiki/scala/engine-separation-checking.md)). This
is a property of the implementation's types. A program cannot observe it, so it has no rule.

## Rules

- **BodyCapturesOnlyDeclaredElements**: a body may refer to its declared elements; a captured
  `var`, a call of a reactor method and an undeclared element (also through a helper) do not
  compile.
- **EffectsWithinDeclaredEffects**: the result's capture set (`p := v`, `a ++ b`) must be within
  the declared effects; all of them commit at the tag.
- **ViewStaysInBody**: a body may return values that it read from its view, not the view or a
  closure over it.
- **ClosedViewFailsAtRunTime**: a read of the view after its body (through a `LazyList`) fails the
  run.
- **MessagesAreImmutable**: a port or an action of a mutable or lazy type does not compile.
- **StateIsPure**: a state field that can hold a capability, or that is mutable or lazy, does not
  compile.
- **BodyReadsNoClockOrRandomness**: a direct call of a clock or of an unseeded random source in a
  body does not compile.
- **ReactorCodeIsSafe**: an unsafe operation in safe mode does not compile; outside safe mode it
  does.
- **SafeCodeRunsPrograms**: safe code may configure, assemble and run programs; a reaction body may
  not use a runtime.
- **UndeclaredWriteFailsAtRunTime**: a write through an untracked path compiles; the engine
  rejects it at run time when the port is not an effect.
- **ReactorAtOnePlace**: one reactor object at two places is an elaboration error.

## Deviations from upstream

- **The mechanism differs, the rule is LF's.** LF checks that a body uses only its declared
  triggers, sources and effects in the target code: lfc generates a struct with only the
  declared ports (reactor-c `self->`, typed contexts in reactor-cpp and reactor-rs), so an
  undeclared port does not compile in C, C++ or Rust. Here Scala 3 capture checking checks the
  same rule on a pure function. Safe mode has no LF counterpart (LF bodies are target code).
- **Port types are restricted.** LF accepts any target type; reactor-c copies the value of a
  `mutable` input on a write. Here a port cannot carry a mutable or lazy type, so no copy is needed.
- **Bodies cannot read a clock or random numbers directly.** LF bodies can. Here such a body does not
  compile, because determinism is the purpose of the model. Bodies of generated LF code can.
- **Some writes are checked at run time**, as listed above; LF has no such holes in its
  generated code, but LF also has no data-built reactions.
- **One reactor object at two places** cannot happen in LF (an instantiation creates the
  instance). In this DSL a reactor is a value, so elaboration checks it.
