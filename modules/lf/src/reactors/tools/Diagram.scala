package reactors.tools

import reactors.*

/** Diagrams of an assembled program: Graphviz `dot` and Mermaid `flowchart`. */
object Diagram:

  final case class Options(precedence: Boolean = false, levels: Boolean = true)

  private def id(s: String): String = s.map(c => if c.isLetterOrDigit then c else '_')

  private def label(r: Instance): String =
    s"${r.name} : ${r.definition.className}${r.placement.bankIndex.fold("")(i => s" #$i")}"

  private def reactionLabel(ri: ReactionInfo, o: Options): String =
    val base = ri.reaction.label.getOrElse(s"r${ri.index + 1}")
    val dl = ri.reaction.deadline.fold("")(d => s" dl ${d.delay.show}")
    if o.levels then s"$base L${ri.level}$dl" else s"$base$dl"

  private def connLabel(e: ChannelEdge): String =
    (e.physical, e.delay) match
      case (true, Some(d))  => s"~> ${d.show}"
      case (true, None)     => "~>"
      case (false, Some(d)) => s"after ${d.show}"
      case (false, None)    => ""

  private def elementsOf(asm: Assembly, r: Instance, m: Option[Mode[?]]): Vector[String] =
    def same(x: Option[Mode[?]]) = (x, m) match
      case (Some(a), Some(b)) => a eq b
      case (None, None)       => true
      case _                  => false
    val timers =
      asm.timers
        .filter(t => asm.ownerOf(t) == r.path && same(t.mode))
        .map(t => s"timer:${asm.fqn(t)}")
    val actions = asm.actions
      .filter(a => asm.ownerOf(a) == r.path && same(a.mode))
      .map(a => s"action:${asm.fqn(a)}")
    val reactions = asm.reactions
      .filter(ri => asm.reactors(ri.owner) == r.path && same(ri.reaction.mode))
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
        val a = asm.actions.find(asm.fqn(_) == f).get
        val kind = if a.physical then "P" else "L"
        b ++= s"""$indent${id(key)} [label="$kind ${a.name}", shape=triangle];\n"""
      case Array("reaction", rid) =>
        val ri = asm.reactions(rid.toInt)
        b ++= s"""$indent${id(key)} [label="${reactionLabel(
            ri,
            o
          )}", shape=box, style=filled, fillcolor="#e8e8e8"];\n"""
      case _ => ()
    def reactor(r: Instance, indent: String): Unit =
      b ++= s"${indent}subgraph cluster_${id(r.fqn)} {\n"
      b ++= s"""$indent  label="${label(r)}";\n"""
      asm.ports.indices.filter(asm.portOwner(_) == r.path).foreach { i =>
        val p = asm.ports(i)
        val shape = if p.isInput then "rarrow" else "larrow"
        b ++= s"""$indent  ${id("port:" + asm.portFqn(i))} [label="${p.name}", shape=$shape];\n"""
      }
      elementsOf(asm, r, None).foreach(node(_, indent + "  "))
      asm.modes.filter(asm.ownerOf(_) == r.path).foreach { m =>
        b ++= s"$indent  subgraph cluster_${id(asm.fqn(m))} {\n"
        b ++= s"""$indent    label="${
            if m.initial then "initial " else ""
          }mode ${m.name}"; style=dashed;\n"""
        elementsOf(asm, r, Some(m)).foreach(node(_, indent + "    "))
        r.children
          .filter(_.placement.parentMode.exists(_ eq m))
          .foreach(reactor(_, indent + "    "))
        b ++= s"$indent  }\n"
      }
      r.children
        .filter(_.placement.parentMode.isEmpty)
        .foreach(reactor(_, indent + "  "))
      b ++= s"$indent}\n"
    reactor(asm.root, "  ")
    asm.edges.foreach { e =>
      val style = if e.physical then "dotted" else if e.delay.isDefined then "dashed" else "solid"
      b ++= s"""  ${id("port:" + asm.portFqn(e.src))} -> ${id(
          "port:" + asm.portFqn(e.dst)
        )} [style=$style, label="${connLabel(e)}"];\n"""
    }
    asm.reactions.foreach { ri =>
      val r = id(s"reaction:${ri.rid}")
      ri.triggerPorts.foreach(p => b ++= s"  ${id("port:" + asm.portFqn(p))} -> $r;\n")
      ri.triggerTimers.foreach(t => b ++= s"  ${id("timer:" + asm.fqn(asm.timers(t)))} -> $r;\n")
      ri.triggerActions.foreach(a => b ++= s"  ${id("action:" + asm.fqn(asm.actions(a)))} -> $r;\n")
      ri.writePorts.toVector.sorted.foreach(p =>
        b ++= s"  $r -> ${id("port:" + asm.portFqn(p))};\n"
      )
      ri.effectActions.toVector.sorted.foreach(a =>
        b ++= s"  $r -> ${id("action:" + asm.fqn(asm.actions(a)))} [style=dashed];\n"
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
    def reactor(r: Instance, indent: String): Unit =
      b ++= s"${indent}subgraph ${id(r.fqn)}[${q(label(r))}]\n"
      asm.ports.indices
        .filter(asm.portOwner(_) == r.path)
        .foreach(i =>
          b ++= s"$indent  ${id("port:" + asm.portFqn(i))}([${q(asm.ports(i).name)}])\n"
        )
      elementsOf(asm, r, None).foreach(node(_, indent + "  "))
      asm.modes.filter(asm.ownerOf(_) == r.path).foreach { m =>
        b ++= s"$indent  subgraph ${id(asm.fqn(m))}[${q("mode " + m.name)}]\n"
        elementsOf(asm, r, Some(m)).foreach(node(_, indent + "    "))
        r.children
          .filter(_.placement.parentMode.exists(_ eq m))
          .foreach(reactor(_, indent + "    "))
        b ++= s"$indent  end\n"
      }
      r.children
        .filter(_.placement.parentMode.isEmpty)
        .foreach(reactor(_, indent + "  "))
      b ++= s"${indent}end\n"
    reactor(asm.root, "  ")
    asm.edges.foreach { e =>
      val arrow = if e.isDelayed then s"-. ${q(connLabel(e))} .->" else "-->"
      b ++= s"  ${id("port:" + asm.portFqn(e.src))} $arrow ${id("port:" + asm.portFqn(e.dst))}\n"
    }
    asm.reactions.foreach { ri =>
      val r = id(s"reaction:${ri.rid}")
      ri.triggerPorts.foreach(p => b ++= s"  ${id("port:" + asm.portFqn(p))} --> $r\n")
      ri.triggerTimers.foreach(t => b ++= s"  ${id("timer:" + asm.fqn(asm.timers(t)))} --> $r\n")
      ri.triggerActions.foreach(a => b ++= s"  ${id("action:" + asm.fqn(asm.actions(a)))} --> $r\n")
      ri.writePorts.toVector.sorted.foreach(p =>
        b ++= s"  $r --> ${id("port:" + asm.portFqn(p))}\n"
      )
      ri.effectActions.toVector.sorted.foreach(a =>
        b ++= s"  $r -.-> ${id("action:" + asm.fqn(asm.actions(a)))}\n"
      )
    }
    if o.precedence then
      asm.precedence.foreach((a, c) => b ++= s"  ${id(s"reaction:$a")} ~~~ ${id(s"reaction:$c")}\n")
    b.result()
