package reactors

import cats.effect.unsafe.implicits.global

/** Entry point used by generated `main` objects. Flags follow LF: `-f`, `-o 2 sec`, `-k`, `-w n`.
  */
object LfMain:

  def config(base: RunConfig, args: List[String]): Either[String, RunConfig] = args match
    case Nil                               => Right(base)
    case ("-f" | "--fast") :: rest         => config(base.copy(fast = true), rest)
    case ("-k" | "--keepalive") :: rest    => config(base.copy(keepalive = true), rest)
    case ("-w" | "--workers") :: n :: rest =>
      n.toIntOption
        .toRight(s"bad worker count $n")
        .flatMap(w => config(base.copy(workers = w), rest))
    case ("-o" | "--timeout") :: v :: u :: rest =>
      v.toLongOption.flatMap(Duration.of(_, u)) match
        case Some(d) => config(base.copy(timeout = Some(d)), rest)
        case None    => Left(s"bad timeout $v $u")
    case "--trace" :: rest => config(base.copy(trace = true), rest)
    case other :: _        => Left(s"unknown option $other")

  def run(main: Reactor, base: RunConfig, args: Array[String]): Unit =
    config(base, args.toList) match
      case Left(msg) =>
        System.err.println(msg)
        sys.exit(2)
      case Right(cfg) =>
        val r = Runtime.run(main, cfg).unsafeRunSync()
        if args.contains("--trace") then r.trace.foreach(println)
        println(
          s"---- Elapsed logical time: ${Duration.nanos(r.finalTag.time).show}, microstep ${r.finalTag.microstep}"
        )
