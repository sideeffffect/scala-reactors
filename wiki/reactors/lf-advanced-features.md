# LF Advanced Features

> Sources: Lingua Franca handbook (lf-lang.org/docs), snapshot 2026-11-13; lf-lang/lingua-franca grammar, tests and TS generator, commit f98cfbe, 2026-11-25; lf-lang/reactor-c core/threaded/watchdog.c, 2026-11-13; lf-lang/reactor-c core/modal_models/modes.c, commit cce628a, 2026-12-06; lf-lang/reactor-ts src/core/reactor.ts, 2026-10-14; lf-lang/reactor-c core (deadlines, timers, next tag), GitHub main, 2026-12-06
> Raw: [lfc: modes, broadcast, enclave connections and tests](../../raw/lingua-franca/2026-12-06-lfc-modes-broadcast-enclave-sources.md); [Modal models](../../raw/lingua-franca/lf-handbook-modal-models.md); [reactor-c modes.c](../../raw/runtimes/2026-12-06-reactor-c-modes-source.md); [Multiports and banks](../../raw/lingua-franca/lf-handbook-multiports-and-banks.md); [Generics](../../raw/lingua-franca/lf-handbook-generics.md); [Composing reactors](../../raw/lingua-franca/lf-handbook-composing-reactors.md); [Deadlines](../../raw/lingua-franca/lf-handbook-deadlines.md); [Distributed execution](../../raw/lingua-franca/lf-handbook-distributed-execution.md); [Async and await](../../raw/lingua-franca/lf-handbook-async-await.md); [Termination](../../raw/lingua-franca/lf-handbook-termination.md); [Preambles](../../raw/lingua-franca/lf-handbook-preambles.md); [Methods](../../raw/lingua-franca/lf-handbook-methods.md); [LF grammar](../../raw/lingua-franca/lf-grammar-xtext.md); [reactor-c timers, deadlines, next tag](../../raw/runtimes/2026-12-06-reactor-c-timers-deadlines-next-tag.md); [reactor-c deadline priority](../../raw/runtimes/2026-12-06-reactor-c-deadline-priority.md); [reactor-c enclave starvation](../../raw/runtimes/2026-12-06-reactor-c-enclave-starvation.md)

## Overview

On top of the core [Reactor Model](reactor-model.md), LF has: connection delays (`after`, `~>`),
deadlines, modal reactors, multiports and banks, generic reactors, methods and preambles,
`tardy`/STP handlers and `maxwait` for decentralized federations, watchdogs, enclaves,
`lf_async`/`lf_await` (new in 2026), and runtime mutations (TypeScript only). Most of these are
syntactic sugar or controlled escapes from determinism. Each section states the exact semantics
and which targets support it.

## Connection delays

| Syntax | Meaning | Deterministic |
|---|---|---|
| `a.y -> b.x` | Same tag at the receiver. Creates a precedence edge. | yes |
| `a.y -> b.x after 10 ms` | Receiver tag = (t + 10 ms, 0). No precedence edge. | yes |
| `a.y -> b.x after 0` | Receiver tag = (t, m + 1). Breaks causality loops. | yes |
| `a.y ~> b.x` | Receiver tag from the receiver's physical clock at arrival. | no |

- `after` is implemented by an AST transformation into a delay reactor with a logical action
  (see [Precedence Graph](precedence-graph.md)). It is the LF form of a logical execution time
  (LET) interface: parallel stages in a pipeline with `after` delays run concurrently.
- A physical connection does not need timestamps on the wire and, in a federation, bypasses the
  centralized RTI. Near `timeout` its messages can be lost.
- Testing `~>` (feature 003, 2026-12-06): a check "arrives after the sending tag" also passes on a
  runtime that treats `~>` as `after`. A test must separate physical from logical time: a sender
  that is busy for 30 ms at startup (tag `(0, 0)`), then records `physicalTime - startTime` and
  sends; the receiver tag must be at least that time plus the delay, while a direct connection
  from the same sender still delivers at `(0, 0)`. In fast mode the opposite case: a send at
  logical 10 s arrives at `(10 s, 1)`, since physical time is far behind. Mutation check: an
  engine that uses the logical tag for `~>` fails 3 scenarios. Physical time is read when the
  engine commits the sending reaction (after its body), so the busy time counts.
- `after` carries the final value of a tag: two writes at one tag deliver the last one;
  several messages in flight on one connection all arrive, in order (LF `AfterOverlapped.lf`).
- Multicast shortcut: `(a.y)+ -> b1.x, b2.x`. Lists on both sides: `c.y, s.y -> s.x, t.x`; the
  channel counts must match (a warning if not; extra outputs are dropped, extra inputs are absent).
- `serializer "<name>"` (grammar rule `Serializer`) selects the serializer of a federated connection
  (checked against `SupportedSerializers` in the compiler).

## Deadlines

```lf
reaction(x) -> d {=
  printf("Normal reaction.\n");
=} deadline(10 msec) {=
  printf("Deadline violation detected.\n");
  lf_set(d, x->value);
=}
```

- Constraint: the reaction must **start** before physical time exceeds the tag's logical time
  plus the deadline.
- **Lazy check**: the runtime checks only when the reaction is about to run. If violated, it runs
  the handler body instead of the normal body. The handler has the same scope (triggers, sources,
  effects).
- `deadline(10 msec)` without a body: only a scheduling hint. On violation, the normal body runs.
  `deadline(10 msec) {= =}` (empty body) differs: it replaces the body with nothing.
- Checking during execution (C only): `lf_check_deadline(self, invoke_handler)` returns true if the
  deadline has passed. Pattern for anytime computation: loop until it returns true.
- Two roles: (1) priority for GEDF_NP; the deadline is inherited by upstream reactions without
  logical delay; (2) fault handler. Role (2) makes the program **nondeterministic**: the outcome
  depends on execution timing.
- Deadlines can be parameters: `deadline(p)`.
- reactor-c details ([raw](../../raw/runtimes/2026-12-06-reactor-c-timers-deadlines-next-tag.md)):
  - The lazy check is strict and has a zero case: `deadline == 0 || physical > tag + deadline`.
    A deadline of 0 is always violated (test `DeadlineZero.lf`).
  - `lf_check_deadline` is strict too, without the zero case.
  - `lf_update_deadline(self, d)` sets `reaction->deadline` for good (later tags too); the
    inferred deadlines and priorities do not change.
  - Priority: the single-threaded scheduler and GEDF_NP sort by `lf_combine_deadline_and_level`
    (deadline first, then level). `DeadlinePriority.lf`, `DeadlineInherited.lf`,
    `DeadlineWithAfterDelay.lf` check that order through a global variable.
- This project (feature 009): the lazy check with the zero case (fixed 2026-12-06; before, a
  deadline of 0 never fired without lag), `View.deadlineMissed` (LF `lf_check_deadline`; for
  `invoke = true` the body calls the handler itself), `Effects.updateDeadline(d)` and
  `View.physicalNow` (`modules/core/src/reactors/Context.scala`; `Engine.scala` `Ctx`,
  `Scheduler.deadlineOf`). LF `lf_sleep` has no counterpart: execution time is a property of the
  platform, `BodyTime.Virtual(cost)` in tests (`Engine.scala` `BodyTime`). Deadline priority since 2026-12-06
  (`Scheduler.Priority`): triggered reactions run by (inferred deadline, level, reaction order);
  `DeadlinePriority.lf`, `DeadlineInherited.lf`, `DeadlineWithAfterDelay.lf` and
  `DeadlineWithBanks.lf` are ported (shared counter in the probe, as the C global). A slow
  reaction without a deadline no longer makes an independent reaction with one late.
- Tests in the compiler cover deadlines with banks, after delays, zero deadline, and inheritance
  (`DeadlineWithBanks.lf`, `DeadlineZero.lf`, `DeadlineInherited.lf`, ...).

## Modal reactors (C and Python only)

```lf
reactor TwoModes {
  input next: bool
  initial mode One {
    reaction(next) -> reset(Two) {= lf_set_mode(Two); =}
  }
  mode Two {
    reaction(next) -> history(One) {= lf_set_mode(One); =}
  }
}
```

- Exactly one `initial` mode. A mode can contain state, timers, actions, reactions, instances
  and connections. Not ports (ports are reactor-level). Modes cannot nest directly; nest by
  instantiating a modal reactor in a mode. Federated reactors cannot have modes.
- Transitions: a reaction lists the target mode as an effect (`-> Two` means `reset(Two)`;
  `history(Two)` keeps history) and calls `lf_set_mode`. Several writes at one tag: last wins, by
  reaction order.
- Timing: the switch happens after all reactions of the reactor and its contents finish at tag
  (t, m). The new mode's first possible reaction is at (t, m+1).
- **Local time**: timers, actions and delayed connections inside an inactive mode are suspended.
  - `reset` entry: nested modal reactors go back to their initial mode, timers restart from their
    offset, `reset state` variables get their initial value, `reaction(reset)` runs, and pending
    events scheduled from the mode are discarded.
  - `history` entry: pending events are shifted so their remaining delay equals the remaining
    delay at deactivation. Mode-local time advances only while the mode is active.
    Our runtime (property-tested): an event due at (t, m) with t after the deactivation time S1
    happens at (t + S2 − S1, m) after re-entry at S2.
- `startup` inside a mode runs at the first activation of that mode (possibly mid-run).
  `shutdown` inside a mode runs at program end if the mode was ever active, regardless of the
  current mode. So several mode-local shutdown reactions can run.
- State variables are not reset automatically, because they often hold resources from `startup`.
  Use `reset state x: int = 0` or `reaction(reset)`.
- Precedence edges between reactions in different modes of one reactor are omitted
  (`ModalCycleBreaker.lf`: a loop through two modes is no causality loop).
- **One source per mode**: a port may have a source (connection or reaction) in each mode of one
  reactor; LF rejects two sources only when one is outside all modes or both are in the same mode
  (`LFValidator.checkConnection`, [raw](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md);
  `MultipleOutputFeeder_2Connections.lf`). Our `Assembly` counted sources across modes until
  2026-12-06; now `exclusive(chainA, chainB)` (two different modes of one reactor in the chains)
  exempts a pair. All sources of a port are declared in one reactor, so this equals LF's rule.
- reactor-c details (`modes.c`, [raw](../../raw/runtimes/2026-12-06-reactor-c-modes-source.md)):
  every reset transition sets `NEEDS_RESET`, so `reaction(reset)` runs also on the **first**
  entry of a mode; a history transition clears it. `NEEDS_STARTUP` is set while the mode never
  had a startup (`HAD_STARTUP`). Shutdown reactions run for every mode with `HAD_STARTUP`, active
  or not (the mode link is cleared to bypass the activity check). A nested modal reactor inside a
  mode entered with reset goes to its initial mode **with reset**, cascading down. A history
  resume puts the event at `(now + remaining, 0)`, or `(now, m+1)` when nothing remained.
- Our runtime (fixed 2026-12-06): reset reactions on the first reset entry and shutdown of
  inactive modes were missing; both now follow reactor-c. A resumed event with positive remaining
  delay keeps its old microstep (reactor-c: 0); same tags for timers and positive-delay actions.
  Feature: [Modes](../../features/010-modes/010-modes.md). Ported LF tests (scenarios):
  `MultipleOutputFeeder_*`, `ModalStartupShutdown` (`Four -> Four` reset self-transition),
  `ModalAfter`, `ModalCycleBreaker`, `ModalMultiport(Bank)`, `BanksModalStateReset`,
  `concurrent/ModesWithWatchdog` (`modules/features/test/src/reactors/features/steps/ModeUpstream.scala`).

## Multiports and banks

- Multiport: `input[4] in: int`, `output[width] out: int`. Width can be a parameter or
  `widthof(port)`. In C: `in_width`, `in[i]->is_present`, `lf_set(out[i], v)`. A reaction triggered
  by a multiport is triggered by any channel.
- Sparse access (C): `lf_multiport_iterator(in)` / `lf_multiport_next(&i)` visit only present
  channels. The validator also knows a `@sparse` attribute (assumption: a hint for this case).
- Bank: `b = new[4] Destination()`. A parameter named `bank_index` gets 0..n-1. In C, the parent
  sees `c_width` and `c[i].out`.
- Parameters per bank member: `new[4] A(value = {= self->table[bank_index] =})`.
- Nested banks: `parent_bank_index = bank_index` is passed down explicitly.
- Connections flatten channels: bank-major order (b, p). `interleaved(nodes.in)` uses port-major
  order (p, b). `nodes.out -> interleaved(nodes.in)` builds a full mesh where output channel = target
  member and input channel = source member. Not supported in TS and Rust.
- Broadcast: `(a.out)+ -> d.in`. The handbook says the left count must divide the right count,
  but `LFValidator.checkConnection` only warns and lfc (`ReactorInstance.connectPortInstances`)
  repeats the left side with a partial last repetition. Our `Assembly` errored until 2026-12-06;
  now it warns and repeats, as lfc ([Banks and Multiports](../../features/011-banks-and-multiports/011-banks-and-multiports.md)).
- One side of a connection may list several port references (`a1.out, a2.out -> b.in`): their
  channels are concatenated. `after` applies to every channel pair. Channel iteration
  (`lf_multiport_iterator`) is in increasing channel order whatever the write order (`Sparse.lf`).
  13 LF multiport tests are ported as scenarios (`steps/BankUpstream.scala`).
- All connections to one multiport destination must be in one statement.

## Generic reactors

```lf
reactor Delay<T>(delay: time = 0) {
  input in: T
  output out: T
  logical action a(delay): T
  reaction(a) -> out {= lf_set(out, a->value); =}
  reaction(in) -> a {= lf_schedule_copy(a, self->delay, &in->value, 1); =}
}
main reactor { d = new Delay<int>(delay = 100 ms) }
```

- Type parameters apply to ports, actions, state, parameters and methods: `reactor G<T, U, V>`.
- The type is a target-language type. LF does no type checking itself. Type mismatches are found
  by the target compiler (C: by macro expansion; C++/Rust: real generics).

## Methods and preambles

- `method name(x: T): R {= ... =}`: target code with access to state and parameters. Callable from
  reactions and other methods, recursion allowed. `const method` is in the grammar.
- `preamble {= ... =}` at file level or reactor level: target code (includes, helpers). `public` /
  `private` visibility exists in the grammar; C ignores it.
- Preambles are an escape hatch. Global or static variables in a preamble can break determinism.

## Decentralized coordination: maxwait, absent_after, tardy (STP)

Details belong to [Federated Execution](../scheduling/federated-execution.md). Language-level facts:

- `@maxwait(10 ms)` on an instance (formerly STA, "safe to advance"): the federate advances to
  tag g = (t, m) when physical time ≥ t and all inputs are known up to g, or when physical time ≥
  t + maxwait. Default `forever`. The microstep is ignored.
- `@absent_after(d)` on a connection (formerly STAA): how long to wait before assuming an input
  absent.
- `tardy` handler (formerly the STP violation handler, "safe to process"): runs instead of the
  reaction when an input arrives with tag g after the federate already processed tags ≥ g. In C,
  `in->intended_tag` gives the original tag. Without a handler the message is processed at the next
  possible tag (typically one microstep after the last processed) and an error is printed.
  A bodiless `tardy` suppresses the error.
- The grammar still accepts the old forms `STP(d) {= ... =}` and `STAA(d) {= ... =}`.
- TypeScript supports only centralized coordination.

## Watchdogs (C, threaded runtime)

```lf
watchdog watch(1 msec) {= /* handler, runs in a separate thread */ =}
reaction(startup) -> watch {= lf_watchdog_start(watch, 0); =}
reaction(watch) -> watch {= /* logical reaction at the expiry tag */ =}
```

- `lf_watchdog_start(w, extra)` sets expiration = current logical time + timeout + extra.
  `lf_watchdog_stop(w)` disarms it.
- Each watchdog has a thread. It sleeps on **physical** time. If the physical clock passes the
  expiration before the watchdog is restarted or stopped, the thread runs the handler while it
  holds the reactor mutex (so the handler is mutually exclusive with the reactor's reactions).
- The watchdog is also a trigger. The test `Watchdog.lf` expects `reaction(watch)` at logical time
  = start tag time + timeout.
- Most watchdog tests are in `test/C/src/concurrent/failing/`. Treat watchdogs as experimental.
- Exact rule (generated function in `CWatchdogGenerator`): on expiry, lock the environment,
  schedule the trigger at `(expiration, 0)`, or at current tag + 1 microstep if that tag is not in
  the future, then run the handler body. After the handler, expiration = NEVER
  ([raw](../../raw/runtimes/2026-12-02-reactor-c-watchdog.md)).
- The Scala runtime implements watchdogs; see [Runtime Implementation](../project/runtime-implementation.md).

## Enclaves (C, experimental)

- `@enclave` on an instance (`@enclave src = new Src()`) runs it in its own environment.
  Connections to it are replaced by generated connection reactors with an action (like `after`).
  Test `ConnectionNoDelay.lf` shows a zero-delay connection still delivers at microstep 0.
- Each enclave has its own `environment_t` (event queue, scheduler), so a slow enclave does not
  block the others; it is a local analog of a federate. A local RTI coordinates enclaves (see
  [reactor-c Runtime](../scheduling/reactor-c-runtime.md#core-data-structures),
  [Federated Execution](../scheduling/federated-execution.md)). Paper: "Timing Enclaves for
  Performance in Lingua Franca", FDL 2024 ([Reactor Papers](../determinism/reactor-papers.md)).
- `lf_request_stop()` in any enclave stops all enclaves at the max current tag over all
  environments plus one microstep ([raw](../../raw/runtimes/2026-12-02-reactor-c-enclave-stop.md)).
- A physical connection (`~>`) to or from an enclave is **not in the enclave graph**
  (`CEnclavedReactorTransformation`: "the runtime does not need to know about it"). The receiver
  never waits for the sender. `EnclaveBlockingReaction.lf`: the main enclave keeps its 100 ms
  ticks within a 300 ms deadline while an enclave sleeps 500 ms per reaction.
- Every enclave connection goes through the library reactor `_EnclaveConnection`
  (`lib/c/EnclaveConnection.lf`), which declares a physical action. But lfc does **not** turn
  `keepalive` on because of it: `GeneratorBase.doGenerate` calls
  `GeneratorUtils.accommodatePhysicalActionsIfPresent` *before* the AST transformations, and
  `CEnclavedReactorTransformation` adds `_EnclaveConnection` to the program only then. The later
  `CGenerator.accommodatePhysicalActionsIfPresent` only forces the threaded runtime. Evidence: C
  `ConnectionNoDelay.lf` has an enclave connection, no timeout, no keepalive, and ends
  ([raw](../../raw/lingua-franca/2026-12-06-lfc-generator-order-keepalive-enclaves.md)). An earlier
  version of this page (2026-12-06) said the opposite; it was wrong. The Scala DSL and the LF→Scala
  generator both keep keepalive explicit here, as lfc.
- Starvation is per environment (reactor-c `_lf_next_locked(env)` checks `env->event_q`;
  reactor-c commit cce628a, `core/threaded/reactor_threaded.c`). In the Scala port of
  `ShutdownStarvation2.lf` one enclave shuts down at (0, 1) and the other at (1 s, 1).
- With enclaves (`LF_ENCLAVES`), reactor-c starves an environment only when its next tag is
  `FOREVER`. `get_next_event_tag` clamps the next tag to the stop tag, so with a `timeout` no
  enclave starves before the timeout. This is why C `PhysicalEnclavedConnection.lf` and
  `ContainedEnclaveToParent.lf` work without keepalive. `LF_ENCLAVES` is defined only with more
  than one enclave (the main one counts), and then the rule holds for every environment, the
  main one too. Without enclaves, reactor-c starves on an empty queue also with a timeout
  ([raw](../../raw/runtimes/2026-12-06-reactor-c-enclave-starvation.md)). The Scala runtime
  follows this since 2026-12-06 (`Engine.scala` `Scheduler.next`: with `enclaveCount > 1` and a
  final tag, step to the final tag); the two ports run without keepalive, as in C. A side effect,
  also in reactor-c: with a timeout, a program that starves without enclaves runs to the timeout
  with enclaves, so its shutdown tag differs.
- The Scala runtime implements enclaves; see [Runtime Implementation](../project/runtime-implementation.md#enclaves-2026-12-02).
  Feature 015 ports `EnclaveRequestStop`, `PhysicalEnclavedConnection`, `EnclaveBlockingReaction`,
  `ShutdownStarvation1/2` and `ContainedEnclaveToParent`
  (`modules/features/test/src/reactors/features/steps/EnclaveUpstream.scala`). Its no-spin test
  allows 100 ms of CPU of application threads in a 1 s run; it uses 9 to 13 ms (busy-waiting
  used 2.8 to 7.9 s).

## lf_async and lf_await (C and Python, 2026)

- `lf_await(port)` inside a reaction: outputs set so far are released at the current tag; the
  reaction suspends; it resumes at the tag of the next event on `port`; local variables survive.
  Example: request–response with a feedback connection `after 100 ms` reads like a call with
  logical execution time 100 ms.
- `lf_async(action, f, args...)`: calls a blocking function f. With a physical action, the reaction
  resumes at the physical time when f returns. With a logical action of min_delay d, it resumes at
  exactly current time + d (if f is slower, logical time is held there until f returns).
- Implementation: the worker thread leaves the pool; a new worker replaces it; on resume the
  thread rejoins. Requires the threaded runtime with NP or GEDF_NP; GCC/Clang only.
- Caveats: other reactions of the same reactor can run while one is suspended and can change state
  variables; triggers of a suspended reaction at intervening tags are dropped; the function in
  `lf_async` can run concurrently with the reactor's reactions; avoid in modal reactors; at stop,
  suspended calls return at the stop tag after `shutdown`.
- This is the LF answer to "stack ripping". It weakens the "reactions are atomic" rule on purpose.

## Mutations (TypeScript only)

- The grammar accepts `mutation(triggers) -> effects {= ... =}` in place of `reaction`.
- Only the TypeScript generator uses it (`addMutation` in reactor-ts). A mutation runs in a
  `MutationSandbox` that adds `connect`, `disconnect`, `delete` and `getReactor` to the normal
  reaction API. Each new reaction depends on the previous reaction or on the last mutation, so
  mutations of a reactor run before its reactions. A reactor created at run time gets a priority
  after its container's last mutation.
- reactor-ts rejects a new connection that would change the causal effect of the mutation that
  creates it (`MUTATION_CAUSALITY_LOOP`).
- Other targets have no runtime topology change. Open issue lf-lang/lingua-franca#259 ("Combinators
  and Mutations", open since 2021).
  Status in reactor-cpp/reactor-ts and why mutations are hard: [Dynamism, Location Transparency
  and Supervision](../concurrency/dynamism-location-supervision.md). The Scala runtime's design:
  [Mutations in the Scala Runtime](mutations.md).

## Other annotations and keywords

- Attributes seen in the validator: `@enclave`, `@transient` (federate may join/leave, C and Python),
  `@maxwait`, `@absent_after`, `@sparse`, `@max_pending_events` (uC), `@fast`, `@timeout`,
  `@keepalive`, `@platform`, `@language` (Polyglot), `@label`, `@icon`, `@layout`.
- `realtime` is a reactor modifier in the grammar. The compiler only formats and compares it
  (ToLf, IsEqual). No generator use was found. Assumption: reserved for future real-time work.
- `at host:port` on federated instances sets the deployment host.

## Notes for a Scala 3 embedded DSL

Design observations, not LF facts.

- `after` can be a library combinator: a delay reactor with one logical action, exactly as LF does.
- Banks and multiports map well to `Vector` of ports plus index arithmetic. The `interleaved`
  permutation is a transpose of (bank, channel) indices.
- Generic reactors are free in Scala (type parameters). This is an area where Scala is better
  than the C target, which has no type checking across connections.
- Modes need mode-local time: every timer and action must know its enclosing mode chain and a
  time offset. This is the most complex feature to add later. Leave it out of a first version.
- `lf_await` maps to a suspended fiber (cats-effect) that waits on a per-port signal, but only if
  the scheduler treats the suspended reaction as finished for the current tag. This is a research
  question for this project.

## See Also

- [Reactor Model](reactor-model.md)
- [Actions and Timers](actions-and-timers.md)
- [Precedence Graph](precedence-graph.md)
- [Lingua Franca](lingua-franca.md)
- [Federated Execution](../scheduling/federated-execution.md)
- [LF Schedulers](../scheduling/lf-schedulers.md)
- [CAL Theorem](../determinism/cal-theorem.md)
- [Scala Design Options](../project/scala-design-options.md)
- [Maxwait Coordination Patterns](../scheduling/maxwait-patterns.md)
- [Logical Execution Time](../concurrency/logical-execution-time.md)
- [Reactors as a Deterministic Coordination Layer](deterministic-coordination-layer.md)
