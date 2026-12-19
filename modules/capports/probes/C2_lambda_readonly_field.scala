// (c) As C1, but the field starts empty (no constructor parameter): lambdas only.
package probe
import language.experimental.separationChecking

final class Sched2 extends caps.Mutable:
  private var n = 0
  def peek: Int = n
  update def bump(): Unit = n += 1

final class Coord2 extends caps.Mutable:
  private var runs: Vector[Sched2] = Vector.empty
  private var link: Option[Sched2] = None
  def total: Int = runs.map(_.peek).sum                 // C2a
  def each(): Unit = runs.foreach(s => println(s.peek)) // C2b
  def linked: Int = link.map(_.peek).getOrElse(0)       // C2c
  def loop: Int =                                       // C2d
    var i = 0; var t = 0
    while i < runs.size do { t += runs(i).peek; i += 1 }
    t
