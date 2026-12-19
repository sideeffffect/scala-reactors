package reactors.features

import dotty.tools.dotc.Driver
import dotty.tools.dotc.reporting.StoreReporter

import java.nio.file.Files
import scala.jdk.CollectionConverters.*

/** The Scala examples of the documents in `docs/features` compile with the capability DSL. A
  * ```scala block that declares a reactor (`extends Reactor`) is a complete example: it is compiled
  * with capture checking and `import reactors.cap.*`. The blocks of one document share a package,
  * so a later block may use a reactor of an earlier one. Not compiled: a block that shows a compile
  * error (a `// error:` comment), a block with an elision (`...`), and a block without a reactor
  * class (a fragment).
  */
class DocExamplesSuite extends munit.FunSuite:

  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private val Block = """(?s)```scala\n(.*?)```""".r

  /** (document name, block number from 1, source) of every complete example. */
  private def examples: Vector[(String, Int, String)] =
    val dir = Repo.root.resolve("docs/features")
    Files
      .list(dir)
      .iterator
      .asScala
      .filter(_.toString.endsWith(".md"))
      .toVector
      .sortBy(_.toString)
      .flatMap { f =>
        val name = f.getFileName.toString.stripSuffix(".md")
        Block
          .findAllMatchIn(Files.readString(f))
          .map(_.group(1))
          .zipWithIndex
          .collect {
            case (b, i)
                if b.contains("extends Reactor") && !b
                  .contains("// error:") && !b.contains("...") =>
              (name, i + 1, b)
          }
      }

  /** Documents whose examples are not yet ported to the capability DSL; a stale entry fails. */
  private val pending: Set[String] = Set(
    "003-connections",
    "005-timers",
    "006-logical-actions",
    "007-physical-actions",
    "009-deadlines",
    "010-modes",
    "012-mutations",
    "013-supervision",
    "014-watchdogs",
    "015-enclaves",
    "022-lf-validator",
    "023-lf-scala-generator",
    "024-lf-exporter",
    "030-inheritance",
    "034-safe-dsl",
    "035-effect-capabilities"
  )

  private def packageOf(doc: String): String = s"docs_${doc.take(3)}"

  /** The block as a file: package, language imports and `reactors.cap.*` unless it has them. */
  private def file(doc: String, b: String): String =
    val (lang, rest) = b.linesIterator.toVector.partition(_.startsWith("import language."))
    val header = (lang :+ "import language.experimental.captureChecking").distinct
    val cap = if rest.exists(_.startsWith("import reactors.cap.*")) then Vector()
    else Vector("import reactors.cap.*")
    (Vector(s"package ${packageOf(doc)}", "") ++ header ++ cap ++ rest).mkString("", "\n", "\n")

  test("every complete Scala example in docs/features compiles") {
    val all = examples
    val stale = pending -- all.map(_._1)
    assert(stale.isEmpty, s"stale pending entries: $stale")
    val ex = all.filterNot((doc, _, _) => pending(doc))
    assert(ex.nonEmpty, "no complete examples")
    val dir = Files.createTempDirectory("reactors-doc-examples")
    val files = ex.map { (doc, n, b) =>
      val p = dir.resolve(s"${packageOf(doc)}_$n.scala")
      val _ = Files.writeString(p, file(doc, b))
      p
    }
    val cp = sys.env.getOrElse("COMPILE_CLASSPATH", sys.error("COMPILE_CLASSPATH is not set"))
    val reporter = StoreReporter(null)
    val args = Seq("-classpath", cp, "-d", dir.toString, "-experimental", "-color:never") ++
      files.map(_.toString)
    val _ = Driver().process(args.toArray, reporter)
    val errors = reporter.removeBufferedMessages
      .filter(_.level >= dotty.tools.dotc.interfaces.Diagnostic.ERROR)
      .map { d =>
        val pos = d.position
        val where =
          if pos.isPresent then s"${pos.get.source.name}:${pos.get.line + 1}" else "?"
        s"$where: ${d.message}"
      }
    assert(
      errors.isEmpty,
      s"${errors.size} errors in ${ex.size} examples:\n${errors.mkString("\n\n")}"
    )
  }
