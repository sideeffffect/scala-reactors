package reactors

import java.nio.file.Files

import dotty.tools.dotc.Driver
import dotty.tools.dotc.reporting.StoreReporter

/** Compiles Scala sources with the Scala 3 compiler against the classpath in `COMPILE_CLASSPATH`
  * (the classpath of the tests) and returns the error messages.
  */
object Compile:
  private def classpath: String =
    sys.env.getOrElse("COMPILE_CLASSPATH", sys.error("COMPILE_CLASSPATH is not set"))

  /** Errors of `source`, compiled with `-experimental` and `options`. Empty if it compiles. */
  def errors(source: String, options: Seq[String] = Seq.empty): Vector[String] =
    val dir = Files.createTempDirectory("reactors-compile")
    val file = dir.resolve("Snippet.scala")
    val _ = Files.writeString(file, source)
    val reporter = StoreReporter(null)
    val args =
      Seq("-classpath", classpath, "-d", dir.toString, "-experimental", "-color:never") ++
        options :+ file.toString
    val _ = Driver().process(args.toArray, reporter)
    reporter
      .removeBufferedMessages(using dotty.tools.dotc.core.Contexts.NoContext)
      .filter(_.level >= dotty.tools.dotc.interfaces.Diagnostic.ERROR)
      .map(_.message)
      .toVector

  /** A capture-checked source, as LF generates it: the imports, then `body`. */
  def checked(body: String): String =
    s"""import language.experimental.captureChecking
       |import reactors.*
       |
       |$body
       |""".stripMargin
