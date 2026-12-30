package literature.causality

import literature.Run
import reactors.*

@main def causalityMain(): Unit =
  try Assembly.of(loop)
  catch case e: AssemblyError => println(s"rejected: ${e.getMessage}")
  Run.print(Run.fast(delayed, 1.sec))
  Run.print(Run.fast(reordered, 1.sec))
