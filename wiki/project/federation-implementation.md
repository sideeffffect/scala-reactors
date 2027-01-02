# Federation Implementation

> Sources: First-hand implementation and tests, 2026-12-06; feature scenarios 016-018 and 029, 2026-12-06; reactor-c (lf-lang) `federate.c` and `rti_common.c` at commit cce628a, 2026-12-06; sibling PR #4 (deterministic supervision), 2026-12-06; pull-on-demand implementation and measurements, 2026-12-07; fast-mode loop recheck against `origin/main`, 2026-12-29
> Raw: [reactor-c federate.c: decentralized](../../raw/distributed/2026-12-06-reactor-c-federate-c-decentralized.md); [reactor-c rti_common.c: grants](../../raw/distributed/2026-12-06-reactor-c-rti-common-c-grants.md); [reactor-c lost connections and bounded_NET](../../raw/distributed/2026-12-06-reactor-c-lost-connection.md); [reactor-c tag helpers and LF physical min delay](../../raw/distributed/2026-12-06-reactor-c-tag-helpers-and-physical-min-delay.md); [reactor-c failed and lost RTI](../../raw/distributed/2026-12-06-reactor-c-failed-and-lost-rti.md); [lfc federated keepalive](../../raw/lingua-franca/2026-12-06-lfc-federated-keepalive.md)

## Overview

The Scala runtime runs LF federations: **explicit location**. A `Federation` is a top-level
reactor whose children are **federates**. Each federate runs as its own program; values cross
between federates only through **links**. A link has a `Codec` (bytes on the wire) and a timing
contract: `after` (logical delay), `absentAfter` (receiver side), and the receiver's `maxwait`.
Both coordinations of LF exist: **decentralized** (federates talk directly, PTIDES style) and
**centralized** (an RTI grants `TAG`/`PTAG`). The theory is in
[Federated Execution](../scheduling/federated-execution.md); the knobs in
[Maxwait Coordination Patterns](../scheduling/maxwait-patterns.md). This article records how the
Scala code does it, and why.

Code: `modules/core/src/reactors/Federation.scala` (API), `Transport.scala` (`Frame`, `Transport`,
`InMemoryTransport`), `FederateLink.scala`, `Rti.scala`, `Engine.scala` (`Coordinator`,
`Scheduler`); drivers `runFederation`/`runFederate`/`rti` (Typelevel) and
`runFederation`/`runFederate`/`rti` (ZIO) in `modules/runtime-typelevel/src/reactors/typelevel/Runtime.scala`
and `modules/runtime-zio/src/reactors/zio/Runtime.scala`.

## API

```scala
final class Pipeline extends Federation(Coordination.Decentralized):
  val src: Federate[Source] = Federate(Source())          // at = Host.local
  val relay: Federate[Relay] = Federate(Relay(), at = Host("10.0.0.2"))
  val sink: Federate[Sink] = Federate(Sink(), maxwait = Some(10.ms)) // None = wait forever
  override def children = Vector(src, relay, sink)
  override def connections = Vector(
    link(src.out(_.out), relay.in(_.in)),                 // needs a given Codec[Int]
    link(relay.out(_.out), sink.in(_.in), after = Some(5.ms), absentAfter = 2.ms)
  )

// receiver side
Reaction[S]
  .on(in)
  .effects(out, late)
  .tardy((s, v) => (s, late := v.intendedTag(in).get))   // LF `tardy {= =}` handler
  .apply((s, v) => (s, out := v.get(in)))
```

- `Federation()` without arguments is centralized, as LF (since 2026-12-07; decentralized
  before). The LF generator uses the same default.
- `Federate(r, at, maxwait)` (listed in `children`) is a `Federate[R]`. Its ports are reachable only
  through `out(_.port)` / `in(_.port)`. So `a.out ~> b.in` across federates cannot be written by
  accident; `Assembly` also rejects a plain connection in a federation ("use `link`").
- `link` needs a `Codec[T]` at compile time (givens for Int, Long, Double, Boolean, String, Unit;
  `Codec.via` for others). `linkPhysical(from, to, after)` is LF `~> ... after d`: the receiver
  tags a value with its physical time + d (`Engine.deliverRemote`); a physical link never holds
  back the receiver, so it has no `absentAfter`.
- Run: `Runtime.runFederation(main, cfg, transport)` runs all federates and the RTI in one JVM;
  `runFederate(asm, index, cfg, transport)` runs one federate; `rti` (both families) runs the RTI. A
  plain `Runtime.run` of a federation is an error ("run it with runFederation or runFederate").

## Architecture

- **Same program everywhere.** Each process builds the whole `Assembly` (same ids, levels, edges)
  but runs only the enclaves of its own federate. A federate is marked as an enclave, so the
  existing enclave machinery (one `Scheduler` per enclave, a shared `Coordinator`) is reused.
  The `Coordinator` gets an optional `FederateLink`.
- **Frames** (`enum Frame`) follow reactor-c `net_common.h`: `Hello`/`Start` (start time),
  `Msg(edge, tag, payload)`, `Known(edge, below)` (PORT_ABSENT and null messages), `Net`, `Ltc`,
  `Grant(tag, provisional)` (TAG/PTAG), the four stop-consensus frames, `Done` (RESIGN). Each has
  a binary form (`Frame.toBytes`/`fromBytes`); the in-memory transport serializes too by default,
  so tests exercise the codec.
- **Transport** = `join(me, deliver): Endpoint`. Contract: reliable, FIFO per pair of nodes, one
  frame at a time per sender (as TCP). `Transport.inMemory(latency)` (an `InMemoryTransport`,
  `private[reactors]` since 2026-12-29, as `Rti` and `FederateLink`) injects latency per frame and
  keeps per-pair order even when latencies differ (each scheduled task delivers the head of its
  pair queue).
- **Link knowledge.** For each incoming link edge e, `known(e)` is an exclusive bound: no more
  messages arrive on e below that tag. It grows from `Msg` (tag⁺), `Known`, and grants. Initial:
  `e.shift(startTag)` (an `after` link is known up to start + delay).

## TCP transports

Both families have a `TcpTransport` with one wire protocol, so nodes of different families can
form one federation (the `@cross` scenarios of feature 028, rule `MixedFederationMatchesTwin`, run by `crosscheck`:
RTI and federate 0 on fs2, federates 1 and 2 on zio-blocks; trace and final tags equal the twin's).

- **Addresses.** `Transport.addresses(asm)`: federates at their `at` host, the RTI at the
  federation's `rti` host. A network transport needs fixed ports (`Transport.checkPorts`); the
  default `Host.local` (port 0) is for the in-memory transport. No address discovery (reactor-c
  has `ADDRESS_ADVERTISEMENT`/`ADDRESS_QUERY` via the RTI).
- **Protocol.** Each local node listens. A node opens one connection per peer on its first send
  and retries for `connectFor` (default 30 s), because peers start at different times. A
  connection carries one direction: the sender's node id (`Int`), then frames as `Int` length +
  `Frame.toBytes` (`Transport.framed`). One delivery loop per local node keeps arrival order and
  buffers frames that come before `join`.
- **Typelevel** (`modules/runtime-typelevel/src/reactors/typelevel/TcpTransport.scala`): fs2-io
  `Network[IO].bind`/`connect` (fs2 3.16 API: `bind(address, options)`, `server.accept`),
  `Queue.unsafeUnbounded` so that `send` (called from engine threads, outside `IO`) is a plain
  `unsafeOffer`. `TcpTransport.resource(addresses, local): Resource[IO, Transport]`.
- **ZIO** (`modules/runtime-zio/src/reactors/zio/TcpTransport.scala`): the zio-blocks modules this
  project uses (`async`, `scope`, `streams`, 0.0.57) have no TCP socket API, so blocking `java.net` sockets on JDK 21 virtual threads; lifecycle through a
  zio-blocks `Resource`. Writers flush only when their queue is empty (one write per burst).
- **Deployment.** One process per node: `TcpTransport.resource(Transport.addresses(asm), Set(i))`
  and `Runtime.runFederate(asm, i, cfg, t)`; the RTI process uses `Set(Transport.Rti)` and
  `Runtime.rti` (a resource in both families). Every process builds the same `Assembly`.
- Tests: `features/018-transports/` (both coordinations fast and real-time stop consensus
  over loopback sockets, centralized zero-delay cycle, addresses and port check), on both
  families; free ports from `ServerSocket(0)`, so the two families' suites, which Mill runs in
  parallel JVMs, never share a port.

## LF mapping

`federated reactor`, `at`, `@maxwait`, `@absent_after`, `tardy` and the `coordination` target
property generate and export: see [LF Tools](lf-tools.md) (Federations). Generated programs run
all nodes in one process, or one node per process with `--rti` / `--federate <i|name>` over TCP.

## Decentralized coordination

Follows reactor-c `lf_wait_until_time` and the STAA thread (raw file above).

1. **Advance.** An enclave may start tag t when every link input is known strictly below t, or
   when physical time ≥ t.time + maxwait (real time only; fast mode treats maxwait as forever).
   The start tag needs no wait: `known(e)` starts at the start tag shifted by the link delay,
   which matches reactor-c skipping the STA at the start tag.
   While waiting, the coordinator arms a wake at the expiry.
2. **Inside a tag.** Before running level L, every incoming link read at a level ≤ L
   (`linkReadLevel`) must be known at t, or its deadline must pass:
   t.time + maxwait + absentAfter (the STAA thread rule). Fast mode and centralized have no
   deadline. Until 2026-12-06 the deadline subtracted the link delay, after a stale reactor-c
   comment ("the staa_elem is adjusted in the code generator to have subtracted the delay"); LF's
   `FedASTUtils.findMaxSTAA` returns `@absent_after` as it is (default 0). Scenario "maxwait 0
   starts each tag at once; absent_after 60 ms on a link with after 60 ms" in
   `features/016-federation-decentralized/` failed before the fix (every message tardy).
   At a stop tag from a stop request (microstep > 0) the deadline is t.time (real time only), as
   the reactor-c STAA thread (`wait_time = 0` when `current_tag == stop_tag` and microstep > 0,
   federate.c `update_ports_from_staa_offsets`); the STA wait to start the tag stays
   (`lf_wait_until_time` has no stop-tag check). Since 2026-12-06 (before: a deviation that kept
   the wait). Spec 016 rule `InputAbsentAtRequestedStopTag`; port `FedPorts.SlowStop` (a value
   sent 50 ms late at (1 us, 1) is lost; kept in fast mode and at the timeout's stop tag). Real-time
   LF `DistributedStop` and `DecentralizedMicrosteps` may now lose stop-tag inputs, as upstream;
   their scenarios compare the trace before the stop tag and a subsequence at it.
   An input with no reaction still blocks the start of a tag: LF makes a network input action per
   connection (`FedASTUtils.java:318`, `networkMessageActions`) and `lf_wait_until_time` checks
   them all (`inputs_known_to`). So decentralized LF `DisconnectedInput.lf` with maxwait forever
   blocks after tag 0 in reactor-c (LF tests it centralized only) and here; checked 2026-12-06 by
   scenario (recorded link frames: both federates send only at (0, 0) within 300 ms). With
   `@maxwait(10 ms)` it reaches the timeout with the twin's trace. Steps: `limitedMillis`,
   `Recording.linkTags`.
   With deadline priority the next batch can be above the lowest triggered level; `ready` then
   needs every link read at or below `headLevel` (level of `Priority.head`) known. Scenario
   "federation and deadline priority" (016, 017; port `FedPorts.DeadlinePriorityFederation`,
   20 ms per link message): mutating `headLevel` to the lowest triggered level fails the
   decentralized rows (the deadline reaction ran without its input); centralized passes either
   way, as its TAG makes the link known before the tag.
3. **Outputs per level.** A link output is sent as soon as its last writer level
   (`linkFinalLevel`) has run: `Msg` if present, else `Known(e, t.nextMicrostep)` (absent). This is
   what lets a zero-delay cycle between federates make progress inside one tag. The flush bound is
   min(next triggered level, min read level of unresolved incoming links): a relay must not
   declare its output absent before its own input at this tag is resolved.
4. **Horizons.** At the end of a tag, the coordinator publishes `Known(e, h)` where h is the
   earliest tag at which it may still send on e (its next event tag plus the link delay). This is
   the null-message part of Chandy–Misra.
5. **Pull on demand** (decision 2026-12-07; replaced a 5 ms heartbeat). A receiver that waits on
   a link (`linksAllow`, or mid-tag in `Scheduler.ready`) sends `Frame.Pull(e, needed)` to the
   sender, once per needed tag (`pulled`). Only links in `Coordinator.pullableLinks`: some
   federate at or upstream of the sender has a physical path to an output (`physicalToOutput`),
   or the program has mutations. The sender stores the demand (`edgeDemand`), forwards pulls to
   its own incoming links with `Coordinator.unshift(until, delay)`, and `publish` calls
   `serveDemands`: met demands go, and one republish is armed on `watchdogTimer` at
   `floorTime(s)` = max over local physical enclaves of `s.time - physToOut + 2`. Centralized:
   in `Rti.grants`, a grant that waits sends `Frame.PullNet(unshift(nx.nextMicrostep, d))` to
   each live upstream (transitively, `demand`) that is `floorBounded` with a NET below it;
   `pulledNet` dedupes until a NET reaches it. The federate keeps `netDemand` the same way.
   Measured (idle physical sender, receiver waiting only at the timeout, 100 ms): heartbeat 24
   horizons decentralized, 23 horizons + 23 NETs centralized; pulls 6, and 7 + 5. Scenario
   check: with `pullable`/`floorBounded` empty, a 10 ms ticking receiver ran ticks 10-60 ms more
   than 40 ms late (it waited for the sender's end). Since 2026-12-08 the scenarios run without
   a timeout and the receiver stops at its 100 ms tick; with `pullable` empty (decentralized) or
   no `PullNet` sent (centralized) the run blocks and the 20 s limit fails it.

## Centralized coordination

`Rti` follows reactor-c `rti_common.c`. Federates send `Net` (next event tag) and `Ltc` (latest
tag completed); all `Msg`/`Known` go through the RTI, which forwards them and lowers the
receiver's NET on a `Msg`.

- `eot()` = fixed point of min(NET(i), tags of messages in transit to i, EOT(upstream) + delay)
  over the static upstream sets.
- **TAG** (since 2026-12-06 as reactor-c `tag_advance_grant_if_safe`, in this order): forever
  when no upstream is connected; the LTC bound (least upstream LTC delayed strictly,
  `Tag.delayStrict` = `lf_delay_strict`) when it is ≥ NET; `Tag.latestEarlier` of the EIMT
  (`lf_tag_latest_earlier`) when EIMT > NET. The grant may be past the NET; a grant goes out only
  above the last TAG and the last PTAG (`notify_tag_advance_grant`), so no TAG(g) follows a
  PTAG(g). `Tag.nextMicrostep` of the largest microstep is (t + 1 ns, 0), so `known` after TAG
  (t - 1 ns, max) is (t, 0).
- **PTAG(g)** when EIMT = g, the federate is on a cycle of links without `after`
  (`Rti.inZeroDelayCycle`, reactor-c `is_in_zero_delay_cycle`), and the EIMT over upstreams
  outside such cycles is above g (reactor-c `eimt_strict`). The federate may start g but must
  wait inside the tag for links whose status at g is unknown (rule 2 above, without a deadline).
  Until 2026-12-06 any federate with EIMT ≥ g got PTAG (review finding: "PTAG sent outside
  zero-delay cycles"); a pipeline relay then started its tag before its upstream finished. Same
  traces (it waited inside the tag), but not upstream's protocol. Hand-fed scenarios in
  `features/017-federation-centralized/` fail before the fix (pipeline relay; "sourced-loop" =
  `FedPorts.SourcedLoop`).
- The RTI calls `grants()` right after `Start`: NET does not change at start, so no `Net` frame
  would trigger the first grant.
- **Physical floor.** A federate with physical sources sends NET ≤ (clock + d - 1 ns, 0), d = the
  least delay from a physical source to an output link (reactor-c `bounded_NET` with
  `min_delay_from_physical_action_to_federate_output`; LF `FederateInstance.minDelayFromPhysicalActionTo`).
  `Coordinator.physicalToOutput` computes d per enclave (Dijkstra over reactions, ports, local
  connections and logical actions with their min delay; sources: physical actions, watchdogs,
  physical-link inputs). No path: no bound, the NET is the next queued event. `outFloor` gives the
  bound; the centralized NET and the decentralized output horizons (`eot(now, outputs = true)`) use
  it. LF generates d only for centralized; reactor-c counts physical actions only.
  `Coordinator.claimed`/`physFloor` record the clock floor claimed per enclave; `stampPhysical`
  tags a new physical event at max(its clock reading, claimed floor), under the coordinator lock;
  `Scheduler.drained`/`settle` keep events polled from the inbox in the floor until the coordinator
  has taken the next tag. Before (2026-12-06) the NET could go back: LF `StpViolation.lf` hung
  (spec 017 rules `PhysicalEventNotBelowClaimedNet`, `NetBoundedByPhysicalPath`).
- **Watchdog expiries are physical events.** A real-time watchdog expires on a timer thread.
  `Scheduler.inboxFloor` counts pending expiries (`wdInbox`, `armed` with a current `gen`) in the
  floor; `fireWatchdog`/`claimExpired` take the `gen` CAS and queue the expiry under the
  coordinator lock. A logical action scheduled by the handler goes to `HandlerCtx.queued` and then
  into the inbox with the expiry, so it is stamped like a physical event (at or above the claimed
  floor). Before, its tag came from the expiry alone and could fall below a NET already sent
  (scenario "WatchdogNet": a handler of 8 ms, downstream timer 1 ms).
- **Cold-JVM start lag** (fixed 2026-12-06). A federate said hello before it built its engine, so
  the build (about 80 ms cold) ate into the first tags: `StpViolation` alone on a cold JVM failed
  4 of 5. Now two phases, as reactor-c (`_lf_initialize_trigger_objects`, connect, then
  `_lf_initialize_start_tag`): `Engine.federate(asm, cfg, platform, link)` builds an unstarted
  `Program`; the driver calls `link.hello(now)`, waits for `Start`, then `Program.start(t)`
  (`Coordinator.start`: NET and link knowledge at the start tag; `Scheduler.start`: start tag,
  timeout tag, startup and timer events; then `link.attach`, heartbeat). `FederateLink` no longer
  takes a clock. Measured cold (debug prints): build 40-50 ms before the hello; `Start` arrived
  10-37 ms after the start time; startup reaction 40-90 ms after it (load 35), 33-254 ms under 16
  burners. Ordering cannot remove JIT/RTI warm-up: the scenario now has start delay 100 ms
  (reactor-c `DELAY_START` at the port's 1/10 scale; `Family.runFederation(..., startDelay)`) and
  timeout 1 s (the ten 10 ms sleeps of the thread overshoot under load; 200 ms gave 9 of 10).
  Proof: 10 of 10 cold runs per family, 20 loops under 16 burners per family (first iteration
  cold), all pass.
- **Unread links resolve before the tag ends.** `Scheduler.readLevel`: centralized, a link with no
  reader still holds the tag at level `Int.MaxValue`. Else the federate sent LTC past a message
  on its way, the RTI kept it in transit for good, and LF `DisconnectedInput.lf` hung.

## Physical links

`linkPhysical(from, to, after)` (LF `~>`, `after` since 2026-12-06). The message has no tag;
`Scheduler.deliverRemote` tags it with the receiver's clock at arrival plus `after` (or current + 1
microstep). Physical edges are outside `linkIn`/`linkOut` and the RTI's `upstream`, so they never
block a tag or a grant. A receiver whose only input is physical stays alive because every federate
keeps alive (next section).

## Keepalive

Spec 016 rule `FederateKeepsAlive` (2026-12-06). lfc `FedGenerator`/`CExtension` override
`keepalive` to true for every federate ([raw](../../raw/lingua-franca/2026-12-06-lfc-federated-keepalive.md)),
so a reactor-c federate never starves. `Scheduler.keepalive = cfg.keepalive || coord.link.isDefined`:
the runtime does the same for every federate, whatever `RunConfig.keepalive` says. lfs still
writes `keepalive = true` for a federated program (023 `FederatedProgramKeepsAlive`).

- **Before** (until 2026-12-06), a DSL federation without `keepalive` ran a starvation analysis
  (`noMoreInput`: inputs known to forever, physical links closed by an end marker, upstream done).
  A federate whose only events came from its own physical action ended at once and lost them. The
  `physOpen` set and the physical-link end markers (`Known(e, Forever)` at `Done`, and from the RTI
  for a lost federate) existed only for this analysis and are gone.
- **Gotcha: publish the NET before the keepalive test.** `noMoreInput` also publishes the
  enclave's next tag. With `keepalive || ... || !noMoreInput(...)` the short circuit skipped it, so
  an idle centralized federate never told the RTI its NET, and LF `PingPongDistributed`
  (centralized, stop consensus) hung. Now `next` calls `noMoreInput` first and ORs `keepalive`
  after it. lfs-generated centralized programs had the same latent hang (they run with keepalive).
- Scenario: `LateSender` (`FedPorts`): a source's physical action fires from a thread 50 ms after
  the start; the receiver gets 7 and stops; both coordinations, real time. Without the change both
  rows failed (no value). A federation without a timeout now ends only by a stop.

## Tardy messages

A message for a tag below the current one, or for the current tag after its link was resolved, is
**tardy**. It is delivered at `current.nextMicrostep`, wrapped as `Tardy(intended, value)`. The
receiving port gets an `intended` marker. A reaction with a `.tardy { }` handler runs the handler
instead of the body; `intendedTag(port)` gives the intended tag. A reaction without one runs its
body and the runtime prints an error to stderr (LF prints a warning and runs the body). This is
the reactor-c rule (`handle_message_now`, tardy tag = current + 1 microstep).

**Colliding microsteps (fixed 2026-12-06, found by feature 029).** A link with `after d > 0`
drops the sender's microstep, so the sender tags (t, 0) and (t, 1) both map to (t + d, 0). The
second message used to arrive for a tag already processed and became tardy: the trace depended
on placement, against 029 `PlacementIrrelevant`. Now, as in one program (006 pile-up):

- the sender remembers the last receiver tag per link (`lastMsg`) and moves a colliding message
  to one microstep later;
- safe-to-process is strict: after LTC `l`, an upstream may still send from `l.nextMicrostep`,
  so t is safe only if t < l.nextMicrostep + d (reactor-c `lf_delay_strict`; `Coordinator`
  and `Rti.byLtc`);
- an absent horizon on such a link stays at t (not t.nextMicrostep), and never below the last
  piled tag.

Tags compare whole, never by time alone (reactor-c `lf_tag_compare`): a message for (10 ms, 0)
that comes while the receiver is at (10 ms, 1) is tardy and lands at (10 ms, 2). reactor-c then
bumps past the port's `last_known_status_tag`; `Engine.Scheduler.deliverRemote` bumps past queued
events of the same port (`pileUp`), which gives the same tag on FIFO links. Specs 016/017 compared
`.time` until 2026-12-06 (review finding 6); the code was right. Scenario: `BusyMicrosteps` in
`modules/features/test/src/reactors/features/steps/FedPorts.scala`.

**Pass-down** (spec 016 rule `TardyHandledOrPassedDown`, 2026-12-06). A reaction without a
handler that runs on a tardy input sets `Buffer.tardyDown`; `commitOne` writes its ports with
`tardyNow`, so they carry the intended tag and a downstream reaction with a handler runs it
(reactor-c `schedule_output_reactions`). A handler's own outputs are on time. Scenarios
`OuterHandlesTardy` and `OuterWithoutTardyHandler` (`FedPorts.TwoLevelTardy`).

## Lost connections

Spec 018 rule `LostConnectionResigns` (2026-12-06). `Frame.Lost(f)` is made by the receiving
transport after the last frame from f, never sent: `InMemoryTransport.close(me)` (to each node `me`
sent to; later sends from `me` are dropped), and the TCP read loops at end of stream (ZIO: only
while the transport is open; Typelevel: the read fiber is canceled on release). `Rti.receive`:
`Lost(i)` before `Done` → `lostSet`, `resign(i)` (as `Done`), and no more forwarding to i (reactor-c drops messages to a `NOT_CONNECTED` federate).
`Coordinator.receive`: decentralized, every link from f gets `known = Forever` (reactor-c
`mark_inputs_known_absent`); centralized relies on the grants. Scenarios in
`features/018-transports/`: hand-fed RTI, and `FederationSupport.crashAfter`, a transport wrapper
that closes the source's endpoint after its k-th message; without the rule all four runs hung.
The same crash runs over TCP (`Family.runFederationTcp(wrap = crashAfter(...))`).

### Failed nodes and a lost RTI

Spec 018 rules `FailedFederateResigns` and `FederateStopsWhenRtiFails` (2026-12-06; reactor-c
`send_failed_signal`, `handle_federate_failed`, `listen_to_rti_net` → `handle_rti_failed_message`,
RTI `termination`).

- `Frame.Failed(node)` (kind 13). A federate whose run fails sends `Failed(me)` instead of `Done`:
  `FederateLink.fail()` (both families: the release of `startFederate` when the run has no result). The RTI: `failedSet`, then `resign(i)` as for `Lost`. `RtiEnd.Finished` lists them.
- `Rti.abort()`: `Failed(RTI)` to every federate not done, then close (reactor-c `termination` on
  a signal).
- Federate side, `Coordinator.receive` on `Lost(RTI)` or `Failed(RTI)` before `sentDone`: stop tag
  = min(existing, latest begun tag + 1 µstep) (`stopFloor`; before any tag, start + 1 µstep),
  `stopBound = None`; centralized: `grant = Forever`, every input known to forever; wake all.
  `FederateLink.rtiFailed()` drops later frames to the RTI. Before `Start`, `onStart` fails with
  "the RTI failed before the start".
- Transports: every closing endpoint now makes `Lost(me)` at every peer, the RTI too (the old
  `me >= 0` guards are gone in `InMemoryTransport.close` and both TCP read loops). A federate's
  `Lost(RTI)` after its `Done` changes nothing (the normal end).
- Tests: `Family.runFederationRtiEnds(main, cfg, transport, addresses, after, abort)` ends the RTI
  `after` it sent the start time. Gotcha: a timer from the call races the TCP connects; the RTI
  ended before `Start` and the start failed. Wait for `rti.startTime.isDefined` first. Mutation
  (federate handler off): 7 of 8 rows hang.
- Full run (2026-12-06, spec 019 rule `UnhandledFaultFailsOnlyItsFederate`):
  `Federate(r, onUnhandledFault = OnUnhandledFault.FailFederate)` (`FederateSpec`). In
  `Scheduler.raise` an unhandled fault then throws (as without federates) instead of requesting a
  stop; the driver fails, `runFederate` calls `link.fail()`. `federationResults` (both families)
  no longer cancels the other federates: Typelevel `parTraverse(runFederate(...).attempt)`, ZIO
  awaits each started federate in a try; then `FederationFailed.collect` raises
  `FederationFailed(failed, results)` (core, `Federation.scala`). Before, Typelevel `parTraverse`
  canceled the survivors on the first error (mutation check: 4 rows "no federate failed").
  Program `FailingRelayFed` (`InterplayPrograms`): relay throws at 30 ms; sink gets src 0..10 and
  relay 0, 10, 20; src and sink end at (100 ms, 0); in memory and TCP, fast and real time, both
  coordinations. Real-time rows: 20 loops under 16 burners, both families, clean.
- Gotcha: with the default policy in fast mode, a free-running source can reach its timeout and
  resign before the stop round, so "every federate at one tag" does not hold there; the RTI asks
  only live federates.

## Start and stop

- **Start.** Each federate builds its program, then sends `Hello(clock)`; the RTI answers `Start(max(clocks) + startDelay)`.
  `startDelay` defaults to zero in tests (LF uses about 1 s). No clock synchronization: all nodes
  in one JVM or on one host share the clock (open question below).
- **Stop consensus** (both coordinations): `StopRequest(t)` → RTI `StopQuery(t)` to all → each
  answers `StopReply(max(t, granted.next, existing bound))` and from then on does not reach its
  reply before the grant (strict barrier, as reactor-c `_lf_increment_tag_barrier_locked`; the
  requester does not reach its own proposal either) → RTI `StopGranted(max)` → every federate ends
  at the same final tag. The test
  "stop consensus matches the twin" checks that the final tag equals the unfederated program's.

## Alignment with PR #4 (enclave `@maxwait`, `Fault.Tardy`)

Sibling PR #4 (deterministic supervision) adds `Reactor.maxwait: Option[Duration]`,
`enclave(r, maxwait)`, an engine check `maxwaitPassed(me, t, now)` (start t once physical time
passes t + maxwait; fast mode ignores it), and `Fault.Tardy(reactor, port, intended, actual)`.

- **Same type and meaning.** `Federate(r, at, maxwait: Option[Duration] = None)`: `None` = wait
  forever; start t once physical time ≥ t.time + maxwait; fast mode ignores it. Same as PR #4.
- **Difference (reasoned).** PR #4's maxwait guards enclave-to-enclave messages in one process;
  here it guards link inputs, and it also has the intra-tag deadline with `absentAfter`, which
  enclaves do not have (they have no network latency to wait for inside a tag).
- **Tardy.** Both deliver a tardy message at the next microstep with the intended tag. Since the
  merge, `drainRemote` also raises `Fault.Tardy` for each supervised receiver (tested in
  `features/019-feature-interplay/`). The `.tardy` handler stays: LF has it, and it is local handling.
- **Mutations and faults in federates** (2026-12-06, [Feature Interplay](feature-interplay.md)):
  mutations run inside federates; links stay static (a cross-federate connect is rejected). A
  fault without a supervisor in a federate requests a stop at the next microstep; all federates
  end at the consensus tag; `RunResult.unhandled` holds it and `runFederation` fails.

## Decisions and rejected alternatives

- **Explicit `Federate` handles and `link`, not location-transparent `connect`.** A link needs a
  codec and a timing contract that a local connection does not have; making it a different call
  keeps that visible (see [Why reactors limit dynamism and location transparency](../concurrency/dynamism-location-supervision.md)).
- **Codec at compile time** (a `using Codec[T]`), not Java serialization at run time: a missing
  codec is a compile error, not a crash on the first message.
- **Rejected: send link outputs only at the end of a tag.** Simpler, but a zero-delay cycle
  between federates then deadlocks even in centralized mode. Per-level sends are needed.
- **Rejected: LTC-only grants.** Without EIMT/PTAG a zero-delay cycle waits forever.
- **Rejected: NET gossip in decentralized mode.** reactor-c decentralized has no NET; horizons
  (`Known`) carry the same information directly to the receiver.
- **Reuse enclaves.** A federate is an enclave whose neighbours are remote; one `Coordinator`
  handles both, so local enclaves inside a federate keep working.

## Gotchas

- **Stop-tag races are upstream's too.** At a stop tag from a stop request a decentralized
  federate waits 0 (016 `InputAbsentAtRequestedStopTag`). In LF `DecentralizedMicrosteps(MW).lf`
  Gather then may see only some of its four inputs and exits with an error; the LF comment admits
  "we can't count on communication completing". The real-time scenario failed 1 of 6 loaded
  family runs until its step accepted Gather's "missing input" fault at the stop tag only.
- **Typelevel: a blocking body starved a queued fiber.** `SlowAtRequestedStop` failed 2 of 3
  full runs on Typelevel only: the receiver decided `Await`, the stop grant woke it, and its fiber
  ran only after the sender's 50 ms (then 500 ms) `sleep` in a reaction body (bodies no longer
  sleep since 2026-12-29: body time is a platform cost). Found with an
  in-memory event log (stderr logging hid it) and a parallel ZIO suite as load (1 in 13 runs).
  The fiber sat in the local queue of the compute worker that then blocked in `Thread.sleep`.
  Fix: `runtime-typelevel` `Driver.runOne` runs real-time bodies with `IO.blocking`
  (`Scheduler.realBodies`), which hands the worker's queue to another thread; 0 of 40 runs fail.
  Replaced 2026-12-06 by own threads per enclave in real time (`Runtime.onOwnThreads`): no hand-off
  per reaction, 0 of 40 runs fail under 64 busy loops (5 of 40 with neither fix).
  Same class as the `IO.sleep` timer gotcha in [Implementation Gotchas](../scala/implementation-gotchas.md).

- **Decentralized, fast mode, zero-delay cycle between federates deadlocks.** Inherent: with
  maxwait forever and zero lookahead, Chandy–Misra null messages make no progress. reactor-c has
  the same behaviour. Use centralized (PTAG), or real time with `maxwait = Some(0)` and
  `absentAfter = Forever` (test "maxwait 0 + absent_after forever keeps a zero-delay loop
  exact"), or add an `after` delay. Checked again 2026-12-29 (functional DSL migration):
  `FedPrograms.Loop(Decentralized, maxwait = Some(1.ms))`, fast mode, timeout 100 ms, in-memory
  transport, Typelevel `Runtime.federationResults`: no federate ends within 60 s on the branch
  and on `origin/main` e51f844 (old engine) alike; maxwait `None` hangs too; centralized fast and
  decentralized real time end in under 1 s. Not a regression: both engines treat maxwait as
  forever in fast mode (`linksAllow`, `linkDeadline` in `Engine.scala`). The RTI line
  "federate i reports an error and has exited" in such a run comes from the cancellation of the
  hung federates (their `Resource` release sends `Failed`), not from a federate error.
- **`Assembly` lazy vals.** New `Assembly` fields that read `outEdges` must be `lazy`: a strict
  val initialized before `outEdges` gave an NPE.
- **Join under the lock.** `Rti` and `FederateLink` call `transport.join` inside `synchronized`:
  a frame that comes at once must wait until the constructor is done.
- **InMemoryTransport ordering.** Scheduling one task per frame at its due time is not FIFO when
  latencies differ; deliver the head of a per-pair queue instead. Register a joining node on the
  delivery thread, so frames that came before keep their order.
- **Lifetime of federates and the RTI** (2027-01-02, ADR
  [0007](../../docs/adr/0007-let-the-resource-own-running-work.md)). `startFederate` gives the
  running federate to the outside (`schedule`, `stop`); `runFederate` is built on it. `Runtime.rti`
  gives an `RtiEnd`. Three bugs found and fixed: a wait for an RTI that closed early never ended; the
  `--rti` process did not fail on a failed federate; on Typelevel, a federate that waited for the
  start time could not be cancelled, because `IO.async_` is uncancelable (use `IO.async` with
  `Some(IO.unit)` as finalizer).
- **Do not report an end through a `Dispatcher` that closes with the same resource** (2027-01-02).
  The RTI's end went to a `Deferred` with `dispatcher.unsafeRunAndForget` from the release, just
  before the dispatcher closed (`await = true`): under load the task was dropped and the waiter hung
  (144 of 566 releases, one thread per processor; cats-effect 3.7.1). A `scala.concurrent.Promise`
  that `IO.async` waits for: 0 of 35 249. The single scenario passed alone and failed once in a
  full run, so a stress loop is the right check for a release path. Other release paths
  (`startFederate`, `start`, both families): no hang in about 59 000 releases.
- **zio-blocks: start each federate** (history: `runFederate` blocks since 2027-01-01). `Async.collectAll(feds)` over un-started `Async` values hung:
  an un-started `Async` resumes only while it is awaited, and `collectAll` awaited federate 0,
  which needs the others. `.start` each `runFederate` (see [zio-blocks](../scala/zio-blocks.md)).
- **Stop in decentralized real time is not exactly the twin's.** The stop tag is the largest tag
  a federate had begun when the stop query reached it (as in LF/reactor-c). Seen over TCP under
  load: final (30 ms, 1) instead of (20 ms, 1). Mitigation: while a stop is pending, a federate
  caps its horizons and NET at the stop bound, so zero-delay paths cannot run past it. An `after`
  delay still lets a receiver begin up to that delay past the stop tag before the query arrives
  (test with 30 ms stop frames: (25 ms, 1)). Contract: centralized, or decentralized without
  `after` delays, must match the twin exactly; decentralized with links `after d` must end every
  federate at one tag from the twin's (t, m) up to (t + d, m), with the twin's trace up to the
  twin's final tag (`FederationSupport.stoppedLikeTwin` in the feature steps). The old contract
  ("≥ the twin's") passed when the stop was ignored and every federate ran to the timeout (review
  2026-12, finding 7); a mutation that drops `StopRequest` now fails 23 scenarios of 017-019.
  Ported LF `DistributedStop`/`DistributedStopZero` end exactly at (1 us, 1) / (0, 1).
- **Stop barrier must be strict (2026-12-06).** The coordinator let a federate *begin* its stop
  proposal (`stopBound` compared with ≤). In LF `DistributedStop` the sender requests stop at
  (1 us, 0), proposes (1 us, 1), begins it (its logical action is there) and then answers the
  RTI's query with (1 us, 2); both federates ended at (1 us, 2), upstream says (1 us, 1). Seen on
  zio-blocks only (timing); 30 ms stop frames make it fail on both families. reactor-c's barrier
  keeps logical time from *reaching* the barrier tag (`Engine.Coordinator.canProcess`/`begin`
  now use <).
- **Tardy checks must pin the tag (2026-12-06).** The old step accepted any delivery tag after
  the intended *time*, so delivery at current + 2 microsteps passed. Now `FedSink.late` records
  the whole intended `Tag`, and the step checks intended (10 ms × k, 0) and delivery at microsteps
  1, 2, ... of a sink tag. Mutation `current.nextMicrostep.nextMicrostep` in `deliverRemote` fails
  2 scenarios of 016. A cucumber value list splits on ", ", so print tags as
  `10 ms microstep 0`, never `(10 ms, 0)`.
- **RTI: count messages in transit** (reactor-c `in_transit_message_tags`). The RTI lowered a
  federate's NET when it forwarded a message, but a `Net` that the federate sent before that
  message reached it then overwrote the lower value. The RTI over-estimated that federate's EOT
  and granted its downstream too early: a tardy message in centralized mode (seen once over TCP,
  fast mode). Now `Rti` keeps the tags of forwarded messages per federate until its `Ltc` passes
  them, and EOT uses min(NET, in-transit). Scenario "a message in transit is not hidden by an older NET" (`features/017-federation-centralized/`) feeds the frames by hand (an
  end-to-end test with injected latency did not reproduce the race).
- **A federate ends at the final tag.** A federate without timers (a relay) got `Known(Forever)`
  when its upstream finished and ended at its own last tag + 1 microstep, so its shutdown ran
  earlier than in the program without federates. The contract compared only the merged final tag
  and missed it; a cross-family TCP test found it. Now a federate with a final tag (timeout or stop
  consensus) always steps to it, and the contract checks every federate's final tag. Without a
  timeout, a federate still ends at its own last tag (as reactor-c with all upstreams resigned).
- **A TCP transport must drain on close.** A node closes its transport right after its last
  frame (`Done`). The first version closed sockets (ZIO) or canceled writer fibers (Typelevel) at
  once, so queued frames could be lost, and a lost `Done` left the RTI waiting forever (a
  cross-family test timed out under load). Now close sends what is queued first, for at most
  `drainFor` (5 s): ZIO puts an end marker in each outbox and joins the writer threads (writers
  flush before they close); Typelevel offers `None` to each outbox in a `Resource.onFinalize`
  acquired last, so it runs before the writer fibers are canceled, and waits for each writer's
  `Deferred`.
- **Top-level names in package `reactors` clash with test classes.** A new `object Node` in core
  and a test `class Node` in `StructureSuite` compiled (different modules) but failed at run time
  with `NoSuchMethodError: reactors.Node.<init>(int, int)`; the CE suite then hung. The RTI id is
  now `Transport.Rti`. Before adding a top-level name, grep all `test/src` directories.
- **CPU-time test under load.** "an enclave that waits for its upstream does not busy-wait"
  failed once in a full `./mill __.test` (1000 and 1210 ms of process CPU, limit 1000); alone it
  uses 60 to 250 ms, and the next full run passed. Load-sensitive, not caused by federation.
  Since then it counts only application threads (no JIT, GC): 9 to 13 ms alone, and the limit is
  100 ms (2026-12-06).
- **A physical event below a NET already sent.** The action thread read the clock (794 us), the
  heartbeat then sent NET 835 us, and only then did the event reach the inbox; or the loop had
  polled the event but not yet published it as the next tag. The RTI had granted the peer a PTAG
  on the higher NET, and the event's message came tardy; the run hung about every second full
  suite run. Found with a temporary `System.err` trace of every RTI frame and grant (filter the
  runs with no `Done`). Fix: the physical floor above.
- **Decentralized zero-delay cycle in fast mode.** LF `DecentralizedLagging.lf` (Gather with a
  10 ns action and `@maxwait(0)`) cannot run in fast mode here: maxwait acts as forever, and the
  null messages of the cycle never pass Gather's tag (they start from the known tags, a least
  fixed point). Upstream has no fast mode; it needs maxwait 0 "to react to the logical action
  despite unknown inputs". The scenario runs in real time only.
- **munit timeouts do not stop blocking code.** The contract runs each federation on a daemon
  thread with a 20 s limit (`FederationSupport.limited` in the feature steps), so a hang fails the test instead of the build.

## Tests

Since 2026-12-06 the federation tests are Gherkin scenarios, run on both families
([Allium Features](allium-features.md)): `features/016-federation-decentralized/` (links, codecs,
maxwait, absent_after, tardy, process roles), `features/017-federation-centralized/` (twin
equality, stop consensus, the RTI fed by hand through a `CaptureTransport`: start time, in-transit
tags, TAG/PTAG once per tag, stop rounds), `features/018-transports/` (frame round trip, per-pair
order, early frames, addresses, TCP equals in-memory). Steps:
`modules/features/test/src/reactors/features/steps/FederationSteps.scala`, `CentralizedSteps.scala`,
`TransportSteps.scala`; programs in `modules/core/test/src/reactors/FedPrograms.scala`. They
replace `FederationContract`, `TcpFederationContract`, `RtiSuite` and `LfOptionsSuite` (deleted),
each old case mapped to a scenario.

- **Timing margins (2026-12-06).** Under 16 CPU burners, the old "maxwait 0 + absent_after 0 makes
  loop responses tardy" (5 ms latency) once saw no tardy response: an overloaded counter lagged
  physical time by more than the round trip, so the response was on time. The scenarios now use
  50 ms (loop) and 100 ms (pipeline) latency with a 300 ms timeout; 6 stressed runs of both
  families were clean.
- **Load-free oracles (2026-12-07).** Under a load average of 50 to 100 the maxwait/absent_after
  scenario (30 ms of slack), DistributedCountPhysical (70 ms), the 40 ms tick-lag bound of
  HorizonOnDemand/NetOnDemand and the 60 ms tardy margin of 019 failed. Now: delivery-time oracle
  with tag-anchored delivery (`msgAtTag`), LF's 1 s timeout, a run without timeout that the
  receiver stops, and a latch-gated tardy message. See
  [Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md).
- **New scenario:** in fast mode, maxwait 0 with 15 ms latency gives no tardy message (fast mode
  ignores maxwait); it passes on both families.

Command: `./mill features.test + features-typelevel.test + features-zio.test` (note the `+`:
without it Mill passes the other module names as test arguments to the first and runs nothing).

## Open questions

- **Clock synchronization.** Start time uses raw clock readings; correct only on one host. LF uses
  PTP-like sync. How much clock error can maxwait absorb before results differ?
- **Optimal heartbeat period.** Resolved 2026-12-07: no period. Receivers pull horizons (and the
  RTI pulls NETs) on demand; the sender arms one republish at the time its physical floor
  reaches the needed tag (see "Pull on demand" above).
- **Tardy as a fault.** Decided: under a supervisor it is `Fault.Tardy`; without one it is
  delivered late (LF behaviour, stderr note when no handler).

## See Also

- [Federated Execution](../scheduling/federated-execution.md)
- [Maxwait Coordination Patterns](../scheduling/maxwait-patterns.md)
- [Runtime Implementation](runtime-implementation.md)
- [zio-blocks](../scala/zio-blocks.md)
- [LF Tools](lf-tools.md)
- [Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md): open loaded-run flakes of 016 and 019
