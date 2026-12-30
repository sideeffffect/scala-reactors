# The `lfs` Command-Line Tool

`lfs` is the command-line tool for Lingua Franca (LF) files in this project. It parses, formats
and validates LF. It prints the levels of the reactions and draws diagrams. It generates Scala
from LF (`gen-scala`) and LF from Scala (`gen-lf`). Each library family has its own tool:
`lfs-typelevel` (cats-parse parser, cats-effect runtime) and `lfs-zio` (hand-written parser,
zio-blocks runtime). The commands are the same; only the parser and the runtime of the generated
`main` differ.

| Artefact | Path |
|---|---|
| Spec | [`features/026-lfs-cli/026-lfs-cli.allium`](026-lfs-cli.allium) |
| Scenarios | [`features/026-lfs-cli/lfs-cli.feature`](lfs-cli.feature) |
| Code | `modules/lfs-common/src/reactors/cli/Lfs.scala` (`Lfs`, `Outcome`, `Commands`), `modules/lfs-typelevel/src/reactors/cli/typelevel/Main.scala` and `modules/lfs-zio/src/reactors/cli/zio/Main.scala` (`Main.lfs`) |
| Steps | `modules/features/test/src/reactors/features/steps/CliSteps.scala` (`CliSteps`) |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Lingua Franca](../../wiki/reactors/lingua-franca.md) |

## Commands

```text
lfs-typelevel parse <file.lf>
lfs-typelevel fmt [--check] [--write] <file.lf>...
lfs-typelevel check <file.lf>
lfs-typelevel levels <file.lf> [--class C]
lfs-typelevel diagram <file.lf> [--mermaid] [--precedence] [--class C]
lfs-typelevel gen-scala <file.lf> [--package p] [--out dir]
lfs-typelevel gen-scala --tree <dir> --out <dir> [--package p]
lfs-typelevel gen-lf <class> [--out file.lf]
lfs-typelevel --help
```

| Command | Success (code 0) | Bad input (code 1) |
|---|---|---|
| `parse` | prints `ok` | the parse error, with line and column |
| `fmt` | prints the formatted text of each file | a file does not parse |
| `fmt --check` | prints nothing | `not formatted: <path>` for each file that is not formatted |
| `fmt --write` | rewrites each file that is not formatted | a file does not parse (it is not changed) |
| `check` | prints `ok` | one diagnostic per problem: `error: <file>:<line>:<col>: <message>`, or `warning[<id>]: ...` for a warning that no `@allow` allows ([Warnings](../033-warnings/033-warnings.md)) |
| `levels` | `L<level> <reaction>` per reaction | the program does not assemble (for example a causality loop) |
| `diagram` | Graphviz `digraph`, or Mermaid `flowchart` with `--mermaid` | the program does not assemble |
| `gen-scala` | the Scala sources (printed, or written to `--out`) | parse error, or a target other than Scala |
| `gen-scala --tree` | one source per `.lf` file, same tree | one file fails: nothing is written |
| `gen-lf` | the LF text of a Scala program | the class is not on the classpath or is not a program |

A file or directory that does not exist gives code 1 and a `file not found` (or
`directory not found`) diagnostic. A wrong command line gives code 2.

## Exit codes

```mermaid
flowchart TD
  A[lfs args] --> B{command known<br/>and arguments well formed?}
  B -- "--help, -h, help" --> H[code 0<br/>usage on stdout]
  B -- no --> U[code 2<br/>usage on stderr, nothing on stdout]
  B -- yes --> C{input exists?}
  C -- no --> N[code 1<br/>file not found]
  C -- yes --> D{input good for the command?<br/>parses / formatted / valid / assembles / target Scala / class is a program}
  D -- yes --> S[code 0<br/>result on stdout]
  D -- no --> E[code 1<br/>diagnostics on stderr]
```

Rules **HelpShown** and **UsageError**; invariants **ExitCodes** (the code is always 0, 1 or 2)
and **UsageOnlyOnUsageError** (code 2 prints the usage on standard error and nothing on standard
output). A scenario checks both invariants on 200 random command lines from a vocabulary of
commands, flags, good and bad files and class names.

## Formatting

```mermaid
stateDiagram-v2
  [*] --> Parsed: fmt / --check / --write
  [*] --> Rejected: a file does not parse
  Rejected --> [*]: code 1, parse error, file unchanged
  Parsed --> Printed: fmt
  Parsed --> Checked: --check
  Parsed --> Written: --write
  Printed --> [*]: code 0, formatted text
  Checked --> [*]: all formatted, code 0, no output
  Checked --> [*]: some not formatted, code 1, "not formatted: f"
  Written --> [*]: code 0, now --check passes
```

```sh
$ lfs-zio fmt --check Ugly.lf
not formatted: Ugly.lf      # exit 1
$ lfs-zio fmt --write Ugly.lf
$ lfs-zio fmt --check Ugly.lf   # exit 0
```

Rules **FmtPrints**, **FmtCheckPasses**, **FmtCheckFails**, **FmtWrites**,
**FmtRejectsParseErrors**.

## Validation, levels and diagrams

`check` runs the validator ([LF validator](../022-lf-validator/022-lf-validator.md)). `levels` and `diagram`
elaborate and assemble the program with the runtime's `Assembly`, so they use the same levels and
causality-loop check as a run ([Precedence and levels](../004-precedence-and-levels/004-precedence-and-levels.md)).

```lf
main reactor M {
  a = new A()
  a.o -> a.i   // A has reaction(i) -> o: a causality loop
}
```

```text
$ lfs-typelevel levels Loop.lf
error: Loop.lf:12:3: causality loop: main.a.reaction_1 -> main.a.reaction_1   # exit 1
```

Rules **CheckAccepts**, **CheckRejects**, **LevelsListed**, **DiagramDrawn**,
**AssemblyFails**.

## Generating Scala

`gen-scala f.lf` generates one Scala source for the file and one for each imported file
([LF → Scala generator](../023-lf-scala-generator/023-lf-scala-generator.md)). The package is `--package p`, by default
`generated`. With `--out dir` the files are written as `dir/<Name>.scala` and their paths are
printed; without it the sources are printed. A file with a main or federated reactor also gets
`dir/<Name>.main.scala` with the main object: the classes are capture-checked and in safe mode,
and a program entry point stays outside safe mode ([023](../023-lf-scala-generator/023-lf-scala-generator.md)). The generated `main` calls the `LfMain` of the
tool's family: `reactors.typelevel.LfMain.run(...)` or `reactors.zio.LfMain.run(...)`
(invariant **GeneratedMainUsesOwnRuntime**).

`gen-scala --tree src --out gen --package p` generates every `.lf` file under `src`. Each file
gets its own package: `src/lib/Src.lf` → `p.lib.src` in `gen/lib/Src.scala`. Imports refer to the
package of the imported file, so two files can declare classes with the same name. The build
uses this to generate the examples and conformance programs at build time:

```mermaid
sequenceDiagram
  participant Mill as Mill (examples-typelevel)
  participant Lfs as lfs-typelevel
  participant Gen as out/.../generatedSources.dest
  participant Scalac as scalac
  Mill->>Lfs: gen-scala --tree modules/examples-common/lf --package examples --out dest
  Lfs->>Lfs: load + generate every .lf (one package per file)
  alt a file fails
    Lfs-->>Mill: code 1, diagnostics, nothing written
  else all generate
    Lfs->>Gen: Pipeline.scala, conformance/lib/Count.scala, ...
    Lfs-->>Mill: code 0, written paths
    Mill->>Scalac: compile with the runtime of the family
  end
```

`gen-scala` does **not** fail on the validator's errors. A file with an unknown trigger generates
Scala that does not compile. Run `check` first (a scenario documents this). It does fail (exit
code 1, no output) on a warning, its own or the validator's, that no `@allow` allows
([Warnings](../033-warnings/033-warnings.md)); an info alone does not fail it.

Rules **ScalaGenerated**, **OtherTargetRejected**, **TreeGenerated**.

## Exporting LF

`gen-lf <class>` loads a program from the classpath and exports it to LF
([Scala → LF exporter](../024-lf-exporter/024-lf-exporter.md)). The class is a generated `...Main` object (an object
with `program()` and `config`; its target properties are exported too), or a `Reactor` class with
a no-argument constructor.

```sh
$ lfs-typelevel gen-lf examples.helloworld.HelloWorldMain
target Scala {
  timeout: 3 s,
  fast: true
}

main reactor HelloWorld { ... }
```

Rules **LfExported**, **ExportFails**.

## Bugs found and fixed while specifying

- `parse` and `fmt` threw `NoSuchFileException` on a missing file, and `gen-scala --tree` on a
  missing directory. Now: code 1 and a `file not found` / `directory not found` diagnostic, like
  the commands that load a program (rule **InputNotFound**).
- `fmt --check` printed an empty line on standard error, also on success. Now it prints nothing
  when all files are formatted (rule **FmtCheckPasses**).
- `gen-lf` of a `Reactor` class with a companion object (every generated class has one) took the
  companion for a `...Main` object and failed. Now only an object with `program()` is a `Main`.
- `gen-lf` of a class that is not a `Reactor` threw `ClassCastException`. Now: code 1 and an
  error that names the class (rule **ExportFails**).

## Deviations from upstream

No upstream: `lfs` is a tool of this project. The upstream LF tools are `lfc` (compiler), `lff`
(formatter) and `lfd` (diagrams). `lfs` differs from them on purpose:

- One tool with subcommands, per library family. Upstream has one tool per task.
- `target Scala` only for generation. Upstream has no Scala target; `lfc` rejects these files.
- `levels`, `check` without code generation, and `gen-lf` (Scala → LF) have no upstream
  counterpart.
- There is no `--parser` or `--runtime` flag: modules are separated by library family (owner
  decision, 2026-12-03; see [LF Tools](../../wiki/project/lf-tools.md)).
