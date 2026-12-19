Feature: Effect capabilities
  A reaction body may use deterministic random numbers (Rng) and external I/O (Io) only if its
  builder declares them with uses[Rng] or uses[Io]. Direct I/O is a compile error. Random numbers
  come from the program seed, the tag and the reaction name. A debug run option re-executes each
  pure reaction (no Io, no physical time) and fails the run if the second run differs.
  Spec: specs/035-effect-capabilities.allium. Document: docs/features/035-effect-capabilities.md.

  # Compile time

  @obligation:rule-success.UndeclaredCapabilityRejected @obligation:rule-entity-creation.UndeclaredCapabilityRejected.1
  Scenario: rule UndeclaredCapabilityRejected — I/O without uses[Io] does not compile
    Given the safe source:
      """
      class Hello extends Reactor:
        val t = timer()
        reaction(t)(Io.println("hello"))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "I/O needs `uses[Io]` on the reaction builder"

  @obligation:rule-success.UndeclaredCapabilityRejected
  Scenario: rule UndeclaredCapabilityRejected — random numbers without uses[Rng] do not compile
    Given the safe source:
      """
      class Dice extends Reactor:
        val t = timer()
        val out = output[Int]
        reaction(t).effects(out)(out.set(Rng.nextInt(6)))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "random numbers need `uses[Rng]` on the reaction builder"

  @obligation:rule-failure.UndeclaredCapabilityRejected.1
  Scenario: rule UndeclaredCapabilityRejected — declared capabilities compile in safe mode, in reactions and mutations
    Given the safe source:
      """
      class Dice extends Reactor:
        val t = timer()
        val out = output[Int]
        reaction(t).uses[Rng].effects(out)(out.set(Rng.between(1, 7)))
        reaction(t).effects(out).uses[Io].uses[Rng] {
          val n = Rng.nextInt(6)
          Io.println(s"rolled $n")
          if Io.fileExists("log.txt") then Io.appendFile("log.txt", s"$n\n")
        }
        mutation(t).uses[Io](Io.println("mutation"))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.DirectIoRejected @obligation:rule-entity-creation.DirectIoRejected.1
  Scenario: rule DirectIoRejected — println in a body does not compile, also with uses[Io] and without safe mode
    Given the capture-checked source:
      """
      class Hello extends Reactor:
        val t = timer()
        reaction(t).uses[Io](println("hello"))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "external I/O in a reaction body: scala.Predef.println does I/O"

  @obligation:rule-success.DirectIoRejected
  Scenario: rule DirectIoRejected — files, the network and Console in a body do not compile
    Given the capture-checked source:
      """
      class Reader extends Reactor:
        val t = timer()
        val out = output[String]
        reaction(t).effects(out)(out.set(java.nio.file.Files.readString(java.nio.file.Path.of("a.txt"))))
        reaction(t).effects(out)(out.set(java.net.URI("http://example.com").toString))
        reaction(t)(Console.out.flush())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "java.nio.file.Files.readString does I/O"
    And compilation fails with an error that mentions "java.nio.file.Path.of does I/O"
    And compilation fails with an error that mentions "java.net.URI.<init> does I/O"
    And compilation fails with an error that mentions "scala.Console.out does I/O"

  @obligation:rule-failure.DirectIoRejected.1
  Scenario: rule DirectIoRejected — I/O through Io compiles in safe mode
    Given the exception-checked safe source:
      """
      class NoFile(path: String) extends Exception(path)

      class Reader extends Reactor:
        val t = timer()
        val out = output[String]
        reaction(t).uses[Io].throws[NoFile].effects(out) {
          if !Io.fileExists("a.txt") then throw NoFile("a.txt")
          out.set(Io.readFile("a.txt"))
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.DirectIoRejected.1
  Scenario: rule DirectIoRejected — exceptions of the I/O packages and character sets are not I/O
    Given the capture-checked source:
      """
      class Encoder extends Reactor:
        val in = input[String]
        val out = output[Int]
        reaction(in).effects(out) {
          if in.get.isEmpty then throw java.io.UncheckedIOException("empty", java.io.IOException("empty"))
          out.set(in.get.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
        }
      """
    When the source is compiled
    Then it compiles without errors

  # Run time: random numbers

  @obligation:rule-success.RandomNumbersFromSeed @obligation:rule-entity-creation.RandomNumbersFromSeed.1
  Scenario: rule RandomNumbersFromSeed — the same seed gives the same numbers
    Given a reactor that draws a random number at each of the tags 0, 1 and 2 ms
    When the program runs in fast mode with timeout 2 ms and seed 7
    And the program runs in fast mode with timeout 2 ms and seed 7
    Then both runs draw the same numbers

  @obligation:rule-success.RandomNumbersFromSeed
  Scenario: rule RandomNumbersFromSeed — another seed gives other numbers
    Given a reactor that draws a random number at each of the tags 0, 1 and 2 ms
    When the program runs in fast mode with timeout 2 ms and seed 7
    And the program runs in fast mode with timeout 2 ms and seed 8
    Then the two runs draw different numbers

  @obligation:rule-success.RandomNumbersFromSeed
  Scenario: rule RandomNumbersFromSeed — the numbers are the same on every family
    Given a reactor that draws a random number at each of the tags 0, 1 and 2 ms
    When the program runs in fast mode with timeout 2 ms and seed 7
    Then the run draws the numbers "855420 956009 258298"

  @obligation:rule-success.RandomNumbersFromSeed
  Scenario: rule RandomNumbersFromSeed — the LF target property seed sets the seed of the generated program
    Given the LF program for the tools:
      """
      target Scala { seed: 42 }
      reactor Dice {
        output out: Int
        timer t
        reaction(t) -> out {= out.set(Rng.nextInt(6)) =}
      }
      main reactor { d = new Dice() }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "seed = 42L"

  @obligation:rule-failure.RandomNumbersFromSeed.1 @obligation:rule-success.UndeclaredCapabilityFailsAtRunTime @obligation:rule-entity-creation.UndeclaredCapabilityFailsAtRunTime.1
  Scenario: rule UndeclaredCapabilityFailsAtRunTime, RandomNumbersFromSeed — a reaction without uses[Rng] gets no random numbers
    Given a reaction that reaches Rng through a cast, without uses[Rng]
    When the program runs in fast mode with timeout 1 ms and seed 7
    Then the run fails with an error that mentions "uses Rng, which it does not declare (uses[Rng])"

  @obligation:rule-success.UndeclaredCapabilityFailsAtRunTime
  Scenario: rule UndeclaredCapabilityFailsAtRunTime — a reaction without uses[Io] does no I/O
    Given a reaction that reaches Io through a cast, without uses[Io]
    When the program runs in fast mode with timeout 1 ms and seed 7
    Then the run fails with an error that mentions "does I/O, which it does not declare (uses[Io])"
    And the program printed nothing

  @obligation:rule-failure.UndeclaredCapabilityFailsAtRunTime.1
  Scenario: rule UndeclaredCapabilityFailsAtRunTime — declared capabilities work at run time
    Given a reaction that declares uses[Io], counts its runs and prints "hello"
    When the program runs in fast mode with timeout 1 ms and seed 7
    Then the run succeeds
    And the program printed "hello\n"

  # Run time: replay

  @obligation:rule-success.ReplayAcceptsDeterministicReaction @obligation:rule-entity-creation.ReplayAcceptsDeterministicReaction.1 @obligation:invariant.RngKeepsReactionPure
  Scenario: rule ReplayAcceptsDeterministicReaction — a reaction with random numbers runs twice and passes
    Given a reaction that declares uses[Rng], counts its runs and writes a random number
    When the program runs in fast mode with timeout 1 ms, verifying determinism
    Then the run succeeds
    And the reaction is pure
    And the reaction ran 2 times

  @obligation:rule-failure.ReplayAcceptsDeterministicReaction.1 @obligation:rule-failure.ReplayDetectsNondeterminism.1
  Scenario: rule ReplayDetectsNondeterminism, ReplayAcceptsDeterministicReaction — without verification a nondeterministic reaction is not detected
    Given a reaction declared pure that writes a number from hidden mutable state
    When the program runs in fast mode with timeout 1 ms, without verifying determinism
    Then the run succeeds

  @obligation:rule-failure.ReplayAcceptsDeterministicReaction.2 @obligation:rule-success.IoReactionNotReplayed
  Scenario: rule IoReactionNotReplayed, ReplayAcceptsDeterministicReaction — a reaction that declares uses[Io] runs once with verification
    Given a reaction that declares uses[Io], counts its runs and prints "hello"
    When the program runs in fast mode with timeout 1 ms, verifying determinism
    Then the run succeeds
    And the reaction is not pure
    And the reaction ran 1 time
    And the program printed "hello\n"

  @obligation:rule-failure.ReplayAcceptsDeterministicReaction.3 @obligation:rule-success.ReplayDetectsNondeterminism @obligation:rule-entity-creation.ReplayDetectsNondeterminism.1
  Scenario: rule ReplayDetectsNondeterminism, ReplayAcceptsDeterministicReaction — a pure reaction that reads hidden state fails the run
    Given a reaction declared pure that writes a number from hidden mutable state
    When the program runs in fast mode with timeout 1 ms, verifying determinism
    Then the run fails with an error that mentions "is not deterministic at (0, 0): a second run on the same inputs differs: writes"

  @obligation:rule-failure.ReplayDetectsNondeterminism.2
  Scenario: rule ReplayDetectsNondeterminism — hidden state in a reaction that declares uses[Io] is not replayed
    Given a reaction that declares uses[Io] and writes a number from hidden mutable state
    When the program runs in fast mode with timeout 1 ms, verifying determinism
    Then the run succeeds

  @obligation:rule-failure.ReplayDetectsNondeterminism.3
  Scenario: rule ReplayDetectsNondeterminism — a deterministic pure reaction passes
    Given a pure reaction that counts its runs
    When the program runs in fast mode with timeout 1 ms, verifying determinism
    Then the run succeeds
    And the reaction ran 2 times

  @obligation:rule-failure.IoReactionNotReplayed.1
  Scenario: rule IoReactionNotReplayed — without verification an I/O reaction runs once
    Given a reaction that declares uses[Io], counts its runs and prints "hello"
    When the program runs in fast mode with timeout 1 ms, without verifying determinism
    Then the reaction ran 1 time
    And the program printed "hello\n"

  @obligation:rule-failure.IoReactionNotReplayed.2
  Scenario: rule IoReactionNotReplayed — a pure reaction is replayed with verification
    Given a pure reaction that counts its runs
    When the program runs in fast mode with timeout 1 ms, verifying determinism
    Then the reaction is pure
    And the reaction ran 2 times

  # LF

  @obligation:rule-success.GeneratorDeclaresNamedCapabilities @obligation:rule-entity-creation.GeneratorDeclaresNamedCapabilities.1
  Scenario: rule GeneratorDeclaresNamedCapabilities — an LF body that names Io and Rng declares both
    Given the LF program for the tools:
      """
      target Scala
      reactor Dice {
        output out: Int
        timer t
        reaction(t) -> out {=
          val n = Rng.nextInt(6)
          Io.println(s"rolled $n")
          out.set(n)
        =}
      }
      main reactor { d = new Dice() }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "reaction(t).effects(out).uses[Io].uses[Rng] {"

  @obligation:rule-success.GeneratorDeclaresNamedCapabilities
  Scenario Outline: rule GeneratorDeclaresNamedCapabilities — the generator finds names, not other identifiers
    Then the capabilities that the generator finds in "<code>" are "<found>"

    Examples:
      | code                         | found  |
      | Io.println(1)                | Io     |
      | val x = Rng .nextInt(3)      | Rng    |
      | MyIo.println(1); a.Rng.x     |        |
      | Rng.nextInt(2); Io.print(1)  | Io Rng |

  @obligation:rule-failure.GeneratorDeclaresNamedCapabilities.1
  Scenario: rule GeneratorDeclaresNamedCapabilities — an LF body without Io or Rng declares neither
    Given the LF program for the tools:
      """
      target Scala
      reactor Count {
        output out: Int
        timer t
        state n: Int = 0
        reaction(t) -> out {=
          n.set(n.get + 1)
          out.set(n.get)
        =}
      }
      main reactor { c = new Count() }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "reaction(t).effects(out).writes(n) {"
    And the generated Scala does not contain "uses["

  @obligation:rule-success.CapabilityCastRejected @obligation:rule-entity-creation.CapabilityCastRejected.1
  Scenario: rule CapabilityCastRejected — in safe mode, a cast to an undeclared capability does not compile
    Given the safe source:
      """
      class Smuggler extends Reactor:
        val out: Output[Int]^ = output[Int]
        reaction(startup).effects(out) { out.set(Rng.nextInt(10)(using summon[Uses[Any]].asInstanceOf[Uses[Rng]])) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Cannot use asInstanceOf in safe mode"

  @obligation:rule-failure.CapabilityCastRejected.1
  Scenario: rule CapabilityCastRejected — without safe mode, the cast compiles (the engine checks it at run time)
    Given the capture-checked source:
      """
      class Smuggler extends Reactor:
        val out: Output[Int]^ = output[Int]
        reaction(startup).effects(out) { out.set(Rng.nextInt(10)(using summon[Uses[Any]].asInstanceOf[Uses[Rng]])) }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.CapabilityCastRejected.2
  Scenario: rule CapabilityCastRejected — in safe mode, a declared capability needs no cast
    Given the safe source:
      """
      class Dice extends Reactor:
        val out: Output[Int]^ = output[Int]
        reaction(startup).uses[Rng].effects(out)(out.set(Rng.nextInt(10)))
      """
    When the source is compiled
    Then it compiles without errors
