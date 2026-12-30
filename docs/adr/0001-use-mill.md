# 0001. Use Mill as the build tool

- Status: accepted
- Decided: 2026-12-02, project owner (recorded 2026-12-30)

## Decision

The build tool is Mill (`build.mill`). We do not go back to sbt or Scala CLI.

## Context

The project started on sbt and moved to Scala CLI, because the owner chose a smaller tool.
Scala CLI builds one module and has no custom tasks. The implementation needed five modules.
It also needed custom tasks, for example code generation and benchmarks.

## Alternatives

- **sbt.** The first build used it. The owner chose a smaller tool.
- **Scala CLI.** One module only, no custom tasks. It was replaced on the day the second module
  came.

## Consequences

- The code can be split into many modules. [ADR 0002](0002-one-engine-two-library-families.md)
  depends on this.
- Generated Scala is a build task (`generatedSources`), so it is not committed.
- Publishing needs own code (`publish.mill`), for example for the version from git.

## Links

- Wiki: [Build Tool Decision](../../wiki/project/build-tool-decision.md),
  [Project Setup](../../wiki/scala/project-setup.md),
  [Publishing](../../wiki/project/publishing.md)
