// (c) Lambdas over read-only `Mutable` values (E78: why FederateLink.scala is unchecked).
package probe
import language.experimental.separationChecking

final class Sched extends caps.Mutable:
  private var n = 0
  def peek: Int = n                 // read-only
  update def bump(): Unit = n += 1

final class Coord(init: Vector[Sched]) extends caps.Mutable:
  private var runs: Vector[Sched] = init
  private var link: Option[Sched] = None
  def total: Int = runs.map(_.peek).sum           // C1a: lambda over read-only elements
  def each(): Unit = runs.foreach(s => println(s.peek)) // C1b
  def linked: Int = link.map(_.peek).getOrElse(0) // C1c: Option lambda
  def loop: Int =                                 // C1d: while loop (worked on 3.10.1)
    var i = 0; var t = 0
    while i < runs.size do { t += runs(i).peek; i += 1 }
    t
  update def attach(rs: Vector[Sched]): Unit = runs = rs // C1e: store a read-only parameter
