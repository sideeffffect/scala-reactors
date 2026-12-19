# Safe DSL

The core reactor DSL rejects misuse at **compile time**: a write to an undeclared effect, a read
of an undeclared port, the state of another reactor, a context kept after its reaction, random
numbers and clocks in a body, and physical time in a logical reaction. Every Scala file generated
from LF is compiled in **safe mode** (`import language.experimental.safe`), which also rejects
`var`s, mutable objects, I/O and casts. At run time every reaction context closes when its
reaction ends, and the engine still checks what the compiler cannot see.

| Artefact | Path |
|---|---|
| Spec | [`specs/034-safe-dsl.allium`](../../specs/034-safe-dsl.allium) |
| Scenarios | [`features/034-safe-dsl/`](../../features/034-safe-dsl/) |
| Code | `modules/core/src/reactors/Context.scala` (`Ctx`, `ClockCtx`, `PhysicalCtx`, `LiveContext`, `Effects`), `Model.scala` (`ReactionBuilder`, `Reaction.Of`, `Reactor.In`/`Out`/`Multi`, `physicalSource`), `Dsl.scala` (top-level functions, safe mode), `BodyCheck.scala`, `Engine.scala` (`runBody`); `modules/lf/src/reactors/tools/ScalaGenerator.scala`; tests `modules/core/test/src/reactors/CompileChecksSuite.scala` |
| Wiki | [Safe Scala for scala-reactors](../../wiki/project/safe-scala-for-reactors.md), [Safe Mode and Capture Checking](../../wiki/scala/safe-mode-and-capture-checking.md) |

## Example

```scala
import language.experimental.safe
import reactors.*

class Doubler extends Reactor:
  val in = input[Int]
  val out = output[Int]
  val count = state(0)
  reaction(in).effects(out) {
    count.update(_ + 1)
    out.set(in.get * 2)
  }
```

The same source compiles without `import language.experimental.safe`: the effect, read, state,
determinism and clock checks work in every source. Safe mode adds the checks of the safe subset.
The program around the reactors (runtime, I/O, physical-action feeders) stays in normal Scala.

## What is checked, and by what

```mermaid
flowchart LR
  src[Reactor source] --> types[Typed contexts]
  src --> det[BodyCheck macro]
  src --> cc[Capture checking]
  src --> safe[Safe mode: generated LF code]
  types --> e1[write, schedule, start, setMode only declared effects]
  types --> e2[physical time only with ClockCtx / PhysicalCtx]
  types --> e9[watchdog handler: ClockCtx, action effects only]
  det --> e3[no Random, clocks, System, Thread, executors in a body]
  det --> e4[read only declared ports and actions; own state only]
  det --> e10[context is never a value]
  cc --> e5[context cannot leave the reaction]
  safe --> e6[no var, no mutable object, no I/O, no casts]
  run[Run time, every reactor] --> e7[context closes after its reaction]
  run --> e8[dynamicEffects and helper methods: engine checks]
```

| Misuse | Before | Now |
|---|---|---|
| write an undeclared port, schedule an undeclared action, start an undeclared watchdog, undeclared mode switch | `ReactorError` at run time | compile error: `No given instance of type reactors.Ctx[...]` |
| a mutation writes an undeclared port, schedules an undeclared action | `ReactorError` at run time | compile error: `No given instance of type reactors.Ctx[...]` (`UndeclaredMutationEffectRejected`) |
| a reaction (not a mutation) creates, deletes or connects a reactor | not possible (the mutation API is separate) | compile error: `No given instance of type reactors.MutCtx[...]` (`StructuralChangeOutsideMutationRejected`) |
| read an undeclared port or action | `ReactorError` at run time | compile error: `undeclared read` (`BodyCheck`) |
| use the state of another reactor | `ReactorError` at run time | compile error: `state of another reactor` (`BodyCheck`) |
| `scala.util.Random`, `java.time.*.now`, `System`, `Thread.sleep` in a body | allowed | compile error: `nondeterministic reaction body` (`BodyCheck`) |
| physical time or `sleep` in a logical reaction | allowed | compile error: needs `ClockCtx` |
| physical time minus a raw logical time (`physicalNow - tag.time`) | a `Long`, silently | compile error: `PhysicalTime` is opaque |
| keep the context (in a state, a field, a closure) | lost writes, no error | compile error with capture checking (`LeakRejected`); run time: `ReactorError` |
| keep or pass the context as a value (`kept = Some(summon[Ctx[Nothing]])`) | run-time `ReactorError` without capture checking | compile error in every source: `reaction context used as a value` (`ContextAsValueRejected`) |
| give a closure over the context to another thread (`Executor.execute`, `Future`) | passed capture checking and safe mode; run-time `ReactorError` | compile error: `runs code on another thread` (`ThreadHandOffRejected`) |
| a watchdog handler writes a port, switches a mode, starts a watchdog | run-time `ReactorError` "watchdog w handler cannot ..." (or assembly error for the effect) | compile error: `Required: reactors.Action` for the effect, `No given instance of type reactors.Ctx[...]` without it (`WatchdogHandlerEffectNotActionRejected`) |
| a watchdog handler calls `updateDeadline` / `checkDeadline` | run-time `ReactorError` / always `false` | compile error: `No given instance of type reactors.PhysicalCtx` (`WatchdogHandlerDeadlineRejected`) |
| `var` or a mutable object in a reactor | allowed; not reset on restart | compile error in safe mode |
| I/O, threads, casts, reflection in a body | allowed | compile error in safe mode |
| throw a checked exception (`Exception`, not `RuntimeException`) that the builder does not declare (saferExceptions) | a fault, or the run fails | compile error: `The capability to throw exception` (`UndeclaredThrowRejected`); declare it with `.throws[X]` |
| `import scala.unsafeExceptions.canThrowAny` in a body | (no exception check) | compile error: `unchecked exceptions in a reaction body` (`BodyCheck`, `ExceptionCheckBypassRejected`) |
| change a received array (separation checking) | allowed: other readers see the change | compile error: `Cannot call update method` (`in.take` gives a copy) |
| change an array after it was sent with `give` | allowed | compile error: `Separation failure` |
| connect an `Int` output to a `String` input | cast error in the reader | compile error: `Required: reactors.Reactor.Target[...]` |
| a link of a type without a `Codec` | compile error (already) | compile error; case classes, enums and sealed traits get one with `derives Codec` (016) |
| reversed connection, one that skips a level, `connect` between federates | assembly error at start | compile error: `Required: reactors.Reactor.Source[...]` (assembly check kept for `connectDynamic`) |

## Effects: a contravariant context

The body of `reaction(t).effects(out, a)` gets a context of type `Ctx[out.Key | a.Key]`, where
`Key` is the singleton type of the element (`out.type`). `Ctx[-E]` is contravariant, so
`Ctx[out.type | a.type]` is also a `Ctx[out.type]` and a `Ctx[a.type]`, and every context is a
`Ctx[Nothing]`:

- reads (`in.get`, `tag`, `state.get`) need `Ctx[Nothing]`: every body has it;
- `out.set(v)` needs `Ctx[out.type & out.Group]`: the port itself or its group is declared;
- `a.schedule(v)` needs `Ctx[a.type]`; `w.start()` needs `Ctx[w.type]`; `setMode(m)` needs
  `Ctx[m.reset.type & m.history.type]` (either transition).

`Group` connects a port to its container. A port of a multiport has `Group = multiport.Key`, a
port of a child has `Group = child.Member`, and `bank.apply(i)` and `bank.members` give children
with `Member = bank.type`. So `effects(bank.ports(_.in))` permits `bank(i).in.set(v)`, and a port
of another bank does not compile. Which port of the group is written is checked at run time.

`effects` has overloads for one to eight elements; a type-parameter version mis-infers, because
the body widens the union. `dynamicEffects(es*)` takes a computed list: it gives
`Ctx[EffectRef]`, which permits every write, and the engine checks the writes at run time
(`DynamicEffectsCheckedAtRunTime`).

### Mutations

A mutation body is direct style, like a reaction body. It gets `MutCtx[E]`, a `Ctx[E]` that also
permits structural changes:

- a write to an undeclared element has no `Ctx` for it, as in a reaction
  (`UndeclaredMutationEffectRejected`);
- `Mutation.create`, `delete`, `connect`, `disconnect` and `supervise` need a `MutCtx`. A reaction
  gets only a `Ctx`, so a reaction that changes the structure does not compile
  (`StructuralChangeOutsideMutationRejected`);
- each change call adds a `Change` to a buffer. The engine applies it after the level, so the
  semantics are the same as with a value.

An earlier design made a mutation a value, `Mutation[A, N]` composed with `for`, with its effects
in the phantom type `N` (`Needs[-K]` and the experimental `scala.Precise`). The capability gives the
same checks without `for`, without `Precise` and without the phantom type. It is also closer to
upstream: a reactor-ts mutation calls `connect` and `delete` on its sandbox, in direct style.

```mermaid
sequenceDiagram
  participant B as Builder
  participant C as Compiler
  participant E as Engine
  B->>C: reaction(in).effects(out) { body }
  C->>C: body: Ctx[out.type] ?-> Unit; BodyCheck on the tree
  C->>E: Reaction.Of[out.type]
  E->>E: run: LiveContext (Ctx[Any] at run time)
  E->>E: close() after the body
  Note over E: a kept context throws<br/>"reaction context used after its reaction"
```

## Clocks

`reaction(...)` gives `Ctx[E]`: logical time only (`tag`, `elapsed`). The context is a
`PhysicalCtx[E]`, with `physicalTime`, `physicalNow`, `sleep`, `checkDeadline` and
`updateDeadline`, in:

- `physicalReaction(a, ...)`, whose first trigger is a physical action;
- `reaction(...).withPhysicalTime`; LF: the `@physical` attribute on a reaction;
- deadline and tardy handlers (they react to physical time by nature).

A watchdog handler gets a `ClockCtx[E]`: `physicalTime`, `physicalNow` and `sleep`, but no
deadline operations (a handler has no deadline). Its effects are typed `Action[?]`.

```mermaid
classDiagram
  Ctx <|-- ClockCtx
  ClockCtx <|-- PhysicalCtx
  Ctx <|-- MutCtx
  class Ctx {
    tag
    elapsed
  }
  class ClockCtx {
    physicalTime
    physicalNow()
    sleep(d)
  }
  class PhysicalCtx {
    checkDeadline(b)
    updateDeadline(d)
  }
  note for ClockCtx "watchdog handler"
  note for PhysicalCtx "physical reactions, deadline and tardy handlers"
```

What a watchdog handler may do follows reactor-c's `CWatchdogGenerator`: the handler gets `self`
(the state of its reactor), its action effects and the watchdog itself; it reads no input and
writes no output. So a handler here reads and writes state, schedules the actions it declares,
reads physical time and may `requestStop()`. A port, a mode transition or a watchdog as a handler
effect does not compile (`Required: reactors.Action`); without the effect, no `Ctx` permits writing
the port, switching the mode or starting the watchdog. The engine's `HandlerCtx` still throws for
these operations, for code that the types do not see (the untyped `rc`, LF programs elaborated at
run time).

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

`physicalSource(a)(start)` starts a physical source: the library runs `start` with a
`PhysicalHandle` on a daemon thread, outside every reaction, so a body never starts a thread.

## Declared reads and foreign state

`BodyCheck.inspect` gets the body and the builder expression (`reaction(a).uses(b).effects(out)`).
It collects the declared elements by their paths (`in`, `child.out`, `bank.ports(_.out)`) and
rejects a read (`get`, `getOption`, `isPresent`, `values`, `presentChannels`, `intendedTag`) of a
port that is not a trigger, a source or an effect, of an action that is not a trigger, and any use
of `child.state`. A watchdog handler reads no port. A path from a local value or a lambda parameter
(`ws.members.map(_.out.get)`) is not known at compile time: the engine checks it. The macro sees
only the body, not the methods it calls; a helper method that reads an undeclared port compiles,
and the engine rejects the read at run time (spec 002).

## Capture checking and safe mode

`Context.scala`, `Model.scala` and `Dsl.scala` are capture-checked: `Ctx` extends
`caps.SharedCapability`, `Reactor` extends `caps.Pure`, and the builders take bodies by value as
pure context functions (`Ctx[E] ?-> Unit`). So a reactor in a capture-checked source cannot keep
its context in a state, a field, a closure, a global `var`, a `caps.Mutable` object or the payload
of an action (`LeakRejected`).

### The context cannot leave its reaction

Three compile-time layers and one run-time layer:

```mermaid
flowchart TB
  k[a body keeps its context] --> v{named as a value?}
  v -- "yes: kept = Some(summon[Ctx[..]])" --> e1[BodyCheck: reaction context used as a value<br/>every source]
  v -- "no: a closure, a helper" --> t{handed to a thread API?}
  t -- "Executor, Future, ..." --> e2[BodyCheck: runs code on another thread<br/>every source]
  t -- no --> c{capture-checked source?}
  c -- yes --> e3[capture checking: cannot flow]
  c -- no --> r[run time: reaction context used after its reaction]
```

- **Context as a value** (`ContextAsValueRejected`): in a body the context may only be a `using`
  argument or the receiver of a member (`summon[Ctx[Nothing]].tag`). This needs no capture
  checking.
- **Thread hand-off** (`ThreadHandOffRejected`): Java and `scala.concurrent` signatures are not
  capture-checked, so `ex.execute(() => out.set(1))` passes capture checking, and also safe mode,
  which checks static references only (`ex` is a constructor parameter). `BodyCheck` rejects the
  members of `Executor`, `ExecutorService`, `Executors`, `ForkJoinPool`, `CompletableFuture`,
  `java.util.Timer`, `Future`, `Promise` and `ExecutionContext`, also an override in a subclass.
- **Capture checking** (`LeakRejected`) catches every other path in a capture-checked source,
  including closures and helper methods.
- **Run time** (`ContextClosedAfterReaction`), defence in depth: `LiveContext` closes after the
  body. What still reaches it: a closure over the context in a source without capture checking, a
  helper method that stores its `using` context (the macro sees only the body), and callbacks of
  other libraries that are not capture-checked.

An exclusive capability (`caps.ExclusiveCapability`) or a classifier instead of
`SharedCapability` does not help: a parameter of an unchecked library is `^{any}` and accepts
every capability (raw E53).

For safe mode, the DSL's classes and objects are `@caps.assumeSafe` (also the companions of case
classes and enums: safe code calls their synthetic `apply` and cases). A top-level function
cannot take the annotation, so the top-level functions (`tag`, `sleep`, `10.ms`, ...) are in
`Dsl.scala`, which is compiled in safe mode. The runtime launchers `LfMain` are `@assumeSafe`: they
do I/O, but outside every reaction.

Every generated LF file has `import language.experimental.safe` (`GeneratedCodeIsSafe`). Each
generated port, action, state and supervisor field has an explicit type: safe mode cannot infer a
field type that contains `Vector` ("needs an explicit type ... captures a root capability"). LF
code throws `ReactorError` instead of `AssertionError`, which safe mode does not allow.

## Messages: immutable by default

With `import language.experimental.separationChecking` (every generated LF file has it), the value
that `in.get` returns is read-only. Two ways give a mutable message (`Ownership.scala`):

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

- a port of a mutable type needs an explicit field type (`val in: In[Array[Int]] = ...`): the
  inferred type has a capture set (`Array[Int]^{any.rd}`);
- in safe mode a body cannot read an element of a received array (`in.get(0)`): the read capability
  of the message makes the body impure. `in.take(0)` reads a copy;
- `out.set(a)` of a local mutable array still compiles; only `give` is checked. Readers run after
  the writer, so this matters only across enclaves.

## Exceptions: declared, then supervised

With `import language.experimental.saferExceptions` (every generated LF file has it), a body may
throw a checked exception only if its builder declares it:

```scala
class Fetcher extends Reactor:
  val t = timer(Duration.Zero, 10.ms)
  val out = output[Int]
  reaction(t).effects(out).throws[IOException] {  // the body gets CanThrow[IOException]
    out.set(read())                              // read() may throw IOException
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

`connect(from, to)` in reactor `R` takes `from: Reactor.Source[R, T]` and
`to: Reactor.Target[R, T]`:

```scala
type Source[R, T] = PortSet[? <: T] { type Dir = InputDir;  type Owner = R }   // own input
                  | PortSet[? <: T] { type Dir = OutputDir; type Up = R }      // child output
type Target[R, T] = PortSet[T]      { type Dir = OutputDir; type Owner = R }   // own output
                  | PortSet[T]      { type Dir = InputDir;  type Up = R }      // child input
```

```mermaid
flowchart LR
  decl["input[T] / output[T] / multiInput / multiOutput"] --> port["port type: Dir, Owner = this.type, Up = Enclosing"]
  child["child(r) / bank(n)(...) / enclave(r)"] --> enc["r: R { type Enclosing = this.type }"]
  enc --> seen["c.out: Up = this.type (as seen from c)"]
  port --> check{"connect[T](from, to)"}
  seen --> check
  check -->|types and level match| ok[Connection]
  check -->|otherwise| err[compile error]
```

- `T` comes from the destination; the source may carry a subtype.
- The field types `In[T]`, `Out[T]`, `MultiIn[T]`, `MultiOut[T]` keep `Dir`, `Owner` and `Up`. An
  explicit child type (`val c: Counter = child(...)`) drops `Enclosing`: leave child types
  inferred.
- `multiportNamed(..., isInput, ...)` (direction as a value) and `connectDynamic(...)` are for
  programs built from data: the assembly checks them (003 `ConnectionAccepted`).
- A federation's `connect` between federates does not compile: `federate(r)` gives no `Enclosing`;
  use `link`.

## Deviations from upstream

1. **Undeclared access is a compile error, by types.** Upstream code generators declare local
   variables only for the triggers, sources and effects of a reaction, so a direct use of another
   port is usually a target-compiler error, but access through `self` or a helper is not checked.
   Here the DSL is an embedded library, so the check comes from the types (`Ctx[E]`) and a macro
   (`BodyCheck`); the engine's run-time check (spec 002) stays as the backstop for what they
   cannot see.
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
   Scala's subtyping is sound here.
7. **Watchdog handlers: actions only, no modes.** reactor-c's `CWatchdogGenerator` also accepts a
   mode as a handler effect (`lf_set_mode` from the handler thread). Here handler effects are typed
   `Action[?]`: a mode switch from a handler thread would need its own end-of-tag rule, which this
   runtime does not have. A handler that must switch a mode schedules an action, and a reaction to
   it switches the mode.

The run-time close of the context is stricter than reactor-c, where a pointer to `self` kept after
a reaction is undefined behaviour.
