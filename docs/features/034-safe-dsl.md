# Safe DSL

The reactor DSL, `reactors.cap`, rejects misuse at **compile time**: a write to an undeclared
effect, a read of an undeclared port, the state of another reactor, a context kept after its
reaction, random numbers and clocks in a body, and physical time in a logical reaction. Each
element (port, action, timer, state, mode, watchdog) is a **capability**. A reaction body is a
context function, and its capture set is what its builder declares: capture checking rejects every
other element. Every Scala file generated from LF is compiled in **safe mode** (`import
language.experimental.safe`), which also rejects `var`s, mutable objects, I/O and casts. At run
time every reaction context closes when its reaction ends. The engine checks only what the
compiler cannot see: dynamic reactions, built from data.

| Artefact | Path |
|---|---|
| Spec | [`specs/034-safe-dsl.allium`](../../specs/034-safe-dsl.allium) |
| Scenarios | [`features/034-safe-dsl/`](../../features/034-safe-dsl/) |
| Code | `modules/core/src/reactors/cap/` (`Contexts.scala`: `Context`, `Ctx`, `ClockCtx`, `PhysicalCtx`, `Mut`, `Uses`; `Builders.scala`: `ReactionBuilder`, `MutationBuilder`, `WatchdogBuilder`, `DynamicBuilder`; `Elements.scala`; `Reactor.scala`; `Dsl.scala`: top-level functions, safe mode), `modules/core/src/reactors/BodyCheck.scala`, `Assembly.scala`, `Context.scala` (`LiveContext`), `Engine.scala` (`runBody`); `modules/lf/src/reactors/tools/ScalaGenerator.scala`; tests `modules/core/test/src/reactors/CompileChecksSuite.scala`, `CapDslCompileSuite.scala` |
| Wiki | [Capability DSL](../../wiki/scala/capability-dsl.md), [Safe Scala for scala-reactors](../../wiki/project/safe-scala-for-reactors.md), [Safe Mode and Capture Checking](../../wiki/scala/safe-mode-and-capture-checking.md) |

## Example

```scala
import language.experimental.captureChecking
import language.experimental.safe
import reactors.cap.*

class Doubler extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  val count: State.Of[Int, this.type]^ = state(0)
  reaction(in).effects(out).writes(count) {
    count.update(_ + 1)
    out.set(in.get * 2)
  }
```

A static reaction needs a capture-checked source (`import language.experimental.captureChecking`).
Safe mode adds the checks of the safe subset. The program around the reactors (runtime, I/O,
physical-action feeders) stays in normal Scala. A source without capture checking can declare
reactors, and its reactions are dynamic (`dynamicReaction()`): the engine checks them at run time.

## What is checked, and by what

```mermaid
flowchart LR
  src[Reactor source] --> cc[Capture checking]
  src --> types[Typed contexts]
  src --> det[BodyCheck macro]
  src --> asm[Assembly]
  src --> safe[Safe mode: generated LF code]
  cc --> e1[use only declared elements: reads, writes, state]
  cc --> e5[context cannot leave the reaction]
  types --> e2[physical time only with ClockCtx / PhysicalCtx]
  types --> e9[watchdog handler: ClockCtx, action effects only]
  types --> e11[structural change only with Mut]
  det --> e3[no Random, clocks, System, Thread, executors in a body]
  det --> e10[context is never a value; own state only]
  asm --> e12[connection direction and level]
  safe --> e6[no var, no mutable object, no I/O, no casts]
  run[Run time] --> e7[context closes after its reaction]
  run --> e8[dynamic reactions: engine checks]
```

| Misuse | Before | Now |
|---|---|---|
| write an undeclared port, schedule an undeclared action, start an undeclared watchdog, undeclared mode switch | `ReactorError` at run time | compile error: `Reference ... is not included in the allowed capture set` |
| a mutation writes an undeclared port, schedules an undeclared action | `ReactorError` at run time | compile error: `is not included in the allowed capture set` (`UndeclaredMutationEffectRejected`) |
| a reaction (not a mutation) creates, deletes or connects a reactor | not possible (the mutation API is separate) | compile error: `this needs a mutation context` (`StructuralChangeOutsideMutationRejected`) |
| read an undeclared port or action | `ReactorError` at run time | compile error: `is not included in the allowed capture set` |
| use the state of another reactor | `ReactorError` at run time | compile error: `is not included in the allowed capture set`; in a dynamic reaction `state of another reactor` (`BodyCheck`) |
| `scala.util.Random`, `java.time.*.now`, `System`, `Thread.sleep` in a body | allowed | compile error: `nondeterministic reaction body` (`BodyCheck`) |
| physical time or `sleep` in a logical reaction | allowed | compile error: `physical time needs `withPhysicalTime`` |
| physical time minus a raw logical time (`physicalNow - tag.time`) | a `Long`, silently | compile error: `PhysicalTime` is opaque |
| keep the context (in a state, a field, a closure) | lost writes, no error | compile error (`LeakRejected`: `cannot flow into capture set`); run time: `ReactorError` |
| keep or pass the context as a value (`kept = Some(summon[Ctx])`) | run-time `ReactorError` without capture checking | compile error in every source: `reaction context used as a value` (`ContextAsValueRejected`) |
| give a closure over the context to another thread (`Executor.execute`, `Future`) | passed capture checking and safe mode; run-time `ReactorError` | compile error: `runs code on another thread` (`ThreadHandOffRejected`) |
| a watchdog handler writes a port, switches a mode, starts a watchdog | run-time `ReactorError` "watchdog w handler cannot ..." (or assembly error for the effect) | compile error: `Required: reactors.cap.Action` for the effect, a capture-set error without it (`WatchdogHandlerEffectNotActionRejected`) |
| a watchdog handler calls `updateDeadline` / `checkDeadline` | run-time `ReactorError` / always `false` | compile error: `a watchdog handler has none` (`WatchdogHandlerDeadlineRejected`) |
| a body uses a `var` or a mutable object of its reactor | allowed; not reset on restart | compile error: `is not included in the allowed capture set` (`HiddenStateRejected`) |
| I/O, threads, casts, reflection in a body | allowed | compile error in safe mode |
| throw a checked exception (`Exception`, not `RuntimeException`) that the builder does not declare (saferExceptions) | a fault, or the run fails | compile error: `The capability to throw exception` (`UndeclaredThrowRejected`); declare it with `.throws[X]` |
| `import scala.unsafeExceptions.canThrowAny` in a body | (no exception check) | compile error: `unchecked exceptions in a reaction body` (`BodyCheck`, `ExceptionCheckBypassRejected`) |
| change a received array (separation checking) | allowed: other readers see the change | compile error: `Cannot call update method` (`in.take` gives a copy) |
| change an array after it was sent with `give` | allowed | compile error: `Separation failure` |
| connect an `Int` output to a `String` input | cast error in the reader | compile error: `Required: reactors.cap.Ports[...]` |
| a link of a type without a `Codec` | compile error (already) | compile error; case classes, enums and sealed traits get one with `derives Codec` (016) |
| reversed connection, one that skips a level, `connect` between federates | compile error (old DSL, by types) | assembly error: `cannot be a source here`, `use `link`` (`ConnectionLevelRejected`) |

## Effects: elements are capabilities

Every element is a capability (`caps.SharedCapability`): a port, an action, a timer, a state, a
mode, a watchdog. A reaction body is a context function, `Ctx ?->{C} Unit`, and its capture set
`C` is what the builder declares:

- the triggers and `sources(...)` enter read-only (`in.rd`): the body may read them;
- `effects(out, a, w, m.reset)` enter whole: the body may write the port, schedule the action,
  start the watchdog, switch the mode;
- `reads(s)` and `writes(s)` declare a state of the reactor (read-only, or read and write).

Every other element is not in the capture set, so its use is a capture-checking error
(`Reference ... is not included in the allowed capture set`). Capture checking also follows the
methods that a body calls: a helper that takes an element as an argument passes it in the capture
set.

A multiport or a bank view (`b.inputs[R](_.in)`) is one capability for all its channels. A port of
another bank is not in the view, so its write does not compile. Which channel is written is checked
at run time (an index).

A **dynamic reaction** (`dynamicReaction().trigger(x).effects(es)`) takes a computed list of
elements. It is for programs built from data (LF elaborated at run time). Its body is not
capture-checked; the engine checks its reads and writes at run time (spec 002,
`DynamicEffectsCheckedAtRunTime`). The engine skips these checks for static reactions: the
compiler proved them.

### Mutations

A mutation body is direct style, like a reaction body. It gets a `Ctx` and a `Mut`:

- `mutation(t).changes(child).effects(..).writes(..)` declares its capture set, as a reaction. A
  write to an undeclared element is a capture-checking error (`UndeclaredMutationEffectRejected`);
- `Mut.create`, `delete`, `deleteChild`, `connect`, `disconnect` and `supervise` need a `Mut`. A
  reaction gets no `Mut`, so a reaction that changes the structure does not compile
  (`StructuralChangeOutsideMutationRejected`: `this needs a mutation context`);
- `Mut.delete` and `deleteChild` take the reactor as a `consume` parameter: the body cannot use
  it after the delete;
- each change call adds a `Change` to a buffer. The engine applies it after the level, so the
  semantics are the same as with a value. A mutation also has `uses[...]` and `throws[X]`.

An earlier design made a mutation a value, `Mutation[A, N]` composed with `for`, with its effects
in a phantom type. The capability gives the same checks without `for` and without the phantom
type. It is also closer to upstream: a reactor-ts mutation calls `connect` and `delete` on its
sandbox, in direct style.

```mermaid
sequenceDiagram
  participant B as Builder
  participant C as Compiler
  participant E as Engine
  B->>C: reaction(in).effects(out) { body }
  C->>C: body: Ctx ?->{in.rd, out} Unit; BodyCheck on the tree
  C->>E: Reaction (static: no run-time access checks)
  E->>E: run: LiveContext
  E->>E: close() after the body
  Note over E: a kept context throws<br/>"reaction context used after its reaction"
```

## Clocks

`reaction(...)` gives a `Ctx` (`Context[Logical]`): logical time only (`tag`, `elapsed`). The
context is a `PhysicalCtx` (`Context[Physical]`), with `physicalTime`, `physicalNow`, `sleep`,
`checkDeadline` and `updateDeadline`, in:

- `physicalReaction(a, ...)`, whose first trigger is a physical action;
- `reaction(...).withPhysicalTime`; LF: the `@physical` attribute on a reaction;
- deadline and tardy handlers (they react to physical time by nature).

A watchdog handler gets a `ClockCtx` (`Context[Clock]`): `physicalTime`, `physicalNow` and
`sleep`, but no deadline operations (a handler has no deadline). Its effects are typed `Action[?]`.
The clock markers are ordered `Physical <: Clock <: Logical`, and `Context` is covariant, so a
physical context is also a clock context and a logical one.

A helper states the kind it needs in its `using` clause. A body of a weaker kind cannot call it
(`ContextKindRejected`); the missing given names the kind:

```scala
def lag(using c: ClockCtx): Long = c.physicalTime.toNanos   // watchdog handlers and stronger
def late(using c: PhysicalCtx): Long = c.physicalTime.toNanos // physical bodies only

class K extends Reactor:
  val t: Timer^ = timer()
  val out: Output[Long]^ = output[Long]
  val n: State.Of[Long, this.type]^ = state(0L)
  reaction(t).effects(out).withPhysicalTime(out.set(lag + late)) // Physical: both compile
  val w: Watchdog^ = watchdog(3.ms).writes(n)(n.set(lag))         // Clock: `late` would not
```

`reaction(t).effects(out)(out.set(late))` fails with "this needs a reaction context: call it inside
a reaction body that gives Context[reactors.cap.Physical] (...)".

```mermaid
classDiagram
  Ctx <|-- ClockCtx
  ClockCtx <|-- PhysicalCtx
  class Ctx {
    tag
    elapsed
  }
  class ClockCtx {
    physicalTime
    physicalNow
    sleep(d)
  }
  class PhysicalCtx {
    checkDeadline(b)
    updateDeadline(d)
  }
  class Mut {
    create
    delete
    connect
  }
  note for ClockCtx "watchdog handler"
  note for PhysicalCtx "physical reactions, deadline and tardy handlers"
  note for Mut "a separate parameter of a mutation body"
```

What a watchdog handler may do follows reactor-c's `CWatchdogGenerator`: the handler gets `self`
(the state of its reactor), its action effects and the watchdog itself; it reads no input and
writes no output. So a handler here reads and writes the state it declares, schedules the actions
it declares, reads physical time and may `requestStop()`. A port, a mode transition or a watchdog
as a handler effect does not compile (`Required: reactors.cap.Action`); without the effect, the
port, the mode or the watchdog is not in the handler's capture set. The engine's `HandlerCtx` still
throws for these operations, for code that the types do not see (dynamic reactions, LF programs
elaborated at run time).

Physical time has its own opaque type, `PhysicalTime` (ns since the epoch), so it cannot be mixed
with logical time by accident (`PhysicalTimeIsNotLogicalTime`):

| Expression | Type |
|---|---|
| `physicalNow`, `physicalTime` | `PhysicalTime` |
| `physicalNow - start` (two readings) | `Duration` |
| `physicalNow - tag` (lag behind the logical time of the tag) | `Duration` |
| `physicalElapsed` (LF `lf_time_physical_elapsed()`) | `Duration` |
| `physicalNow - tag.time`, `physicalNow + 5L` | compile error |
| `physicalNow.toNanos` | `Long` (explicit escape) |

`reactors.cap` gives `Duration` and `PhysicalTime` as type aliases, not by `export`: an exported
opaque companion forwards its extension methods with the underlying type, so `physicalNow - 5L`
compiled (compiler finding P3-F16).

`physicalSource(a)(start)` starts a physical source: the library runs `start` with a
`PhysicalHandle` on a daemon thread, outside every reaction, so a body never starts a thread.

## Declared reads and foreign state

Reads are capabilities too: a trigger or a source is in the body's capture set read-only, an
effect whole. A read of any other port or action is a capture-checking error. A watchdog handler
reads no port (its capture set has no port). `reads(s)` and `writes(s)` take only a state of the
declaring reactor (`State[?] { type Owner = O }`), so `child.count` cannot be declared, and an
undeclared state is not in the capture set.

A dynamic reaction is not capture-checked. There `BodyCheck` rejects `child.count` ("state of
another reactor"). A helper method can hide such a use; the engine rejects it at run time (spec
002). The old macro-based read check (`undeclared read`) is gone: capture checking sees more (also
the helpers that a body calls).

## Capture checking and safe mode

`reactors.cap` is capture-checked: the contexts and the elements are capabilities
(`caps.SharedCapability`), and the builders take bodies as context functions whose capture set is
what the builder declares (`Ctx ?->{C} Unit`). So a reactor in a capture-checked source cannot keep
its context in a state, a field, a closure, a global `var`, a `caps.Mutable` object or the payload
of an action (`LeakRejected`: `cannot flow into capture set`).

### The context cannot leave its reaction

Three compile-time layers and one run-time layer:

```mermaid
flowchart TB
  k[a body keeps its context] --> v{named as a value?}
  v -- "yes: kept = Some(summon[Ctx])" --> e1[BodyCheck: reaction context used as a value<br/>every source]
  v -- "no: a closure, a helper" --> t{handed to a thread API?}
  t -- "Executor, Future, ..." --> e2[BodyCheck: runs code on another thread<br/>every source]
  t -- no --> c{capture-checked source?}
  c -- yes --> e3[capture checking: cannot flow]
  c -- no --> r[run time: reaction context used after its reaction]
```

- **Context as a value** (`ContextAsValueRejected`): in a body the context may only be a `using`
  argument, the receiver of a member (`summon[Ctx].tag`) or of an extension method
  (`summon[PhysicalCtx].physicalNow`). This needs no capture checking.
- **Thread hand-off** (`ThreadHandOffRejected`): Java and `scala.concurrent` signatures are not
  capture-checked, so `ex.execute(() => out.set(1))` passes capture checking, and also safe mode,
  which checks static references only (`ex` is a constructor parameter). `BodyCheck` rejects the
  members of `Executor`, `ExecutorService`, `Executors`, `ForkJoinPool`, `CompletableFuture`,
  `java.util.Timer`, `Future`, `Promise` and `ExecutionContext`, also an override in a subclass.
- **Capture checking** (`LeakRejected`) catches every other path in a capture-checked source,
  including closures and helper methods.
- **Run time** (`ContextClosedAfterReaction`), defence in depth: `LiveContext` closes after the
  body. What still reaches it: a closure over the context in a dynamic reaction of a source without
  capture checking, a
  helper method that stores its `using` context (the macro sees only the body), and callbacks of
  other libraries that are not capture-checked.

An exclusive capability (`caps.ExclusiveCapability`) or a classifier instead of
`SharedCapability` does not help: a parameter of an unchecked library is `^{any}` and accepts
every capability (raw E53).

For safe mode, the DSL's classes and objects are `@caps.assumeSafe` (also the companions of case
classes and enums: safe code calls their synthetic `apply` and cases). A top-level function
cannot take the annotation, so the top-level functions (`tag`, `sleep`, `10.ms`, ...) are in
`cap/Dsl.scala`, which is compiled in safe mode. The runtime launchers `LfMain` are `@assumeSafe`: they
do I/O, but outside every reaction.

Every generated LF file has `import language.experimental.safe` (`GeneratedCodeIsSafe`). Each
generated port, action, state and supervisor field has an explicit type: safe mode cannot infer a
field type that contains `Vector` ("needs an explicit type ... captures a root capability"). LF
code throws `ReactorError` instead of `AssertionError`, which safe mode does not allow.

## Messages: immutable by default

With `import language.experimental.separationChecking` (every generated LF file has it), the value
that `in.get` returns is read-only. Two ways give a mutable message (`cap/Elements.scala`,
`Copy.scala`):

| Need | API | Check |
|---|---|---|
| change a received value | `in.take`: a fresh copy, made by the given `Copy[T]` (LF `mutable input`) | `ReceivedMessageIsReadOnly`, `TakeGivesPrivateCopy` |
| send a mutable value without a copy | `out.give(v)`: `v` is a `consume` parameter | `UseAfterGiveRejected` |

```mermaid
flowchart LR
  S[Sender: val a = Array 1 2] -- "out.give(a): a is consumed" --> M[(message)]
  M -- "in.get: read-only" --> O[Observer]
  M -- "in.take: Copy.array" --> C[Changer: own copy]
  C -. "a(0) = 9 not seen" .-> O
```

`Copy` has givens for primitives, `String`, `Duration`, `Option`, `Vector`, `List` and `Array`
(deep: the elements are copied too). For an immutable class, `given Copy[Point] = Copy.immutable`.
A `take` is a read: the port must be declared (`UndeclaredReadRejected`).

Limits (Scala 3.10.1):

- a port of a mutable type needs an explicit field type (`val in: Input[Array[Int]]^ = ...`): the
  inferred type has a capture set (`Array[Int]^{any.rd}`);
- in safe mode a body cannot read an element of a received array (`in.get(0)`): the read capability
  of the message makes the body impure. `in.take(0)` reads a copy;
- `out.set(a)` of a local mutable array still compiles; only `give` is checked. Readers run after
  the writer, so this matters only across enclaves.

## Exceptions: declared, then supervised

With `import language.experimental.saferExceptions` (every generated LF file has it), a body may
throw a checked exception only if its builder declares it:

```scala
import language.experimental.saferExceptions
import java.io.IOException

def read()(using CanThrow[IOException]): Int = 42 // may throw IOException

class Fetcher extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 10.ms)
  val out: Output[Int]^ = output[Int]
  reaction(t).effects(out).throws[IOException] { // the body gets CanThrow[IOException]
    out.set(read())
  }
```

- `.throws[X]` gives the body `CanThrow[X]`; repeat it for more types (`.throws[A].throws[B]`).
  A mutation has the same method.
- An undeclared checked throw does not compile (`UndeclaredThrowRejected`). A `try`/`catch` in the
  body that catches the exception also gives the capability.
- Unchecked exceptions (`RuntimeException`, `ReactorError`, `1 / 0`) are not tracked. Scala safe
  mode does not track them either; it relies on run-time containment. Here the engine contains
  them: a throw is a fault (013).
- `BodyCheck` rejects `scala.unsafeExceptions` in a body, which would give every `CanThrow`
  (`ExceptionCheckBypassRejected`).
- A declared exception needs a handler: the engine rejects a program in which a reaction with
  `throws` has no supervisor and is not in a federate (013 `ThrowingReactionNeedsSupervisor`).

```mermaid
flowchart LR
  b[body throws X] --> d{declared .throws X?}
  d -- no --> ce[compile error]
  d -- yes --> s{supervisor or federate?}
  s -- no --> ae[rejected at assembly]
  s -- yes --> f[Crashed fault, one microstep later]
```

The LF syntax has no way to declare an exception (owner decision): an LF body cannot throw a
checked exception unless it catches it.

## Connections

`connect(from, to)` takes typed ends: `from: Ports[? <: T]`, `to: Ports[T]`. A port, a multiport
and a bank view are `Ports`. So the value types must match (a subtype flows to its supertype), and
a mismatch does not compile (`ConnectionTypeMismatchRejected`: `Required: reactors.cap.Ports`).

The direction and the level are checked when the program is assembled, as LF's validator does
(003 `ConnectionAccepted`):

```mermaid
flowchart LR
  c["connect[T](from, to)"] --> t{value types match?}
  t -- no --> ce[compile error: Required: reactors.cap.Ports]
  t -- yes --> a["Assembly.of(program)"]
  a --> l{"source: own input or child output;<br/>destination: own output or child input"}
  l -- no --> ae["assembly error: cannot be a source here"]
  l -- "yes, but between federates" --> fe["assembly error: use link"]
  l -- yes --> ok[Connection]
```

- `T` comes from the destination; the source may carry a subtype.
- A reversed connection and one that skips a level fail at assembly (`ConnectionLevelRejected`).
  The program does not run.
- Federates connect only by `link(a.out(_.f), b.in(_.g))`; a plain `connect` between them fails at
  assembly (`FederateConnectionRejected`: "use `link`").

## A program is frozen

`Program.of(main)` takes the main reactor as a `consume` parameter. With separation checking
(`import language.experimental.separationChecking`), no code can use the reactor afterwards
(`ProgramFrozenByOf`):

```scala
def build(): Program =
  val main = Doubler()
  val p = Program.of(main)
  // Program.of(main) or main.out here: "Illegal access to (main : Doubler^), which was passed
  // as a consume parameter to method of"
  p
```

So a second program cannot share the reactor, and no code can add a connection after the
assembly. Structural change after the start goes only through mutations (012).

The old DSL checked the level by types (`Source[R, T]`, `Target[R, T]` with `Owner`, `Up` and
`Enclosing` type members). It needed an inferred child type (an explicit type dropped
`Enclosing`). Phase 3 of the capability redesign removed it: in the capability DSL an element type
has a capture set, and the type members did not survive it. The assembly check has the same
result, one step later (before the first tag).

## Deviations from upstream

1. **Undeclared access is a compile error, by capture checking.** Upstream code generators
   declare local variables only for the triggers, sources and effects of a reaction, so a direct
   use of another port is usually a target-compiler error, but access through `self` or a helper is
   not checked. Here the DSL is an embedded library: each element is a capability, and a body may
   use only what its builder declares. The engine checks only dynamic reactions at run time
   (spec 002).
2. **Physical time is opt-in.** Upstream lets every reaction call `lf_time_physical()` and
   `lf_sleep()`. Here only physical reactions, `@physical` reactions and handlers can: a reaction
   that reads the physical clock is nondeterministic, and the type makes that visible. LF examples
   that busy-wait or sleep carry `@physical`.
3. **No randomness or clock in a body, with no escape hatch.** Upstream allows `rand()` and
   `time()`. They break the determinism that is the point of the model; a program that needs them
   feeds them in through a physical action.
4. **Safe mode for target code.** Upstream target code is plain C, C++, Rust or TypeScript. Safe
   mode rejects target code with `var`s, casts or I/O; LF examples use `State` and `ReactorError`.
5. **Checked exceptions.** LF has no exceptions in its model (a C reaction cannot throw; an
   exception in a C++ or TypeScript reaction ends the program). Here a body declares the checked
   exceptions it may throw, and a declared throw needs a supervisor (013).
6. **Subtypes on connections.** A connection may carry a subtype of the destination's type.
   Upstream compares type names (the TypeScript target uses assignability); readers only read, so
   Scala's subtyping is sound here. The direction and the level are an assembly check, as in LF's
   validator.
7. **Watchdog handlers: actions only, no modes.** reactor-c's `CWatchdogGenerator` also accepts a
   mode as a handler effect (`lf_set_mode` from the handler thread). Here handler effects are typed
   `Action[?]`: a mode switch from a handler thread would need its own end-of-tag rule, which this
   runtime does not have. A handler that must switch a mode schedules an action, and a reaction to
   it switches the mode.

The run-time close of the context is stricter than reactor-c, where a pointer to `self` kept after
a reaction is undefined behaviour.
