package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop
import reactors.features.Steps
import reactors.lf.*

/** Steps of `features/021-lf-formatter`. */
trait LfFormatterSteps extends LfParserSteps:
  import LfFormatterSteps.*

  /** The AST the scenario formats, and the text the formatter wrote. */
  private var fmtModel = Option.empty[Model]
  private var formatted = Option.empty[String]

  private def out: String = formatted.getOrElse(sys.error("nothing formatted"))
  private def ast: Model = fmtModel.getOrElse(sys.error("no AST"))

  private def reparse(text: String): Model =
    family.parser
      .parse(text)
      .fold(e => throw AssertionError(s"reparse: ${e.show}\n$text"), identity)

  Given("""the formatter AST {string}""") { (name: String) =>
    fmtModel = Some(models.getOrElse(name, sys.error(s"no formatter AST $name")))
  }

  Given(
    """the LF text with a reactor of {int} parameters and an instance that sets all of them"""
  ) { (n: Int) =>
    val params = (1 to n).map(i => s"parameter$i: int = $i").mkString(", ")
    val args = (1 to n).map(i => s"parameter$i = $i").mkString(", ")
    lfText = Some(s"reactor R($params) {}\nmain reactor { r = new R($args) }")
  }

  Given("""the LF text with a state list of {int} numbers""") { (n: Int) =>
    val items = (1 to n).map(i => (i * 1000).toString).mkString(", ")
    lfText = Some(LfParserSteps.inReactor(s"state xs: int[] = {$items}"))
  }

  When("""the LF text is formatted""") { () =>
    fmtModel = Some(lfParseOk(lfSource))
    formatted = Some(Formatter.format(ast))
  }

  When("""the AST is formatted""") { () => formatted = Some(Formatter.format(ast)) }

  Then("""the formatted text is:""") { (exp: String) =>
    Steps.equal(out, exp + "\n", "formatted text")
  }

  Then("""the formatted text contains:""") { (exp: String) =>
    Steps.check(out.contains(exp), s"missing:\n$exp\nin:\n$out")
  }

  Then("""the formatted text contains {string}""") { (exp: String) =>
    val e = LfParserSteps.unescape(exp)
    Steps.check(out.contains(e), s"missing:\n$e\nin:\n$out")
  }

  Then("""the formatted text does not contain {string}""") { (s: String) =>
    val e = LfParserSteps.unescape(s)
    Steps.check(!out.contains(e), s"unexpected:\n$e\nin:\n$out")
  }

  Then("""no formatted line is longer than {int} columns""") { (n: Int) =>
    Steps.check(out.linesIterator.forall(_.length <= n), s"a line is longer than $n:\n$out")
  }

  Then("""the formatted text parses back to the same AST""") { () =>
    Steps.equal(reparse(out), ast, s"reparsed AST of\n$out\n")
  }

  Then("""formatting the formatted text again changes nothing""") { () =>
    Steps.equal(Formatter.format(reparse(out)), out, "formatted twice")
  }

  // ------------------------------------------------------------ for any

  Then("""for any generated AST, the formatted text parses back to the same AST""") { () =>
    val prop = Prop.forAll(AstGen.model) { m =>
      val t = Formatter.format(m)
      family.parser.parse(t) match
        case Left(e)              => Prop.falsified :| s"reparse failed: ${e.show}\n$t"
        case Right(m2) if m2 != m => Prop.falsified :| s"other AST:\n$t"
        case _                    => Prop.passed
    }
    PropertyCheck.run("RoundTrip", prop, GeneratedTests).orThrow
  }

  Then("""for any generated AST, formatting the formatted text again changes nothing""") { () =>
    val prop = Prop.forAll(AstGen.model) { m =>
      val t = Formatter.format(m)
      family.parser.parse(t) match
        case Left(e)                                => Prop.falsified :| s"reparse: ${e.show}\n$t"
        case Right(m2) if Formatter.format(m2) != t => Prop.falsified :| s"not idempotent:\n$t"
        case _                                      => Prop.passed
    }
    PropertyCheck.run("Idempotent", prop, GeneratedTests).orThrow
  }

  Then("""for any generated member, a reactor with only that member round-trips""") { () =>
    val prop = Prop.forAll(AstGen.member) { mem =>
      val m = Model(None, Nil, Nil, List(reactor(ReactorKind.Plain, Some("R"), List(mem))))
      val t = Formatter.format(m)
      family.parser.parse(t) match
        case Left(e)              => Prop.falsified :| s"reparse failed: ${e.show}\n$t"
        case Right(m2) if m2 != m => Prop.falsified :| s"other AST:\n$t"
        case _                    => Prop.passed
    }
    PropertyCheck.run("MemberRoundTrip", prop, GeneratedTests).orThrow
  }

  // ------------------------------------------------------------ corpus

  /** `None` when the text parses, round-trips and formats idempotently; else the reason. */
  private def corpusCheck(text: String): Option[String] =
    family.parser.parse(text) match
      case Left(e)  => Some(s"parse ${e.line}:${e.column}: ${e.message}")
      case Right(m) =>
        val t = Formatter.format(m)
        family.parser.parse(t) match
          case Left(e) => Some(s"reparse ${e.line}:${e.column}: ${e.message} [${e.lineText.trim}]")
          case Right(m2) if m2 != m => Some("round trip changed the AST")
          case Right(m2)            =>
            if Formatter.format(m2) != t then Some("format is not idempotent") else None

  private def checkCorpus(name: String, files: Seq[(String, String)]): Unit =
    val failures = files.flatMap((f, t) => corpusCheck(t).map(r => s"  $f: $r"))
    println(s"$name: ${files.size - failures.size}/${files.size} pass")
    Steps.check(failures.isEmpty, (s"$name failures:" +: failures.take(20)).mkString("\n"))

  Then("""every vendored corpus file parses, round-trips and formats idempotently""") { () =>
    val files = LfParserSteps.corpus
    Steps.check(files.size >= 15, s"only ${files.size} vendored files")
    checkCorpus("vendored", files)
  }

  Then(
    """every file of LF_CORPUS parses, round-trips and formats idempotently, when the directory exists"""
  ) { () =>
    LfParserSteps.lfCorpusFiles match
      case None =>
        println(s"LF_CORPUS: no corpus at ${LfParserSteps.lfCorpusRoot}; nothing to check")
      case Some(files) => checkCorpus("LF_CORPUS", files)
  }

object LfFormatterSteps:

  /** Cases of the old `ParserPropertySuite` (300 per property). */
  val GeneratedTests = 300

  def reactor(kind: ReactorKind, name: Option[String], members: List[Member]): Reactor =
    Reactor(Nil, kind, false, name, Nil, Nil, None, Nil, members)()

  private def ref(s: String): VarRef = s.split('.') match
    case Array(c, v) => VarRef(Some(c), v, false, None)()
    case _           => VarRef(None, s, false, None)()

  /** ASTs built directly (no parser can produce their text before formatting), by name. */
  val models: Map[String, Model] = Map(
    "a reactor whose preamble code has a line comment" -> Model(
      None,
      Nil,
      Nil,
      List(reactor(ReactorKind.Plain, Some("R"), List(Preamble(None, Code("int x; // note"))())))
    ),
    "members that need semicolons" -> Model(
      None,
      Nil,
      Nil,
      List(
        reactor(
          ReactorKind.Main,
          None,
          List(
            Reaction(Nil, false, None, List(Trigger.Ref(ref("a"))), Nil, Nil, None, None, None)(),
            Connection(Nil, List(ref("b.x")), false, false, List(ref("c.y")), None, None)(),
            StateVar(Nil, false, "s", None, None)(),
            Connection(Nil, List(ref("b.x")), true, false, List(ref("c.y")), None, None)(),
            StateVar(Nil, false, "z", None, Some(Initializer.Assign(Expr.Lit(Literal.Int(0)))))(),
            Connection(Nil, List(ref("u"), ref("v")), false, false, List(ref("w")), None, None)()
          )
        )
      )
    )
  )
