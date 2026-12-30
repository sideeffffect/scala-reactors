package literature.carbrake

import literature.Run
import reactors.*

/** The driver: a thread that presses the pedal at the physical times `presses` after the start
  * time. The physical action gets those tags.
  */
def pedalPresses(presses: Vector[Duration]): Source[Unit] = Source.callback { h =>
  val t = Thread { () =>
    try
      presses.foreach { p =>
        val wait = (h.startTime + p.toNanos - System.currentTimeMillis * 1000000L) / 1000000L
        if wait > 0 then Thread.sleep(wait)
        h.schedule(())
      }
    catch case _: InterruptedException => ()
  }
  t.setDaemon(true)
  t.start()
  () => t.interrupt()
}

object CarBrakeCosts:
  /** The assistant's analysis of each frame takes `tm.analysis` of physical time. */
  def analysis(tm: Timing = Timing.source): BodyTime =
    Run.costs("main.vision.assistant.analyse" -> tm.analysis)

@main def carBrakeMain(): Unit =
  val presses = Vector.tabulate(9)(k => (1005 * (k + 1)).ms)
  for w <- Wiring.values do
    println(s"--- $w")
    Run.print(Run.federation(CarBrake(w, pedalPresses(presses)), 10.sec, CarBrakeCosts.analysis()))
