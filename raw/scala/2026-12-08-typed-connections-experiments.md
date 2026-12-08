# Typed connections: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

Context: the owner asked (2026-12-08) for typed connections, connection direction by types (with
the assembly check kept as backstop), immutable messages, codecs, an opaque physical time, typed
mutation effects and separation checking. This file covers the connections.

Setup: probes with `scala-cli compile --server=false -S 3.10.1 -O -experimental --extra-jars
out/core/compile.dest/classes`; then `./mill -k __.compile + __.test.compile` and `./mill __.test`.

## E34. Untyped connections compile

Before: `connect(from: PortSet[?], to: PortSet[?])`. `connect(s.out /* Output[Int] */, d.in /*
Input[String] */)` and the reversed `connect(d.in, s.out)` compiled; the assembly rejected only the
direction. The type mismatch reached the reader.

## E35. Direction and level as type members

`PortSet` got `type Dir <: PortDirection` (`InputDir`/`OutputDir`; fixed in `Input`/`Output`,
refined for multiports), `type Owner <: Reactor` and `type Up` (the owner's container). `child`,
`bank`, `enclave` return `R { type Enclosing = this.type }`; `input[T]` returns
`In[T] = Input[T] { type Group = Member; type Owner = Reactor.this.type; type Up = Enclosing }`.

```scala
type Source[R, T] = PortSet[? <: T] { type Dir = InputDir; type Owner = R }
                  | PortSet[? <: T] { type Dir = OutputDir; type Up = R }
def connect[T](from: Source[this.type, T], to: Target[this.type, T])
```

Results: Int to String, reversed, grandchild input, own output to own input: all rejected
(`Found: (Top.this.d.in : Top.this.d.In[String]) Required: Top.this.Target[Int]`). Int to `Any`
accepted.

- First try had `Owner <: Reactor { type Parent = this.type }` for child ends. `b(0).in` (bank member,
  unstable prefix) failed: the type became `b.MemberOf#In[Int]` and the owner bound was lost. A
  separate member `Up = Enclosing` survives the unstable prefix: `?1.Enclosing` dealiases.
- `Channels.apply(i)` must spell the refinement inline. With an alias (`type Channel = Port[T] {...}`)
  `r4(0).in2(0).set(44)` lost its `Group`: `No given instance of type Ctx[...MemberOf#in2.Channel &
  ...Channel#Group]`.
- `interleaved` in `Dsl.scala` (safe mode) cannot cast: `Cannot use asInstanceOf in safe mode`. The
  cast moved to `BankPorts.interleaved` in `Model.scala`.

## E36. Name clashes of new members

- Type aliases `Source[T]`/`Target[T]` as members of `Reactor` clash with user classes named
  `Source` (36 LF examples have `reactor Source`; a test had a nested `class Source`): inside a
  reactor, the inherited alias shadows the top-level class. Moved to `object Reactor`.
- `type Parent` would clash with `reactor Parent` (4 LF examples): renamed `Enclosing`.
- The generator wraps a reactor body in `trait Body` inside the companion object: in an expanded
  field type (E31) the owner is `Body.this.type`, not `<Class>.this.type` (which named the object).

## E37. What the typed check found

- `CompileChecksSuite` snippet connected `lag: Output[Long]` to `in: Input[Int]`: a real mismatch.
- Explicit child field types (`val a: Container = childNamed(...)`, 77 in feature steps) drop
  `Enclosing`; removed (inferred types).
- Programs built from data (LF elaborator, random networks, step-chosen topologies) and the
  run-time direction scenarios of 003 use the untyped `connectDynamic`.
