# GitHub search: JVM ports of Lingua Franca reactors

> Source: First-hand GitHub API searches with gh CLI (commands listed below)
> Collected: 2026-12-02
> Published: 2026-12-02

First-hand search log (GitHub API via `gh`, run 2026-12-02). Output trimmed to relevant lines.

## Repository searches with no relevant hit

`gh search repos` for: "lingua franca java", "lingua franca kotlin", "lingua franca scala",
"reactor-java lingua", "reactors logical time scala", "lf-lang java", "deterministic reactors jvm",
"reactors lingua franca", "logical time reactor scala", "discrete event reactor scala".
All returned zero repositories, or only Project Reactor (Spring) related projects.

"reactor-scala" returned only Project Reactor wrappers (spring-attic/reactor-scala-extensions,
sinwe/reactor-core-scala, ...) and course projects. "reactor-kotlin" returned only
reactor/reactor-kotlin-extensions (Project Reactor) and similar.

## Code search for LF programs with a JVM target

- `gh search code "target Java" --extension lf` -> 3 hits, all in AntoineSebert/reactor-java
  (src/test/resources/import.lf, outputTest.lf, hello-world.lf).
- `gh search code "target Scala" --extension lf` -> 0 hits.
- `gh search code "target Kotlin" --extension lf` -> 0 hits.

## AntoineSebert/reactor-java

- Description: "Runtime for reactors to test behavior of real-time systems". Language Java. 0 stars.
- Created 2021-04-25, last push 2021-06-03. README is only a todo list ("debugging / logging",
  "export to Java code").
- Classes: reactor/{Action, Connection, Deadline, Declaration, Instantiation, Parameter, Reaction,
  Reactor, State, Statement, Time, Timer, Trigger, TriggerObserver}, reactor/port/{Input, Output, Port},
  scheduler/Scheduler, target/Target, program/Program, _import/Import. Maven build.

## lf-lang organization (repos matching reactor|java|kotlin|jvm|scala)

reactor-rs (Rust), reactor-uc (C, embedded), reactor-c, reactor-cpp, reactor-ts (TypeScript),
reactor-model (Lean formalization), reactor-lean, reactor-model-web, package repos.
No JVM runtime.

## Lingua Franca compiler targets (lf-lang/lingua-franca, branch master)

`core/src/main/java/org/lflang/target/Target.java` enum: C, CCpp, Cpp, TS, Python, Rust, uC.
Code generators: core/src/main/java/org/lflang/generator/{c,python,rust,ts,docker} and
core/src/main/kotlin/org/lflang/generator/{cpp/CppGenerator.kt, rust/RustGenerator.kt, ts/TSGenerator.kt}.
The compiler itself is Java + Kotlin (runs on the JVM). Repo language: Java, 403 stars.

## Issue searches

`gh search issues --repo lf-lang/lingua-franca "Java target"`, "Kotlin target", "Scala";
`gh search issues --owner lf-lang "JVM"`: no issue proposes a JVM (Java/Kotlin/Scala) target.
One hit: lf-lang/interpret#24 "Port to Chisel5" (Chisel is a Scala hardware DSL; unrelated to an LF target).
