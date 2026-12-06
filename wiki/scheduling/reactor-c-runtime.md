# reactor-c Runtime

> Sources: lf-lang/reactor-c repository (HEAD 2026-11-13); Lohstroh, 2020-12-21
> Raw: [reactor-c source excerpts](../../raw/runtimes/reactor-c-source-excerpts.md); [Lohstroh thesis runtime excerpts](../../raw/runtimes/2020-12-21-lohstroh-thesis-runtime-excerpts.md)

## Overview

reactor-c is the runtime of the LF C target. It is also the base of the Python target and of
federated execution. It has a single-threaded mode and a threaded mode. The threaded mode has
three pluggable schedulers: NP (default), GEDF_NP and adaptive. The code generator (`lfc`)
computes the reaction graph, the levels and the inherited deadlines. The runtime receives them
as plain integers. All structures are C structs with function pointers. There is no
runtime graph analysis.

## Core data structures

- `tag_t`: `{ instant_t time; microstep_t microstep; }`. Time is `int64` nanoseconds.
  `lf_delay_tag(tag, d)`: if `d == 0` then `microstep + 1`, else `time + d` and microstep `0`.
- `reaction_t`: function pointer, `self` (reactor state struct), `number` (order inside the
  reactor), `index` (priority, see below), `pos` (heap position), `last_enabling_reaction`,
  `output_produced[]` (pointers to `is_present` flags of the effects), `triggers[][]`
  (downstream triggers per output), `status` (`inactive | queued | running`), `deadline`,
  deadline and STP handlers, `worker_affinity`, `mode`.
- `trigger_t`: `reactions[]` triggered by it, `is_timer`, `offset`, `period`
  (for actions: minimum spacing), `is_physical`, `last_tag`, spacing `policy`
  (`defer | drop | replace | update`), `status` (`absent | present | unknown`).
- `event_t`: a `pqueue_tag_element_t` (tag) plus `trigger` and `token` (payload).
- `environment_t`: one per enclave. It holds `current_tag`, `stop_tag`, `event_q`
  (binary heap ordered by tag, `pqueue_tag`), `recycle_q` (free list of events),
  `is_present_fields[]` (all presence flags to reset at each tag), startup, shutdown and
  timer triggers, the worker count, one `mutex`, the condition variable `event_q_changed`,
  and the `scheduler`.
- Reaction priority `index` is a `uint64` (the single-threaded runtime and GEDF_NP pop the
  smallest first; [raw](../../raw/runtimes/2026-12-06-reactor-c-deadline-priority.md)): the upper 48 bits hold the inherited deadline
  (ns), the lower 16 bits hold the level: `lf_combine_deadline_and_level(d, l) = (d << 16) | l`.
  `LF_LEVEL(index) = index & 0xffff`. Therefore at most 65536 levels and deadlines up to
  about 2.8e5 s (thesis, Section 4.2).

## Ports and tokens

- A port is a struct with `value` and `is_present`. A reaction body is plain C. It sets a port
  with the `lf_set(port, v)` macro. `lf_set` writes the value and calls `lf_set_present`.
- `lf_set_present` sets the flag and appends a pointer to it into
  `is_present_fields_abbreviated` (atomic fetch-add). At the start of the next tag,
  `_lf_start_time_step` resets only these flags. If the list overflows, it resets all flags.
- Sparse multiports keep a record of the present channels, so a reader can iterate only the
  set channels.
- Large or dynamic values use reference-counted `lf_token_t`. `_lf_done_using` decrements.
- After a reaction returns, `schedule_output_reactions` checks `output_produced[i]` for each
  effect. For each set output it triggers the downstream reactions.

## Main loop (threaded)

`_lf_next_locked(env)` advances the tag. It is called by the last worker that becomes idle:

1. Handle mode changes. Peek the event queue head: `next_tag`. Cap it at `stop_tag`.
2. If the queue is empty and there is no `keepalive`, set `stop_tag = current + 1 microstep`.
3. Wait for physical time: `wait_until(next_tag.time, &event_q_changed)` does
   `lf_clock_cond_timedwait`. A new event (for example from a physical action in another
   thread) signals the condition. Then the loop re-reads `next_tag` and waits again.
   With `fast` mode there is no wait.
4. Federated or enclave builds first ask the RTI for a tag grant (`send_next_event_tag`).
5. `_lf_advance_tag`, then `_lf_start_time_step` (reset presence flags), then trigger shutdown
   reactions if `current_tag >= stop_tag`, then `_lf_pop_events`.
6. `_lf_pop_events` pops all events with `tag == current_tag`. For each it triggers every
   `inactive` reaction of the trigger, marks the trigger `present`, loads the token, and
   re-schedules periodic timers (`lf_schedule_trigger(timer, period)`).

Workers loop on `lf_sched_get_ready_reaction`. For each reaction: check STP and deadline
violation (`physical_time > tag.time + deadline` runs the handler instead), invoke the body
(under the reactor mutex if the reactor has one, for example with watchdogs), then
`schedule_output_reactions`, then `lf_sched_done_with_reaction` (`queued -> inactive`).

## Inline execution of a single downstream reaction

`schedule_output_reactions` has an optimization. If a reaction triggers exactly one downstream
reaction, and that reaction's `last_enabling_reaction` is the current reaction, then the worker
claims it (`CAS inactive -> running`) and runs it at once, without the queue. The thesis calls
this "immediate reactions" (Section 4.4). It notes that with deadlines the queue must still be
checked, or EDF can be violated. The current code checks the deadline of the inlined reaction
but does not consult the queue.

## Scheduling actions

- `lf_schedule(action, extra_delay)` locks the environment mutex, computes the tag, inserts an
  event and signals `event_q_changed`.
- Logical action: `tag = lf_delay_tag(current_tag, min_delay + extra_delay)`. So delay 0
  gives the next microstep.
- Physical action: `tag.time = physical_now + min_delay + extra_delay`, microstep 0.
- Without `min_spacing`, an event at an occupied tag moves to later microsteps. With
  `min_spacing`, an event earlier than `last_tag.time + min_spacing` is handled by the policy:
  `defer` (default, move to (earliest, 0)), `drop`, `replace` or `update`. Exact rules:
  [Actions and Timers](../reactors/actions-and-timers.md#tag-assignment-and-min_spacing-exact-rules).
  `defer` to `(earliest, 0)` has no collision check: with min_spacing 0 it can merge with the
  previous event and lose a value, unlike the thesis
  ([Action Collision Semantics](../reactors/action-collision-semantics.md)).
- `_lf_schedule_at_tag` rejects tags `<= current_tag`.

## Single-threaded mode

`next()` waits with `lf_clock_interruptable_sleep_until_locked` (an interrupt from a physical
action returns early). Then it advances the tag and calls `_lf_do_step`. `_lf_do_step` pops
`reaction_q` (a heap ordered by `index`) until empty. This is the reference algorithm of the
thesis (Algorithms 11, 12, 15) with one thread.

## Threading and isolation

- One OS thread per worker (`pthread`). Default number of workers: number of cores, capped by
  `LF_REACTION_GRAPH_BREADTH` (the maximum number of reactions on one level, from `lfc`).
  The main thread becomes worker 0.
- No per-reactor lock by default. Safety comes from the level discipline: two reactions of
  one reactor never share a level, so they never run at the same time.
- A reactor gets a mutex only for watchdogs or `lf_async`.
- `lf_add_worker_thread()` (new in 2026) adds a worker at runtime.

## Suspendable reactions: `lf_async` and `lf_await` (new, 2026)

- `lf_async(action, func, args...)` runs a blocking `func` while logical time advances. The
  calling worker leaves the pool, and the runtime adds a worker. When `func` returns, the
  reaction continues at a later tag: logical action → at least one microstep later (or
  `min_delay`); physical action → the physical time at return.
- `lf_await(port)` suspends the reaction until the port is next set; it continues at that tag
  at its own level.
- Outputs set before the call belong to the old tag; outputs set after belong to the new tag.
- State variables are not preserved across the call: other reactions may run in between.
- Supported only with NP and GEDF_NP. Needs GCC or Clang statement expressions.
- Relevance for Scala: this is a coroutine-like reaction. A Scala runtime on cats-effect could
  express it with fibers. Determinism holds only if the resumption tag is deterministic (logical
  action), not with physical actions. (Own observation.)

## Python target

The Python target uses reactor-c as its runtime. `lfc` generates a C extension module. Each
reaction calls a Python method through the C API with the GIL held
(`PyGILState_Ensure`). The runtime releases the GIL around blocking runtime calls to avoid
deadlock. Consequence: reactions run one at a time in Python; parallelism is only possible
in C code or in code that releases the GIL.

## Mutations

reactor-c has no runtime mutations. The topology (including banks and multiports) is fixed
at code generation. Modal models (modes) switch subsets of reactions on and off; that is the
only form of dynamic structure.

## See Also

- [LF Schedulers](lf-schedulers.md)
- [Reactor Runtimes Overview](reactor-runtimes.md)
- [LF Performance](lf-performance.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Actions and Timers](../reactors/actions-and-timers.md)
- [Federated Execution](federated-execution.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md)
