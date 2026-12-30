package literature.modal

import literature.Run
import reactors.*

@main def modalMain(): Unit = Run.print(Run.fast(ModalActions(), 4.sec))
