package reactors.features.steps

import examples.Examples
import reactors.features.Steps
import reactors.tools.*

object InheritanceSteps:

  /** An elaborated parameter value as LF text. */
  def text(v: Value): String = v match
    case Value.IntV(i)   => i.toString
    case Value.TimeV(d)  => d.toString
    case Value.StrV(s)   => s
    case Value.BoolV(b)  => b.toString
    case Value.FloatV(s) => s
    case Value.CodeV(c)  => c
    case Value.ListV(xs) => xs.map(text).mkString("[", ", ", "]")

/** Steps of `features/030-inheritance`. */
trait InheritanceSteps extends LfToolsWorld:
  import InheritanceSteps.*

  private def chainOf(prog: LfProgram, cls: String): Vector[String] =
    val c = prog
      .classesOf(prog.file)
      .getOrElse(cls, throw AssertionError(s"no class $cls"))
    Elaborator(prog).linearize(c, c.file).map(_.name)

  Then("""the chain of class {string} is {string}""") { (cls: String, chain: String) =>
    Steps.equal(chainOf(lfProgram(toolsLfSource), cls).mkString(", "), chain, s"chain of $cls")
  }

  Then("""the elaborated reactor {string} has the ports {string}""") { (fqn: String, ps: String) =>
    Steps.equal(
      assembled.ports.filter(_.owner.fqn == fqn).map(_.name).mkString(", "),
      ps,
      s"ports of $fqn"
    )
  }

  Then("""the elaborated reactor {string} has {int} state variable(s)""") { (fqn: String, n: Int) =>
    Steps.equal(assembled.states.count(_.owner.fqn == fqn), n, s"state variables of $fqn")
  }

  Then("""the elaborated reactor {string} has the parameter {word} = {string}""") {
    (fqn: String, p: String, v: String) =>
      val r = assembled.reactors
        .collectFirst { case d: DynReactor if d.fqn == fqn => d }
        .getOrElse(throw AssertionError(s"no elaborated reactor $fqn"))
      Steps.equal(r.params.get(p).map(text), Some(v), s"parameter $p of $fqn")
  }

  Then(
    """every reactor class of every LF example file has a chain that ends with the class and holds each class once"""
  ) { () =>
    val files = Examples.lfFiles(Examples.lfDir)
    val bad = for
      f <- files
      prog = LfPrograms.load(f)
      c <- prog.classesOf(prog.file).values.toVector.filter(_.file == prog.file)
      chain = Elaborator(prog).linearize(c, c.file).map(k => (k.file, k.name))
      if chain.lastOption != Some((c.file, c.name)) || chain.distinct.size != chain.size
    yield s"${Examples.lfDir.relativize(f)}: ${c.name}: $chain"
    Steps.check(files.size > 100, s"only ${files.size} LF files")
    Steps.equal(bad, Vector.empty, "classes with a bad chain")
  }
