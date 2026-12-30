package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking
import language.experimental.safe // top-level definitions cannot be `@assumeSafe`

/** LF `interleaved(b.out)`. */
def interleaved[T](ps: BankPorts[T]^): Interleaved[T] = Interleaved.of(ps)
