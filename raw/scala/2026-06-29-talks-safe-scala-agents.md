# Talks on safe Scala / tracked capabilities for agents (2026)

> Source: https://2026.workshop.scala-lang.org/details/scala-2026/2/Securing-AI-Agents-With-Tracked-Capabilities-in-TACIT ; https://scaladays.org/?p=431
> Collected: 2026-12-07
> Published: 2026-06-29 (Scala Workshop @ ECOOP 2026); 2026-10-13 (Scala Days)

Note: these pages were read through a summarizing fetch tool; text below is a summary, not verbatim, except quoted fragments.

## Securing AI Agents With Tracked Capabilities in TACIT (Scala Workshop 2026)

- Speakers: Yaoyu Zhao, Martin Odersky, Yichen Xu, Oliver Bračevac, Nguyen Pham (EPFL, LAMP).
- When/where: Monday 29 June 2026, 15:00-15:30, Room I.1.08, Vrije Universiteit Brussel; The Scala Workshop 2026, co-located with ECOOP 2026, Session 3.
- Abstract (summary): agents that act through tool calls can leak data, cause side effects, or be prompt-injected. TACIT is an open-source MCP server in Scala; "agents generate typed programs in a capability-safe subset of Scala 3." Agents produce capability-safe code without significant task-performance loss; the type system blocks information leakage and adversarial side effects.

## Making the AI agents safe with Scala (Scala Days 2026)

- Speakers: Łukasz Biały (VirtusLab), Jakub Warchoł (VirtusLab).
- When/where: Tuesday 13 October 2026, 15:15-15:45, Kesselhaus.
- Abstract (summary): introduces CapybaraClaw, an agent from EPFL and VirtusLab built on TACIT, using Scala capture checking to enforce rules. Core problem: "how to prevent the agent from doing something it should never, ever do."

## Also mentioned

- VirtusLab blog (see 2026-04-14-virtuslab-safe-scala-introduction.md) refers to a Scalar 2026 talk on the same approach (videos "available soon" at that time).
- ATC (Agent with Tracked Capabilities), https://github.com/lampepfl/atc, a terminal coding agent built on TACIT (from TACIT README).
