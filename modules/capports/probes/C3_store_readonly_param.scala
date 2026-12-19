// (c) Store a read-only parameter in a field (E78: needs a capture-set variable on 3.10.1).
package probe
import language.experimental.separationChecking

final class Sched3 extends caps.Mutable:
  private var n = 0
  def peek: Int = n

final class Coord3 extends caps.Mutable:
  private var runs: Vector[Sched3] = Vector.empty
  update def attach(rs: Vector[Sched3]): Unit = runs = rs // C3a
  def first: Int = runs(0).peek
