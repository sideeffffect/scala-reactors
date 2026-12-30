package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Programs that pass the compiler but break a declaration: the run-time checks catch them. */
object RuntimeCheckPrograms:

  /** `.connects(out)` accepts an own output: the body may connect it without declaring it. */
  final class ConnectsOwnOutput extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).connects(out).mutation { (s, _) =>
        (s, Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, out)))
      }
    )
