package reactors

/** Command-line flags of generated `main` objects, after LF: `-f`, `-o 2 sec`, `-k`, `-w n`,
  * `--trace`, `--seed n` and `--verify-determinism` (feature 034), and `--<param> value [unit]` for
  * parameters of the main reactor. Each runtime module has an `LfMain` that uses them.
  */
@caps.assumeSafe
object LfOptions:

  def parse(base: RunConfig, args: List[String]): Either[String, RunConfig] = args match
    case Nil                               => Right(base)
    case ("-f" | "--fast") :: rest         => parse(base.copy(fast = true), rest)
    case ("-k" | "--keepalive") :: rest    => parse(base.copy(keepalive = true), rest)
    case ("-w" | "--workers") :: n :: rest =>
      n.toIntOption
        .toRight(s"bad worker count $n")
        .flatMap(w => parse(base.copy(workers = w), rest))
    case ("-o" | "--timeout") :: v :: u :: rest =>
      v.toLongOption.flatMap(Duration.of(_, u)) match
        case Some(d) => parse(base.copy(timeout = Some(d)), rest)
        case None    => Left(s"bad timeout $v $u")
    case "--trace" :: rest     => parse(base.copy(trace = true), rest)
    case "--seed" :: n :: rest =>
      n.toLongOption.toRight(s"bad seed $n").flatMap(s => parse(base.copy(seed = s), rest))
    case "--verify-determinism" :: rest => parse(base.copy(verifyDeterminism = true), rest)
    case other :: _                     => Left(s"unknown option $other")

  /** Parses `args`, exits with code 2 on a bad flag, runs, prints the trace (`--trace`) and the
    * elapsed logical time as LF does.
    */
  def main(base: RunConfig, args: Array[String])(run: RunConfig => RunResult): Unit =
    parse(base, args.toList) match
      case Left(msg) =>
        System.err.println(msg)
        sys.exit(2)
      case Right(cfg) =>
        val r = run(cfg)
        if args.contains("--trace") then r.trace.foreach(println)
        println(
          s"---- Elapsed logical time: ${Duration.nanos(r.finalTag.time).show}, microstep ${r.finalTag.microstep}"
        )

  /** The type of a main-reactor parameter that the command line can set (upstream reactor-c
    * `lf_cli_type_t`; Scala names).
    */
  enum ParamKind:
    case Time, Int, Long, Double, Float, Bool, Str

  object ParamKind:
    /** The kind of a parameter of Scala type `tpe`, if the command line can set it. */
    def of(tpe: String): Option[ParamKind] = tpe match
      case "Duration" => Some(Time)
      case "Int"      => Some(Int)
      case "Long"     => Some(Long)
      case "Double"   => Some(Double)
      case "Float"    => Some(Float)
      case "Boolean"  => Some(Bool)
      case "String"   => Some(Str)
      case _          => None

  /** A main-reactor parameter settable with `--name value` (`--name value unit` for a time).
    * `width`: it sets a multiport or bank width, which the command line may not change (upstream).
    */
  final case class Param(name: String, kind: ParamKind, width: Boolean = false)

  /** Values of main-reactor parameters given on the command line. */
  final class Overrides(val values: Map[String, Any]):
    /** The value of `name` if given, else `default`. */
    def get[T](name: String, default: => T): T =
      values.get(name).fold(default)(_.asInstanceOf[T])

  object Overrides:
    val none: Overrides = Overrides(Map.empty)

  private def value(p: Param, args: List[String]): Either[String, (Any, List[String])] =
    def one(f: String => Option[Any], what: String) = args match
      case v :: rest => f(v).toRight(s"invalid $what value '$v' for --${p.name}").map(_ -> rest)
      case Nil       => Left(s"--${p.name} needs a value")
    p.kind match
      case ParamKind.Time =>
        args match
          case v :: u :: rest =>
            v.toLongOption
              .flatMap(Duration.of(_, u))
              .toRight(s"invalid time value '$v $u' for --${p.name}")
              .map(_ -> rest)
          case _ => Left(s"--${p.name} needs a time value and units (e.g., --${p.name} 500 msec)")
      case ParamKind.Int    => one(_.toIntOption, "int")
      case ParamKind.Long   => one(_.toLongOption, "long")
      case ParamKind.Double => one(_.toDoubleOption, "double")
      case ParamKind.Float  => one(_.toFloatOption, "float")
      case ParamKind.Bool   =>
        one(
          {
            case "true" | "1"  => Some(true)
            case "false" | "0" => Some(false)
            case _             => None
          },
          "bool"
        )
      case ParamKind.Str => one(Some(_), "string")

  /** Takes `--name value [unit]` of `params` out of `args` (upstream reactor-c
    * `process_user_args`); the rest are the usual flags. A width parameter is an error.
    */
  def takeParams(
      params: Vector[Param],
      args: List[String]
  ): Either[String, (Overrides, List[String])] =
    def go(
        as: List[String],
        vs: Map[String, Any],
        rest: List[String]
    ): Either[String, (Overrides, List[String])] =
      as match
        case Nil    => Right(Overrides(vs) -> rest.reverse)
        case a :: t =>
          params.find(p => a == s"--${p.name}") match
            case None               => go(t, vs, a :: rest)
            case Some(p) if p.width =>
              Left(
                "Command-line changes to multiport and bank widths are not supported. " +
                  "Change the width in the source code instead."
              )
            case Some(p) => value(p, t).flatMap((v, t2) => go(t2, vs + (p.name -> v), rest))
    go(args, Map.empty, Nil)

  /** Takes the parameters out of `args` and calls `k` with their values and the other flags; exits
    * with code 2 on a bad parameter value.
    */
  def withParams(params: Vector[Param], args: Array[String])(
      k: (Overrides, Array[String]) => Unit
  ): Unit =
    takeParams(params, args.toList) match
      case Left(msg) =>
        System.err.println(msg)
        sys.exit(2)
      case Right((o, rest)) => k(o, rest.toArray)

  /** Parameter values and run config from `args`, as a generated `main` with parameters reads them.
    */
  def configure(
      params: Vector[Param],
      base: RunConfig,
      args: List[String]
  ): Either[String, (Overrides, RunConfig)] =
    takeParams(params, args).flatMap((o, rest) => parse(base, rest).map(o -> _))

  /** What one process of a federation runs. */
  enum FederationRole:
    /** All federates and the RTI in this process, connected in memory (the default). */
    case All

    /** Only the RTI, over TCP (`--rti`). */
    case Rti

    /** Only one federate, by index or instance name, over TCP (`--federate <i|name>`). */
    case Federate(which: String)

  /** Takes the role flags out of `args`; the rest are the usual flags. */
  def federationRole(args: List[String]): Either[String, (FederationRole, List[String])] =
    def go(
        as: List[String],
        role: Option[FederationRole],
        rest: List[String]
    ): Either[String, (FederationRole, List[String])] =
      as match
        case Nil => Right(role.getOrElse(FederationRole.All) -> rest.reverse)
        case ("--rti" | "--federate") :: _ if role.isDefined =>
          Left("give at most one of --rti and --federate")
        case "--rti" :: t           => go(t, Some(FederationRole.Rti), rest)
        case "--federate" :: w :: t => go(t, Some(FederationRole.Federate(w)), rest)
        case "--federate" :: Nil    => Left("--federate needs an index or a name")
        case a :: t                 => go(t, role, a :: rest)
    go(args, None, Nil)

  /** Index of federate `which` (an index or an instance name) in `asm`. */
  def federateIndex(asm: Assembly, which: String): Either[String, Int] =
    val names = asm.federates.map(_.name)
    which.toIntOption
      .filter(names.indices.contains)
      .orElse(Some(names.indexOf(which)).filter(_ >= 0))
      .toRight(s"no federate $which; federates: ${names.mkString(", ")}")

  /** As [[main]] for a federation: `--rti`, `--federate <i|name>`, or (default) all in this
    * process. `run` gets the role and the config; the RTI has no result to print.
    */
  def mainFederation(base: RunConfig, args: Array[String])(
      run: (FederationRole, RunConfig) => Option[RunResult]
  ): Unit =
    federationRole(args.toList).flatMap((role, rest) => parse(base, rest).map(role -> _)) match
      case Left(msg) =>
        System.err.println(msg)
        sys.exit(2)
      case Right((role, cfg)) =>
        run(role, cfg).foreach { r =>
          if args.contains("--trace") then r.trace.foreach(println)
          println(
            s"---- Elapsed logical time: ${Duration.nanos(r.finalTag.time).show}, microstep ${r.finalTag.microstep}"
          )
        }
