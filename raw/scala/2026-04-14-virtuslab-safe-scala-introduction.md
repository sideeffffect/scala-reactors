# Safe Scala: an introduction (VirtusLab blog)

> Source: https://virtuslab.com/blog/scala/safe-scala-an-introduction
> Collected: 2026-12-07
> Published: 2026-04-14

Note: read through a summarizing fetch tool; summary with quoted fragments, not a full verbatim copy.

- "Safe mode in Scala is currently available only in the nightly compiler builds." (at time of writing; examples use `//> using scala 3.8.nightly`). Note: the 3.8.3 release (2026-03-31) already contained safe mode per scala-lang.org/news/3.8.3.
- Enabled "with `import language.experimental.safe` at the top of the source file."
- Forbidden in safe mode (blog list): no runtime reflection; no type casts; no printing to the console; no file, network, system process operations.
- Blog claims code is compiled with explicit null checking, capability tracking, and mutation tracking. (Collector note: compiler main 2026-12-07 does NOT enable -Yexplicit-nulls from the `safe` feature; `ctx.explicitNulls` reads only `-Yexplicit-nulls`. Unverified whether this held in April 2026.)
- "Code can be marked as trusted using the `@assumeSafe` annotation." It "cannot be used within a Safe Scala program." Safe code may call only libraries compiled in safe mode or annotated `@assumeSafe`.
- Example compiler error: "Cannot refer to method println in object Predef from safe code since it is tagged @rejectSafe".
- Library-publishing example uses `-language:experimental.modularity` as well.
- Refers to the paper "Tracking Capabilities for Safer Agents" and a Scalar 2026 talk.
