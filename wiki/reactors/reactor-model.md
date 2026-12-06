# Reactor Model

> Sources: Lingua Franca handbook (lf-lang.org/docs), snapshot 2026-11-13; lf-lang/lingua-franca compiler, commit f98cfbe, 2026-11-25; lf-lang/reactor-c runtime, 2026-11-13; first-hand implementation (federate termination), 2026-12-06
> Raw: [LF introduction](../../raw/lingua-franca/lf-handbook-introduction.md); [Reactions](../../raw/lingua-franca/lf-handbook-reactions.md); [Inputs and outputs](../../raw/lingua-franca/lf-handbook-inputs-and-outputs.md); [Parameters and state](../../raw/lingua-franca/lf-handbook-parameters-and-state-variables.md); [Time and timers](../../raw/lingua-franca/lf-handbook-time-and-timers.md); [Superdense time](../../raw/lingua-franca/lf-handbook-superdense-time.md); [Composing reactors](../../raw/lingua-franca/lf-handbook-composing-reactors.md); [Termination](../../raw/lingua-franca/lf-handbook-termination.md); [C target details](../../raw/lingua-franca/lf-handbook-target-language-details.md); [Extending reactors](../../raw/lingua-franca/lf-handbook-extending-reactors.md)

## Overview

A reactor is a stateful component. It has input ports, output ports, actions, timers, state
variables, parameters, contained reactors, and an ordered list of reactions. Every event carries a
**tag** (logical time plus microstep). The runtime processes tags in increasing order. At one tag,
it executes all triggered reactions in an order that respects a static precedence graph. Because
the order is fixed by the program text and not by thread timing, a reactor program is
deterministic by default. Nondeterminism enters only through explicit constructs: physical actions,
physical connections (`~>`), deadline handlers, `tardy` handlers, watchdogs and `lf_async`.
This article is the core model. Lingua Franca (LF) is its reference language
([Lingua Franca](lingua-franca.md)). Action and timer rules are in
[Actions and Timers](actions-and-timers.md). The ordering graph is in
[Precedence Graph](precedence-graph.md).

## Components of a reactor

| Element | Declared as | Visible to | Carries a value | Notes |
|---|---|---|---|---|
| Input port | `input x: T` | own reactions; container connects it | yes | At most one value per tag. Absent otherwise. |
| Output port | `output y: T` | own reactions write; container reads | yes | Last write at a tag wins. |
| Multiport | `input[4] x: T` | same | yes, per channel | See [LF Advanced Features](lf-advanced-features.md). |
| Timer | `timer t(offset, period)` | own reactions | no | Periodic or one-shot logical events. |
| Logical action | `logical action a(min_delay, min_spacing, policy): T` | own reactions only | optional | Schedules a future tag from inside a reaction. |
| Physical action | `physical action a(...)` | own reactions; any thread may schedule | optional | Tag comes from the physical clock. |
| State variable | `state s: T = init` | own reactions, methods | n/a | Private. Never shared between reactors. |
| Parameter | `reactor R(p: T = default)` | own reactions; set at `new` | n/a | Immutable after instantiation. |
| Method | `method m(x: T): U {= ... =}` | own reactions and methods | n/a | Target-language helper. Cannot be called from outside. |
| Contained reactor | `c = new R(p = 1)` | container | n/a | Banks: `new[n] R()`. |
| Connection | `a.y -> b.x [after d]` | container | n/a | Spans at most one level of hierarchy. |
| Reaction | `reaction(triggers) uses -> effects {= ... =}` | n/a | n/a | Ordered by declaration. |
| Built-in triggers | `startup`, `shutdown`, `reset` | own reactions | no | `reset` only with modes. |

Structural rules:

- A destination port has exactly one source. A source port can fan out to many destinations.
- A connection joins ports of siblings, or a container port with a direct child port
  (`x -> s.x`, `s.y -> y`). It never skips a level.
- Ports, actions and state are private. The only way to share data is a connection or an action.
- Inheritance: `reactor B extends A`. B gets A's ports, state and reactions. A's reactions are
  ordered before B's. Names cannot repeat. Multiple bases are ordered by the `extends` list.

## Reactions

Signature (grammar rule `Reaction` in [the grammar](../../raw/lingua-franca/lf-grammar-xtext.md)):

```lf
reaction [name] (t1, t2, ...) s1, s2 -> e1, e2 {= body =} [tardy {= ... =}] [deadline(d) {= ... =}]
```

- **Triggers** (inside the parentheses): input ports, outputs of contained reactors, timers,
  actions, `startup`, `shutdown`, `reset`. The reaction runs at a tag if at least one trigger is
  present at that tag.
- **Sources / uses** (between `)` and `->`): ports the reaction may read but that do not trigger it.
- **Effects** (after `->`): output ports, inputs of contained reactors, actions, and modes.
- The body can only access declared triggers, sources and effects. The code generator enforces
  this by scoping. This declaration is what makes static analysis possible.
- A reaction body is logically instantaneous. Logical time does not advance while it runs. Its
  outputs carry the same tag as its trigger.
- A name on a reaction is documentation only. A reaction cannot be called like a function.
- A body may be omitted (a "reaction declaration"). In C, the implementation is then in an external
  file that includes a generated header. See [Lingua Franca](lingua-franca.md).

## The nine principles (handbook)

1. Components: triggers are inputs, actions and timers. A reactor also has outputs, state,
   parameters and an ordered list of reactions.
2. Composition: a reactor contains reactors and connects them. One source per destination.
3. Events: each event has a tag. Each port, timer and action has at most one event per tag.
4. Reactions: run only in response to a trigger. They declare all ports they read and write.
5. Flow of time: successive invocations of one reaction occur at strictly increasing tags. A
   message not read at its own tag is lost.
6. Mutual exclusion: two reactions of the same reactor never run at the same time. At one tag
   they run in declaration order.
7. Determinism: same inputs give exactly one correct behavior, unless explicit nondeterministic
   constructs are used. This makes programs testable.
8. Concurrency: independent reactions (no path in the precedence graph) can run in parallel,
   on multiple cores or multiple hosts.
9. Feedback: cycles are allowed only if they contain a logical delay or the reactions can be
   ordered. The compiler rejects causality loops.

## Tags and logical time

- A **tag** is a pair (t, m). t is a 64-bit time in nanoseconds (epoch-based on most platforms).
  m is an unsigned **microstep**. Tags are ordered lexicographically.
- Two events are **logically simultaneous** only if both t and m are equal.
- Every call to `schedule` advances the tag by at least one microstep. Delay 0 gives (t, m+1).
  A positive delay d gives (t+d, 0). See `lf_delay_tag` in
  [the reactor-c excerpt](../../raw/lingua-franca/reactor-c-schedule-trigger.md).
- An `after 0` connection also gives one microstep of delay.
- Time literals need units, except 0: `ns`, `us`, `ms`, `s`/`sec`, `min`, `h`, `d`, `week`
  (and long forms such as `msec`, `seconds`). `forever` and `never` are also time values.
- **Lag** = physical time minus logical time. By default the runtime waits until physical time
  reaches the next tag's t before it processes that tag. So lag is normally small and non-negative.
  The microstep is ignored for this alignment.
- **Fast mode** (`fast: true`, `--fast`, or `@fast(true)`) disables the wait. Logical time can then
  run ahead of physical time. Use it for simulation and tests.
- Start time: the physical clock at startup. The C target can round it up to a multiple:
  `--start-time-multiple 1 s`. Functions: `lf_time_logical()`, `lf_time_logical_elapsed()`,
  `lf_time_physical()`, `lf_time_start()`, `lf_tag()`.

For the theory (superdense time, why microsteps exist), see
[Logical Time](../determinism/logical-time.md).

## What happens at one tag

Execution algorithm of the reactor-c runtime (single-threaded description from the C target
handbook; the multithreaded one has the same observable behavior):

1. At startup, put an event for each timer (and `startup`) on the **event queue** (sorted by tag).
2. Pop all events with the earliest tag g = (t, m). If the queue is empty, stop (starvation),
   unless `keepalive` is set.
3. Unless fast mode is on, wait until physical time ≥ t. A physical action that arrives during the
   wait can make an earlier event the next one.
4. Set the current tag to g. Mark the popped triggers present. Put every reaction that they trigger
   on the **reaction queue**, sorted by level (see [Precedence Graph](precedence-graph.md)).
5. Execute reactions in level order. A reaction that sets an output makes downstream reactions
   triggered at the same tag. They always have a higher level, so they are inserted after it.
   A reaction that calls `schedule` puts an event on the event queue, never on the reaction queue.
6. When the reaction queue is empty, reset all port presence, and go to step 2.

Multithreaded execution: worker threads take reactions of the same level in parallel. A reaction
runs only after all reactions it depends on have run, or it is known that they will not run at
this tag. Current C schedulers (NP, GEDF_NP, adaptive) process one level at a time; this barrier
is stricter than the semantics needs. Details: [LF Schedulers](../scheduling/lf-schedulers.md).

## Ports: presence, values, overwriting

- A port is either **present** with a value at a tag, or **absent**. Test with `x->is_present`
  (C), `x.is_present` (Python), `ctx.get(&x)` (Rust), `x.get() !== undefined` (TS).
- Setting an output (`lf_set(y, v)` in C) makes it present at the current tag.
- If one or more reactions set the same output several times at one tag, downstream sees only the
  last value. Because reaction order is fixed, the "last" value is deterministic. Example: two
  timer reactions writing `y` produce 1, 0, 1, 0, ... every run.
- A reaction can test whether an output was already set at this tag, like an input.
- Reading an absent input is target-specific. In C, inputs are **persistent**: the value is the
  last received value, or zero/NULL. Assumption: a Scala DSL should not copy this; an `Option` or
  a presence check is safer.
- Inputs are immutable by default. `mutable input` allows a reaction to modify the value. The code
  generator inserts a copy if other readers exist.
- A container reaction can write a child's input (`-> i.x`) and read a child's output
  (`reaction(s.y)`). This is how a parent drives and observes children.

## Determinism argument in short

The value of every port at a tag is a function of the values at earlier tags and the static
reaction order:

- each reaction sees only its declared inputs, which are complete before it runs (precedence graph);
- reactions of one reactor never overlap and run in declaration order (state is race-free);
- no two reactors share state;
- every event has a tag, and tags are processed in order.

So the result does not depend on thread interleaving. For a formal treatment, see
[Deterministic Concurrency](../determinism/deterministic-concurrency.md) and
[Reactor Papers](../determinism/reactor-papers.md) (Lean formalization: lf-lang/reactor-model).

## Startup, shutdown and termination

- `startup` occurs at the first tag (start time, microstep 0). It is simultaneous with timers of
  offset 0. A `startup` trigger is equal to a timer with no offset and no period.
- `shutdown` occurs at the **final tag**. All reactions triggered at the final tag run in normal
  precedence order, including downstream reactions of shutdown outputs. Events scheduled for
  later tags are discarded. Then the program exits.
- Four ways to stop:
  1. **Timeout**: target property `timeout: 10 s` or `--timeout`. The final tag is (start+timeout, 0).
  2. **Starvation**: the event queue is empty after a tag and no physical action exists and
     `keepalive` is false. Any periodic timer prevents starvation. Not implemented for federations in LF (handbook,
     Termination). lfc's `FedGenerator` sets `keepalive` for every federate, so federates never starve;
     lfs does the same for a federated LF program since 2026-12-06. A DSL federation without
     `keepalive` ends a federate when its queue is empty and no input can still arrive
     (`Engine.Coordinator.noMoreInput`; documented deviation, see
     [Federation Implementation](../project/federation-implementation.md)).
  3. **Stop request**: `lf_request_stop()`. The current tag completes. The final tag is the next
     microstep (t, m+1). `shutdown` reactions run there. In federations the RTI negotiates the stop
     tag (STOP_REQUEST / STOP_GRANTED; the maximum of the replies wins).
  4. **External signal** (Ctrl-C, kill): immediate stop. Federates resign from the RTI.
- Messages on physical connections (`~>`) near the timeout are likely lost: their tag can be
  after the final tag.
- Consequence of "events after the stop tag are discarded" (`lf_schedule_trigger`) plus the
  starvation check of `_lf_next_locked`: with a timer of period 10 ms and a timeout of 25 ms,
  the timer event at 30 ms is rejected, the queue is empty after 20 ms, and the run starves at
  (20 ms, 1), before the timeout. This project does the same (checked first-hand 2026-12-06,
  feature 008 scenario "with a timeout, the run starves after the last event before it").

## Notes for a Scala 3 embedded DSL

These are design observations, not LF facts.

- The static parts (ports, reactions with trigger/source/effect sets, connections) must be known
  before execution. An embedded DSL can build them in an assembly phase, then freeze the graph,
  then compute levels. This is the same split as reactor-cpp (assembly, then execution).
- Declared effects can be encoded as capabilities: the reaction body receives a context that only
  contains handles to declared ports and actions. Scala 3 context functions or a typed record of
  handles can give the same scoping guarantee that the LF code generator gives.
- "Last write wins" plus fixed reaction order means outputs can be stored in plain mutable
  slots per tag. No locks are needed inside one reactor, because reactions of one reactor never
  overlap.
- State variables must stay private to one reactor. Sharing a mutable object through a port value
  breaks determinism (C target warns about this). Prefer immutable message types.
- Time should be a `Long` of nanoseconds plus an unsigned-int microstep, to match LF.
  See [Scala Design Options](../project/scala-design-options.md).

## See Also

- [Lingua Franca](lingua-franca.md)
- [Actions and Timers](actions-and-timers.md)
- [Precedence Graph](precedence-graph.md)
- [LF Advanced Features](lf-advanced-features.md)
- [Logical Time](../determinism/logical-time.md)
- [Deterministic Concurrency](../determinism/deterministic-concurrency.md)
- [Reactor Runtimes](../scheduling/reactor-runtimes.md)
- [Models of Computation](../concurrency/models-of-computation.md)
- [Scala Design Options](../project/scala-design-options.md)
