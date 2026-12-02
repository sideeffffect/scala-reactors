# reactor-ts Runtime

> Sources: lf-lang/reactor-ts repository (HEAD 2026-10-15)
> Raw: [reactor-ts source excerpts](../../raw/runtimes/reactor-ts-source-excerpts.md)

## Overview

reactor-ts (npm `@lf-lang/reactor-ts`) is the runtime of the LF TypeScript target. It runs on
the Node.js event loop, so execution is single-threaded. It can be used standalone: its
benchmarks (`src/benchmark/*.ts`) are written by hand against the library. It is the only LF
runtime with working runtime mutations (dynamic creation of reactors and connections).
Its API is the closest to what an embedded Scala DSL could look like. (Own assessment.)

## Programming interface

- A reactor is a class that extends `Reactor`; the top level extends `App(timeout, keepAlive,
  fast, success, fail)`. The constructor takes the parent reactor.
- Elements are fields created with `this` as owner: `new InPort<T>(this)`,
  `new OutPort<T>(this)`, `new Action<T>(this, Origin.logical | Origin.physical, minDelay)`,
  `new Timer(this, offset, period)`, `new Parameter(v)`, `new State(v)`. Built-ins:
  `this.startup`, `this.shutdown`.
- Reactions are registered in the constructor:

  ```ts
  this.addReaction(
    [this.startup, this.next],                                // triggers
    [this.schedulable(this.next), this.until, this.writable(this.value)], // arguments
    function (this, next, until, value) { ... },              // body
    deadline?, late?                                          // optional deadline handler
  );
  ```

  The argument list decides access rights. A plain port gives read access (`Read<T>`).
  `this.writable(port)` gives a `WritablePort<T>` with `set`. `this.schedulable(action)` gives
  `Sched<T>` with `schedule(delay, value)`. The body's parameter types are inferred from the
  argument tuple (`ArgList<T>`), so the type checker checks the body against the declared
  dependencies. `this` inside the body is a `ReactionSandbox` with `util` (time, `requestStop`).
- Mutations: `this.addMutation(trigs, args, body)`. The body gets a `MutationSandbox` that can
  also `connect`, `disconnect`, `delete`, and create new reactors. `port.asConnectable()`
  gives a connectable handle. Mutations of a reactor run before its reactions.
- Connections: `this._connect(src, dst)`, `_connectMulti`, `_connectCall` (caller/callee ports
  for RPC-like procedures).

## Precedence graph and priorities

- At start, `_analyzeDependencies` builds the precedence graph of all reactions and ports,
  collapses ports away (`ReactionGraph`), and runs `updatePriorities` (Kahn's algorithm).
- Priorities are a total order: the k-th reaction in topological order gets priority
  `k * 100`. The spacing of 100 leaves room to insert reactions created by mutations without a
  full re-sort. The Sieve benchmark comment notes that a mutation updates the graph but does
  not redo the sort; this is correct for pipelines only.
- There are no levels: the runtime is single-threaded, so a total order suffices.

## Queues

- `EventQueue` and `ReactionQueue` are `PrioritySet`s: a de-duplicating priority queue on a
  singly linked list (insert is O(n)). Pushing an element equal to an existing one updates it.

## Main loop

`App._next()`:

1. Peek the event queue. If physical time is earlier than the next tag and not `fast`, call
   `_setAlarmOrYield(tag)`: set an `Alarm` (timer) and return to the JS event loop.
2. Otherwise advance logical time, `_startTimeStep()`, `_popEvents()`: pop all events of the
   current tag; `trigger.update(event)` stages the triggered reactions; re-schedule periodic
   timers.
3. `_react()`: pop the reaction queue in priority order and call `doReact()` until empty.
4. If the next event is also at the same time (higher microstep), loop inside `_popEvents`
   without yielding.
5. If events remain: `_setAlarmOrYield`; if late or `fast`, use `setImmediate` (yield once to
   the JS event loop, then continue). If the queue is empty: keep-alive snooze or shutdown.

Physical actions are scheduled from JS callbacks (I/O). Because the loop yields to the JS event
loop between tags, these callbacks run between tags, never during a reaction.

## Federation

`federation.ts` (about 2200 lines) implements federates with an RTI connection. Not studied.

## Relevance for Scala

- The trigger list plus typed argument tuple is a direct template for a Scala 3 DSL with tuple
  types or named tuples. (Conjecture.)
- The single-threaded event-loop design maps to a cats-effect fiber that owns the queues.

## See Also

- [Reactor Runtimes Overview](reactor-runtimes.md)
- [Embedded Reactor APIs](embedded-reactor-apis.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
