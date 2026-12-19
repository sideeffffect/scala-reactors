# Banks and multiports

A **bank** is several instances of one reactor class. Each member knows its **bank index**. A
**multiport** is a port with several **channels**. A connection flattens its left and right sides
into lists of channels and pairs them in order. With banks and multiports, one connection
statement wires many reactors.

| Artefact | Path |
|---|---|
| Spec | [`specs/011-banks-and-multiports.allium`](../../specs/011-banks-and-multiports.allium) |
| Scenarios | [`features/011-banks-and-multiports/`](../../features/011-banks-and-multiports/) |
| Code | `modules/core/src/reactors/cap/Banks.scala` (`Bank`, `inputs`, `outputs`, `interleaved`), `cap/Elements.scala` (`Multiport`, `MultiInput`, `MultiOutput`, `Split2`..`Split4`), `cap/Reactor.scala` (`Reactor.bank`, `Reactor.multiInput`, `Reactor.broadcast`), `Model.scala` (`BankPorts`, `MultiPort`, `Interleaved`), `Assembly.scala` (`pairs`, width checks) |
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
import language.experimental.captureChecking
import reactors.cap.*

final class Node(val idx: Int, n: Int) extends Reactor:
  val in: MultiInput[Int]^ = multiInput[Int](n)
  val out: MultiOutput[Int]^ = multiOutput[Int](n)

final class Top extends Reactor:
  val nodes: Bank^ = bank(2)(Node(_, 2))                       // members nodes[0], nodes[1]
  val outs: MultiOutput[Int]^ = nodes.outputs[Node](_.out)     // LF nodes.out
  val ins: MultiInput[Int]^ = nodes.inputs[Node](_.in)         // LF nodes.in
  connect(outs, interleaved(ins))
```

- `bank(n)(make)` creates `n` members `b[0] .. b[n-1]`; `make` gets the bank index (a
  constructor parameter, as generated code does).
- `b.inputs[R](_.p)` / `b.outputs[R](_.p)` is LF `b.p`: a view of the port `p` of every member, a
  multiport with one group of channels per member. The selector is a macro: a field that is not a
  port of that direction does not compile (**BankViewSelectsPort**). Each port has one view
  (**OneViewPerBankPort**): keep it in a `val`; a second view fails when the program is built.
- A multiport has `width` channels; `in(i)` is a read-only view of channel `i`
  (**ChannelViewIsReadOnly**); a reaction writes channel `i` of an effect with `out.set(i, v)`. A reaction triggered by a multiport
  runs when any channel is present; `in.values` gives `Some` for present and `None` for absent
  channels, `in.presentChannels` the present indexes in increasing order, whatever order they
  were written in (as `lf_multiport_iterator`, `Sparse.lf`).
- `make` may compute a parameter from the bank index: LF `new[4] Source(value = {= table[bank_index] =})`
  is `bank(4)(i => Source(table(i)))` (`BankIndexInitializer.lf`).
- A reaction may write the inputs of the members of a child bank one by one when it declares the
  bank view as an effect: `reaction(t).effects(ins) { ins.set(i, v) }` (LF `-> test.in`,
  `lf_set(test[i].in, v)`; `DualBanks.lf`, `ReactionToContainedBank.lf`). A bank two levels down
  is not writable; an undeclared write does not compile (static reaction) or fails the run
  (dynamic reaction).

## Split views

A multiport (or a bank view) is one capability: a reaction that declares it may write every
channel. To let two reactions write two channels independently, split it at creation:

```scala
import language.experimental.captureChecking
import reactors.cap.*

final class Worker(val index: Int) extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(in).effects(out)(out.set(in.get * 2))

final class Farm extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 1.ms)
  val ws: Bank^ = bank(2)(i => Worker(i))
  val ins: Split2[Int]^ = ws.inputs[Worker](_.in).split2()     // ins.c0, ins.c1, ins.all
  val outs: MultiOutput[Int]^ = ws.outputs[Worker](_.out)
  val g0: Output[Int]^ = output[Int]
  val g1: Output[Int]^ = output[Int]
  val k0: State.Of[Int, this.type]^ = state(0)
  val k1: State.Of[Int, this.type]^ = state(0)
  par(                                                          // separate: one level
    reaction(t).effects(ins.c0).writes(k0) { k0.update(_ + 1); ins.c0.set(k0.get) },
    reaction(t).effects(ins.c1).writes(k1) { k1.update(_ + 2); ins.c1.set(k1.get) }
  )
  reaction(outs).effects(g0, g1) { g0.set(outs(0).get); g1.set(outs(1).get) }
```

```mermaid
flowchart LR
  m["ws.inputs(_.in)<br/>MultiInput, width 2"] -- "split2() consumes it" --> s
  subgraph s["Split2"]
    c0["c0: Port"]
    c1["c1: Port"]
    all["all: Multiport^{c0, c1}"]
  end
  r1["reaction 1<br/>effects(c0)"] --> c0
  r2["reaction 2<br/>effects(c1)"] --> c1
  c0 --> w0["ws[0].in"]
  c1 --> w1["ws[1].in"]
```

- **SplitGivesChannelViews**: `split2()` .. `split4()` give one port capability per channel and
  `all` for a reaction that needs every channel. The arity must equal the width: `split2` of a
  width-3 multiport fails when the program is built ("split2 needs width 2").
- **SplitConsumesMultiport**: the split takes the multiport `consume`. With separation checking,
  a use of the multiport after the split, or a second split, does not compile ("which was passed
  as a consume parameter to method split2").
- Two reactions on separate views are separate footprints: they share a level
  ([004](004-precedence-and-levels.md#relaxed-priority-edges-and-par)), and `par` checks it.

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
  `connect(a.o, b.i, allow = Set(Warning.WidthMismatch))` ([Warnings](033-warnings.md)).
- **BroadcastRepeatsLeft**: `(left)+ -> right` repeats the left side.
- **BroadcastWidthWarns**: a right width that is not a multiple of the left width is a warning;
  the last repetition is partial. It fails assembly unless the connection allows
  `Warning.WidthNotMultiple`.
- **ReactionWritesBankInputs**: a reaction writes the inputs of a child bank's members when it
  declares the bank view.
- **SplitGivesChannelViews**, **SplitConsumesMultiport**, **ChannelViewIsReadOnly**,
  **BankViewSelectsPort**, **OneViewPerBankPort**: the views above.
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
warnings) and lfc, except two:

- A width warning fails assembly unless allowed at its connection (upstream only prints it;
  owner decision 2026-12-19, [Warnings](033-warnings.md)).
- **Split views instead of indexing.** LF writes `out[i]` and `b[i].p` in a body. In the
  capability DSL every element is a capability and the body may use only what the reaction
  declares. `out(i)` and `ws(i).out` are not capability paths (a compiler limit, finding F5 in
  [Capture-Checking Compiler Issues](../../wiki/scala/capture-checking-compiler-issues.md)), so a
  reaction declares the whole multiport and writes `out.set(i, v)`, or declares a split view
  (Capybara disjoint splitting). Argument: the pairing of channels and the values are the same
  as in LF; what changes is the declaration, which is finer (one channel) or the same (the whole
  port, as LF `-> out`). A bank port has one view (a second view would alias the same ports).
  The LF generator rewrites `out[i]` / `b[i].p` to these forms (feature 023).

`interleaved` is not supported in the TypeScript and Rust targets of LF; this runtime supports it.

## Changes

- 2026-12-19: width warnings fail `Assembly.of` unless the connection allows them (`allow`).

- 2026-12-06: a broadcast whose right width is not a multiple of the left width was an assembly
  error. LF only warns (`LFValidator.checkConnection`) and lfc repeats the left side with a partial
  last repetition (`ReactorInstance.connectPortInstances`); the runtime now does the same.
