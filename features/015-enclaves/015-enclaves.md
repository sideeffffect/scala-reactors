# Enclaves

An enclave is a part of one program that runs **in parallel** with the rest. It has its own
event queue, logical clock and scheduler, on its own thread or fiber. So a slow enclave does not
block the others. A local coordinator (like the RTI of a federation) lets an enclave start a tag
only when no other enclave can still send it a message for that tag. So the result is the same
as without enclaves.

| Artefact | Path |
|---|---|
| Spec | [`features/015-enclaves/015-enclaves.allium`](015-enclaves.allium) |
| Scenarios | [`features/015-enclaves/enclaves.feature`](enclaves.feature) |
| Code | `modules/core/src/reactors/Model.scala` (`Child(r, enclave = true, maxwait = ...)`, `Bank(n, enclave = true)`, `Child.named`); `Assembly.scala` (enclave ids, cross edges, checks); `Engine.scala` (`Coordinator`: `canProcess`, `begin`, `noMoreInput`, `completed`, `eot`, `maxwaitPassed`; `Scheduler`: `deliverRemote`, `flushRemote`, wake signal) |
| Wiki | [Runtime Implementation](../../wiki/project/runtime-implementation.md) (Enclaves), [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md) (Enclaves), [Federated Execution](../../wiki/scheduling/federated-execution.md), [Maxwait Coordination Patterns](../../wiki/scheduling/maxwait-patterns.md) |
| Sources | [reactor-c `lf_request_stop` and C enclave tests](../../raw/runtimes/2026-12-02-reactor-c-enclave-stop.md); "Timing Enclaves for Performance in Lingua Franca", FDL 2024 |

## Declaring an enclave

```scala
final class Main extends Stateless:
  val s = Child(Src(), enclave = true)                          // LF: @enclave s = new Src()
  val k = Child(Snk(), enclave = true, maxwait = Some(20.ms))   // LF: @enclave @maxwait(20 ms) k = new Snk()
  override def children = Vector(s, k)
  override def connections = Vector(
    s(_.out) ~> k(_.in),                // a connection between enclaves
    (k(_.out) ~> s(_.in)).after(10.ms)  // a cycle needs a delay
  )
```

A reaction may only use ports of its own enclave. Values cross enclaves through connections.

| Connection | Delivered at (sender tag (t, m)) |
|---|---|
| no `after` | (t, m): same tag (C `ConnectionNoDelay`) |
| `after 0` | (t, m + 1) |
| `after d` | (t + d, 0) |
| `~>` (physical) | (physical time at arrival, 0), as a physical action ([007](../007-physical-actions/007-physical-actions.md)) |

A physical connection is **no upstream**: lfc leaves it out of the enclave graph, and so does
the coordinator here. The receiver never waits for the sender. So a sender that blocks in a
reaction does not delay the receiver (C `EnclaveBlockingReaction`: the main enclave ticks every
100 ms within a 300 ms deadline while the other enclave sleeps 500 ms per reaction).

## Coordination

Each enclave publishes its **next event tag** (NET) and its **last completed tag** (LTC). The
coordinator computes for each enclave its **earliest output tag** (EOT): a fixed point of
`min(NET(u), EOT(upstream of u) + delay)`. In real time an enclave with physical sources
(physical actions, watchdogs) has the floor (now, 0).

```mermaid
flowchart TD
  want["enclave me wants to start tag t"] --> check{"for every input connection<br/>from u with delay d"}
  check --> done{"u is done?"}
  done -- yes --> ok
  done -- no --> ltc{"LTC(u) + d ≥ t?"}
  ltc -- yes --> ok
  ltc -- no --> eot{"t < EOT(u) + d?"}
  eot -- yes --> ok["safe for this input"]
  eot -- no --> mw{"maxwait set, real time,<br/>now ≥ t + maxwait?"}
  mw -- yes --> go
  mw -- no --> wait["sleep until a wake:<br/>a message, a new NET/LTC, a timer"]
  ok --> all{"all inputs safe?"}
  all -- yes --> go["start t"]
  wait --> want
```

A message crosses at the end of the sender's tag, before the sender reports the tag as
completed. A waiting enclave **sleeps**: the coordinator wakes only *other* enclaves, only when
NET, LTC or done changed, and after it releases its lock. It does not poll.

```mermaid
sequenceDiagram
  participant S as source enclave
  participant C as coordinator
  participant K as sink enclave
  K->>C: canProcess(100 ms)? upstream S may still send
  C-->>K: no: sleep
  S->>S: tag (100 ms, 0): out = 2
  S->>C: send(value, (100 ms, 0)); completed(100 ms)
  C-->>K: wake
  K->>C: canProcess(100 ms)? LTC(S) ≥ 100 ms
  C-->>K: yes
  K->>K: tag (100 ms, 0): seen = 2
```

## Stop

**Starvation is per enclave.** An enclave with an empty event queue, without keepalive, whose
upstream enclaves cannot send any more, shuts down one microstep after its last tag. The other
enclaves go on (C `ShutdownStarvation2`: one enclave stops at (0, 1), the other at (1 s, 1)). An
enclave without events of its own does not starve while its upstream can still send.

**No starvation before the timeout.** As reactor-c with enclaves, an enclave starves only when
it has no next tag at all. A timeout or a stop request gives every enclave a next tag: the stop
tag. So with a timeout no enclave starves; each one runs its shutdown at the timeout. This holds
for the main enclave too. A program without enclaves still starves before its timeout
([008](../008-startup-shutdown-stop/008-startup-shutdown-stop.md) `Starvation`), as reactor-c without `LF_ENCLAVES`. So the
C tests `PhysicalEnclavedConnection` and `ContainedEnclaveToParent` need no keepalive.

```mermaid
flowchart TD
  E["enclave: tag done, event queue empty"] --> K{keepalive?}
  K -- yes --> W["wait for input or stop"]
  K -- no --> S{"stop tag set?<br/>(timeout or stop request)"}
  S -- yes --> F["run to the stop tag, shutdown there"]
  S -- no --> U{"upstream can still send?"}
  U -- yes --> W
  U -- no --> X["starve: shut down at (t, m + 1)"]
```

`requestStop()` in any enclave stops all enclaves at one tag. In real time that tag is the
maximum tag any enclave started, plus one microstep, and not earlier than the requested tag
(reactor-c `lf_request_stop`). Two enclaves that request stop at 500 ms and at 50 ms both stop at
(50 ms, 1), in real time, as the C test `EnclaveRequestStop`.

**Fast mode: a stop window.** In fast mode the reactor-c rule depends on thread timing: a
free-running enclave may be far ahead when another one requests stop. So in fast mode a stop
requested at tag g takes effect at g delayed by `RunConfig.stopLookahead` (default 0: g plus one
microstep, as `lf_request_stop` in a program without enclaves), and no enclave starts a tag at or
after the earliest tag of another live enclave delayed by `stopLookahead`. A stop acts as an
implicit connection with that delay from every enclave to every other one. The stop tag is then
a function of the program: with lookahead 0, the trace equals the trace without enclaves. A
larger lookahead lets enclaves run further apart (more parallelism) and moves the stop later.

```mermaid
sequenceDiagram
  participant S as stopper (timer 50 ms)
  participant C as coordinator
  participant F as free runner (timer 1 ms)
  F->>C: may I start (50 ms, 0)?
  C-->>F: yes: S's earliest tag is (50 ms, 0)
  F->>C: may I start (51 ms, 0)?
  Note over C: 51 ms is after (50 ms, 0) delayed by 0
  C-->>F: wait
  S->>C: requestStop at (50 ms, 0)
  C-->>S: stop tag (50 ms, 1)
  C-->>F: stop tag (50 ms, 1): shutdown there
```

## maxwait

`Child(r, enclave = true, maxwait = Some(d))` (LF `@enclave @maxwait(d)`) gives decentralized coordination in real time:
the enclave may start tag t once physical time passes t + maxwait, even if an upstream enclave
can still send for t. A message that then comes for a passed tag is delivered one microstep
after the receiver's current tag. For a supervised receiver it is a `Tardy` fault
([Supervision](../013-supervision/013-supervision.md)). A message for a tag after the receiver's last tag is
dropped. Fast mode ignores maxwait. Without maxwait no message is ever late.

The maxwait scenarios run under the virtual clock of the tests, so their outcome is exact: in the
MessageCrosses scenario the sender's body at 50 ms costs 500 ms of virtual time
(`BodyTime.Virtual`), so its only message leaves at 550 ms, after the receiver's shutdown reaction
(its last tag, 120 ms, reached through maxwait); the scenario compares both physical times. The
engine schedules the maxwait wake through the platform (`Platform.wakeAfter`), so the virtual
clock sees it. (Earlier versions slept 200 ms and needed the receiver to lag less than 110 ms, then
held the message with a latch in the bodies, then ran on the real clock with a 400 ms margin.)

## Rules

- **EnclaveStartsTag**: an enclave starts tag t only when every upstream enclave is done, or
  completed a tag that covers t, or cannot send for a tag at or before t (EOT); or, with maxwait
  in real time, when physical time passed t + maxwait. In fast mode also: t is before the
  earliest tag of every other live enclave delayed by `stopLookahead`.
- **MessageCrosses**: a value crosses at the end of the sender's tag, to the tag that the
  connection delay gives; late only when the receiver passed that tag (maxwait).
- **StopAllEnclaves**: in real time, all enclaves stop at the maximum started tag plus one
  microstep.
- **FastStopAfterLookahead**: in fast mode, all enclaves stop at the request tag delayed by
  `stopLookahead`; EnclaveStartsTag keeps every enclave below it.
- **PhysicalMessageCrosses**: a value on `~>` is a physical event in the receiver at its arrival
  time.
- **EnclaveStarves**: an enclave starves alone, at (t, m + 1), only without keepalive, only
  without a stop tag (no timeout, no stop request), and only when no upstream can still send.

Invariants:

- **NoLateMessageWithoutMaxwait**: without maxwait a message is delivered at its intended tag.
- **OneTracePerProgram**: a program gives one trace with or without enclaves, in fast mode and
  real time, and in 100 repeated runs, 8 at a time (this stress test found four coordination
  races; see the wiki). One exception, as in reactor-c: with a timeout, a program that starves
  without enclaves runs to the timeout with enclaves, so its shutdown tag differs.
- **PhysicalConnectionIsNoUpstream**: the coordinator ignores `~>`; a blocking sender does not
  delay the receiver.
- **WaitingEnclaveDoesNotSpin**: an enclave that waits for its upstream uses almost no CPU (a
  1 s run uses less than 100 ms of CPU of application threads; it uses 9 to 13 ms, and
  busy-waiting used 2.8 to 7.9 s).

- **ReactionsStayInOwnEnclave**: assembly rejects a reaction that uses a port of another
  enclave.
- **NoZeroDelayCycleBetweenEnclaves**: assembly rejects a cycle between enclaves without delay.

Ported LF tests (`test/C/src/enclave`): `EnclaveRequestStop`, `PhysicalEnclavedConnection`,
`EnclaveBlockingReaction`, `ShutdownStarvation1`, `ShutdownStarvation2`,
`ContainedEnclaveToParent` (`modules/features/test/src/reactors/features/steps/EnclaveUpstream.scala`).
Variants (not in LF): `ShutdownStarvation1` with a 1 s timeout, with and without enclaves, and
`ShutdownStarvation2` with keepalive and a stop request at 1 s.
The C bodies of `PhysicalEnclavedConnection` (100 ms) and `EnclaveBlockingReaction` (500 ms) call
`lf_sleep`. A pure body cannot sleep, so these two ports run under a virtual clock, where the body
has that virtual cost (`BodyTime.Virtual`). The scenarios with a blocked sender enclave do the
same (an 80 ms cost at 50 ms).

## Deviations from upstream

- **Stop tag in fast mode** (decision 2026-12-07). reactor-c's stop tag, the maximum started tag
  plus one microstep, depends on thread timing in fast mode. Here fast mode bounds every enclave
  by a stop window and stops at the request tag delayed by `stopLookahead`, so the stop tag and
  the trace do not depend on timing. Cost: with lookahead 0 an enclave does not run ahead of the
  earliest tag of another live enclave, so independent enclaves overlap only within one tag.
  Real time keeps the reactor-c rule (there the tag depends on physical time anyway, and a
  window would let a blocking enclave delay an independent one, against
  `EnclaveBlockingReaction.lf`).
- **Coordination is a local RTI with EOT**, as centralized federated execution, not the
  generated connection reactors of reactor-c. Both give the same tags; ours also allows a zero
  delay connection without a cycle at microstep 0 (C `ConnectionNoDelay`).
- **`@maxwait` on an enclave** is an extension: in LF `@maxwait` is for federates of a
  decentralized federation. Here an enclave can use the same decentralized rule; the late
  message is the LF `tardy` case, a `Tardy` fault under a supervisor.

Not a deviation: keepalive is explicit, as in lfc. lfc does **not** turn `keepalive` on for an
enclave connection, although its library reactor `_EnclaveConnection` has a physical action:
`GeneratorBase` checks for physical actions (`GeneratorUtils.accommodatePhysicalActionsIfPresent`)
before `CEnclavedReactorTransformation` adds `_EnclaveConnection` to the program
([raw](../../raw/lingua-franca/2026-12-06-lfc-generator-order-keepalive-enclaves.md)). The C test
`ConnectionNoDelay.lf` confirms it: an enclave connection, no timeout, no keepalive, and the
program ends by starvation. The LF→Scala generator ([023](../023-lf-scala-generator/023-lf-scala-generator.md)) follows
lfc: an enclave connection does not set keepalive.
- **Supervision does not cross enclaves**: a supervised child may not be or contain an enclave.
