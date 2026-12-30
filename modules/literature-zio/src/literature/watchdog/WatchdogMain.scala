package literature.watchdog

import literature.Run
import reactors.*

object WatchdogDemoCosts:
  /** Value k is produced at 500 ms × k; every fourth one (each 2 s) takes 300 ms. */
  val slowSource: BodyTime = BodyTime.Virtual((fqn, t) =>
    if fqn == "main.s.produce" && t.time % 2.sec.toNanos == 0 then 300.ms else Duration.Zero
  )

@main def watchdogMain(): Unit =
  Run.print(Run.federation(WatchdogDemo(), 5.sec, WatchdogDemoCosts.slowSource))
