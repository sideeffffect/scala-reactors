package literature.bully

import literature.Run
import reactors.*

@main def bullyMain(): Unit = Run.print(Run.fast(HeartbeatBully(), 30.sec))
