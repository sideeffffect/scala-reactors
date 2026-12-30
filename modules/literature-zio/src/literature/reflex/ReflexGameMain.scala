package literature.reflex

import literature.Run
import reactors.*
import reactors.zio.Runtime

/** The keyboard as the source of a physical action: a thread reads lines until end of input and
  * reports a newline per line, then [[Eof]] once.
  */
val keyboard: Source[Char] = Source.callback { h =>
  val t = Thread(() =>
    Iterator.continually(System.in.read()).takeWhile(_ >= 0).filter(_ == '\n').foreach { _ =>
      h.schedule('\n')
    }
    h.schedule(Eof)
  )
  t.setDaemon(true)
  t.start()
  // A thread blocked in `read` cannot be interrupted; it is a daemon and ends with the JVM.
  () => t.interrupt()
}

@main def reflexMain(): Unit =
  println("Watch for the prompt, then hit Return or Enter. Type Control-D (EOF) to quit.")
  val game = ReflexGame(2.sec, 8.sec, System.nanoTime, keys = Some(keyboard))
  val show: Runtime.Watch = (_, port, v) => if port == "main.g.log" then println(v)
  val _ = Run.interactive(game, 10.minutes, show)(_ => ())
