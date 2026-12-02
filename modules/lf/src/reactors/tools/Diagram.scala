package reactors.tools

import reactors.*

/** Diagrams of an assembled program: Graphviz `dot` and Mermaid `flowchart`. */
object Diagram:

  final case class Options(precedence: Boolean = false, levels: Boolean = true)

  private def id(s: String): String = s.map(c => if c.isLetterOrDigit then c else '_')

  private def label(r: Reactor): String =
    s"${r.name} : ${r.className}${r.bankIndex.fold("")(i => s" #$i")}"

  private def reactionLabel(ri: ReactionInfo, o: Options): String =
    val base = ri.reaction.label.getOrElse(s"r${ri.reaction.index + 1}")
    val dl = ri.reaction.deadline.fold("")(d => s" dl ${d.delay.show}")
    if o.levels then s"$base L${ri.level}$dl" else s"$base$dl"

  private def connLabel(e: ChannelEdge): String =
    (e.physical, e.delay) match
      case (true, Some(d))  => s"~> ${d.show}"
      case (true, None)     => "~>"
      case (false, Some(d)) => s"after ${d.show}"
      case (false, None)    => ""

  private def elementsOf(asm: Assembly, r: Reactor, m: Option[Mode]): Vector[String] =
    def same(x: Option[Mode]) = (x, m) match
      case (Some(a), Some(b)) => a eq b
      case (None, None)       => true
      case _                  => false
    val timers = asm.timers.filter(t => (t.owner eq r) && same(t.mode)).map(t => s"timer:${t.fqn}")
    val actions =
      asm.actions.filter(a => (a.owner eq r) && same(a.mode)).map(a => s"action:${a.fqn}")
    val reactions = asm.reactions
      .filter(ri => (ri.reaction.owner eq r) && same(ri.reaction.mode))
      .map(ri => s"reaction:${ri.rid}")
    timers ++ actions ++ reactions

  /** Graphviz source. Render with `dot -Tsvg`. */
  def dot(asm: Assembly, o: Options = Options()): String =
    val b = StringBuilder()
    b ++= "digraph reactors {\n  rankdir=LR;\n  compound=true;\n  node [fontname=\"Helvetica\", fontsize=10];\n"
    def node(key: String, indent: String): Unit = key.split(":", 2) match
      case Array("timer", f) =>
        b ++= s"""$indent${id(key)} [label="⏲ ${f.split('.').last}", shape=circle];\n"""
      case Array("action", f) =>
        val a = asm.actions.find(_.fqn == f).get
        val kind = if a.physical then "P" else "L"
        b ++= s"""$indent${id(key)} [label="$kind ${a.name}", shape=triangle];\n"""
      case Array("reaction", rid) =>
        val ri = asm.reactions(rid.toInt)
        b ++= s"""$indent${id(key)} [label="${reactionLabel(
            ri,
            o
          )}", shape=box, style=filled, fillcolor="#e8e8e8"];\n"""
      case _ => ()
    def reactor(r: Reactor, indent: String): Unit =
      b ++= s"${indent}subgraph cluster_${id(r.fqn)} {\n"
      b ++= s"""$indent  label="${label(r)}";\n"""
      asm.ports.filter(_.owner eq r).foreach { p =>
        val shape = if p.isInput then "rarrow" else "larrow"
        b ++= s"""$indent  ${id("port:" + p.fqn)} [label="${p.name}", shape=$shape];\n"""
      }
      elementsOf(asm, r, None).foreach(node(_, indent + "  "))
      asm.modes.filter(_.owner eq r).foreach { m =>
        b ++= s"$indent  subgraph cluster_${id(m.fqn)} {\n"
        b ++= s"""$indent    label="${
            if m.initial then "initial " else ""
          }mode ${m.name}"; style=dashed;\n"""
        elementsOf(asm, r, Some(m)).foreach(node(_, indent + "    "))
        asm.reactors
          .filter(c => c.parent.exists(_ eq r) && c.parentMode.exists(_ eq m))
          .foreach(reactor(_, indent + "    "))
        b ++= s"$indent  }\n"
      }
      asm.reactors
        .filter(c => c.parent.exists(_ eq r) && c.parentMode.isEmpty)
        .foreach(reactor(_, indent + "  "))
      b ++= s"$indent}\n"
    reactor(asm.main, "  ")
    asm.edges.foreach { e =>
      val style = if e.physical then "dotted" else if e.delay.isDefined then "dashed" else "solid"
      b ++= s"""  ${id("port:" + asm.ports(e.src).fqn)} -> ${id(
          "port:" + asm.ports(e.dst).fqn
        )} [style=$style, label="${connLabel(e)}"];\n"""
    }
    asm.reactions.foreach { ri =>
      val r = id(s"reaction:${ri.rid}")
      ri.triggerPorts.foreach(p => b ++= s"  ${id("port:" + asm.ports(p).fqn)} -> $r;\n")
      ri.triggerTimers.foreach(t => b ++= s"  ${id("timer:" + asm.timers(t).fqn)} -> $r;\n")
      ri.triggerActions.foreach(a => b ++= s"  ${id("action:" + asm.actions(a).fqn)} -> $r;\n")
      ri.writePorts.toVector.sorted.foreach(p =>
        b ++= s"  $r -> ${id("port:" + asm.ports(p).fqn)};\n"
      )
      ri.effectActions.toVector.sorted.foreach(a =>
        b ++= s"  $r -> ${id("action:" + asm.actions(a).fqn)} [style=dashed];\n"
      )
    }
    if o.precedence then
      asm.precedence.foreach((a, c) =>
        b ++= s"  ${id(s"reaction:$a")} -> ${id(s"reaction:$c")} [color=gray, constraint=false];\n"
      )
    b ++= "}\n"
    b.result()

  /** Mermaid flowchart source. */
  def mermaid(asm: Assembly, o: Options = Options()): String =
    val b = StringBuilder("flowchart LR\n")
    def q(s: String) = "\"" + s.replace("\"", "'") + "\""
    def node(key: String, indent: String): Unit = key.split(":", 2) match
      case Array("timer", f)  => b ++= s"$indent${id(key)}((${q("timer " + f.split('.').last)}))\n"
      case Array("action", f) => b ++= s"$indent${id(key)}>${q("action " + f.split('.').last)}]\n"
      case Array("reaction", rid) =>
        b ++= s"$indent${id(key)}[${q(reactionLabel(asm.reactions(rid.toInt), o))}]\n"
      case _ => ()
    def reactor(r: Reactor, indent: String): Unit =
      b ++= s"${indent}subgraph ${id(r.fqn)}[${q(label(r))}]\n"
      asm.ports
        .filter(_.owner eq r)
        .foreach(p => b ++= s"$indent  ${id("port:" + p.fqn)}([${q(p.name)}])\n")
      elementsOf(asm, r, None).foreach(node(_, indent + "  "))
      asm.modes.filter(_.owner eq r).foreach { m =>
        b ++= s"$indent  subgraph ${id(m.fqn)}[${q("mode " + m.name)}]\n"
        elementsOf(asm, r, Some(m)).foreach(node(_, indent + "    "))
        asm.reactors
          .filter(c => c.parent.exists(_ eq r) && c.parentMode.exists(_ eq m))
          .foreach(reactor(_, indent + "    "))
        b ++= s"$indent  end\n"
      }
      asm.reactors
        .filter(c => c.parent.exists(_ eq r) && c.parentMode.isEmpty)
        .foreach(reactor(_, indent + "  "))
      b ++= s"${indent}end\n"
    reactor(asm.main, "  ")
    asm.edges.foreach { e =>
      val arrow = if e.isDelayed then s"-. ${q(connLabel(e))} .->" else "-->"
      b ++= s"  ${id("port:" + asm.ports(e.src).fqn)} $arrow ${id("port:" + asm.ports(e.dst).fqn)}\n"
    }
    asm.reactions.foreach { ri =>
      val r = id(s"reaction:${ri.rid}")
      ri.triggerPorts.foreach(p => b ++= s"  ${id("port:" + asm.ports(p).fqn)} --> $r\n")
      ri.triggerTimers.foreach(t => b ++= s"  ${id("timer:" + asm.timers(t).fqn)} --> $r\n")
      ri.triggerActions.foreach(a => b ++= s"  ${id("action:" + asm.actions(a).fqn)} --> $r\n")
      ri.writePorts.toVector.sorted.foreach(p =>
        b ++= s"  $r --> ${id("port:" + asm.ports(p).fqn)}\n"
      )
      ri.effectActions.toVector.sorted.foreach(a =>
        b ++= s"  $r -.-> ${id("action:" + asm.actions(a).fqn)}\n"
      )
    }
    if o.precedence then
      asm.precedence.foreach((a, c) => b ++= s"  ${id(s"reaction:$a")} ~~~ ${id(s"reaction:$c")}\n")
    b.result()
