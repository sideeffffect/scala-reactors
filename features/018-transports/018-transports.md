# Transports

A **transport** moves the frames of the federation protocol between the nodes of a federation:
the RTI (node −1) and the federates (nodes 0 to n − 1). Delivery is reliable and in order for each
pair of nodes, as on TCP. The **in-memory** transport runs all nodes in one JVM and can inject
latency per frame. The **TCP** transports of the two families share one wire format, so nodes of
different families can form one federation. A federation over TCP gives the results of the
in-memory transport.

| Artefact | Path |
|---|---|
| Spec | [`features/018-transports/018-transports.allium`](018-transports.allium) |
| Scenarios | [`features/018-transports/transports.feature`](transports.feature) |
| Code | `modules/core/src/reactors/Transport.scala` (`Frame`, `Transport`, `Endpoint`, `InMemoryTransport`, `Transport.addresses`, `checkPorts`, `framed`); `modules/runtime-typelevel/src/reactors/typelevel/TcpTransport.scala` (fs2 sockets); `modules/runtime-zio/src/reactors/zio/TcpTransport.scala` (java.net sockets on virtual threads) |
| Steps | `modules/features/test/src/reactors/features/steps/TransportSteps.scala` |
| Wiki | [Federation Implementation](../../wiki/project/federation-implementation.md) (TCP transports) |

## Frames

| Frame | reactor-c | Direction |
|---|---|---|
| `Hello(federate, clock)` | `FED_IDS` + `TIMESTAMP` | federate → RTI |
| `Start(time)` | `TIMESTAMP` reply | RTI → all |
| `Msg(edge, tag, payload)` | `TAGGED_MESSAGE` | sender → receiver (via the RTI if centralized) |
| `Known(edge, below)` | `PORT_ABSENT`, null message | sender → receiver |
| `Net`, `Ltc` | `NEXT_EVENT_TAG`, `LATEST_TAG_CONFIRMED` | federate → RTI |
| `Grant(tag, provisional)` | `TAG`, `PTAG` | RTI → federate |
| `StopRequest`, `StopQuery`, `StopReply`, `StopGranted` | `STOP_REQUEST*` | both ways |
| `Done(federate)` | `RESIGN` | federate → RTI |
| `Failed(node)` | `MSG_TYPE_FAILED` | federate → RTI (abnormal end), RTI → all (RTI stops early) |
| `Lost(node)` | (socket closed) | made by the receiver's transport, never sent |
| `Pull(edge, until)` | none (own) | decentralized receiver → sender ([016](../016-federation-decentralized/016-federation-decentralized.md), HorizonOnDemand) |
| `PullNet(until)` | none (own) | RTI → federate ([017](../017-federation-centralized/017-federation-centralized.md), NetOnDemand) |

Each frame has a binary form: one kind byte, then the fields (ints, longs, tags as two longs, the
payload with its length). On a stream a frame is a 4-byte length, then its binary form. A
connection starts with the sender's node id.

```mermaid
flowchart LR
  F[Frame] -->|Frame.toBytes| B["kind byte + fields"]
  B -->|Transport.framed| W["Int length + bytes"]
  W -->|TCP socket| R[reader loop]
  R -->|Frame.fromBytes| F2[Frame]
```

The in-memory transport also sends each frame through its binary form by default, so every
federation test checks the codec.

## Delivery

- `transport.join(me, deliver)` registers a node and returns its `Endpoint` (`send`, `close`).
- A frame sent to a node that has not joined yet waits; it is delivered, in order, when the node
  joins. Peers start at different times.
- Order per pair holds even when latencies differ: each delivery task delivers the head of its
  pair's queue.

```mermaid
sequenceDiagram
  participant N0 as node 0
  participant T as InMemoryTransport
  participant N1 as node 1
  N0->>T: frame 0 (latency 50 ms)
  N0->>T: frame 1 (latency 45 ms)
  Note over T: frame 1 is due earlier,<br/>but the pair queue keeps order
  T->>N1: frame 0 (at 50 ms)
  T->>N1: frame 1 (at once after)
```

## Lost connections

A federate can crash, or its network can fail: its connection then closes without `Done`. After
the last frame on that connection, the receiver's transport delivers `Lost(f)`. In memory this
happens when f's endpoint closes (to each node f has sent to); over TCP, at the end of the stream.

- The RTI counts f as resigned and runs on (reactor-c `federate_info_thread_TCP`: `NOT_CONNECTED`,
  next event FOREVER). It drops messages to f, computes the grants again (so f's downstream
  advances), and stop consensus no longer waits for f. `Rti.lost` lists such federates; stderr
  reports each one.
- A decentralized federate assumes every input from f absent from then on (reactor-c
  `mark_inputs_known_absent`, FOREVER_TAG).
- A `Lost` after `Done` (every normal end of a connection) changes nothing.

```mermaid
sequenceDiagram
  participant Src as src (crashes)
  participant RTI
  participant Relay as relay
  participant Sink as sink
  Src->>Relay: Msg 1 (0 ms), Msg 2 (10 ms)
  Note over Src: connection closes, no Done
  Note over Relay: transport: Lost(src)<br/>decentralized: input from src absent forever
  Note over RTI: transport: Lost(src)<br/>src resigned, grants again
  Relay->>Sink: 10 (5 ms), 20 (15 ms)
  Relay->>RTI: Done at the timeout
  Sink->>RTI: Done at the timeout
```

A scenario crashes the source of the pipeline right after its second message (a transport
wrapper closes its endpoint and drops its later frames). Relay and sink run to the 100 ms timeout,
in both coordinations, fast and real time; without the rule they wait forever. The same crash runs
over TCP: the victim's sockets close and the peers' reader loops make `Lost`.

## Failures

A federate whose run fails (an exception, a fault the program does not handle) sends `Failed(f)`
to the RTI instead of `Done`, then closes (reactor-c `send_failed_signal`). The RTI treats it as a
lost connection (`NOT_CONNECTED`, next event FOREVER, grants again).

`Runtime.rti` gives the end of the RTI as a value, `RtiEnd`:

- `Finished(lost, failed)`: every federate has finished, was lost or has failed;
- `Closed`: the RTI was released before that. Without this value, whoever waits would wait forever.

The caller decides what a failed federate means. The RTI process of a generated `main` (`--rti`)
fails then, as reactor-c (`_lf_federate_reports_error`). A lost federate alone is no error.

The RTI can also end first: it crashes (its connections close: `Lost(RTI)`), or it stops on a
signal and sends `Failed` to every federate (`Rti.abort`, reactor-c `termination`). A federate that
gets either, before its `Done` (reactor-c `listen_to_rti_net`, then `handle_rti_failed_message`):

- stops one microstep after the tag it has begun (its stop tag is `current + 1 µstep`);
- in centralized coordination, takes TAG(forever) and assumes every input known up to forever, so
  nothing waits for a grant;
- sends nothing more to the RTI, and stderr reports the lost RTI.

Before the start time it cannot run; its start fails with "the RTI failed before the start". After
its `Done` nothing changes: a normal RTI closes its connections when every federate has finished.

```mermaid
sequenceDiagram
  participant RTI
  participant A as federate a
  participant B as federate b
  RTI->>A: Start(t)
  RTI->>B: Start(t)
  Note over A,B: run to (25 ms, 0)
  RTI--xA: Failed(RTI) or connection closed
  RTI--xB: Failed(RTI) or connection closed
  Note over A: stop tag (25 ms, 1), TAG forever
  Note over B: stop tag (25 ms, 1), TAG forever
  A-->>A: shutdown at (25 ms, 1)
  B-->>B: shutdown at (25 ms, 1)
```

Scenarios end the RTI 25 ms after it sent the start time, in both coordinations, in memory and
over TCP, with a 1 s timeout: every federate ends one microstep after a tag it began, long before
the timeout. Without the rule a centralized federate waits for a grant forever.

The RTI's side of `Failed` is tested with frames fed by hand. A federate sends `Failed` only when
its run fails, and in one process feature 019 stops every federate on such a fault, so no
scenario runs a full federation with one failing federate.

## Addresses and TCP

- `Transport.addresses(asm)`: each federate at its `at` host, the RTI at the federation's `rti`
  host (default `localhost:15045`, the reactor-c RTI port). A federate without `at` is at
  `localhost:0`.
- A network transport needs a fixed port for every node: `checkPorts` rejects port 0. There is no
  address discovery.
- TCP: each local node listens; a node opens one connection per peer on its first send and retries
  for up to 30 s. Closing drains the queued frames first (at most 5 s).
- Tests use ports the operating system chooses (`ServerSocket(0)`), so the Typelevel and ZIO
  feature suites can run at the same time.

## Rules

- **AddressesFromPlacement**: addresses come from `at` and `rti`.
- **NetworkTransportNeedsFixedPorts**: port 0 is rejected for a network transport.
- **EarlyFrameWaitsForJoin**: a frame to a node that has not joined waits for the join.
- **LostConnectionResigns**: a federate whose connection closes without `Done` counts as
  resigned at the RTI; decentralized receivers assume its inputs absent.
- **FailedFederateResigns**: a federate that sends `Failed` counts as resigned and failed.
- **RtiReportsEnd**: when every federate has resigned, the RTI reports the lost and failed ones, once.
- **RtiClosedEarly**: an RTI that is released before that reports `Closed`.
- **RtiProcessReportsFailure**: the `--rti` process fails if a federate reported failure.
- **FederateStopsWhenRtiFails**: a federate that loses the RTI (or gets `Failed` from it) before
  its `Done` stops one microstep after the tag it has begun, with TAG(forever).

Invariants:

- **BinaryRoundTrip**: reading a frame's binary form gives the frame (tags over the whole range:
  NEVER, negative times, FOREVER).
- **FramedAsLengthThenBytes**: on a stream a frame is a 4-byte length, then its binary form.
- **InOrderPerPair**: frames between one pair of nodes arrive in send order.
- **TcpEqualsInMemory**: a federation over TCP gives the trace and final tags of the in-memory run
  and of the program without federates (both coordinations, fast mode and real-time stop
  consensus, zero-delay cycle with PTAG). Decentralized stop consensus with an `after 5 ms` link
  may end up to 5 ms past the twin's stop tag (see
  [017 FederatesStopAtOneTag](../017-federation-centralized/017-federation-centralized.md)), never later.

## Deviations from upstream

- **Own wire format.** The frames follow reactor-c `net_common.h` in meaning, not in bytes. A
  Scala node cannot talk to a reactor-c RTI or federate.
- **No address advertisement.** reactor-c federates register their port with the RTI
  (`ADDRESS_ADVERTISEMENT`/`ADDRESS_QUERY`); here every address is fixed in the program.
- **Peer-to-peer connections in both coordinations.** In centralized coordination every message
  still goes through the RTI, as in reactor-c; the transport offers connections between any pair.
- **No security.** As LF's default: no authentication, no encryption.
- **A library RTI does not exit on a failed federate.** reactor-c's RTI exits with an error code
  when a federate reports failure. The `--rti` process does the same. But `Runtime.rti` is a library
  call: it reports the failure in `RtiEnd.Finished`, and the caller decides. The runtimes in this repository stop
  the whole federation on an unhandled fault anyway (feature 019).
