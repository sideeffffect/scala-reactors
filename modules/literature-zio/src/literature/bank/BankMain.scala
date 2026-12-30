package literature.bank

import literature.Run
import reactors.*

@main def bankMain(): Unit =
  Run.print(Run.fast(Simple(), 10.sec))
  Run.print(Run.fast(WithProxy(), 10.sec))
