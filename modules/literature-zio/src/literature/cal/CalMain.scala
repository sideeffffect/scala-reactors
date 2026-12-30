package literature.cal

import literature.Run
import reactors.*

object CalCosts:
  /** `c1` takes `l` of physical time per input (L; source: 35 ms). */
  def latency(l: Duration = 35.ms): BodyTime = Run.costs("main.c1.process" -> l)

@main def calMain(): Unit =
  Run.print(Run.federation(Cal(1.sec, Some(200.ms)), 5.sec, CalCosts.latency()))
  Run.print(Run.federation(Cal(1.sec, None), 5.sec, CalCosts.latency()))
