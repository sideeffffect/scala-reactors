# reactor-cpp Runtime

> Sources: lf-lang/reactor-cpp repository (HEAD 2026-01-23); Menard et al., 2023-10-26
> Raw: [reactor-cpp source excerpts](../../raw/runtimes/reactor-cpp-source-excerpts.md); [Menard et al. TACO](../../raw/runtimes/2023-10-26-menard-taco-high-performance-deterministic-concurrency.md)

## Overview

reactor-cpp is the runtime of the LF C++ target. It is a normal C++17 library. A program can
use it directly, without `lfc`. The Savina results in [LF Performance](lf-performance.md) come
from this runtime. The README now says the repository is "not actively maintained" and points
to the Xronos SDK, which uses a fork of it (see [Embedded Reactor APIs](embedded-reactor-apis.md)).

## Object model

All elements derive from `ReactorElement` (name, fully qualified name, container, environment).

- `Reactor`: owns sets of actions, inputs, outputs, reactions and child reactors. Users
  override `assemble()` to declare dependencies.
- `Reaction(name, priority, container, std::function<void()> body)`. `priority` orders the
  reactions of one reactor (LF declaration order). Declarations:
  `declare_trigger(action|port)`, `declare_schedulable_action(action)`,
  `declare_dependency(port)` (read without trigger), `declare_antidependency(port)` (effect).
  `set_deadline(d, handler)`.
- `Port<T>` with `Input<T>` and `Output<T>`. `set(value)`, `get()`, `is_present()`.
  Values are `ImmutableValuePtr<T>` (shared pointer to immutable data). A message is not
  copied when it fans out.
- Actions: `LogicalAction<T>(name, container, min_delay)`, `PhysicalAction<T>`, `Timer(name,
  container, period, offset)`, `StartupTrigger`, `ShutdownTrigger`.
  `action.schedule(value, delay)`.
- `Environment(num_workers, fast_fwd, timeout)`: holds top-level reactors, all reactions, the
  dependency list, the port graph and the `Scheduler`. Phases: Construction → Assembly →
  Startup → Execution → Shutdown → Deconstruction.
- Connections: `env.draw_connection(src, dst, ConnectionProperties{type, delay, ...})`.
  `ConnectionType`: `Normal`, `Delayed` (logical `after` delay), `Physical`, `Enclaved`,
  `DelayedEnclaved`, `PhysicalEnclaved`. Non-normal connections are implemented as hidden
  actions.

## Assembly and levels

`env.assemble()` calls each reactor's `assemble()`, builds the reaction dependency list, and
calls `calculate_indexes()`:

- Dependencies: (a) reaction → reaction through port `dependency`/`antidependency` pairs along
  port bindings; (b) between consecutive reactions of one reactor ordered by `priority`.
- Levels: Kahn-style layering. Each round takes all reactions with no remaining dependencies,
  gives them the same `index`, and removes them. A cycle throws `ValidationError` and writes
  the graph to `/tmp/reactor_dependency_graph.dot`.
- `max_reaction_index` = number of levels − 1.

## Scheduler

Data structures (all in `Scheduler`):

- `EventQueue`: `std::map<Tag, ActionList>` (sorted tree) guarded by a `shared_mutex`.
  Action lists are pooled.
- `reaction_queue_`: `vector<vector<Reaction*>>`, one bucket per level.
- `triggered_reactions_[worker]` and `set_ports_[worker]`: per-worker vectors. Workers append
  without locks; the scheduler merges them later.
- `ReadyQueue`: fixed buffer plus `atomic<ptrdiff_t> size_` plus a counting semaphore.
  `pop()` does `fetch_sub(1)`; a result `<= 0` means empty, so the worker waits on the
  semaphore. Otherwise the result is the buffer index.
- `reactions_to_process_`: atomic counter of reactions in the current level.

There is no scheduler thread. Each `Worker` loops: pop a reaction, run it, decrement
`reactions_to_process_`. The worker that brings it to 0 runs `schedule()`:

1. Move per-worker triggered reactions into the level buckets.
2. Scan buckets from the current level up. The first non-empty bucket is sorted and
   de-duplicated and handed to the `ReadyQueue` (`fill_up` wakes
   `min(waiting, new_size - running)` workers).
3. If no bucket has work, call `next()`: clean up set ports and present actions, then take the
   next tag from the event queue. Before advancing, it waits for physical time with
   `PhysicalTimeBarrier::acquire_tag` (`cv.wait_until(tag.time)`; aborts if the queue head
   changed). Then each input action (enclave or federate input) must also release the tag.
4. Advance logical time, call `action->setup()` for each action of the tag and push its
   triggered reactions into the level buckets.

Setting a port: `Port::set` stores the value, then `scheduler->set_port(this)`, which records
the port for cleanup and appends the triggered reactions of the port and of all ports bound
downstream (recursively) to the worker-local list.

Physical actions: `schedule_async` locks the scheduling mutex, computes
`Tag::from_physical_time(now + delay)`, inserts, and notifies the condition variable.

Enclaves: an `Environment` can contain sub-environments, each with its own scheduler thread
set; they synchronize through `LogicalTimeBarrier` (release callbacks per tag).

## Correctness checks

Validation happens at assembly: triggers, effects and sources must belong to the right
reactor (own ports, or ports of direct children). At runtime, `Port::set` does not check that
the calling reaction declared the port as an effect. A wrong set breaks determinism silently.
(Own reading of `port_impl.hh`.)

## Mutations

Not in the main branch. Branches `mutations-dev`, `mutations-clean-slate` and
`mutations-config-and-scaling` exist (not studied).

## Using it as a library

See the full example in [Embedded Reactor APIs](embedded-reactor-apis.md). The pattern:
reactor classes hold elements as members, reactions are members with lambdas, and
`assemble()` wires the declarations. `main` builds an `Environment`, constructs reactors,
draws connections, calls `env.assemble()`, then `env.startup().join()`.

## See Also

- [Reactor Runtimes Overview](reactor-runtimes.md)
- [LF Schedulers](lf-schedulers.md)
- [LF Performance](lf-performance.md)
- [Embedded Reactor APIs](embedded-reactor-apis.md)
- [Precedence Graph](../reactors/precedence-graph.md)
