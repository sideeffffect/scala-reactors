package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.rng.Seed
import org.scalacheck.{Gen, Prop, Shrink}
import reactors.features.{Repo, Steps, World}
import reactors.lf.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import scala.jdk.CollectionConverters.*

/** Steps of `features/020-lf-parser`; `LfFormatterSteps` builds on them. */
trait LfParserSteps extends World:
  import LfParserSteps.*

  /** The LF text of the scenario. */
  protected var lfText = Option.empty[String]

  /** The outcome of parsing `lfText`: an exception, or the parser's result. */
  protected var lfOutcome = Option.empty[Either[Throwable, Either[ParseError, Model]]]

  protected def lfSource: String = lfText.getOrElse(sys.error("no LF text: a Given step sets it"))

  protected def lfModel: Model = lfOutcome match
    case Some(Right(Right(m))) => m
    case o                     => throw AssertionError(s"expected an AST, got $o")

  protected def lfError: ParseError = lfOutcome match
    case Some(Right(Left(e))) => e
    case o                    => throw AssertionError(s"expected a parse error, got $o")

  /** The parse of `text` by the family's parser; a throw is a `Left`. */
  protected def lfParse(text: String): Either[Throwable, Either[ParseError, Model]] =
    try Right(family.parser.parse(text))
    catch case t: (Exception | StackOverflowError) => Left(t)

  protected def lfParseOk(text: String): Model =
    family.parser.parse(text).fold(e => throw AssertionError(e.show), identity)

  Given("""the LF text:""") { (text: String) => lfText = Some(text) }

  Given("""the LF reactor body:""") { (body: String) => lfText = Some(inReactor(body)) }

  Given("""the LF text {string}""") { (text: String) => lfText = Some(unescape(text)) }

  Given("""the LF reactor body {string}""") { (body: String) =>
    lfText = Some(inReactor(unescape(body)))
  }

  When("""the LF text is parsed""") { () => lfOutcome = Some(lfParse(lfSource)) }

  Then("""the parser gives an AST""") { () =>
    val _ = lfModel
  }

  Then("""the parser gives no AST""") { () =>
    lfOutcome match
      case Some(Right(Right(m))) => throw AssertionError(s"unexpected AST: $m")
      case None                  => throw AssertionError("not parsed")
      case _                     => ()
  }

  Then("""the parser gives no parse error""") { () =>
    lfOutcome match
      case Some(Right(Right(_))) => ()
      case o                     => throw AssertionError(s"expected no error, got $o")
  }

  Then("""the AST matches the parser check {string}""") { (name: String) =>
    checks.getOrElse(name, sys.error(s"no parser check $name"))(lfModel)
  }

  Then("""the parse error is at line {int}, column {int}""") { (l: Int, c: Int) =>
    Steps.equal((lfError.line, lfError.column), (l, c), s"error position of ${lfError.show}")
  }

  Then("""the parse error is at line {int}""") { (l: Int) =>
    Steps.equal(lfError.line, l, s"error line of ${lfError.show}")
  }

  Then("""the parse error message mentions {string}""") { (s: String) =>
    Steps.check(lfError.message.contains(s), s"message ${lfError.message} lacks $s")
  }

  Then("""the parse error points into the text and shows its line with a caret""") { () =>
    val e = lfError
    val lines = lfSource.split("\n", -1)
    Steps.check(e.line >= 1 && e.line <= lines.length && e.column >= 1, s"position of ${e.show}")
    Steps.equal(e.lineText, lines(e.line - 1), "line text")
    Steps.check(e.show.contains("^"), s"no caret in ${e.show}")
  }

  Then("""the LF texts {string} and {string} give equal ASTs""") { (a: String, b: String) =>
    Steps.equal(lfParseOk(unescape(b)), lfParseOk(unescape(a)), "ASTs")
  }

  Then("""the LF texts {string} and {string} give reactors at different positions""") {
    (a: String, b: String) =>
      val (pa, pb) =
        (lfParseOk(unescape(a)).reactors.head.pos, lfParseOk(unescape(b)).reactors.head.pos)
      Steps.check(pa != pb, s"same position $pa")
  }

  Then("""the code text {string} normalizes to {string}""") { (raw: String, exp: String) =>
    Steps.equal(Code.normalize(unescape(raw)), unescape(exp), s"Code.normalize($raw)")
  }

  // ------------------------------------------------------------ limits

  /** The hand-written (ZIO) parser checks limits; cats-parse (Typelevel) throws instead. */
  protected def checksLimits: Boolean = family.name == "zio"

  Given("""the LF text {string} nested {int} levels deep in {string}""") {
    (prefix: String, depth: Int, form: String) =>
      lfText = Some(nested(prefix, depth, form))
  }

  Given("""the LF text nested as deep as the nesting limit allows""") { () =>
    lfText = Some(nested("reactor R { state x = ", MaxNestingDepth - 1, "parentheses"))
  }

  Then(
    """a parser that checks limits reports an error at column {int}; the cats-parse parser throws {string}"""
  ) { (col: Int, exc: String) => limitOutcome("", Some(col), exc) }

  Then(
    """a parser that checks limits reports {string}; the cats-parse parser throws {string}"""
  ) { (msg: String, exc: String) => limitOutcome(msg, None, exc) }

  private def limitOutcome(msg: String, col: Option[Int], exc: String): Unit =
    lfOutcome match
      case Some(Right(Left(e))) if checksLimits =>
        Steps.check(e.message.contains(msg), s"message ${e.message} lacks $msg")
        col.foreach(c => Steps.equal(e.column, c, s"column of ${e.show}"))
      case Some(Left(t)) if !checksLimits =>
        Steps.equal(t.getClass.getSimpleName, exc, s"exception of ${family.name}")
      case o => throw AssertionError(s"${family.name}: unexpected outcome $o")

  // ------------------------------------------------------------ fuzzing

  Then(
    """for any mutated corpus file, the parse never throws and an error points into the text"""
  ) { () =>
    PropertyCheck.run("MutatedCorpus", fuzz(mutatedFile), Fuzz.Tests).orThrow
  }

  Then("""for any soup of LF tokens, the parse never throws and an error points into the text""") {
    () => PropertyCheck.run("TokenSoup", fuzz(soup), Fuzz.Tests).orThrow
  }

  Then("""for any ASCII string, the parse never throws and an error points into the text""") { () =>
    PropertyCheck.run("AsciiStrings", fuzz(Gen.asciiStr), Fuzz.Tests).orThrow
  }

  private def fuzz[A](gen: Gen[A])(using s: Shrink[A], text: Texted[A]): Prop =
    Prop.forAll(gen) { a =>
      val t = text(a)
      fuzzCheck(family.parser, t) match
        case None    => Prop.passed
        case Some(r) => Prop.falsified :| s"$r\n--- input ---\n$t"
    }

  // ------------------------------------------------------------ the reference

  Then("""every vendored corpus file gives the reference result""") { () =>
    Steps.check(corpus.size >= 15, s"only ${corpus.size} vendored files")
    checkReference(corpus.map((n, t) => (s"vendored $n", t)))
  }

  Then("""every file of LF_CORPUS gives the reference result""") { () =>
    lfCorpusFiles match
      case None        => throw AssertionError(s"LF_CORPUS: no corpus at $lfCorpusRoot")
      case Some(files) =>
        Steps.check(files.size >= 1304, s"LF_CORPUS: only ${files.size} files at $lfCorpusRoot")
        checkReference(files)
  }

  Then("""{int} formatted generated ASTs parse and give the reference result""") { (n: Int) =>
    val texts = generatedAsts(n).map(Formatter.format)
    texts.foreach(t => Steps.check(family.parser.parse(t).isRight, s"rejected:\n$t"))
    checkReference(texts.zipWithIndex.map((t, i) => (s"generated AST $i", t)))
  }

  Then("""{int} mutated corpus files give the reference result""") { (n: Int) =>
    checkReference(mutatedSample(n).zipWithIndex.map((t, i) => (s"mutated file $i", t)))
  }

  /** Compares each text's result with the result that the other family's parser recorded, or
    * records this family's result in update mode. A family never checks against itself.
    */
  private def checkReference(texts: Seq[(String, String)]): Unit =
    val results =
      texts.map((name, t) => (name, Reference.key(t), Reference.result(family.parser, t)))
    if Reference.updating then Reference.add(family.name, results.map((_, k, r) => k -> r))
    else
      val other = Reference.other(family.name)
      val table = Reference.table
      val bad = results.flatMap { (name, k, r) =>
        table.get(k).flatMap(_.get(other)) match
          case None              => Some(s"$name: no $other result (${Reference.UpdateHint})")
          case Some(e) if e != r => Some(s"$name: $r, the $other parser gives $e")
          case _                 => None
      }
      Steps.check(bad.isEmpty, bad.take(10).mkString("\n"))

object LfParserSteps:

  /** `max_nesting_depth` of the spec: `Cursor.MaxDepth` of the hand-written parser. */
  val MaxNestingDepth = 256

  def inReactor(body: String): String = s"target C\nreactor R {\n$body\n}\n"

  /** `\n`, `\t`, `\s` (a space, for the edges of a table cell) and `\\` in a Gherkin string. */
  def unescape(s: String): String =
    val b = StringBuilder()
    var i = 0
    while i < s.length do
      if s(i) == '\\' && i + 1 < s.length then
        b += (s(i + 1) match
          case 'n' => '\n'
          case 't' => '\t'
          case 's' => ' '
          case c   => c)
        i += 2
      else
        b += s(i)
        i += 1
    b.toString

  /** `prefix` + `depth` levels of `form` around a leaf + the closing text. */
  def nested(prefix: String, depth: Int, form: String): String = form match
    case "parentheses"    => prefix + "(" * depth + "1" + ")" * depth + " }"
    case "type arguments" => prefix + "a<" * depth + "b" + ">" * depth + " }"
    case "target pairs"   => prefix + "a: {" * depth + "a: 1" + "}" * depth + " }"
    case f                => sys.error(s"unknown nesting form $f")

  // ------------------------------------------------------------ corpus and fuzzing

  /** The vendored LF files (`lfsyntax/test/resources/corpus`): relative name and text. */
  lazy val corpus: Vector[(String, String)] = lfFiles(ParserUnderTest.corpusDir)

  def lfFiles(dir: Path): Vector[(String, String)] =
    val s = Files.walk(dir)
    try
      s.iterator.asScala
        .filter(_.toString.endsWith(".lf"))
        .toVector
        .sorted
        .map(p => dir.relativize(p).toString -> Files.readString(p))
    finally s.close()

  /** `LF_CORPUS`, else `~/Projects/lingua-franca/test`. */
  def lfCorpusRoot: Path = Repo.lfCorpusRoot

  def lfCorpusFiles: Option[Vector[(String, String)]] =
    Option.when(Files.isDirectory(lfCorpusRoot))(lfFiles(lfCorpusRoot))

  object Fuzz:
    val Tests = 400

  /** One edit at a relative position `at` in [0, 1). */
  enum Mutation:
    case Delete(at: Double, len: Int)
    case Insert(at: Double, text: String)
    case Duplicate(at: Double, len: Int)
    case Swap(at: Double)
    case DeleteLine(at: Double)

  def applyOne(src: String, m: Mutation): String =
    def idx(at: Double) = (at * src.length).toInt.min(src.length)
    m match
      case Mutation.Delete(at, len)    => src.patch(idx(at), "", len)
      case Mutation.Insert(at, text)   => src.patch(idx(at), text, 0)
      case Mutation.Duplicate(at, len) =>
        val i = idx(at)
        src.patch(i, src.slice(i, i + len), 0)
      case Mutation.Swap(at) =>
        val i = idx(at)
        if i + 1 >= src.length then src
        else src.patch(i, s"${src(i + 1)}${src(i)}", 2)
      case Mutation.DeleteLine(at) =>
        val lines = src.split("\n", -1)
        val i = (at * lines.length).toInt.min(lines.length - 1)
        lines.patch(i, Nil, 1).mkString("\n")

  /** Tokens and fragments that matter to the LF grammar. */
  val significant: List[String] = List(
    "{",
    "}",
    "(",
    ")",
    "[",
    "]",
    "{=",
    "=}",
    "=",
    ";",
    ",",
    ".",
    "<",
    ">",
    "@",
    "\"",
    "'",
    "'''",
    "\"\"\"",
    "//",
    "/*",
    "*/",
    "#",
    "-",
    "+",
    "->",
    "~>",
    ":",
    "::",
    "\n",
    " ",
    "0",
    "5 ms",
    "1.5e",
    "x",
    "reactor",
    "main",
    "reaction",
    "mode",
    "after",
    "new",
    "state",
    "as",
    "reset",
    "interleaved",
    "STP",
    "deadline",
    "tardy",
    "-.5e3",
    "forever",
    "at",
    "R\""
  )

  val mutation: Gen[Mutation] =
    val at = Gen.choose(0.0, 0.9999)
    Gen.oneOf(
      Gen.zip(at, Gen.choose(1, 12)).map(Mutation.Delete(_, _)),
      Gen.zip(at, Gen.oneOf(significant)).map(Mutation.Insert(_, _)),
      Gen.zip(at, Gen.choose(1, 40)).map(Mutation.Duplicate(_, _)),
      at.map(Mutation.Swap(_)),
      at.map(Mutation.DeleteLine(_))
    )

  /** A corpus file (by name) and 1 to 4 edits. */
  final case class Mutated(file: String, edits: List[Mutation]):
    def text: String = edits.foldLeft(corpus.find(_._1 == file).get._2)(applyOne)

  val mutatedFile: Gen[Mutated] = for
    i <- Gen.choose(0, corpus.size - 1)
    n <- Gen.choose(1, 4)
    ms <- Gen.listOfN(n, mutation)
  yield Mutated(corpus(i)._1, ms)

  /** Shrink to fewer edits, keeping the file. */
  given Shrink[Mutated] = Shrink.withLazyList { m =>
    LazyList
      .from(m.edits.indices)
      .filter(_ => m.edits.size > 1)
      .map(i => m.copy(edits = m.edits.patch(i, Nil, 1)))
  }

  val soup: Gen[String] =
    Gen.choose(0, 60).flatMap(Gen.listOfN(_, Gen.oneOf(significant))).map(_.mkString(" "))

  /** The text a fuzz input stands for. */
  trait Texted[A] extends (A => String)
  given Texted[Mutated] = _.text
  given Texted[String] = identity(_)

  /** `None` when the parse does not throw, an error points into the text and, for an accepted text,
    * the formatter laws hold; else the reason.
    */
  def fuzzCheck(parser: LfParser, text: String): Option[String] =
    try
      parser.parse(text) match
        case Left(e) =>
          val lines = text.split("\n", -1)
          if e.line < 1 || e.line > lines.length || e.column < 1 then
            Some(s"bad error position ${e.line}:${e.column} (${lines.length} lines)")
          else if e.lineText != lines(e.line - 1) then Some(s"error line text mismatch: ${e.show}")
          else None
        case Right(m) =>
          val out = Formatter.format(m)
          parser.parse(out) match
            case Left(e)              => Some(s"reparse failed: ${e.show}\n--- text ---\n$out")
            case Right(m2) if m2 != m => Some(s"round trip changed the AST\n--- text ---\n$out")
            case Right(m2) if Formatter.format(m2) != out => Some("format is not idempotent")
            case _                                        => None
    catch case t: (Exception | StackOverflowError) => Some(s"threw $t")

  // ------------------------------------------------------------ fixed samples

  /** The first `n` values of `gen` for the seeds 0, 1, ...: the same on every run and family. */
  def sample[A](gen: Gen[A], n: Int): Vector[A] =
    val params = Gen.Parameters.default
    Vector.tabulate(n)(i => gen.pureApply(params, Seed(i.toLong)))

  def generatedAsts(n: Int): Vector[Model] = sample(AstGen.model, n)

  /** A corpus file with 1 to 3 deletions or insertions. */
  private val edited: Gen[String] =
    val edit: Gen[String => String] = Gen.oneOf(
      Gen
        .zip(Gen.choose(0.0, 1.0), Gen.choose(1, 12))
        .map((at, len) => (s: String) => s.patch((at * s.length).toInt, "", len)),
      Gen
        .zip(Gen.choose(0.0, 1.0), Gen.oneOf(significant))
        .map((at, t) => (s: String) => s.patch((at * s.length).toInt, t, 0))
    )
    for
      src <- Gen.oneOf(corpus.map(_._2))
      k <- Gen.choose(1, 3)
      es <- Gen.listOfN(k, edit)
    yield es.foldLeft(src)((s, e) => e(s))

  def mutatedSample(n: Int): Vector[String] = sample(edited, n)

  // ------------------------------------------------------------ reference results

  /** Parse results of each family's parser, keyed by a hash of the text: one column per family. A
    * result is `reject`, or `accept:` + a hash of the AST, every position and the exact code text.
    * Each family must give the result of the other family's parser, so the cats-parse parser is
    * checked against the hand-written one and the other way round. Regenerate with
    * `LF_REFERENCE_UPDATE=1` on both families (and `LF_CORPUS` set), then review the diff.
    */
  object Reference:
    val Families: Vector[String] = Vector("typelevel", "zio")
    val UpdateHint =
      "regenerate with LF_REFERENCE_UPDATE=1 ./mill features-typelevel.test + features-zio.test"
    def file: Path = Repo.features.resolve("020-lf-parser/reference-results.tsv")
    def updating: Boolean = sys.env.get("LF_REFERENCE_UPDATE").contains("1")
    def other(family: String): String = Families.filterNot(_ == family).head

    /** Text key -> family -> result; `-` is no result. */
    def table: Map[String, Map[String, String]] =
      if !Files.exists(file) then Map.empty
      else
        Files
          .readAllLines(file, UTF_8)
          .asScala
          .filter(l => l.nonEmpty && !l.startsWith("#"))
          .map { l =>
            val cols = l.split('\t').toVector
            cols.head -> Families.zip(cols.tail).filter(_._2 != "-").toMap
          }
          .toMap

    def add(family: String, entries: Seq[(String, String)]): Unit = synchronized {
      val old = table
      val all = entries.foldLeft(old)((t, e) =>
        t.updated(e._1, t.getOrElse(e._1, Map.empty).updated(family, e._2))
      )
      val header = s"# key\t${Families.mkString("\t")}: parse results of each family; $UpdateHint"
      val lines = all.toVector
        .sortBy(_._1)
        .map((k, rs) => (k +: Families.map(f => rs.getOrElse(f, "-"))).mkString("\t"))
      Files.writeString(file, (header +: lines).mkString("", "\n", "\n")): Unit
    }

    def hash(s: String): String =
      MessageDigest
        .getInstance("SHA-256")
        .digest(s.getBytes(UTF_8))
        .take(10)
        .map(b => f"${b & 0xff}%02x")
        .mkString

    def key(text: String): String = hash(text)

    def result(p: LfParser, text: String): String =
      try
        p.parse(text) match
          case Left(_)  => "reject"
          case Right(m) => "accept:" + hash(m.toString + "\n" + details(m).mkString("\n"))
      catch case t: (Exception | StackOverflowError) => s"throws:${t.getClass.getSimpleName}"

    /** Positions and raw code text, which `==` ignores, in traversal order. */
    def details(a: Any): List[String] =
      val own = a match
        case x: TargetDecl => List(s"target@${x.pos}")
        case x: Import     => List(s"import@${x.pos}")
        case x: Reactor    => List(s"reactor@${x.pos}")
        case x: Member     => List(s"${x.getClass.getSimpleName}@${x.pos}")
        case x: VarRef     => List(s"ref@${x.pos}")
        case x: Code       => List(s"code:${x.raw}")
        case _             => Nil
      val children = a match
        case _: Code    => Nil
        case p: Product => p.productIterator.toList.flatMap(details)
        case _          => Nil
      own ++ children

  // ------------------------------------------------------------ AST checks

  private def ref(s: String): VarRef = s.split('.') match
    case Array(c, v) => VarRef(Some(c), v, false, None)()
    case _           => VarRef(None, s, false, None)()
  private def int(n: Int): Expr = Expr.Lit(Literal.Int(n))
  private def time(n: Long, u: String): Expr = Expr.TimeExpr(Time.Interval(n, u))
  private def named(n: String): Type = Type.Named(n, Nil, 0, None)
  private def members(m: Model): List[Member] = m.reactors.head.members
  private def eq[A](got: A, exp: A, what: String = ""): Unit = Steps.equal(got, exp, what)
  private def one(m: Model): Member = members(m) match
    case List(x) => x
    case ms      => throw AssertionError(s"expected one member, got ${ms.size}")

  /** The checks of the AST, by name; each scenario names one. */
  val checks: Map[String, Model => Unit] = Map(
    "target with nested config" -> { m =>
      val pairs = m.target.get.config.get.pairs
      eq(
        pairs.map(_.key),
        List(
          "timeout",
          "fast",
          "workers",
          "files",
          "cmake-include",
          "docker",
          "logging",
          "include",
          "\"quoted\"",
          "keepalive"
        ),
        "keys"
      )
      eq(pairs(0).value, Element.TimeValue(Time.Interval(1, "sec")))
      eq(pairs(1).value, Element.Lit(Literal.Bool("true")))
      eq(pairs(2).value, Element.Lit(Literal.Int(-1)))
      eq(
        pairs(3).value,
        Element.Array(
          List(Element.Lit(Literal.Str("\"a.c\"")), Element.Lit(Literal.Str("\"b.c\"")))
        )
      )
      eq(
        pairs(5).value,
        Element.Pairs(
          KeyValues(
            List(
              KeyValue("builder-base", Element.Lit(Literal.Str("\"ubuntu\""))),
              KeyValue("rti-image", Element.Path("rti"))
            )
          )
        )
      )
      eq(pairs(6).value, Element.Path("debug"))
      eq(pairs(7).value, Element.Path("../include/x.h"))
      eq(pairs(8).value, Element.Lit(Literal.Float("1.5")))
      eq(pairs(9).value, Element.TimeValue(Time.Forever))
    },
    "target without config" -> { m =>
      eq(m.target, Some(TargetDecl("Python", None)()))
      eq(m.reactors.head.kind, ReactorKind.Main)
    },
    "no target" -> { m => eq(m.target, None, "target") },
    "imports" -> { m =>
      eq(
        m.imports,
        List(
          Import(
            List(ImportedReactor("A", None), ImportedReactor("B", Some("C"))),
            ImportSource.File("lib/X.lf")
          )(),
          Import(List(ImportedReactor("Foo", None)), ImportSource.Package("pkg/sub-dir/Foo.lf"))()
        )
      )
    },
    "top-level attributes" -> { m =>
      def allow(ids: String*) =
        Attribute("allow", ids.toList.map(i => AttrParam(None, Some(Literal.Str(s"\"$i\"")))))
      eq(m.target.map(_.attributes), Some(List(allow("target-property-ignored"))), "target")
      eq(m.target.map(_.pos), Some(Pos(1, 1)), "target position")
      eq(
        m.imports.map(_.attributes),
        List(List(allow("unused-import", "unused-imported-class")), Nil),
        "imports"
      )
      eq(m.imports.map(_.pos), List(Pos(3, 1), Pos(4, 1)), "import positions")
      eq(
        m.reactors.map(_.attributes),
        List(List(Attribute("label", List(AttrParam(None, Some(Literal.Str("\"r\""))))))),
        "reactor"
      )
    },
    "attributes of a first reactor" -> { m =>
      eq(m.target, None, "target")
      eq(m.imports, Nil, "imports")
      eq(m.reactors.map(_.attributes.map(_.name)), List(List("label")), "reactor")
    },
    "preambles" -> { m =>
      eq(
        m.preambles,
        List(
          Preamble(Some(Visibility.Private), Code("#include <stdio.h>"))(),
          Preamble(None, Code("int x;"))()
        )
      )
    },
    "trailing file comments" -> { m => eq(m.trailingComments, List(Comment("// end"))) },
    "main without name" -> { m =>
      val r = m.reactors.head
      eq(r.name, None)
      eq(
        r.params,
        List(
          Parameter(Nil, "n", Some(named("int")), Some(Initializer.Assign(int(2)))),
          Parameter(Nil, "t", Some(Type.TimeType), Some(Initializer.Assign(time(1, "msec"))))
        )
      )
    },
    "federated at host" -> { m =>
      val r = m.reactors.head
      eq(r.kind, ReactorKind.Federated)
      eq(r.host, Some("user@10.0.0.1:1234"))
    },
    "realtime main" -> { m =>
      val r = m.reactors.head
      eq((r.kind, r.realtime), (ReactorKind.Main, true))
    },
    "generic with extends" -> { m =>
      val r = m.reactors.head
      eq(r.typeParams, List(TypeParam.Ids(List("T")), TypeParam.CodeParam(Code("typename U"))))
      eq(r.superClasses, List("A", "B"))
      eq(r.params.head.tpe, Some(named("T")))
    },
    "attributes" -> { m =>
      val r = m.reactors.head
      eq(
        r.attributes,
        List(
          Attribute("label", List(AttrParam(None, Some(Literal.Str("\"x\""))))),
          Attribute(
            "layout",
            List(
              AttrParam(Some("direction"), Some(Literal.Str("\"right\""))),
              AttrParam(None, Some(Time.Interval(1, "sec"))),
              AttrParam(Some("sparse"), None)
            )
          )
        )
      )
      eq(r.params.head.attributes, List(Attribute("foo", Nil)))
      r.members.head match
        case i: Instantiation =>
          eq(
            i.attributes,
            List(Attribute("enclave", List(AttrParam(Some("each"), Some(Literal.Bool("true"))))))
          )
        case x => throw AssertionError(s"unexpected $x")
    },
    "three members" -> { m => eq(members(m).size, 3, "members") },
    "state variables" -> { m =>
      eq(
        members(m),
        List(
          StateVar(
            Nil,
            true,
            "a",
            Some(Type.Named("int", Nil, 0, Some(ArraySpec(Some(3))))),
            Some(Initializer.Assign(Expr.Braced(List(int(1), int(2), int(3)))))
          )(),
          StateVar(Nil, false, "b", Some(Type.Named("char", Nil, 2, None)), None)(),
          StateVar(
            Nil,
            false,
            "c",
            Some(Type.Named("std::vector", List(named("int")), 0, None)),
            Some(Initializer.Braced(List(int(1), int(2))))
          )(),
          StateVar(
            Nil,
            false,
            "d",
            Some(Type.TimeType),
            Some(Initializer.Assign(time(10, "msec")))
          )(),
          StateVar(
            Nil,
            false,
            "e",
            Some(Type.CodeType(Code("foo_t"))),
            Some(Initializer.Paren(List(int(1))))
          )(),
          StateVar(Nil, false, "f", None, None)()
        )
      )
    },
    "methods" -> { m =>
      eq(
        members(m),
        List(
          Method(
            false,
            "add",
            List(MethodArg("x", Some(named("int"))), MethodArg("y", None)),
            Some(named("int")),
            Code("return x + y;")
          )(),
          Method(true, "get", Nil, Some(named("int")), Code("return 1;"))()
        )
      )
    },
    "ports with widths" -> { m =>
      eq(
        members(m),
        List(
          Input(
            Nil,
            true,
            Some(WidthSpec.Terms(List(WidthTerm.Width(2)))),
            "a",
            Some(named("int"))
          )(),
          Input(Nil, false, Some(WidthSpec.Terms(List(WidthTerm.Param("n")))), "b", None)(),
          Input(Nil, false, Some(WidthSpec.Variable), "c", Some(named("int")))(),
          Output(
            Nil,
            Some(
              WidthSpec.Terms(
                List(WidthTerm.Param("n"), WidthTerm.Width(2), WidthTerm.WidthOf(ref("c.x")))
              )
            ),
            "d",
            Some(named("int"))
          )(),
          Output(Nil, Some(WidthSpec.Terms(List(WidthTerm.CodeTerm(Code("N"))))), "e", None)()
        )
      )
    },
    "timers" -> { m =>
      eq(
        members(m),
        List(
          Timer(Nil, "a", None, None)(),
          Timer(Nil, "b", Some(int(0)), None)(),
          Timer(Nil, "c", Some(time(1, "sec")), Some(Expr.ParamRef("period")))()
        )
      )
    },
    "actions" -> { m =>
      eq(
        members(m),
        List(
          Action(Nil, Some(ActionOrigin.Logical), "a", None, None, None, None)(),
          Action(
            Nil,
            Some(ActionOrigin.Physical),
            "b",
            Some(int(0)),
            Some(time(10, "msec")),
            Some("\"drop\""),
            Some(named("int"))
          )(),
          Action(
            Nil,
            None,
            "c",
            Some(Expr.TimeExpr(Time.Forever)),
            None,
            None,
            Some(Type.CodeType(Code("x")))
          )()
        )
      )
    },
    "watchdog" -> { m =>
      eq(
        one(m),
        Watchdog(
          Nil,
          "w",
          time(10, "msec"),
          List(Effect.Ref(ref("out")), Effect.Transition(TransitionKind.Reset, "M")),
          Code("x();")
        )()
      )
    },
    "instantiations" -> { m =>
      eq(
        members(m),
        List(
          Instantiation(
            Nil,
            "a",
            Some(WidthSpec.Terms(List(WidthTerm.Width(4)))),
            "Foo",
            List(named("int"), named("std::string")),
            List(
              Assignment("x", Initializer.Assign(int(1))),
              Assignment("v", Initializer.Braced(List(int(1), int(2)))),
              Assignment("w", Initializer.Paren(List(int(3))))
            ),
            None
          )(),
          Instantiation(
            Nil,
            "b",
            Some(WidthSpec.Terms(List(WidthTerm.WidthOf(ref("a.out"))))),
            "Bar",
            Nil,
            Nil,
            None
          )(),
          Instantiation(Nil, "c", None, "Baz", Nil, Nil, Some("user@host:80"))()
        )
      )
    },
    "connections" -> { m =>
      eq(
        members(m),
        List(
          Connection(
            Nil,
            List(ref("a.y"), ref("b.y")),
            false,
            false,
            List(ref("c.x")),
            Some(int(0)),
            None
          )(),
          Connection(
            Nil,
            List(ref("a.y")),
            true,
            false,
            List(ref("b.x"), ref("c.x")),
            None,
            None
          )(),
          Connection(
            Nil,
            List(ref("a.y"), ref("b.y")),
            false,
            false,
            List(ref("c.x")),
            None,
            None
          )(),
          Connection(Nil, List(ref("x")), false, true, List(ref("y")), None, Some("\"proto\""))(),
          Connection(
            Nil,
            List(ref("a.y")),
            false,
            false,
            List(ref("b.x")),
            Some(time(10, "msec")),
            None
          )()
        )
      )
    },
    "interleaved alias" -> { m =>
      one(m) match
        case c: Connection => eq(c.left, List(VarRef(Some("a"), "out", true, Some("o"))()))
        case x             => throw AssertionError(s"unexpected $x")
    },
    "reactions" -> { m =>
      eq(
        members(m),
        List(
          Reaction(
            Nil,
            false,
            Some("r1"),
            List(Trigger.Startup, Trigger.Shutdown, Trigger.Reset, Trigger.Ref(ref("a.x"))),
            List(ref("s"), ref("c.y")),
            List(
              Effect.Ref(ref("out")),
              Effect.Transition(TransitionKind.Reset, "M"),
              Effect.Transition(TransitionKind.History, "N")
            ),
            Some(Code("")),
            None,
            None
          )(),
          Reaction(Nil, false, None, Nil, Nil, Nil, Some(Code("")), None, None)(),
          Reaction(
            Nil,
            false,
            None,
            List(Trigger.Ref(ref("t"))),
            Nil,
            List(Effect.Ref(ref("o"))),
            None,
            None,
            None
          )()
        )
      )
    },
    "mutation" -> { m =>
      one(m) match
        case r: Reaction => Steps.check(r.mutation, "not a mutation")
        case x           => throw AssertionError(s"unexpected $x")
    },
    "lateness handlers" -> { m =>
      eq(
        members(m).collect { case r: Reaction => r.lateness },
        List(
          Some(Lateness.Stp(false, int(0), Code("late"))),
          Some(Lateness.Stp(true, time(10, "msec"), Code("late"))),
          Some(Lateness.Tardy(Some(Code("t")))),
          Some(Lateness.Tardy(None))
        )
      )
    },
    "deadlines" -> { m =>
      eq(
        members(m).collect { case r: Reaction => r.deadline },
        List(
          Some(Deadline(time(10, "msec"), Some(Code("miss")))),
          Some(Deadline(Expr.ParamRef("d"), None))
        )
      )
    },
    "modes" -> { m =>
      members(m) match
        case List(a: Mode, b: Mode) =>
          eq((a.initial, a.name, a.members.size), (true, Some("A"), 5))
          eq((b.initial, b.name, b.members.size), (false, Some("B"), 1))
          Steps.check(a.members(2).isInstanceOf[Instantiation], s"${a.members(2)}")
        case ms => throw AssertionError(s"unexpected $ms")
    },
    "literals" -> { m =>
      eq(
        members(m).collect { case s: StateVar => s.init.get },
        List(
          Initializer.Assign(Expr.Lit(Literal.Int(-3))),
          Initializer.Assign(Expr.Lit(Literal.Float(".5"))),
          Initializer.Assign(Expr.Lit(Literal.Float("-1.5e3"))),
          Initializer.Assign(Expr.Lit(Literal.Float("1.25"))),
          Initializer.Assign(Expr.Lit(Literal.Bool("False"))),
          Initializer.Assign(Expr.Lit(Literal.Char("'x'"))),
          Initializer.Assign(Expr.Lit(Literal.Str("\"a\\\"b\""))),
          Initializer.Assign(Expr.Lit(Literal.Char("'\\n'"))),
          Initializer.Assign(
            Expr.Bracket(
              List(
                int(1),
                Expr.Lit(Literal.Str("\"two\"")),
                Expr.CodeExpr(Code("3")),
                Expr.Paren(List(int(4), int(5))),
                Expr.Braced(Nil)
              )
            )
          )
        )
      )
      Steps.check(!Literal.Bool("False").value, "False is true")
    },
    "triple-quoted string" -> { m =>
      one(m) match
        case s: StateVar =>
          eq(s.init, Some(Initializer.Assign(Expr.Lit(Literal.Str("\"\"\"multi\nline\"\"\"")))))
        case x => throw AssertionError(s"unexpected $x")
    },
    "forever and never" -> { m =>
      eq(
        members(m),
        List(Timer(Nil, "t", Some(Expr.TimeExpr(Time.Never)), Some(Expr.TimeExpr(Time.Forever)))())
      )
    },
    "int before identifier" -> { m =>
      eq(members(m).size, 4, "members")
      eq(members(m).head, StateVar(Nil, false, "x", None, Some(Initializer.Assign(int(0))))())
    },
    "code with =} inside" -> { m =>
      val code = "printf(\"=}\"); char c = '='; /* =} */\n  // =}\n  x = 1;"
      one(m) match
        case r: Reaction => eq(r.code.map(_.raw), Some(s" $code\n"), "raw code")
        case x           => throw AssertionError(s"unexpected $x")
    },
    "exact code text" -> { m =>
      one(m) match
        case p: Preamble =>
          eq(p.code.raw, "\n    int x;\n      int y;\n", "raw")
          eq(p.code.normalized, "int x;\n  int y;", "normalized")
        case x => throw AssertionError(s"unexpected $x")
    },
    "comments before members" -> { m =>
      eq(
        members(m).map(_.comments),
        List(
          List(
            Comment("// line"),
            Comment("# hash"),
            Comment("/* block */"),
            Comment("'''py'''"),
            Comment("// after x", trailing = true)
          ),
          Nil
        )
      )
    },
    "comments before closing brace" -> { m =>
      eq(m.reactors.head.trailingComments, List(Comment("// last")))
    },
    "positions" -> { m =>
      val r = m.reactors.head
      eq(r.pos, Pos(3, 1), "reactor")
      eq(r.members.map(_.pos), List(Pos(4, 3), Pos(5, 3)), "members")
      r.members(1) match
        case re: Reaction =>
          re.triggers match
            case List(Trigger.Ref(v)) => eq(v.pos, Pos(5, 12), "trigger")
            case ts                   => throw AssertionError(s"unexpected $ts")
        case x => throw AssertionError(s"unexpected $x")
    }
  )
