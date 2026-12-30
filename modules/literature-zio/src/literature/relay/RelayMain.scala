package literature.relay

import literature.Run
import reactors.*

@main def relayMain(): Unit = Run.print(Run.fast(Composite(), 1.sec))
