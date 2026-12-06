package reactors.features.steps

import reactors.features.Steps
import reactors.tools.Diagram

/** Steps of `features/025-lf-diagrams`. */
trait LfDiagramSteps extends LfToolsWorld:

  private var diagram = ""

  /** The node id of `Diagram` for a key like `port:main.s.out`. */
  private def nodeId(s: String): String = s.map(c => if c.isLetterOrDigit then c else '_')

  private def precedenceLines: Vector[String] =
    diagram.linesIterator.filter(l => l.contains("constraint=false") || l.contains("~~~")).toVector

  private def draw(format: String, precedence: Boolean): Unit =
    val o = Diagram.Options(precedence = precedence)
    diagram = format match
      case "Graphviz" => Diagram.dot(assembled, o)
      case "Mermaid"  => Diagram.mermaid(assembled, o)
      case f          => sys.error(s"unknown diagram format $f")

  When("""the diagram tool draws the program as {word}""") { (f: String) => draw(f, false) }

  When("""the diagram tool draws the program as {word} with precedence edges""") { (f: String) =>
    draw(f, true)
  }

  Then("""the diagram starts with {string}""") { (s: String) =>
    Steps.check(diagram.startsWith(s), diagram)
  }

  Then("""the diagram mentions every reactor instance, each bank member too""") { () =>
    val rs = assembled.reactors
    Steps.check(rs.count(_.bankIndex.isDefined) == 2, s"expected a bank of 2 in ${rs.map(_.fqn)}")
    rs.foreach { r =>
      val label = s"${r.name} : ${r.className}${r.bankIndex.fold("")(i => s" #$i")}"
      Steps.check(diagram.contains(label), s"missing '$label' in:\n$diagram")
    }
  }

  Then("""the diagram draws one precedence edge per precedence edge of the assembly""") { () =>
    Steps.check(assembled.precedence.nonEmpty, "the assembly has no precedence edge")
    Steps.equal(precedenceLines.size, assembled.precedence.size, "precedence edges")
  }

  Then("""the diagram draws no precedence edge""") { () =>
    Steps.equal(precedenceLines, Vector.empty, "precedence edges")
  }

  Then("""the diagram labels a connection {string}""") { (s: String) =>
    Steps.check(diagram.contains(s), s"no '$s' in:\n$diagram")
  }

  Then("""the diagram draws every undelayed connection without a label""") { () =>
    val asm = assembled
    val es = asm.edges.filterNot(_.isDelayed)
    Steps.check(es.nonEmpty, "no undelayed connection")
    es.foreach { e =>
      val arrow =
        s"${nodeId("port:" + asm.ports(e.src).fqn)} -> ${nodeId("port:" + asm.ports(e.dst).fqn)}"
      val line = diagram.linesIterator
        .find(_.trim.startsWith(arrow))
        .getOrElse(throw AssertionError(s"no '$arrow' in:\n$diagram"))
      Steps.check(line.contains("""label="""""), line)
    }
  }

  Then("""the diagram labels each reaction with its level""") { () =>
    assembled.reactions.foreach { ri =>
      val label = s"${ri.reaction.label.getOrElse(s"r${ri.reaction.index + 1}")} L${ri.level}"
      Steps.check(diagram.contains(label), s"missing '$label' in:\n$diagram")
    }
  }
