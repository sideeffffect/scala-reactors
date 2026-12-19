package literature.bully

import literature.Run
import reactors.*

class HeartbeatBullySuite extends munit.FunSuite:

  private def at(s: Int, micro: Int = 0) = Tag(s.sec.toNanos, micro.toLong)

  /** (tag, message) of every node's `log`, in trace order. */
  private lazy val log: Vector[(Tag, String)] =
    Run
      .fast(HeartbeatBully(), 30.sec)
      .trace
      .flatMap(e => e.writes.collect { case (p, s: String) if p.endsWith(".log") => e.tag -> s })

  /** Primary `p` from second `s`: the mode switch is one microstep after the decision. */
  private def reign(p: Int, s: Int) = Vector(
    at(s, 1) -> s"primary $p sends heartbeat",
    at(s + 1) -> s"primary $p sends heartbeat",
    at(s + 2) -> s"primary $p sends heartbeat",
    at(s + 3) -> s"primary $p fails"
  )

  private def prospects(s: Int, ids: Int*) =
    ids.toVector.map(i => at(s, 1) -> s"node $i is a prospect")

  test("nodes 3, 2, 1, 0 become primary in turn, 5 periods after the last one failed") {
    // A primary fails at s; the backups count missed heartbeats at s + 1, s + 2, s + 3 and bid at
    // that last tag. The reveal and the sorry take one period each, so the winner, which gets no
    // sorry, is primary 2 periods later.
    val expected =
      (0 to 3).map(i => at(0) -> s"start node $i").toVector ++
        reign(3, 0) ++ prospects(6, 0, 1, 2) ++
        reign(2, 8) ++ prospects(14, 0, 1) ++
        reign(1, 16) ++ prospects(22, 0) ++
        reign(0, 24)
    assertEquals(log.filterNot(_._2.startsWith("heartbeat from")), expected)
  }

  test("every lower node hears each heartbeat one period after it is sent") {
    val sent = log.collect { case (t, s"primary $p sends heartbeat") => (t.time, p.toInt) }
    val heard = log.collect { case (t, s"heartbeat from $p") => (t.time, p.toInt) }
    // The nodes above the primary have failed and hear nothing: a heartbeat of p reaches p nodes.
    val expected = sent.flatMap((t, p) => Vector.fill(p)((t + 1.sec.toNanos, p)))
    assertEquals(heard.sorted, expected.sorted)
  }
