package reactors.features

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.RandomReactors.*

// Random networks of feature 029 across federates and enclaves (capture-checked, safe mode). The
// nodes are pure views (`Child.reactor`): the links come from the spec (data).

/** A random network as a federation: one federate per node, one link per edge. */
final class RandomFederation(spec: NetSpec, coord: Coordination) extends Federation(coord):
  private val views: Vector[RNode ^ {}] = Elements.tabulate(spec.nodes.size) { j =>
    RNode(j, spec.nodes(j), spec.inEdges(j).size, None)
  }
  // `Federate[?]`: a `Federate[RNode]` result of a lambda gets a fresh root in its type argument.
  val nodes: Vector[Federate[?]] =
    Elements.map(views.zipWithIndex)((r, j) =>
      Federate.named(s"n$j", r, Host.local, None): Federate[?]
    )
  override def children = nodes
  override def connections = spec.nodes.indices.toVector.flatMap { j =>
    spec.inEdges(j).zipWithIndex.map { (e, c) =>
      Federation.link(
        nodes(e.from).port(views(e.from).out),
        nodes(j).port(views(j).ins(c)),
        e.delay.map(_.ns)
      )
    }
  }

/** A random network with each node in its own enclave. */
final class RandomEnclaves(spec: NetSpec) extends Stateless:
  private val views: Vector[RNode ^ {}] = Elements.tabulate(spec.nodes.size) { j =>
    RNode(j, spec.nodes(j), spec.inEdges(j).size, None)
  }
  val nodes: Vector[Child[?]] =
    Elements.map(views.zipWithIndex)((r, j) => Child.named(s"n$j", r, enclave = true): Child[?])
  override def children = nodes
  override def connections = spec.nodes.indices.toVector.flatMap { j =>
    spec.inEdges(j).zipWithIndex.map { (e, c) =>
      val conn = views(e.from).out ~> views(j).ins(c)
      e.delay.fold(conn)(d => conn.after(d.ns))
    }
  }
