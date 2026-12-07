# Safe DSL

A reactor written in **Safe Scala** (`import language.experimental.safe`) extends
`reactors.safe.SafeReactor`. The compiler then rejects most misuse that the core DSL finds only
at run time, or not at all. At run time, every reaction context (also of a core reactor) closes
when its reaction ends.

| Artefact | Path |
|---|---|
| Spec | [`specs/033-safe-dsl.allium`](../../specs/033-safe-dsl.allium) |
| Scenarios | [`features/033-safe-dsl/`](../../features/033-safe-dsl/) |
| Code | `modules/core/src/reactors/Context.scala` (`LiveContext`), `Engine.scala` (`runBody`, `fireWatchdog`); `modules/safe/src/reactors/safe/` (`SafeReactor`, `ReactionBuilder`, `Effects1..3`, `Ctx`, `PhysicalCtx`, `Handle`, `Determinism`); tests `modules/safe/test/src/reactors/safe/SafeDslSuite.scala` |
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
  src --> det[Determinism macro]
  safe --> e1[no var, no I/O, no threads, no casts, no reflection]
  cc --> e2[context and handles cannot leave the reaction]
  cc --> e3[SafeReactor is caps.Pure: no mutable object in a field]
  types --> e4[write only declared effects]
  types --> e5[physical time only in physicalReaction]
  det --> e6[no Random, no java.time now in a body]
  run[Run time, every reactor] --> e7[context closes after its reaction]
```

| Misuse | Core DSL | Safe DSL |
|---|---|---|
| write an undeclared port, schedule an undeclared action, undeclared mode switch | `ReactorError` at run time | compile error: no `Handle[out.type]` |
| keep the context or a handle (in a state, in a closure) | lost writes, no error | compile error (capture checking); run time: `ReactorError` |
| `var` or a mutable object in a reactor | allowed; not reset on restart | compile error (safe mode; `caps.Pure`) |
| I/O, threads, `Future`, casts, reflection in a body | allowed | compile error (safe mode) |
| `scala.util.Random`, `java.time.*.now` in a body | allowed | compile error (`Determinism`) |
| physical time in a logical reaction | allowed | compile error: needs `PhysicalCtx` |
| read an undeclared input, state of another reactor | `ReactorError` at run time | `ReactorError` at run time (not changed) |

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
whose first trigger is a physical action, gives a `PhysicalCtx` with `physicalTime` and
`physicalNow`. The determinism macro also rejects `scala.util.Random`, `java.util.Random`,
`ThreadLocalRandom`, `SecureRandom`, `java.time.Clock`, any `java.time.*.now`, `System`, `Thread`
and `UUID.randomUUID` in a body. It sees only the body, not the methods that the body calls.

## Scope of the safe DSL

Covered: inputs, outputs, timers, logical and physical actions, state, modes (`inMode`, reset and
history transitions as effects), children, connections (with `after`), reactions with up to three
effects, `uses`, deadlines, `startup`, `shutdown`, `requestStop`. Not yet covered (use a core
reactor as parent or child): banks, multiports, watchdogs, supervisors, mutations, enclaves,
federation, tardy handlers, parameters for LF export, `sleep`, `checkDeadline`.

## Implementation notes

- **Inline bodies are not capture-checked.** Capture checking skips the argument of an `inline`
  parameter of a method inlined from another compilation unit: a leaked context compiled. So the
  builders take the body as a by-value parameter of an `inline` method; `Determinism.inspect`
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
so its trace equals the trace of the same reactor written with the core DSL, on both families.

## Deviations from upstream

None in semantics: upstream Lingua Franca targets trust the reaction body; this feature only
rejects programs. The run-time close of the context is stricter than reactor-c, where a pointer to
`self` kept after a reaction is undefined behaviour.
