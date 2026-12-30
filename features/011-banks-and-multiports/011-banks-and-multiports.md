# Banks and multiports

A **bank** is several instances of one reactor class. Each member knows its **bank index**. A
**multiport** is a port with several **channels**. A connection flattens its left and right sides
into lists of channels and pairs them in order. With banks and multiports, one connection
statement wires many reactors.

| Artefact | Path |
|---|---|
| Spec | [`features/011-banks-and-multiports/011-banks-and-multiports.allium`](011-banks-and-multiports.allium) |
| Scenarios | [`features/011-banks-and-multiports/banks-and-multiports.feature`](banks-and-multiports.feature) |
| Code | `modules/core/src/reactors/Model.scala` (`Bank`, `Bank.ports`, `BankPorts`, `MultiPort`, `Interleaved`, `interleaved`, `Bank.apply`, `MultiPort.input`, `Connection.asBroadcast`), `Assembly.scala` (`pairs`, width checks) |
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
final class Node(idx: Int, n: Int) extends Stateless:
  val in = MultiPort.input[Int](n)
  val out = MultiPort.output[Int](n)
  override def inputs = Vector(in)
  override def outputs = Vector(out)

final class Top extends Stateless:
  val nodes = Bank(2)(Node(_, 2))          // members nodes[0], nodes[1]
  override def children = Vector(nodes)
  override def connections = Vector(nodes.ports(_.out) ~> interleaved(nodes.ports(_.in)))
```

- `Bank(n)(make)` creates `n` members `b[0] .. b[n-1]`; `make` gets the bank index. A member reads
  it as `bankIndex`.
- `b.ports(_.p)` is LF `b.p`: the port `p` of every member.
- A multiport has `width` channels; `in(i)` is channel `i`. A reaction triggered by a multiport
  runs when any channel is present; `in.values` gives `Some` for present and `None` for absent
  channels, `in.presentChannels` the present indexes in increasing order, whatever order they
  were written in (as `lf_multiport_iterator`, `Sparse.lf`).
- `make` may compute a parameter from the bank index: LF `new[4] Source(value = {= table[bank_index] =})`
  is `Bank(4)(i => Source(table(i)))` (`BankIndexInitializer.lf`).
- A reaction may write the inputs of the members of a child bank one by one when it declares the
  bank port as an effect: `Reaction[S].on(t).effects(test)(_.in)((s, _) => (s, test(0).in := v))`
  (LF `-> test.in`, `lf_set(test[i].in, v)`; `DualBanks.lf`, `ReactionToContainedBank.lf`).
  `.on(test)(_.out)` and `.uses(test)(_.out)` do the same for reads. To write all members, keep the
  bank port in a field: `val testIn: BankPorts[Int] = test.ports(_.in)`, then
  `.effects(testIn)((s, _) => (s, Effects.all(testIn.channels.map(_ := v))))`. A bank two levels
  down is not writable. A write to a bank that the reaction does not declare does not compile:
  `test(i).in := v` has the effect set `{test}`. A write to another port of a declared bank
  compiles and fails the run, as does code that is not capture-checked.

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
| `a1.out, a2.out -> b.in` | a list of port references: their channels are concatenated in order (`connectAll`) |

`after d` on a connection between banks or multiports delays every channel pair by `d`
(`BroadcastAfter.lf`, `MultiportToBankAfter.lf`). Direct connections compose through levels of
hierarchy: a bank inside a container inside a bank feeds a multiport at the same tag
(`MultiportFromHierarchy.lf`, `NestedBanks.lf`, `NestedInterleavedBanks.lf`).

```mermaid
flowchart LR
  subgraph A["a[i] (bank of 2)"]
    B0["b[0].y (2)"] --> X["x (4)"]
    B1["b[1].y (2)"] --> X
  end
  X -->|"(a.x)+ : 8 channels, twice"| L["c.z (3x2), d.u (2), e.t (8)"]
```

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
  m -- no --> warn2["warning; right channel j gets left channel j mod left width\n(the last repetition is partial)"]
```

## Rules

- **ConnectionPairsChannels**: equal widths: the i-th left channel feeds the i-th right channel.
- **WidthMismatchWarns**: different widths are a warning; the surplus channels stay unconnected.
  The warning fails `Assembly.of` unless the connection allows it:
  `(a(_.o) ~> b(_.i)).allowing(Warning.WidthMismatch)` ([Warnings](../033-warnings/033-warnings.md)).
- **BroadcastRepeatsLeft**: `(left)+ -> right` repeats the left side.
- **BroadcastWidthWarns**: a right width that is not a multiple of the left width is a warning;
  the last repetition is partial. It fails assembly unless the connection allows
  `Warning.WidthNotMultiple`.
- **ReactionWritesBankInputs**: a reaction writes the inputs of a child bank's members when it
  declares the bank port. A write to a bank that is not declared is a compile error (capture
  checking); a write to another port of a declared bank fails the run.
- **MultiportTriggersReaction**: a reaction on a multiport runs when any channel is present.

Invariants:

- **BankHasWidthMembers**, **BankIndexInRange**: a bank of width n has members 0 .. n-1.
- **BankMajorOrder**, **InterleavedOrder**: the two flattening orders above.
- **ConcatenatedOrder**: `a, b -> c` lists the channels of `a`, then of `b`.
- **EveryChannelDelayed**: `after` applies to every channel pair.
- **ChannelPathsCompose**: direct connections through levels of hierarchy deliver at the same tag.
- **BankIndexInInitializers**: a parameter initializer may use the bank index.
- **PresentChannelsInOrder**: present channels are iterated in increasing order.
- **MemberRunsLikeAlone**: members do not interfere. A "for any" scenario puts 1 to 3 copies of
  a random network in a bank and checks that each member runs exactly like the network alone.

## Ported LF tests

`test/C/src/multiport`: `MultiportFromHierarchy`, `InterleavedHierarchy`,
`NestedInterleavedBanks`, `NestedBanks`, `MultiportToMultiport2`, `BroadcastAfter`,
`MultiportToBankAfter`, `BankIndexInitializer`, `DualBanks`, `ReactionToContainedBank`,
`ReactionToContainedBank2`, `ReactionToContainedBankMultiport`, `Sparse`. The programs are in
`modules/features/test/src/reactors/features/steps/BankUpstream.scala`; the checks of the LF
reactors became values on a `got` port.

## Deviations from upstream

The rules follow the LF handbook (multiports and banks, `interleaved`, broadcast, width
warnings) and lfc, except one: a width warning fails assembly unless allowed at its connection
(upstream only prints it; owner decision 2026-12-19, [Warnings](../033-warnings/033-warnings.md)). lfc rejects
every undeclared write to a bank input at compile time. Here a write to an undeclared bank is a
compile error, and a write to an undeclared port of a declared bank is a run-time error: the
capture set names the bank, not its ports. `interleaved` is not supported in the TypeScript and Rust targets of LF; this
runtime supports it.

## Changes

- 2026-12-30: a bank is a capability. `test(i).in := v` without a declaration does not compile (it
  failed the run). New: `.on(b)(_.p)`, `.uses(b)(_.p)`, `.effects(b)(_.p)`.

- 2026-12-30: an undeclared write to a child bank's input through a named member is a compile
  error with the typed builder (it failed the run). `Bank.views` gives the members to
  capture-checked code.

- 2026-12-19: width warnings fail `Assembly.of` unless the connection allows them (`allow`).

- 2026-12-06: a broadcast whose right width is not a multiple of the left width was an assembly
  error. LF only warns (`LFValidator.checkConnection`) and lfc repeats the left side with a partial
  last repetition (`ReactorInstance.connectPortInstances`); the runtime now does the same.
