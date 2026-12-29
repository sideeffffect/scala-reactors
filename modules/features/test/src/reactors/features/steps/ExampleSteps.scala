package reactors.features.steps

import examples.{Canon, Examples, ResilientDsl}
import io.cucumber.datatable.DataTable
import reactors.*
import reactors.features.{Steps, World}
import reactors.lf as ast
import reactors.lf.{Formatter, LfParser}
import reactors.tools.{ClassRef, LfExporter, LfProgram, Validator}

import java.nio.file.Path
import scala.jdk.CollectionConverters.*

object ExampleSteps:

  /** The rows of a data table, cells trimmed. */
  def rows(t: DataTable): Vector[Vector[String]] =
    t.asLists().asScala.toVector.map(_.asScala.toVector.map(c => Option(c).fold("")(_.trim)))

  def ms(t: Tag): Long = t.time / 1000000L

/** Steps of `features/027-examples`. The programs are the ones the family generated at build time
  * (`examples-*`), loaded by name through `Examples`; they run on the family's runtime.
  */
trait ExampleSteps extends World:
  import ExampleSteps.*

  private given LfParser = family.parser

  private def load(f: Path): LfProgram =
    LfProgram.load(f).fold(ds => throw AssertionError(ds.mkString("\n")), identity)

  /** Runs an example: a federation through the in-memory federated runner. */
  private def runExample(name: String): RunResult =
    val (make, cfg) = Examples.example(name)
    val bodyTime = Examples.bodyTime(name)
    make() match
      case f: Federation => family.runFederationSync(f, cfg, bodyTime(f))
      case r             => family.runSync(r, cfg, bodyTime(r))

  private def valuesOf(port: String): Vector[(Tag, Any)] = run.valuesOf(port)

  When("""the example {string} runs""") { (name: String) =>
    result = Some(runExample(name))
  }

  When(
    """the example {string} runs and federate {string} fails alone with an error containing {string}"""
  ) { (name: String, federate: String, text: String) =>
    val (make, _) = Examples.example(name)
    val idx = make() match
      case f: Federation => Assembly.of(f).federates.indexWhere(_.name == federate)
      case _             => throw AssertionError(s"$name is not a federation")
    Steps.check(idx >= 0, s"no federate $federate")
    try
      val r = runExample(name)
      throw AssertionError(s"no federate failed; final tag ${r.finalTag}")
    catch
      case FederationFailed(failed, results) =>
        Steps.equal(failed.keySet, Set(idx), "failed federates")
        Steps.check(failed(idx).getMessage.contains(text), failed(idx).getMessage)
        result = Some(reactors.features.Observer.merge(results.toVector.sortBy(_._1).map(_._2)))
  }

  Then("""the example port {string} carries the values:""") { (port: String, t: DataTable) =>
    Steps.equal(valuesOf(port).map(_._2.toString), rows(t).map(_.head), s"values of $port")
  }

  Then("""the example port {string} carries, at times in ms:""") { (port: String, t: DataTable) =>
    Steps.equal(
      valuesOf(port).map((tag, v) => Vector(ms(tag).toString, v.toString)),
      rows(t),
      s"(ms, value) of $port"
    )
  }

  Then("""the example port {string} carries, at tags in ms and microsteps:""") {
    (port: String, t: DataTable) =>
      Steps.equal(
        valuesOf(port).map((tag, v) =>
          Vector(ms(tag).toString, tag.microstep.toString, v.toString)
        ),
        rows(t),
        s"(ms, microstep, value) of $port"
      )
  }

  Then("""the example port {string} carries one value from {long} to {long}""") {
    (port: String, lo: Long, hi: Long) =>
      val vs = valuesOf(port).map(_._2.toString.toLong)
      Steps.check(vs.size == 1 && vs.forall(v => lo <= v && v <= hi), s"values of $port: $vs")
  }

  Then("""the example port {string} carries {int} values""") { (port: String, n: Int) =>
    Steps.equal(valuesOf(port).size, n, s"number of values of $port")
  }

  Then("""the example port {string} carries no value""") { (port: String) =>
    Steps.equal(valuesOf(port), Vector.empty, s"values of $port")
  }

  Then("""the first value of the example port {string} is {string}""") {
    (port: String, v: String) =>
      Steps.equal(valuesOf(port).headOption.map(_._2.toString), Some(v), s"first value of $port")
  }

  Then("""the first {int} values of the example port {string} are {string}""") {
    (n: Int, port: String, vs: String) =>
      Steps.equal(
        valuesOf(port).take(n).map(_._2.toString),
        vs.split(", ").toVector,
        s"first $n values of $port"
      )
  }

  Then("""the example reaction {string} ran""") { (fqn: String) =>
    Steps.check(run.trace.exists(_.reaction == fqn), s"$fqn did not run")
  }

  Then("""for each i from {int} to {int}, the example port {string} carries only i""") {
    (from: Int, to: Int, pattern: String) =>
      (from to to).foreach { i =>
        val port = pattern.replace("<i>", i.toString)
        Steps.equal(valuesOf(port).map(_._2), Vector(i), s"values of $port")
      }
  }

  Then("""the example run has no unhandled fault""") { () =>
    Steps.equal(run.unhandled, Vector.empty, "unhandled faults")
  }

  Then("""the example file {string} has no main reactor and no generated program""") {
    (file: String) =>
      val f = Examples.lfDir.resolve(file)
      Steps.equal(load(f).mainClass.map(_.name), None, s"main reactor of $file")
      val main = s"${Examples.packageOf(f)}.${file.stripSuffix(".lf")}Main$$"
      val found =
        try
          Class.forName(main)
          true
        catch case _: ClassNotFoundException => false
      Steps.check(!found, s"$main exists")
  }

  Then("""the example file {string} imports {string}""") { (file: String, imported: String) =>
    val prog = load(Examples.lfDir.resolve(file))
    val want = Examples.lfDir.resolve(imported).toAbsolutePath.normalize.toString
    Steps.check(prog.imported.contains(want), s"$file imports ${prog.imported.keys}")
  }

  private def federation(name: String): Federation =
    Examples.example(name)._1() match
      case f: Federation => f
      case r             => throw AssertionError(s"$name is not a federation: $r")

  Then("""the generated program of the example {string} is a federation with the federates:""") {
    (name: String, t: DataTable) =>
      val asm = Assembly.of(federation(name))
      val got = asm.federates.map { r =>
        val s = r.federateSpec.get
        Vector(r.name, s.host.toString, s.maxwait.fold("")(_.show))
      }
      Steps.equal(got, rows(t), s"federates of $name (name, host, maxwait)")
  }

  Then("""the RTI of the example {string} is at {string}""") { (name: String, host: String) =>
    val asm = Assembly.of(federation(name))
    Steps.equal(Transport.addresses(asm)(Transport.Rti).toString, host, s"RTI of $name")
  }

  Then("""the links of the example {string} have absent_after {durations}""") {
    (name: String, ds: Vector[Duration]) =>
      val asm = Assembly.of(federation(name))
      Steps.equal(asm.links.map(_.link.get.absentAfter), ds, s"absent_after of the links of $name")
  }

  Then("""the generated program of the example {string} is not a federation""") { (name: String) =>
    val p = Examples.example(name)._1()
    Steps.check(!p.isInstanceOf[Federation], s"$name is a federation")
  }

  private def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))

  Then("""the Scala DSL twin of ResilientFederation has the federates {string}""") { (fs: String) =>
    val asm = Assembly.of(ResilientDsl.ResilientFederation())
    Steps.equal(asm.federates.map(_.name), fs.split(", ").toVector, "federates of the twin")
  }

  Then("""the Scala DSL twin of ResilientFederation gives the trace of the generated program""") {
    () =>
      val (_, cfg) = Examples.example("ResilientFederation")
      val twin = family.runFederationSync(ResilientDsl.ResilientFederation(), cfg)
      Steps.equal(norm(twin), norm(runExample("ResilientFederation")), "trace of the twin")
  }

  private def allExamples: Vector[String] = Examples.named ++ Examples.federated

  Then(
    """each example, formatted and parsed again by the family's parser, gives the same classes and target"""
  ) { () =>
    allExamples.foreach { name =>
      val file = s"$name.lf"
      val source = load(Examples.lfDir.resolve(file))
      val text = Formatter.format(source.model)
      val again = family.parser
        .parse(text)
        .fold(e => throw AssertionError(s"$file: ${e.message}\n$text"), identity)
      val canon = Canon(source.classes.values.map(_.cls))
      Steps.equal(
        again.reactors.map(canon.reactor),
        source.model.reactors.map(canon.reactor),
        s"$file\n$text"
      )
      Steps.equal(canon.target(again.target), canon.target(source.model.target), file)
    }
  }

  Then(
    """each generated example, exported to LF and parsed by the family's parser, gives the whole model of its source"""
  ) { () =>
    allExamples.foreach { name =>
      val file = s"$name.lf"
      val (make, cfg) = Examples.example(name)
      val text = LfExporter
        .toLf(make(), Some(cfg))
        .fold(es => throw AssertionError(es.mkString("\n")), identity)
      val exported = family.parser
        .parse(text)
        .fold(e => throw AssertionError(s"$file: ${e.message}\n$text"), identity)
      val source = load(Examples.lfDir.resolve(file))
      val canon = Canon(source.classes.values.map(_.cls))
      // The classes the program uses: the main class and what it instantiates or extends.
      val used = scala.collection.mutable.LinkedHashMap.empty[(String, String), ClassRef]
      def visit(c: ClassRef): Unit =
        if !used.contains((c.file, c.name)) then
          used((c.file, c.name)) = c
          val visible = source.classesOf(c.file)
          def insts(ms: List[ast.Member]): List[String] = ms.flatMap {
            case i: ast.Instantiation => List(i.reactorClass)
            case m: ast.Mode          => insts(m.members)
            case _                    => Nil
          }
          (c.cls.superClasses ++ insts(c.cls.members)).flatMap(visible.get).foreach(visit)
      source.mainClass.foreach(visit)
      val sourceModel = used.values.toVector.map(c => canon.reactor(c.cls))
      Steps.equal(
        exported.reactors.map(canon.reactor).toSet,
        sourceModel.toSet,
        s"$file: classes\n$text"
      )
      Steps.equal(exported.reactors.size, sourceModel.size, s"$file: number of classes")
      Steps.equal(
        canon.target(exported.target),
        canon.target(source.model.target),
        s"$file: target"
      )
      Steps.equal(
        exported.preambles.map(_.code.raw.trim),
        source.model.preambles.map(_.code.raw.trim),
        s"$file: preambles"
      )
    }
  }

  Then("""every conformance program runs in fast mode on this family without error""") { () =>
    val failures = Examples.conformance.flatMap { f =>
      val main = load(f).mainClass.map(_.name)
      main match
        case None    => Vector(s"$f: no main reactor")
        case Some(m) =>
          val (make, cfg) = Examples.mainOf(f, m)
          try
            val _ = family.runSync(make(), cfg.copy(fast = true))
            Vector.empty
          catch case e: Exception => Vector(s"${f.getFileName}: $e")
    }
    Steps.equal(failures, Vector.empty, "conformance programs that failed")
  }

  Then("""no file in {string} has a main reactor""") { (dir: String) =>
    val files = Examples.lfFiles(Examples.lfDir.resolve(dir))
    Steps.check(files.nonEmpty, s"no file in $dir")
    files.foreach(f => Steps.equal(load(f).mainClass.map(_.name), None, s"main reactor of $f"))
    Steps.check(
      Examples.conformance.forall(f => !files.contains(f)),
      s"a file of $dir is a conformance program"
    )
  }

  Then("""there are at least {int} example LF files and at least {int} conformance programs""") {
    (files: Int, programs: Int) =>
      val n = Examples.lfFiles(Examples.lfDir).size
      Steps.check(n >= files, s"$n LF files")
      Steps.check(Examples.conformance.size >= programs, s"${Examples.conformance.size} programs")
  }

  Then("""every example LF file validates without error or warning""") { () =>
    // Warnings too: a width mismatch only warns, and its extra channels stay unconnected.
    val ds = Examples.lfFiles(Examples.lfDir).flatMap(f => Validator.validate(load(f)))
    Steps.equal(ds, Vector.empty, "diagnostics in example LF files")
  }
