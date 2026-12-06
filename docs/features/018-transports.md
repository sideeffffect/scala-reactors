# Transports

A **transport** moves the frames of the federation protocol between the nodes of a federation:
the RTI (node −1) and the federates (nodes 0 to n − 1). Delivery is reliable and in order for each
pair of nodes, as on TCP. The **in-memory** transport runs all nodes in one JVM and can inject
latency per frame. The **TCP** transports of the two families share one wire format, so nodes of
different families can form one federation. A federation over TCP gives the results of the
in-memory transport.

| Artefact | Path |
|---|---|
| Spec | [`specs/018-transports.allium`](../../specs/018-transports.allium) |
| Scenarios | [`features/018-transports/`](../../features/018-transports/) |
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

Invariants:

- **BinaryRoundTrip**: reading a frame's binary form gives the frame.
- **InOrderPerPair**: frames between one pair of nodes arrive in send order.
- **TcpEqualsInMemory**: a federation over TCP gives the trace and final tags of the in-memory run
  and of the program without federates (both coordinations, fast mode and real-time stop
  consensus, zero-delay cycle with PTAG). Decentralized stop consensus with an `after 5 ms` link
  may end up to 5 ms past the twin's stop tag (see
  [017 FederatesStopAtOneTag](017-federation-centralized.md)), never later.

## Deviations from upstream

- **Own wire format.** The frames follow reactor-c `net_common.h` in meaning, not in bytes. A
  Scala node cannot talk to a reactor-c RTI or federate.
- **No address advertisement.** reactor-c federates register their port with the RTI
  (`ADDRESS_ADVERTISEMENT`/`ADDRESS_QUERY`); here every address is fixed in the program.
- **Peer-to-peer connections in both coordinations.** In centralized coordination every message
  still goes through the RTI, as in reactor-c; the transport offers connections between any pair.
- **No security.** As LF's default: no authentication, no encryption.
