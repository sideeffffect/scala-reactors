package reactors.lf

import java.nio.file.{Path, Paths}

/** The parser a shared suite tests. Each parser module's tests extend the suites and set it. */
trait ParserUnderTest:
  def parser: LfParser

object ParserUnderTest:

  /** Vendored LF files in `lfsyntax/test/resources/corpus`, on the classpath of dependent tests. */
  def corpusDir: Path = Paths.get(classOf[ParserUnderTest].getResource("/corpus").toURI)
