# Banks and multiports

A **bank** is several instances of one reactor class. Each member knows its **bank index**. A
**multiport** is a port with several **channels**. A connection flattens its left and right sides
into lists of channels and pairs them in order. With banks and multiports, one connection
statement wires many reactors.

| Artefact | Path |
|---|---|
| Spec | [`specs/011-banks-and-multiports.allium`](../../specs/011-banks-and-multiports.allium) |
| Scenarios | [`features/011-banks-and-multiports/`](../../features/011-banks-and-multiports/) |
| Code | `modules/core/src/reactors/Model.scala` (`Bank`, `Bank.ports`, `BankPorts`, `MultiPort`, `Interleaved`, `interleaved`, `Reactor.bank`, `Reactor.multiInput`, `Reactor.broadcast`), `Assembly.scala` (`pairs`, width checks) |
| Wiki | [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md) (Multiports and banks), [Runtime Implementation](../../wiki/project/runtime-implementation.md) |

## Declaring banks and multiports

```lf
reactor Node(bank_index: int = 0, n: int = 2) {
  input[n] in: int
  output[n] out: int
}
main reactor {
  nodes = new[2] Node()
  nodes.out -> interleaved(nodes.in)
}
```

```scala
final class Node(idx: Int, n: Int) extends Reactor:
  val in = multiInput[Int](n)
  val out = multiOutput[Int](n)

final class Top extends Reactor:
  val nodes = bank(2)(Node(_, 2))          // members nodes[0], nodes[1]
  connect(nodes.ports(_.out), interleaved(nodes.ports(_.in)))
```

- `bank(n)(make)` creates `n` members `b[0] .. b[n-1]`; `make` gets the bank index. A member reads
  it as `bankIndex`.
- `b.ports(_.p)` is LF `b.p`: the port `p` of every member.
- A multiport has `width` channels; `in(i)` is channel `i`. A reaction triggered by a multiport
  runs when any channel is present; `in.values` gives `Some` for present and `None` for absent
  channels, `in.presentChannels` the present indexes.

## How a connection pairs channels

```mermaid
flowchart LR
  subgraph left["b.out (bank-major)"]
    l0["b[0].out[0]"]
    l1["b[0].out[1]"]
    l2["b[1].out[0]"]
    l3["b[1].out[1]"]
  end
  subgraph right["g.in (width 4)"]
    r0["in[0]"]
    r1["in[1]"]
    r2["in[2]"]
    r3["in[3]"]
  end
  l0 --> r0
  l1 --> r1
  l2 --> r2
  l3 --> r3
```

| Form | Order of the channels |
|---|---|
| `b.p` | bank-major: all channels of member 0, then of member 1, ... (position = member × width + channel) |
| `interleaved(b.p)` | port-major: channel 0 of every member, then channel 1, ... (position = channel × bank width + member) |
| `(left)+ -> right` | broadcast: the left list repeats until it fills the right list |

### Full mesh with `interleaved`

`nodes.out -> interleaved(nodes.in)`, with the multiport width equal to the bank width, connects
every node to every node. Output channel `j` of member `i` feeds input channel `i` of member `j`:
the channel is the peer.

```mermaid
flowchart LR
  n0o0["nodes[0].out[0]"] --> n0i0["nodes[0].in[0]"]
  n0o1["nodes[0].out[1]"] --> n1i0["nodes[1].in[0]"]
  n1o0["nodes[1].out[0]"] --> n0i1["nodes[0].in[1]"]
  n1o1["nodes[1].out[1]"] --> n1i1["nodes[1].in[1]"]
```

## Widths

```mermaid
flowchart TD
  c["connection left -> right"] --> k{broadcast?}
  k -- no --> w{"left width = right width?"}
  w -- yes --> ok["pair channel i with channel i"]
  w -- no --> warn["warning; pair the first min(left, right) channels;\nthe rest stay unconnected"]
  k -- yes --> m{"right width a multiple\nof left width?"}
  m -- yes --> rep["right channel j gets left channel j mod left width"]
  m -- no --> err["assembly error"]
```

## Rules

- **ConnectionPairsChannels**: equal widths: the i-th left channel feeds the i-th right channel.
- **WidthMismatchWarns**: different widths are a warning; the surplus channels stay unconnected.
- **BroadcastRepeatsLeft**: `(left)+ -> right` repeats the left side; the right width must be a
  multiple of the left width.
- **MultiportTriggersReaction**: a reaction on a multiport runs when any channel is present.

Invariants:

- **BankHasWidthMembers**, **BankIndexInRange**: a bank of width n has members 0 .. n-1.
- **BankMajorOrder**, **InterleavedOrder**: the two flattening orders above.
- **MemberRunsLikeAlone**: members do not interfere. A "for any" scenario puts 1 to 3 copies of
  a random network in a bank and checks that each member runs exactly like the network alone.

## Deviations from upstream

None. The rules follow the LF handbook (multiports and banks, `interleaved`, broadcast, width
warnings). `interleaved` is not supported in the TypeScript and Rust targets of LF; this runtime
supports it.
