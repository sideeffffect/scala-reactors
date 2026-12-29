package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop
import reactors.Assembly
import reactors.RandomNetworks.*
import reactors.features.Steps
import reactors.tools.{Diagram, Elaborator}

/** Steps of `features/025-lf-diagrams`. */
trait LfDiagramSteps extends LfToolsWorld:

  private var diagram = ""

  /** The node id of `Diagram` for a key like `port:main.s.out`. */
  private def nodeId(s: String): String = s.map(c => if c.isLetterOrDigit then c else '_')

  private def precedenceLines: Vector[String] =
    diagram.linesIterator.filter(l => l.contains("constraint=false") || l.contains("~~~")).toVector

  private def render(a: Assembly, format: String, o: Diagram.Options): String = format match
    case "Graphviz" => Diagram.dot(a, o)
    case "Mermaid"  => Diagram.mermaid(a, o)
    case f          => sys.error(s"unknown diagram format $f")

  private var format = ""

  private def draw(f: String, precedence: Boolean, levels: Boolean = true): Unit =
    format = f
    diagram = render(assembled, f, Diagram.Options(precedence = precedence, levels = levels))

  /** The label of a reactor instance in a diagram. */
  private def instanceLabel(r: reactors.Instance): String =
    s"${r.name} : ${r.definition.className}${r.placement.bankIndex.fold("")(i => s" #$i")}"

  private def levelLabel(ri: reactors.ReactionInfo): String =
    s"${ri.reaction.label.getOrElse(s"r${ri.index + 1}")} L${ri.level}"

  When("""the diagram tool draws the program as {word}""") { (f: String) => draw(f, false) }

  When("""the diagram tool draws the program as {word} without levels""") { (f: String) =>
    draw(f, false, levels = false)
  }

  When("""the diagram tool draws the program as {word} with precedence edges""") { (f: String) =>
    draw(f, true)
  }

  Then("""the diagram starts with {string}""") { (s: String) =>
    Steps.check(diagram.startsWith(s), diagram)
  }

  Then("""the diagram mentions every reactor instance, each bank member too""") { () =>
    val rs = assembled.instances
    Steps.check(
      rs.count(_.placement.bankIndex.isDefined) == 2,
      s"expected a bank of 2 in ${rs.map(_.fqn)}"
    )
    rs.foreach { r =>
      val label = instanceLabel(r)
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
      val (src, dst) =
        (nodeId("port:" + asm.portFqn(e.src)), nodeId("port:" + asm.portFqn(e.dst)))
      format match
        case "Graphviz" =>
          val line = diagram.linesIterator
            .find(_.trim.startsWith(s"$src -> $dst"))
            .getOrElse(throw AssertionError(s"no '$src -> $dst' in:\n$diagram"))
          Steps.check(line.contains("""label="""""), line)
        case _ =>
          // Mermaid: a plain arrow; a labelled one is `-. "after 1 ms" .->`.
          val lines = diagram.linesIterator
            .map(_.trim)
            .filter(l => l.startsWith(src + " ") && l.endsWith(" " + dst))
            .toVector
          Steps.equal(lines, Vector(s"$src --> $dst"), s"the connection $src to $dst")
    }
  }

  Then("""the diagram labels each reaction with its level""") { () =>
    assembled.reactions.foreach { ri =>
      val label = levelLabel(ri)
      Steps.check(diagram.contains(label), s"missing '$label' in:\n$diagram")
    }
  }

  Then("""the diagram labels no reaction with a level""") { () =>
    Steps.check(assembled.reactions.nonEmpty, "no reactions")
    assembled.reactions.foreach { ri =>
      Steps.check(!diagram.contains(levelLabel(ri)), s"'${levelLabel(ri)}' in:\n$diagram")
    }
    Steps.check(!" L\\d+".r.findFirstIn(diagram).isDefined, s"a level label in:\n$diagram")
  }

  Then(
    """for any random network, both diagrams mention every reactor instance and label each reaction with its level"""
  ) { () =>
    val prop = Prop.forAll(genNet()) { spec =>
      Elaborator.assemble(lfProgram(toLf(spec))) match
        case Left(ds) => Prop.falsified :| ds.mkString("\n")
        case Right(a) =>
          val missing = for
            f <- Vector("Graphviz", "Mermaid")
            d = render(a, f, Diagram.Options())
            label <- a.instances.map(instanceLabel) ++ a.reactions.map(levelLabel)
            if !d.contains(label)
          yield s"$f: $label"
          Prop(missing.isEmpty) :| missing.mkString("\n")
    }
    PropertyCheck.run("EveryInstanceIsDrawn", prop, minSuccessfulTests = 200).orThrow
  }
