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
