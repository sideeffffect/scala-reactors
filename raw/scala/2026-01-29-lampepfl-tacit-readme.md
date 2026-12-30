# TACIT: Tracked Agent Capabilities In Types (README excerpt)

> Source: https://github.com/lampepfl/tacit
> Collected: 2026-12-07
> Published: Repo created 2026-01-29; README as of 2026-12-07 (last push 2026-10-15)

# TACIT: Tracked Agent Capabilities In Types

**Paper:** [Securing Agents With Tracked Capabilities](https://dl.acm.org/doi/10.1145/3786335.3813127) (ACM) · [arXiv:2603.00991](https://arxiv.org/abs/2603.00991) · 🏆 **Best Paper Award at CAIS 26**

> **Want to use TACIT out of the box?** [ATC (Agent with Tracked Capabilities)](https://github.com/lampepfl/atc) is a ready-to-use terminal coding agent built on TACIT, with no separate agent or MCP setup needed. It also offers finer-grained permission control (deny by default, with temporary and per-session grants) and richer user interaction.

TACIT (Tracked Agent Capabilities In Types) is a **safety harness** for AI agents.
Instead of calling tools directly, agents write code in Scala 3 with [capture checking](https://nightly.scala-lang.org/docs/reference/experimental/capture-checking/index.html): a type system that statically tracks capabilities and enforces that agent code cannot forge access rights, cannot perform effects beyond its budget, and cannot leak information from pure sub-computations.
It provides an [MCP](https://modelcontextprotocol.io/) interface, so that it can be easily used by all MCP-compatible agents.

![TACIT Framework Overview](diagrams/overall.png)

The framework has three main components:

- **Scala 3 compiler.** Agent-submitted code is validated and type-checked with capture checking enabled in *safe mode*, which enforces a capability-safe language subset.
- **Scala REPL.** A local REPL instance executes compiled code and manages state across interactions. Supports both stateless one-shot execution and stateful sessions.
- **Capability safety library.** A typed API that serves as the sole gateway through which agent code interacts with the real world: file system, process execution, network, and sub-agents. The library is extensible: add new capabilities by modifying only the library code, without changing the MCP server itself.

## Quick Start

