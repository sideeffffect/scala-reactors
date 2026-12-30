# Codec derivation: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

## E39. `derives Codec` with `Mirror`

Before: `link` already required `Codec[T]` (a `using` parameter), with givens for `Int`, `Long`,
`Double`, `Boolean`, `String`, `Unit` and `Codec.via`. A case class needed a hand-written codec.

Change: `Codec` moved to `Codec.scala`; givens for `Float`, `Short`, `Byte`, `Char`, `Duration`,
`Option`, `Vector`, `List`, tuples (`inline given tuple[T <: Tuple](using Mirror.ProductOf[T])`);
`inline def derived[T](using m: Mirror.Of[T])`.

- `summonAll[Tuple.Map[m.MirroredElemTypes, Codec]]` fails for a sum: the cases have no given.
  Fix: per element `summonFrom { case c: Codec[A] => c; case m: Mirror.Of[A] => derived[A] }`,
  recursing over the element tuple with `erasedValue`.
- The inline part only collects codecs; the casts (`asInstanceOf`, `productIterator`) are in the
  non-inline private `product`/`sum`. So `derives Codec` works in a safe-mode file (probe: case
  class, enum with a case object, a container with `Vector`, `Option` and a tuple; linked in a
  `Federation`). A class without a codec: `No given instance of type reactors.Codec[Opaque]`.
- Format: frames (`Int` count, then `Int` length + bytes per part); a sum writes the ordinal frame
  and the case frame.
- Round trip, 100 random values each (scalacheck, 016 `CodecRoundTrip`): case class, enum,
  container. Green.
