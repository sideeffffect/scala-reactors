package literature.deadlines

import literature.Run
import reactors.*

object DeadlineTestCosts:
  /** The reaction `work` takes `d` of physical time (handbook: 20 ms). */
  def work(d: Duration = 20.ms): BodyTime = Run.costs("main.work" -> d)

object PeriodicDeadlineCosts:
  /** The startup reaction of each sensor takes `d` of physical time. */
  def startup(d: Duration): BodyTime =
    Run.costs(Vector("s1", "s2", "s3").map(s => s"main.$s.startup" -> d)*)

@main def deadlinesMain(): Unit =
  Run.print(Run.realTime(DeadlineTest(), 1.sec, bodyTime = DeadlineTestCosts.work()))
  Run.print(
    Run.realTime(
      PeriodicDeadline(500.ms, 2.sec),
      5.sec,
      workers = 3,
      bodyTime = PeriodicDeadlineCosts.startup(2.sec)
    )
  )
