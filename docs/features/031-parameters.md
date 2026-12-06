# Parameters

A parameter is a constant of a reactor instance, fixed when the instance is created. Its value is
the default of the declaration, or the argument of the instantiation. Parameters set state initial
values, port and bank widths, timer and action times, deadlines and the arguments of contained
instances. The main reactor's parameters of a simple type can also be set on the command line of
the generated program.

| Artefact | Path |
|---|---|
| Spec | [`specs/031-parameters.allium`](../../specs/031-parameters.allium) |
| Scenarios | [`features/031-parameters/`](../../features/031-parameters/) |
| Code | `modules/lf/src/reactors/tools/ScalaGenerator.scala` (`mainObject`, `widthParams`), `modules/core/src/reactors/LfOptions.scala` (`ParamKind`, `Param`, `Overrides`, `takeParams`, `configure`, `withParams`), `LfMain.run` / `runFederation` with parameters in both runtimes, `Validator.scala` (`checkReactor`, `reservedParams`), `Elaborator.scala` (`build`); programs `modules/examples-common/lf/parameters/` |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Lingua Franca](../../wiki/reactors/lingua-franca.md) |

## Where a value comes from

```mermaid
flowchart LR
  d["default<br/>(declaration)"] --> v{"value of the parameter"}
  a["argument<br/>(instantiation, evaluated in the container)"] --> v
  c["--name value [unit]<br/>(main reactor only)"] --> v
  v --> s["state initial values"]
  v --> w["port and bank widths"]
  v --> t["timer, action times, deadlines"]
  v --> k["arguments of contained instances"]
```

- **DefaultApplies** and **ArgumentOverridesDefault**: `ParameterizedState.lf` gives `a` the
  default 42 and `b` the argument 7.
- Arguments are evaluated in the container. A plain `bank_index` in an argument is the
  container's index. In target code of a bank's argument, `bank_index` is the member's index and
  `this.bank_index` the container's (C writes `self->bank_index`). `ParentParamsAccessToChildInit.lf`
  gives the members of `p[1]` the ids 4, 5, 6.
- **ParameterSetsDerivedValues**: widths (`WidthParameter.lf`, also through a child parameter),
  timers (`CommandLineParam.lf`), action delay and spacing (`CommandLineAction.lf`), deadlines
  (`CommandLineDeadline.lf`), lists (`ArrayAsParameter.lf`, with LF list literals `{1, 2, 3, 4}`).

## The command line

The generated `<Main>Main` object of a main reactor with settable parameters has `params`, a
`program(o: LfOptions.Overrides)` and a `main` that reads `--name value` before the runtime flags.

```scala
object CommandLineParamMain:
  val config: RunConfig = RunConfig(fast = true, timeout = Some(5.sec))
  val params: Vector[LfOptions.Param] = Vector(
    LfOptions.Param("period", LfOptions.ParamKind.Time),
    LfOptions.Param("expected", LfOptions.ParamKind.Int),
    LfOptions.Param("value", LfOptions.ParamKind.Double)
  )
  def program(): CommandLineParam = program(LfOptions.Overrides.none)
  def program(o: LfOptions.Overrides): CommandLineParam =
    CommandLineParam(period = o.get[Duration]("period", 1.sec), expected = o.get[Int]("expected", 6), value = o.get[Double]("value", 3.14159))
  def main(args: Array[String]): Unit =
    reactors.typelevel.LfMain.run(params, o => program(o), config, args)
```

```mermaid
sequenceDiagram
  participant U as user
  participant M as generated main
  participant O as LfOptions
  participant R as runtime
  U->>M: --period 500 msec --expected 11 -f --trace
  M->>O: takeParams(params, args)
  O-->>M: Overrides(period, expected), rest: -f --trace
  M->>O: parse(config, rest)
  M->>R: run(program(overrides), config)
```

| Type (Scala) | Kind | Command line |
|---|---|---|
| `time` | Time | `--p 500 msec` |
| `Int`, `Long` | Int, Long | `--p 11` |
| `Double`, `Float` | Double, Float | `--p 2.71828` |
| `Boolean` | Bool | `--p true` / `false` / `1` / `0` |
| `String` | Str | `--p Goodbye!` |

- **CommandLineOverride**: the overrides of upstream `CCliTest` (CommandLineParam,
  CommandLineAction, CommandLineDeadline, string and bool).
- **CommandLineWidthRejected**: a main parameter that sets a width, directly or through
  parameters passed down unchanged (upstream `findWidthParams`), is marked `width = true`; setting
  it is an error and the program exits with code 2.
- **CommandLineValueRejected**: a value that does not parse is an error (exit code 2).
- A parameter of another type (a list, a code type) or of a contained reactor is not an option:
  `unknown option --x`.

## Validation

- **ParameterNeedsDefault**: a parameter without a default needs an argument in every
  instantiation (`parameter p must have a default value or an argument in a`); a main reactor's
  parameter needs a default (`parameter p must have a default value`).
- **DefaultNotFromParameter**: `parameter q cannot be initialized using parameter p`.
- **ReservedMainParameterName**: a main parameter named `fast`, `timeout`, `keepalive`, `workers`,
  `id`, `rti`, `help`, `trace` or `federate`: `conflicts with a built-in command-line option`.

## Invariants

- **SettableParametersOffered**: for every LF example with a main reactor, `params` holds exactly
  the main parameters of a settable type with a default.
- **CommandLineEqualsDefault**: `CommandLineParam` with the CCliTest flags has the trace of
  `CommandLineParamTuned.lf`, whose defaults are those values.

## Deviations from upstream

- **Defaults.** Upstream requires a default for every parameter ("Parameter must have a default
  value.", with a TODO to drop the rule: lingua-franca#623). This project requires one only where
  no argument can supply it: Scala checks the arguments at compile time, and a generic parameter
  (`expected: T`) has no literal default (`conformance/GenericMultipleInstantiations.lf`).

- **Kinds.** Upstream C settable types are time, int, double, float, bool, string; this project
  adds `Long` (the Scala target has it as a separate type).
- **Int parsing.** reactor-c reads ints with `atoi` (`--n eleven` gives 0); this project rejects a
  value that does not parse, as reactor-c does for double, float and bool.
- **Reserved names.** Upstream C reserves fast, timeout, keepalive, workers, id, rti, help; this
  project adds `trace` and `federate`, flags of its generated `main`.
- **Width parameters.** The Scala runtime builds the program at start, so a width could change on
  the command line; upstream forbids it (C sizes arrays at compile time). This project follows
  upstream, so a program behaves the same on every target.
