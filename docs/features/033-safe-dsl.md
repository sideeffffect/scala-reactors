# Safe DSL

A reactor written in **Safe Scala** (`import language.experimental.safe`) extends
`reactors.safe.SafeReactor`. The compiler then rejects most misuse that the core DSL finds only
at run time, or not at all. At run time, every reaction context (also of a core reactor) closes
when its reaction ends.

| Artefact | Path |
|---|---|
| Spec | [`specs/033-safe-dsl.allium`](../../specs/033-safe-dsl.allium) |
| Scenarios | [`features/033-safe-dsl/`](../../features/033-safe-dsl/) |
| Code | `modules/core/src/reactors/Context.scala` (`LiveContext`), `Engine.scala` (`runBody`, `fireWatchdog`); `modules/safe/src/reactors/safe/` (`SafeReactor`, `ReactionBuilder`, `Effects1..4`, `WatchdogBuilder`, `MutationBuilder`, `Ctx`, `PhysicalCtx`, `Handle`, `BodyCheck`); tests `modules/safe/test/src/reactors/safe/SafeDslSuite.scala` |
| Wiki | [Safe Scala for scala-reactors](../../wiki/project/safe-scala-for-reactors.md), [Safe Mode and Capture Checking](../../wiki/scala/safe-mode-and-capture-checking.md) |

## Example

```scala
import language.experimental.safe
import reactors.safe.*

class Doubler extends SafeReactor:
  val in = input[Int]
  val out = output[Int]
  val count = state(0)
  reaction(in).effects(out) {
    count.update(_ + 1)
    out.set(in.get * 2)
  }
```

Run it with any runtime: `Runtime.run(Doubler().reactor, cfg)`. A safe reactor can be a child of
a safe reactor (`child`); `reactor` gives the core reactor for a core parent. The program around
the reactors (runtime, physical-action feeders, I/O) stays in normal Scala: **safe reactors,
trusted harness**.

Time: safe code cannot refer to the core `Duration` object or the `10.ms` literals (they are not
`@assumeSafe`); `import reactors.safe.time.*` gives `Duration`, `Zero`, the literals and the
arithmetic.

Build: the `safe` module and all code that uses it compile with `-experimental` (the flag spreads
to users of experimental definitions). `core` stays non-experimental.

## What is checked, and by what

```mermaid
flowchart LR
  src[Safe source] --> safe[Safe mode]
  src --> cc[Capture checking]
  src --> types[Typed handles]
  src --> det[Body check macro]
  safe --> e1[no var, no I/O, no threads, no casts, no reflection]
  cc --> e2[context and handles cannot leave the reaction]
  cc --> e3[SafeReactor is caps.Pure: no mutable object in a field]
  types --> e4[write only declared effects]
  types --> e5[physical time only in physicalReaction]
  det --> e6[no Random, no java.time now in a body]
  det --> e8[read only declared ports and actions; own state only]
  run[Run time, every reactor] --> e7[context closes after its reaction]
```

| Misuse | Core DSL | Safe DSL |
|---|---|---|
| write an undeclared port, schedule an undeclared action, undeclared mode switch | `ReactorError` at run time | compile error: no `Handle[out.type]` |
| keep the context or a handle (in a state, in a closure) | lost writes, no error | compile error (capture checking); run time: `ReactorError` |
| `var` or a mutable object in a reactor | allowed; not reset on restart | compile error (safe mode; `caps.Pure`) |
| I/O, threads, `Future`, casts, reflection in a body | allowed | compile error (safe mode) |
| `scala.util.Random`, `java.time.*.now` in a body | allowed | compile error (`BodyCheck`) |
| physical time in a logical reaction | allowed | compile error: needs `PhysicalCtx` |
| read an undeclared port or action | `ReactorError` at run time | compile error: `undeclared read` (`BodyCheck`) |
| use the state of another reactor | `ReactorError` at run time | compile error: `state of another reactor` (`BodyCheck`) |
| start or stop an undeclared watchdog, write an undeclared multiport channel | `ReactorError` at run time | compile error: no `Handle` |

### Effects and handles

`reaction(t).effects(out, a)` declares the effects. Their types are singletons (`out.type`), and
the body gets a context parameter `Handle[out.type]` for each. `out.set(v)` needs that handle, so a
write to an undeclared port is a missing-given error. `Handle` and `Ctx` extend
`caps.SharedCapability`, so capture checking rejects any value that would keep them after the
body (a state, a closure in a state).

```mermaid
sequenceDiagram
  participant E as Engine
  participant B as Body
  E->>B: Ctx, Handle[out.type] (capabilities)
  B->>E: out.set(v) through the handle
  B-->>E: returns
  E->>E: LiveContext.close()
  Note over E,B: a kept context now throws<br/>"reaction context used after its reaction"
```

### Clocks

`reaction(...)` gives a `Ctx`: logical time only (`tag`, `elapsed`). `physicalReaction(a, ...)`,
whose first trigger is a physical action, and `reaction(...).withPhysicalTime` give a
`PhysicalCtx` with `physicalTime`, `physicalNow`, `sleep`, `checkDeadline` and `updateDeadline`.
The body check macro also rejects `scala.util.Random`, `java.util.Random`,
`ThreadLocalRandom`, `SecureRandom`, `java.time.Clock`, any `java.time.*.now`, `System`, `Thread`
and `UUID.randomUUID` in a body. It sees only the body, not the methods that the body calls.

### Declared reads

`BodyCheck.inspect` gets the body and the builder expression (`reaction(a).uses(b).effects(out)`).
It collects the declared elements by their paths (`in`, `child.out`) and rejects a read
(`get`, `getOption`, `isPresent`, `values`, `presentChannels`, `intendedTag`) of a port that is not
a trigger, a source or an effect, of an action that is not a trigger, and any use of
`child.state`. These are the rules that the engine checks at run time; a watchdog handler reads no
port. The macro follows the inliner's proxy `val`s to see the builder; a builder kept in a `val`
of the user's own is not seen, and then only the run-time check applies.

## Capture checking in the core DSL

The core DSL is capture-checked too. `Context.scala` and `Model.scala` have
`import language.experimental.captureChecking` (the engine does not): `ReactionContext` extends
`caps.SharedCapability`, `Reactor` extends `caps.Pure`, `Body` holds pure functions, and the
builders take bodies by value as pure context functions (`ReactionContext ?-> Unit`). So a core
reactor in a capture-checked source cannot keep its context:

```scala
import language.experimental.captureChecking
import reactors.*

class Keep extends Reactor:
  val in = input[Int]
  val box = state[Option[ReactionContext]](None)
  reaction(in) { box.set(Some(summon[ReactionContext])) } // error: ... cannot flow ...
```

Every Scala file generated from LF has this import, so LF target code is checked as well. A
reactor parameter of function type must be pure (`In -> Out`): `In => Out` may capture anything,
and a reactor holds no capability. Sources without the import compile as before and get the
run-time check. All modules compile with `-experimental` because `core` uses capture checking.

## Scope of the safe DSL

Covered: inputs, outputs, multiports, timers, logical and physical actions (min delay, min
spacing, policy via `reactors.safe.policy`), state, parameters (`param`), modes (`inMode`, reset
and history transitions as effects), children, banks (`bank`, `ports`, `interleaved`), enclaves
(`enclave`, `enclaveBank`), connections (`after`, `connectPhysical`, `broadcast`), reactions with
up to four effects, `uses`, `named`, deadlines (handler, hint, fault), tardy handlers, watchdogs
(`watchdog(t).effects(a) { ... }`, `start`/`stop` as effects), supervisors
(`supervise(strategy, children*)`, `reactors.safe.supervision`), mutations (`mutation(t) { ... }`
with `reactors.safe.mutations`), `startup`, `shutdown`, `reset`, `requestStop`, `sleep`,
`checkDeadline`, `updateDeadline`, `intendedTag`.

Not covered, on purpose: **federation** stays in the trusted harness (a core `Federation` takes
`safe.reactor` as a federate; codecs and hosts are deployment, not reactor logic); pure-style
bodies (`:=`, `Effects`), because their effects are not checked against the declaration at compile
time; methods and preambles for LF export. Inside a safe reactor, call mutation operations
qualified (`mutations.connect`): the reactor's own `connect` would shadow an imported one.

## Implementation notes

- **Inline bodies are not capture-checked.** Capture checking skips the argument of an `inline`
  parameter of a method inlined from another compilation unit: a leaked context compiled. So the
  builders take the body as a by-value parameter of an `inline` method; `BodyCheck.inspect`
  reads the tree of the argument through its proxy `val`, checks it and returns its source text.
- **No curried body types.** `Ctx ?=> Handle => Unit` failed capture checking (the inner function
  type gets the root capability of the proxy); `(h) => Ctx ?->{h} Unit` hits "curried dependent
  context function types are not yet supported". One context function with all capabilities as
  parameters works: `(Ctx^, Handle[E1]^) ?=> Unit`.
- **Implicit references count.** A given or an extension that the compiler inserts is a
  reference from safe code too: the core `ValName`, `TypeName` givens and the time extensions are
  rejected.
- **Core givens are not `@assumeSafe`.** `SafeReactor` has inline givens for `ValName` and
  `TypeName` that forward to the core ones; lexical scope wins over the companion.
- `TypeName` and `SourceText` (core) fall back when the quotes printer fails on a
  capture-checked type (`Option[Ctx^]`).

## Invariant

`SafeReactorRunsLikeCore`: a safe reactor assembles to a core reactor with the same declarations,
so its trace equals the trace of the same reactor written with the core DSL, on both families
(tested with a counter and with a bank of generators into a multiport).

## Deviations from upstream

None in semantics: upstream Lingua Franca targets trust the reaction body; this feature only
rejects programs. The run-time close of the context is stricter than reactor-c, where a pointer to
`self` kept after a reaction is undefined behaviour.
