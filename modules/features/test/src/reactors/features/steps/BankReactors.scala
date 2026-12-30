package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/011-banks-and-multiports (capture-checked, safe mode).

/** Writes its bank index on `out` at startup. LF `bank_index` is the constructor index. */
final class BankIndexSource(index: Int) extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(out)((s, _) => (s, out := index))
  )

/** Writes `value` on `out` at startup. */
final class BankValueSource(value: Int) extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(out)((s, _) => (s, out := value))
  )

/** At startup writes `10 * index + j` on each channel `j` of `out` that is in `only`. */
final class BankMultiSource(index: Int, width: Int, only: Set[Int]) extends Stateless:
  val out: MultiPort[Int] = MultiPort.output[Int](width)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S]
      .on(startup)
      .effects(out)((s, _) =>
        (s, Effects.all((0 until width).filter(only).map(j => out(j) := 10 * index + j)))
      )
  )

/** Reads a multiport: writes the channel values (`-` when absent) and the present channels. */
final class BankGather(width: Int) extends Stateless:
  val in: MultiPort[Int] = MultiPort.input[Int](width)
  val got: Output[String] = Output[String]
  val present: Output[String] = Output[String]
  override def inputs = Vector(in)
  override def outputs = Vector(got, present)
  override def reactions = Vector(
    Reaction[S].on(in).effects(got, present) { (s, v) =>
      (
        s,
        (got := v.values(in).map(_.fold("-")(_.toString)).mkString(", ")) ++
          (present := v.presentChannels(in).mkString(", "))
      )
    }
  )

/** A member of a mesh: sends `10 * idx + j` on channel `j`, writes what it receives. */
final class BankNode(idx: Int, n: Int) extends Stateless:
  val in: MultiPort[Int] = MultiPort.input[Int](n)
  val out: MultiPort[Int] = MultiPort.output[Int](n)
  val got: Output[String] = Output[String]
  override def inputs = Vector(in)
  override def outputs = Vector(out, got)
  override def reactions = Vector(
    Reaction[S]
      .on(startup)
      .effects(out)((s, _) => (s, Effects.all((0 until n).map(j => out(j) := 10 * idx + j)))),
    Reaction[S]
      .on(in)
      .effects(got)((s, v) => (s, got := v.values(in).map(_.fold("-")(_.toString)).mkString(", ")))
  )
