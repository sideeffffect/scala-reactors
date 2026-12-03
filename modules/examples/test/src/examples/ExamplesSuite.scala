package examples

import examples.gen.*
import munit.CatsEffectSuite
import reactors.*
import reactors.typelevel.Runtime
import reactors.lf as ast
import reactors.tools.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

class ExamplesSuite extends CatsEffectSuite:
  given reactors.lf.LfParser = reactors.lf.typelevel.Parser

  private val root = Path.of(sys.env.getOrElse("REPO_ROOT", "."))
  private val lfDir = root.resolve("modules/examples/lf")
  private val genDir = root.resolve("modules/examples/src/examples/gen")
  private def ms(n: Long) = Tag(n * 1000000L, 0)

  private val lfFiles: Vector[Path] =
    Files
      .list(lfDir)
      .iterator
      .asScala
      .filter(_.toString.endsWith(".lf"))
      .toVector
      .sortBy(_.toString)

  test("generated Scala matches the committed files (UPDATE_GOLDEN=1 rewrites them)"):
    val update = sys.env.get("UPDATE_GOLDEN").contains("1")
    val stale = lfFiles.flatMap { f =>
      val prog = LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)
      val src = ScalaGenerator
        .generate(prog, ScalaGenerator.Options("reactors.typelevel", "examples.gen"))
        .fold(ds => fail(ds.mkString("\n")), identity)
      val target = genDir.resolve(f.getFileName.toString.stripSuffix(".lf") + ".scala")
      val same = Files.exists(target) && Files.readString(target) == src
      if !same && update then Files.writeString(target, src)
      Option.unless(same)(target.getFileName.toString)
    }
    if !update then assertEquals(stale, Vector.empty)

  test("all examples validate"):
    lfFiles.foreach { f =>
      val prog = LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)
      val ds = Validator.validate(prog)
      assertEquals(ds.filter(_.isError), Vector.empty, f.toString)
    }

  test("HelloWorld runs"):
    Runtime.run(HelloWorldMain.program(), HelloWorldMain.config).map { r =>
      assertEquals(
        r.valuesOf("main.greeting").map(_._2),
        Vector(
          "Hello World #1 at 0",
          "Hello World #2 at 1 s",
          "Hello World #3 at 2 s",
          "Hello World #4 at 3 s"
        )
      )
    }

  test("Pipeline: after 10 ms, scaled by 3"):
    Runtime.run(PipelineMain.program(), PipelineMain.config).map { r =>
      val logs = r.valuesOf("main.p.log").map(_._2)
      assertEquals(logs.head, "(10000000, 0) 3")
      assertEquals(logs.size, 10)
    }

  test("Modes: history and reset"):
    Runtime.run(ModesMain.program(), ModesMain.config).map { r =>
      val got = r.valuesOf("main.m.out").map((t, v) => (t.time / 1000000L, t.microstep, v))
      assertEquals(
        got.map(_._3),
        Vector("one", "one", "one", "two", "two", "two", "one", "one", "one", "two")
      )
      assertEquals(got(3), (250L, 1L, "two"))
      assertEquals(got(6), (550L, 0L, "one"))
    }

  test("BankMesh: interleaved mesh, broadcast, pure reaction"):
    Runtime.run(BankMeshMain.program(), BankMeshMain.config).map { r =>
      assertEquals(r.valuesOf("main.nodes[0].got").map(_._2), Vector("0,10,20"))
      assertEquals(r.valuesOf("main.nodes[2].got").map(_._2), Vector("2,12,22"))
      assertEquals(r.valuesOf("main.sum.total").map(_._2), Vector(21))
    }

  test("Spacing: min_spacing defer and shutdown at starvation"):
    Runtime.run(SpacingMain.program(), SpacingMain.config).map { r =>
      assertEquals(r.valuesOf("main.out"), Vector(ms(100) -> 1, ms(110) -> 2, ms(120) -> 3))
      assertEquals(r.valuesOf("main.late").map(_._2), Vector("done at 120 ms"))
    }

  test("Scala -> LF round trip: exported LF equals the source LF (normalized)"):
    val mains: Vector[(String, Reactor, RunConfig)] = Vector(
      ("HelloWorld.lf", HelloWorldMain.program(), HelloWorldMain.config),
      ("Pipeline.lf", PipelineMain.program(), PipelineMain.config),
      ("Modes.lf", ModesMain.program(), ModesMain.config),
      ("BankMesh.lf", BankMeshMain.program(), BankMeshMain.config),
      ("Spacing.lf", SpacingMain.program(), SpacingMain.config)
    )
    mains.foreach { (file, prog, cfg) =>
      val text = LfExporter.toLf(prog, Some(cfg)).fold(es => fail(es.mkString("\n")), identity)
      val exported = reactors.lf.typelevel.Parser
        .parse(text)
        .fold(e => fail(s"$file: ${e.message}\n$text"), identity)
      val source = LfProgram.load(lfDir.resolve(file)).fold(ds => fail(ds.mkString), identity)
      val sourceClasses = source.classes.values.map(_.cls).map(c => c.name -> c).toMap
      val canon = Canon(sourceClasses.values)
      exported.reactors.foreach { c =>
        val orig = sourceClasses.getOrElse(c.name, fail(s"$file: no class ${c.name}"))
        assertEquals(canon.reactor(c), canon.reactor(orig), s"$file: class ${c.name}\n$text")
      }
      assertEquals(
        canon.target(exported.target),
        canon.target(source.model.target),
        s"$file: target"
      )
    }

/** Normal form for comparing LF: no comments, times in ns, declarations as a set, no instance
  * arguments equal to the parameter default.
  */
final class Canon(classes: Iterable[ast.Reactor]):
  private lazy val defaults: Map[String, Map[String, Any]] =
    classes
      .flatMap(c =>
        c.name.map(_ -> c.params.flatMap(p => p.init.map(i => p.name -> init(i))).toMap)
      )
      .toMap

  def time(t: ast.Time): Any = t match
    case ast.Time.Interval(v, u) => Duration.of(v, u).map(_.toNanos)
    case other                   => other

  def expr(e: ast.Expr): Any = e match
    case ast.Expr.TimeExpr(t)                       => time(t)
    case ast.Expr.Lit(ast.Literal.Int(v)) if v == 0 => Some(0L)
    case other                                      => other

  def target(t: Option[ast.TargetDecl]): Any =
    t.map(d =>
      d.name -> d.config.toList
        .flatMap(_.pairs)
        .map { kv =>
          kv.key -> (kv.value match
            case ast.Element.TimeValue(x) => time(x)
            case other                    => other)
        }
        .toSet
    )

  def reactor(r: ast.Reactor): Any =
    (r.kind, r.name, r.params.map(p => (p.name, p.tpe, p.init.map(init))), members(r.members))

  def init(i: ast.Initializer): Any = i match
    case ast.Initializer.Assign(e) => expr(e)
    case other                     => other

  def members(ms: List[ast.Member]): Any =
    val (reactions, others) = ms.partition(_.isInstanceOf[ast.Reaction])
    (others.map(member).toSet, reactions.map(member))

  def member(m: ast.Member): Any = m match
    case t: ast.Timer  => ("timer", t.name, t.offset.map(expr), t.period.map(expr))
    case a: ast.Action =>
      ("action", a.origin, a.name, a.minDelay.map(expr), a.minSpacing.map(expr), a.policy, a.tpe)
    case s: ast.StateVar      => ("state", s.reset, s.name, s.tpe, s.init.map(init))
    case i: ast.Instantiation =>
      (
        "inst",
        i.name,
        i.width,
        i.reactorClass,
        i.args
          .map(a => a.param -> init(a.init))
          .filterNot((k, v) => defaults.get(i.reactorClass).flatMap(_.get(k)).contains(v))
          .toSet
      )
    case c: ast.Connection =>
      ("conn", c.left, c.iterated, c.physical, c.right, c.delay.map(expr))
    case r: ast.Reaction =>
      val effects = r.effects.map {
        case ast.Effect.Ref(v) => v
        case t                 => t
      }
      (
        "reaction",
        r.attributes.map(_.name),
        r.name,
        r.triggers,
        r.sources,
        effects,
        r.code,
        r.deadline.map(d => (expr(d.delay), d.code))
      )
    case m: ast.Mode => ("mode", m.initial, m.name, members(m.members))
    case other       => other
