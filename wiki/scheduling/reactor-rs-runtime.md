# reactor-rs Runtime

> Sources: lf-lang/reactor-rs repository (HEAD 2025-06-10)
> Raw: [reactor-rs source excerpts](../../raw/runtimes/reactor-rs-source-excerpts.md)

## Overview

reactor-rs (crate `reactor_rt`) is the runtime of the LF Rust target. It is the most
"functional" of the LF runtimes: reactions get an explicit context object, ports are typed
and borrowed, and parallel execution forks and merges the context (fold/reduce with rayon).
The README says: unstable, do not use directly, not on crates.io. The code shape is still the
closest model for a pure-FP Scala runtime. (Own assessment.)

## Programming interface (generated code)

- A user reactor is a plain struct with state (`Pong { expected, count }`) and methods
  `react_N(&mut self, ctx: &mut ReactionCtx, ports...)`. Each method receives exactly the
  ports it declared: triggers and sources as `&Port<T>`, effects as `&mut Port<T>`.
  The Rust borrow checker therefore enforces "a reaction writes only its declared effects".
- An `Adapter` struct wraps the user struct plus the ports. It implements
  `ReactorInitializer` (assembly) and `ReactorBehavior::react(ctx, local_reaction_id)`, which
  dispatches to `react_N` and passes the right ports.
- `ReactionCtx` API: `get(&port) -> Option<T>` (for `Copy` values), `get_ref`, `use_ref`,
  `set(&mut port, v)`, `set_opt`, `is_present`, `schedule(&mut action, Offset)`,
  `schedule_with_v(action, Option<T>, Offset)`, `request_stop`, `get_tag`, `get_logical_time`,
  `get_physical_time`, `spawn_physical_thread(f)` (gives an `AsyncCtx`).
- `Offset::After(Duration)` or `Offset::Asap`. Asap still adds one microstep (or the action's
  minimum delay).
- `AsyncCtx` (in another thread) can only `schedule_physical` and `request_stop`. It sends
  `PhysicalEvent`s over a channel.
- `CleanupCtx` resets ports and actions at the end of each tag.

## Assembly

- `AssemblyCtx` / `ComponentCreator`: `new_port<T>(name, PortKind)`, `new_multiport`,
  `new_logical_action<T>(name, min_delay)`, `new_physical_action`, `new_timer(name, offset,
  period)`, `with_child`, `with_child_bank`.
- `DependencyDeclarator`: `declare_triggers(trigger, reaction)`, `effects_port`,
  `effects_multiport`, `declare_uses` (read without trigger), `bind_ports(up, down)`.
- `DepGraph` (petgraph) holds ports, actions, timers and reactions, plus priority edges between
  reactions of one reactor. `number_reactions_by_level` assigns levels (error on cycle).
- `DataflowInfo` precomputes, for each trigger, an `ExecutableReactions` "plan": the
  reactions it triggers (following port-to-port bindings), grouped by level.
  Invariant (doc comment): no two reactions in one level belong to the same reactor.

## Main loop

`SyncScheduler::launch_event_loop` runs on one thread:

1. Drain the `PhysicalEvent` channel (`rx.try_iter`) into the event queue.
2. `event_queue.take_earliest()`. The queue is a `VecDeque<Event>` kept sorted by tag; an
   event carries a tag and a reaction plan (plans for one tag merge).
3. `catch_up_physical_time(tag)`: `rx.recv_timeout(target - now)`. If a physical event arrives
   during the wait and it is earlier, push both back and restart. This is the "wait on a
   channel with timeout" variant of waiting for physical time.
4. `process_tag(tag, plan)`: iterate levels in order. For each level batch: if the
   `parallel-runtime` feature is on and the batch has at least 3 reactions
   (`PARALLEL_THRESHOLD`), run it on rayon; else run sequentially. After each level, merge the
   reactions that the level triggered (`todo_now`) into the plan for later levels
   (`merge_plans_after`).
5. Push future events produced in the tag (`future_events`). Call `cleanup_tag` on all reactors.
6. Empty queue and no physical source: shut down. Timeout: shutdown tag.

## Parallel batch (rayon)

`process_batch` uses `par_bridge().fold_with(ctx.fork(), ...)`. Each rayon task gets a
forked context, executes reactions with an unsafe `&mut` to its reactor (safe because one level
never holds two reactions of one reactor), and accumulates effects (newly triggered reactions,
future events) in its fork. The forks are merged with `RContextForwardableStuff::merge`, then
absorbed into the main context. So there is no shared mutable queue during a level; only a
merge at the level barrier. This is a deterministic fork/join with a commutative merge.

## Threading

Default: single thread. With `parallel-runtime`: a rayon pool of `threads` workers. The
`keepalive` option has no effect. Physical actions come from user threads through the channel.

## Mutations

None.

## Relevance for Scala

- Typed port access per reaction (`&Port<T>` vs `&mut Port<T>`) maps to Scala types such as
  `In[T]` and `Out[T]` given as reaction parameters. Capture checking could forbid using other
  ports. (Conjecture.)
- Fork/merge of the reaction context maps to a `Monoid` of effects per level, executed with
  `parTraverse` in cats-effect. (Conjecture.)

## See Also

- [Reactor Runtimes Overview](reactor-runtimes.md)
- [Embedded Reactor APIs](embedded-reactor-apis.md)
- [LF Schedulers](lf-schedulers.md)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
