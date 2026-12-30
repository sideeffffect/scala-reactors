package literature.simultaneity

import literature.Run
import reactors.sec

@main def simultaneityMain(): Unit =
  Run.print(Run.fast(Simultaneity(), 1.sec))
  Run.print(Run.fast(Microsteps(), 1.sec))
  Run.print(Run.fast(NotSimultaneous(), 1.sec))
