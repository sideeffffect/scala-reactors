# Federation and Decentralized Coordination

A **federation** is a distributed reactor program. Each top-level instance is a **federate**. A
federate runs as its own program, on its own host. Values cross between federates only through
**links**. A link keeps the tag: the receiver sees a value at the sender's tag plus the `after`
delay. In **decentralized** coordination the federates send messages directly to each other. A
federate waits for its inputs up to its **maxwait**. A message that comes later is **tardy**.

| Artefact | Path |
|---|---|
| Spec | [`features/016-federation-decentralized/016-federation-decentralized.allium`](016-federation-decentralized.allium) |
| Scenarios | [`features/016-federation-decentralized/federation-decentralized.feature`](federation-decentralized.feature) |
| Code | `modules/core/src/reactors/Federation.scala` (`Federation`, `Federate`, `link`, `Codec`), `FederateLink.scala`, `Engine.scala` (`Coordinator`), `LfOptions.scala` (`federationRole`, `federateIndex`); drivers `runFederation`, `runFederate` in `modules/runtime-typelevel/src/reactors/typelevel/Runtime.scala` and `modules/runtime-zio/src/reactors/zio/Runtime.scala` |
| Steps | `modules/features/test/src/reactors/features/steps/FederationSteps.scala` |
| Wiki | [Federation Implementation](../../wiki/project/federation-implementation.md), [Federated Execution](../../wiki/scheduling/federated-execution.md), [Maxwait Coordination Patterns](../../wiki/scheduling/maxwait-patterns.md) |

Related features: [017 Centralized coordination](../017-federation-centralized/017-federation-centralized.md) (the RTI, stop
consensus), [018 Transports](../018-transports/018-transports.md), [019 Feature interplay](../019-feature-interplay/019-feature-interplay.md).

## Declaring a federation

```lf
target C { coordination: decentralized }
federated reactor Pipeline {
  src = new Source()
  relay = new Relay() at 10.0.0.2
  @maxwait(10 ms) sink = new Sink()
  src.out -> relay.in
  @absent_after(2 ms) relay.out -> sink.in after 5 ms
}
```

```scala
final class Pipeline extends Federation(Coordination.Decentralized):
  val src   = Federate(Source())
  val relay = Federate(Relay(), at = Host("10.0.0.2"))
  val sink  = Federate(Sink(), maxwait = Some(10.ms))   // None = forever (the default)
  override def children = Vector(src, relay, sink)
  override def connections = Vector(
    link(src.out(_.out), relay.in(_.in)),               // needs a given Codec[Int]
    link(relay.out(_.out), sink.in(_.in), after = Some(5.ms), absentAfter = 2.ms)
  )
```

- A federate's ports are reachable only through `out(_.port)` and `in(_.port)`. A plain
  `~>` between two federates is an assembly error ("use `link`").
- A link needs a `Codec[T]` at compile time. Givens exist for `Int`, `Long`, `Double`, `Boolean`,
  `String` and `Unit`; `Codec.via` builds one through another type.
- A plain `run` of a federation is an error. Use `runFederation` (all federates and the RTI in
  one process) or `runFederate` (one federate).

```mermaid
flowchart LR
  subgraph src [federate src]
    S[Source]
  end
  subgraph relay [federate relay]
    R[Relay]
  end
  subgraph sink [federate sink, maxwait 10 ms]
    K[Sink]
  end
  S -- "link, Codec[Int]" --> R
  R -- "link after 5 ms, absent_after 2 ms" --> K
```

## When a federate may start a tag

A federate may start tag g = (t, m) when every input is **known** up to g minus one microstep: a
message at or after that tag came, or the sender said "absent" (reactor-c `lf_wait_until_time`).
The input's status at g itself is settled inside the tag. In real time it may also start when physical time passes
t + maxwait, whatever its inputs. At the start tag it does not wait: the inputs are known below
the start (reactor-c skips the STA there).

Inside a started tag, a link input read at a level must be known, or physical time must pass its
deadline t + maxwait + absent_after. Then the input is assumed absent (reactor-c STAA thread).
`absent_after` defaults to 0, as in LF. It is not reduced by the link's `after`: LF's generator
(`FedASTUtils.findMaxSTAA`) uses the attribute as it is; the reactor-c comment that says the
delay is subtracted is stale. So maxwait 0 with absent_after 300 ms starts each tag at once and
still waits up to 300 ms inside it for a link with `after 300 ms` (a scenario where each message
reaches the sink 150 ms after its tag's time; with the old subtraction every message was tardy). The scenario reads when each message reached the sink: one that came before the end of
the wait must be on time, and at least one must come inside its tag. A loaded machine can deliver
a message after the wait; that message may then be tardy, and the check does not fail on it.
With 45 ms per hop and 60 ms (30 ms of slack) loaded runs saw tardy messages (2026-12-07).

At a stop tag from a stop request (microstep > 0) the wait inside the tag is 0, as the reactor-c
STAA thread: an input still unknown there is assumed absent at once, also with maxwait forever,
and a message for that tag that comes later is lost. Starting that tag still waits as usual. The
stop tag of a timeout (microstep 0) keeps the wait, and so does fast mode.

```mermaid
sequenceDiagram
  participant S as sender
  participant R as receiver (maxwait forever)
  Note over S,R: stop granted at (1 us, 1)
  S->>R: 42 at (1 us, 0)
  R->>R: starts (1 us, 1): inputs known up to (1 us, 0)
  R->>R: input unknown at (1 us, 1): absent at once; ends
  S--xR: 42 at (1 us, 1), 50 ms late: lost
```

```mermaid
stateDiagram-v2
  [*] --> Waiting: next event at tag g
  Waiting --> Running: every input known up to g − 1 microstep
  Waiting --> Running: real time and physical ≥ t + maxwait
  Running --> Running: link input known at g,\nor physical ≥ t + maxwait + absent_after\n(then assumed absent)
  Running --> [*]: tag done; outputs sent per level
```

| maxwait | Fast mode | Real time |
|---|---|---|
| forever (`None`, default) | waits for all inputs | waits for all inputs: deterministic; blocks if a sender dies |
| `d` | ignored (forever) | waits at most d past the tag's time; later messages are tardy |
| `0` | ignored (forever) | does not wait; any latency makes messages tardy |

### Horizons on demand

A sender with a physical path to an output (or behind such a federate) has a horizon that grows
with its clock alone: no event of its physical source can reach the output before clock + least
delay - 1 ns. Nobody needs that horizon until a receiver waits for it. So a waiting receiver
**pulls**: it sends `Pull(link, needed)` to the sender, once per needed tag. The sender
republishes its horizons at once. If its physical floor is still too low, it arms one republish at
the physical time when the floor reaches the needed tag. It passes the pull on to its own incoming
links (the horizon of its output can wait for them too). Links without a physical path upstream
are never pulled: their horizons grow only with logical progress, which publishes them anyway.
Fast mode reads no clock and never pulls.

```mermaid
sequenceDiagram
  participant P as sender (idle, physical action, min delay 0)
  participant R as receiver (timer 10 ms, maxwait forever)
  Note over R: next tag 30 ms; link known below 29.6 ms
  R->>P: Pull(link, 30 ms)
  P->>R: Known(link, clock - 1 ns) (now)
  Note over P: floor reaches 30 ms at clock 30 ms + 2 ns: republish armed
  P->>R: Known(link, 30 ms + 1 ns)
  R->>R: starts 30 ms
```

A 5 ms heartbeat did this before (decision 2026-12-07). In 100 ms with an idle sender it sent 24
horizons; with a receiver that waits only at the timeout tag, pulls send 6. A receiver that ticks
every 10 ms runs every tick and then stops the federation at its 100 ms tick; the idle sender never
ends on its own, so without pulls and heartbeat the receiver blocks at its 10 ms tick for good
(scenarios, without a timeout). An older check ("each tick within 40 ms of its physical time")
measured the receiver's lag behind the clock, which CPU load alone can exceed (2026-12-07, load
average 50 to 100 on 16 CPUs); the run without a timeout does not depend on load.

An input with no reaction still counts: LF makes a network input action for every connection
(`FedASTUtils`), and reactor-c `lf_wait_until_time` checks all of them. In LF
`DisconnectedInput.lf` (a ↔ b, a has no reaction to its input) a waits at 25 ms for its input from
b, and b sends only when a sends: with maxwait forever the decentralized federation blocks after
tag 0, in reactor-c and here (LF tests this program only centralized). With `@maxwait(10 ms)` on
a, a starts each tag 10 ms late and the run reaches its timeout with the twin's trace.

## Tardy messages

A message for a tag the receiver has already passed is tardy. Tags compare as whole (time,
microstep) pairs (reactor-c `lf_tag_compare`): a message for (10 ms, 0) is tardy when the receiver
is at (10 ms, 1). A message for the current tag is on time while that port's status at the tag is
unknown and its readers have not run (reactor-c `handle_message_now`); else it is tardy too.

The runtime delivers a tardy message one microstep after the later of the current tag and the
port's last known status tag (reactor-c `handle_tagged_message`). Two tardy messages that come in
one tag take the next two microsteps. The receiving port knows the intended tag. A reaction with a
`.tardy { }` handler runs the handler instead of its body.

```scala
Reaction[S]
  .on(in)
  .effects(seen, late)
  .tardy((s, v) => (s, late := v.intendedTag(in).get.relativeTo(v.startTime).time))
  .apply((s, v) => (s, seen := v.get(in)))
```

```mermaid
sequenceDiagram
  participant Src as relay (sender)
  participant Net as network (60 ms)
  participant Sink as sink (maxwait 0)
  Src->>Net: Msg for (10 ms, 0)
  Note over Sink: physical ≥ 10 ms + 0: start (10 ms, 0),<br/>input assumed absent
  Net->>Sink: Msg for (10 ms, 0) arrives at 70 ms
  Note over Sink: tardy: delivered at (current, +1),<br/>tardy handler sees intended (10 ms, 0)
```

A scenario pins the microstep case. The sink works 100 ms in each of the microsteps (10 ms, 0),
(10 ms, 1) and (10 ms, 2), with maxwait 0. A message for (10 ms, 0) with 150 ms latency comes
during (10 ms, 1). It is delivered at (10 ms, 2), and the tardy handler sees intended (10 ms, 0).

```mermaid
sequenceDiagram
  participant Src as src (timer at 10 ms)
  participant Sink as sink (maxwait 0, 100 ms per microstep)
  Src->>Sink: Msg for (10 ms, 0), 150 ms latency
  Note over Sink: (10 ms, 0) from 10 ms: input assumed absent
  Note over Sink: (10 ms, 1) from 110 ms: Msg comes at 160 ms
  Note over Sink: (10 ms, 0) precedes (10 ms, 1): tardy,<br/>delivered at (10 ms, 2)
```

Ported LF tests with microsteps across links: `DistributedLoopedAction.lf` (ten values per time
in superdense time; break 40 ms here instead of 400 ms) and `DecentralizedMicrosteps.lf` (a
zero-delay cycle through four federates, one microstep per round, stop at (0, 5)). Both give the
trace of the program without federates, in fast mode and in real time; in real time
`DecentralizedMicrosteps` may lose the inputs of its stop tag (0, 5), as upstream (LF checks "at
least 5" rounds), so there the trace before the stop tag is the twin's. If only some of the four
inputs arrive in time, Gather sees a missing input at (0, 5): LF's Gather then exits with an error
(`lf_print_error_and_exit`), a race its own comment admits ("we can't count on communication
completing"; upstream deprecates the test for `DecentralizedMicrostepsMW.lf`, which has the same
check). The port reports a fault there, and the scenario accepts it only at the stop tag.

### Handled or passed down

A reaction triggered by a tardy input runs its `tardy` handler, if it has one. The ports the
handler writes are on time downstream: reactor-c resets `is_STP_violated` before it schedules the
outputs. A reaction without a handler runs its body and reports the tardy message on stderr. The
ports it writes pass the violation down, so a downstream reaction with a handler runs that handler
(reactor-c `schedule_output_reactions`, only in decentralized coordination).

```mermaid
flowchart LR
  M[tardy message] --> R{reaction has<br/>a tardy handler?}
  R -- yes --> H[handler runs] --> O1[outputs on time]
  R -- no --> B[body runs,<br/>stderr report] --> O2[outputs tardy] --> D{downstream<br/>has a handler?}
  D -- yes --> DH[downstream handler runs]
  D -- no --> DB[downstream body runs]
```

Two scenarios check both branches with an outer reactor around an inner one: the outer handler
runs and the inner reaction gets an on-time value, or the outer body runs and the inner handler
runs.

Ported LF tests about tardy messages and maxwait:

- `DistributedLoopedActionDecentralized.lf`: an outer reaction with a handler and an inner one get
  every value on time (twin trace, fast mode and real time).
- `MultipleSTP.lf`: one output linked to two inputs with `absent_after(20 ms)`; no handler runs.
- `STPParameter.lf`: a receiver with maxwait 50 ms and its own timer gets 1, 2, 3 and so on,
  without gaps.
- `DecentralizedP2PSTPViolation.lf`: a `@maxwait(0)` federate gets every reply late, in order,
  each at (t, 1) with intended (t, 0); its handler checks the sequence.
- `DecentralizedLagging.lf`: Gather with maxwait 0 and `absent_after(forever)` starts each round
  with its inputs unknown; no message is tardy. Real time only: upstream has no fast mode, and
  in fast mode (maxwait forever, see the deviations) the zero-delay cycle has no null message
  past Gather's tag.

## Physical links

LF `from ~> to after d` between federates is `linkPhysical(from, to, after = Some(d))`; `lfs`
generates it so (feature 023 rule PhysicalLinkKeepsAfter). The
receiver tags each value with its own physical clock at arrival, plus `after`; if that tag is not
later than the current one, the value lands one microstep after the current tag. Such a value is
never tardy. A physical link adds no coordination: the receiver never waits for it (no maxwait, no
`absent_after`, no RTI grant), in both coordinations.

```scala
final class CountPhysical extends Federation(Coordination.Decentralized):
  val c = Federate(Count())
  val p = Federate(Print())
  override def children = Vector(c, p)
  override def connections =
    Vector(linkPhysical(c.out(_.out), p.in(_.in), after = Some(40.ms))) // LF: c.out ~> p.in after 40 ms
```

```mermaid
sequenceDiagram
  participant C as c (timer at 20 ms)
  participant P as p (only a physical input)
  C->>P: Msg, no tag
  Note over P: arrives at physical 21 ms:<br/>tag (21 ms + 40 ms, 0) = (61 ms, 0)
  Note over P: queue empty: waits for input (keepalive)
```

A receiver whose only input is physical stays alive while the sender may still send, because every
federate keeps alive (next section).

## Federates keep alive

lfc turns `keepalive` on for every federate (`FedGenerator`, `CExtension`), also over an explicit
`keepalive: false`. The runtime does the same for every federate, in both coordinations and
whatever `RunConfig.keepalive` says (rule FederateKeepsAlive). A federate with an empty event queue
waits for input: a link message, a physical-link value, or an event of its own physical actions.
It ends only at the timeout, at the tag of a stop consensus, or when the RTI is lost
([018](../018-transports/018-transports.md)). It never ends because its queue is empty.

```mermaid
stateDiagram-v2
  [*] --> Running
  Running --> Waiting: event queue empty
  Waiting --> Running: link message, physical-link value, own physical action
  Running --> Ended: final tag (timeout or stop consensus)
  Waiting --> Ended: final tag reached, or the RTI is lost
```

So a federation without a timeout ends only by a stop: `requestStop` in a reaction, or the RTI's
end. Scenario: a source federate whose physical action fires 50 ms after the start, from a thread;
both federates are idle by then; the receiver gets the value and stops the federation.

While it waits, a centralized federate still publishes its next event tag (NET) to the RTI, so the
other federates get their grants (without it LF `PingPongDistributed.lf`, centralized, hung at the
stop consensus).

Ported LF tests, in real time and both coordinations: `DistributedCountPhysical.lf` (value after
its send time plus the latency), `DistributedCountPhysicalAfterDelay.lf` (`after 40 ms`; the
receiver stops on receipt, one microstep after the value), `PingPongDistributedPhysical.lf` (ten
round trips, then both stop), `DecentralizedP2PUnbalancedTimeoutPhysical.lf` (a 10 us clock; the
receiver gets 1, 2, 3, ... without gaps) and `DistributedLoopedPhysicalAction.lf` (a logical link
fed by a physical action keeps the sender's tags; 2 bursts of 10 values in 100 ms). Times are
scaled down by 10, except the timeout of `DistributedCountPhysical.lf`: it stays 1 s, so a sender
that a loaded machine delays by up to 970 ms still gets its value tagged before the timeout (with
100 ms a loaded run lost it, 2026-12-07).

## Driving a federate from outside

`Runtime.startFederate(asm, i, cfg, transport)` starts one federate in the background. Its handle
comes later: the RTI sends the start time only when every federate has said hello. So in one process,
start them all before you wait for one.

```scala
// Typelevel: Resource[IO, IO[Running]]
Runtime.startFederate(asm, i, cfg, t).use(_.flatMap(run => run.schedule(sensor.a, 42) *> run.join))
// ZIO: Resource[Async[Running]]
Runtime.startFederate(asm, i, cfg, t).use { started =>
  val run = started.block
  run.schedule(sensor.a, 42)
  run.join.block
}
```

`Running` is the same as for a plain program ([007](../007-physical-actions/007-physical-actions.md)),
with two differences: `schedule` takes only actions of this federate, and `stop` asks the whole
federation to stop ([017](../017-federation-centralized/017-federation-centralized.md)).

If you release a federate before its end, also while it waits for the start time, it sends `Failed`
to the RTI ([018](../018-transports/018-transports.md)). So the others do not wait for it.

## Process roles

A generated `main` of a federation runs all federates and the RTI in one process by default.
`--rti` runs only the RTI; `--federate <index|name>` runs one federate (over TCP). The other flags
(`-f`, `-o`, `-k`, `-w`, `--trace`) stay. `--rti` with `--federate` is an error; `--federate`
needs a value; an unknown name lists the federates.

## Rules

- **PlainConnectionBetweenFederatesRejected**: a plain connection between two federates is an
  assembly error.
- **PlainRunOfFederationRejected**: a federation runs only through the federated runners.
- **LinkKeepsTheTag**: on a logical link the receiver sees the value at the sender's tag plus
  `after`.
- **TagStartsAfterMaxwait**: in real time, with a finite maxwait, a federate starts tag g once
  physical time passes g.time + maxwait, whatever its inputs.
- **UnknownInputAssumedAbsent**: inside the tag, an input still unknown at
  t + maxwait + absent_after is assumed absent (no subtraction of `after`).
- **InputAbsentAtRequestedStopTag**: in real time, at a stop tag from a stop request
  (microstep > 0), an unknown input is assumed absent at once (reactor-c STAA thread waits 0). A
  value sent 50 ms late at (1 us, 1) is lost there; in fast mode, and at the timeout's stop tag
  (1 us, 0), it comes on time.
- **TardyMessageDeliveredLate**: a message for a passed tag (tag order), or for the current tag
  after its port is resolved, is delivered one microstep after the later of the current tag and
  the port's last known status, with its intended tag; the `tardy` handler runs.
- **TardyHandledOrPassedDown**: a reaction with a `tardy` handler runs it and its outputs are on
  time; one without runs its body, and its outputs pass the violation down.
- **PhysicalLinkTagsAtArrival**: a value on a physical link gets the receiver's physical clock at
  arrival plus `after` (or current + 1 microstep); never tardy.
- **PhysicalLinkNeverBlocks**: a physical link input is never waited for.
- **HorizonOnDemand**: a receiver that waits on a link pulls the horizon it needs; the sender
  republishes now and when its physical floor reaches the tag. Not in fast mode (requires 1), and
  not on a link with no physical path upstream (requires 2).
- **FederateKeepsAlive**: every federate keeps alive (as lfc): with an empty queue it waits for
  input and ends only at the timeout, a stop consensus or a lost RTI.
- **FederateDrivenFromOutside**: the outside schedules physical actions of a federate; an action of
  another federate fails.
- **ReleasedFederateFails**: a federate released before its end is cancelled and sends `Failed`.
- **ProcessRoleFromFlags**, **FederateSelected**: the role flags of a generated `main`.

Invariants:

- **CodecRoundTrip**: the receiver reads the value the sender wrote.
- **DecentralizedEqualsTwin**: with maxwait forever or in fast mode, the federation gives the
  trace of the program without federates, and every federate ends at the twin's final tag. In
  real time, the inputs at a stop tag from a stop request may be absent (the rule above): there
  the federation runs a subsequence of the twin's reactions. With deadline priority, a reaction
  with a deadline at level 1 runs before an independent one at level 0, and waits for the link it
  reads first: before a batch, every link read at or below the level of the highest-priority
  reaction must be known (`Scheduler.ready`, `headLevel`); with only the lowest triggered level it
  ran without its input.
- **TardyNotBeforeIntended**: a tardy message is handled after its intended tag (tag order).

## Deviations from upstream

- **Fast mode ignores maxwait.** In this runtime fast mode never reads the physical clock, so a
  finite maxwait has no meaning there; it acts as forever. Fast-mode runs are then exact (a
  scenario checks that no message is tardy). Upstream maxwait is defined only against the
  physical clock.
- **Tardy under a supervisor.** Without a handler, LF and this runtime run the body and report the
  tardy message on stderr. Under a supervisor (no upstream) the message is also a `Fault.Tardy`
  ([Feature interplay](../019-feature-interplay/019-feature-interplay.md)).
- **Horizons instead of STA expiry.** Decentralized federates also publish `Known(e, h)` horizons
  (null messages, Chandy–Misra) at the end of each tag and on demand (`Pull`, own frame). reactor-c
  relies on STA/maxwait expiry and `PORT_ABSENT` only. This adds traffic but not behaviour: the
  tags and values are the same. Pulls replace a fixed 5 ms heartbeat, which had no derived period
  and sent traffic when no receiver waited.
- **Default maxwait is forever**, as reactor-c since PR #583 (2026-06-06). Older papers say 0.
- **No clock synchronization.** All nodes share one host clock in the tests. LF has PTP-like
  synchronization with the RTI.
- **Last known status by queue.** reactor-c bumps a tardy message past the port's
  `last_known_status_tag`. This engine bumps it past queued events of the same port (`pileUp`).
  Links are FIFO and a link's intended tags only grow, so both give the same tag.
- **Intended tag downstream.** A port written by a reaction that ran on a tardy input without a
  handler also reports the intended tag (`intendedTag`). reactor-c sets `intended_tag` only on the
  network input port.
- **`DistributedNetworkOrder.lf` not ported.** It sends two messages at one tag through
  `lf_send_tagged_message` in a reaction body, into one port. This API has no such call, and two
  links into one port are an assembly error. Same-tag collisions of tardy messages are covered by
  `pileUp` (the scenario with two tardy messages in one tag).
- **Codec at compile time.** LF serializes by the target type (C structs, protobufs); here a
  link needs a `Codec[T]` given, so a missing codec is a compile error.
- **Slow bodies are a cost of the platform.** Bodies are pure: a body cannot sleep (LF
  `lf_sleep`). A slow body is a cost of the platform (`BodyTime.Virtual`, by fqn), which the
  federate's driver waits in real time after the body. The federations `SlowAtRequestedStop` and
  `SlowAtTimeout` (50 ms at 1 us), `BusyMicrosteps` (100 ms per microstep) and
  `DecentralizedP2PSTPViolation` (20 ms in the body and in the tardy handler, LF 250 ms) run with
  such costs.
