package reactors

/** Command-line flags of generated `main` objects, after LF: `-f`, `-o 2 sec`, `-k`, `-w n`,
  * `--trace`. Each runtime module has an `LfMain` that uses them.
  */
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
    case "--trace" :: rest => parse(base.copy(trace = true), rest)
    case other :: _        => Left(s"unknown option $other")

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
