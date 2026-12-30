package literature.traindoor

import literature.Run
import reactors.*

@main def trainDoorMain(): Unit =
  val main = TrainDoorWithDeadlines()
  println("Type g and Enter to lock and go, s and Enter to stop and unlock, Control-D to quit.")
  val r = Run.interactive(main, 10.minutes) { run =>
    Iterator.continually(Option(scala.io.StdIn.readLine())).takeWhile(_.isDefined).flatten.foreach {
      case "g" => run.schedule(main.controller(_.command), Command.Go)
      case "s" => run.schedule(main.controller(_.command), Command.Stop)
      case _   => ()
    }
    run.stop()
  }
  Run.print(r)
