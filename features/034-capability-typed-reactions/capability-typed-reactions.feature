Feature: Capability-typed reactions
  Ports, actions, timers, watchdogs and mode transitions are capabilities. The builder makes the
  declared elements the capture set of a reaction body, so the compiler rejects a body that uses
  anything else. Reactor code is in safe mode. Where the compiler does not track a path, the
  engine checks the write at run time.
  Spec: specs/034-capability-typed-reactions.allium. Document: docs/features/034-capability-typed-reactions.md.

  @obligation:rule-success.BodyCapturesOnlyDeclaredElements
  Scenario: rule BodyCapturesOnlyDeclaredElements — a body that refers only to its declared elements, also through a companion helper, compiles and runs
    Given a reactor whose body writes 7 to its effect through a companion helper
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 7 to port "main.out" at the tags (0 ms, 0)

  @obligation:rule-success.BodyCapturesOnlyDeclaredElements
  Scenario: rule BodyCapturesOnlyDeclaredElements — a body may use the declared port of every member of a bank
    Given a parent that writes 5 to the input of member 1 of its bank and declares the inputs of the bank
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 5 to port "main.b[1].out" at the tags (0 ms, 0)

  @obligation:rule-failure.BodyCapturesOnlyDeclaredElements.1
  Scenario Outline: rule BodyCapturesOnlyDeclaredElements — a body that captures a var or the reactor does not compile
    Given a capture-checked reaction whose body "<captures>"
    Then the program does not compile, with an error that contains "<error>"

    Examples:
      | captures                      | error                  |
      | captures a local var          | ->{n}                  |
      | calls a method of its reactor | ->{X.this.out, X.this} |

  @obligation:rule-failure.BodyCapturesOnlyDeclaredElements.2
  Scenario: rule BodyCapturesOnlyDeclaredElements — an undeclared port given to a companion helper does not compile
    Given a capture-checked reaction whose body "gives an undeclared port to a companion helper"
    Then the program does not compile, with an error that contains "Effects^{X.this.out}"

  @obligation:rule-failure.BodyCapturesOnlyDeclaredElements.2
  Scenario: rule BodyCapturesOnlyDeclaredElements — a mutation that deletes a child without `.deletes` does not compile
    Given a capture-checked reaction whose body "deletes a child that it does not declare"
    Then the program does not compile, with an error that contains "X.this.c"

  @obligation:rule-success.EffectsWithinDeclaredEffects
  Scenario: rule EffectsWithinDeclaredEffects — the effects joined with ++ commit together at the tag
    Given a reactor whose body writes 1 and 2 to its two effects in one result
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 1 to port "main.a" at the tags (0 ms, 0)
    And the run writes 2 to port "main.b" at the tags (0 ms, 0)

  @obligation:rule-failure.EffectsWithinDeclaredEffects.1
  Scenario Outline: rule EffectsWithinDeclaredEffects — a result with an undeclared effect does not compile
    Given a capture-checked reaction whose body "<returns>"
    Then the program does not compile, with an error that contains "<error>"

    Examples:
      | returns                                              | error                                |
      | joins an undeclared effect with ++                   | X.this.out2                          |
      | writes a port of its child that it does not declare  | Effects^{X.this.c}                   |
      | writes a port of its bank that it does not declare   | Effects^{X.this.b}                   |
      | returns an undeclared effect in a mutation           | Mutation[Unit]^{X.this.out}          |
      | builds effects from the items of an undeclared one   | does not take parameters             |

  @obligation:rule-success.ViewStaysInBody
  Scenario: rule ViewStaysInBody — a body reads values from its view and returns them
    Given a reactor whose body writes the microstep of its view to its effect
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 0 to port "main.out" at the tags (0 ms, 0)

  @obligation:rule-failure.ViewStaysInBody.1
  Scenario: rule ViewStaysInBody — a body that sends its view to a port does not compile
    Given a capture-checked reaction whose body "sends its view to a port"
    Then the program does not compile, with an error that contains "capability `v` cannot flow into"

  @obligation:rule-success.ClosedViewFailsAtRunTime
  Scenario: rule ClosedViewFailsAtRunTime — a lazy list over the view that the body computes itself is a value
    Given a reactor that sends a lazy list over its view, computed in the body
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 5 to port "main.head.out" at the tags (0 ms, 0)

  @obligation:rule-failure.ClosedViewFailsAtRunTime.1
  Scenario: rule ClosedViewFailsAtRunTime — a lazy list that reads the view after the body fails the run
    # It compiles: safe mode accepts `LazyList`, which hides what it captures (scala/scala3#27947),
    # and the class of the port type hides the `LazyList` (see MessagesAreImmutable).
    Given a reactor that sends a lazy list over its view, computed by the receiver
    When the program runs in fast mode with timeout 0 ms
    Then the run fails with an error that mentions "main.src.reaction_1 reads its view after its body"

  @obligation:rule-success.MessagesAreImmutable
  Scenario: rule MessagesAreImmutable — a port of an immutable type compiles
    Given a reactor with a port that carries "an immutable, recursive case class"
    Then the program compiles

  @obligation:rule-failure.MessagesAreImmutable.1
  Scenario Outline: rule MessagesAreImmutable — a port of a mutable or lazy type does not compile
    Given a reactor with a port that carries "<type>"
    Then the program does not compile, with an error that contains "<error>"

    Examples:
      | type                                | error                             |
      | a mutable buffer                    | cannot carry ArrayBuffer[Int]     |
      | a lazy list                         | cannot carry LazyList[Int]        |
      | an iterator in an option            | cannot carry Iterator[Int]        |
      | a case class with a mutable field   | cannot carry ArrayBuffer[String]  |
      | an enum with a lazy case            | cannot carry LazyList[Int]        |

  @obligation:rule-success.StateIsPure
  Scenario: rule StateIsPure — a state with a pure function and a pure view of a reactor compiles
    Given a capture-checked reactor whose state "has a pure function and a pure reactor"
    Then the program compiles

  @obligation:rule-failure.StateIsPure.1
  Scenario Outline: rule StateIsPure — a state field that can hold a capability does not compile
    Given a capture-checked reactor whose state "<holds>"
    Then the program does not compile, with an error that contains "can hold a capability"

    Examples:
      | holds                         |
      | has an optional view          |
      | has a function that can capture |
      | has a tracked reactor         |

  @obligation:rule-failure.StateIsPure.2
  Scenario: rule StateIsPure — a state field of a mutable type does not compile
    Given a capture-checked reactor whose state "has a mutable buffer"
    Then the program does not compile, with an error that contains "cannot hold ArrayBuffer[Int]"

  @obligation:rule-success.BodyReadsNoClockOrRandomness
  Scenario: rule BodyReadsNoClockOrRandomness — a random source with a seed compiles
    Given a capture-checked reaction whose body "makes a random source with a seed"
    Then the program compiles

  @obligation:rule-failure.BodyReadsNoClockOrRandomness.1
  Scenario Outline: rule BodyReadsNoClockOrRandomness — a clock or an unseeded random source does not compile
    # Safe mode accepts these calls (scala/scala3#27877).
    Given a capture-checked reaction whose body "<calls>"
    Then the program does not compile, with an error that contains "a reaction body may not call"

    Examples:
      | calls                               |
      | reads the clock                     |
      | makes a system clock                |
      | takes a random number               |
      | makes a random source without a seed |
      | calls math.random                   |

  @obligation:rule-success.ReactorCodeIsSafe
  Scenario: rule ReactorCodeIsSafe — outside safe mode (a driver file) println compiles
    Given a capture-checked reaction whose body "calls println in a file without safe mode"
    Then the program compiles

  @obligation:rule-failure.ReactorCodeIsSafe.1
  Scenario Outline: rule ReactorCodeIsSafe — an unsafe operation in safe mode does not compile
    Given a capture-checked reaction whose body "<calls>"
    Then the program does not compile, with an error that contains "<error>"

    Examples:
      | calls                           | error                               |
      | calls println in safe mode      | method println                      |
      | calls asInstanceOf in safe mode | Cannot use asInstanceOf in safe mode |

  @obligation:rule-success.SafeCodeRunsPrograms
  Scenario: rule SafeCodeRunsPrograms — a program and its main compile in safe mode
    Given a program in safe mode that its own main runs
    Then the program compiles

  @obligation:rule-failure.SafeCodeRunsPrograms.1
  Scenario: rule SafeCodeRunsPrograms — a reaction body that runs a program does not compile
    Given a program in safe mode whose reaction body runs a program
    Then the program does not compile, with an error that contains "a reaction body may not use a runtime"

  @obligation:rule-success.UndeclaredWriteFailsAtRunTime
  Scenario: rule UndeclaredWriteFailsAtRunTime — a declared write through an untracked path takes effect
    Given a parent that writes 5 to the input of its child through a view from Elements, declaring the input as an effect
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 5 to port "main.c.out" at the tags (0 ms, 0)

  @obligation:rule-failure.UndeclaredWriteFailsAtRunTime.1
  Scenario: rule UndeclaredWriteFailsAtRunTime — an undeclared write through an untracked path compiles, and the run fails
    # The program is in the test sources (capture-checked, safe mode): the write compiles.
    Given a parent that writes 5 to the input of its child through a view from Elements, without declaring it
    When the program runs in fast mode with timeout 0 ms
    Then the run fails with an error that mentions "writes main.c.in, which is not among its effects"

  @obligation:rule-failure.UndeclaredWriteFailsAtRunTime.1
  Scenario: rule UndeclaredWriteFailsAtRunTime — a write to another port of a declared bank compiles, and the run fails
    Given a parent that writes 5 to the outputs of its bank members and declares only their inputs
    When the program runs in fast mode with timeout 0 ms
    Then the run fails with an error that mentions "writes main.b[1].out, which is not among its effects"

  @obligation:rule-success.ReactorAtOnePlace
  Scenario: rule ReactorAtOnePlace — two children that are two reactor objects elaborate
    Given a reactor whose two children are two reactor objects
    When the program runs in fast mode with timeout 0 ms
    Then the program elaborates and runs

  @obligation:rule-failure.ReactorAtOnePlace.1
  Scenario: rule ReactorAtOnePlace — one reactor object as two children is an elaboration error
    # `consume` cannot reject it at compile time: a Reactor is a SharedCapability (register S3-2).
    Given a reactor whose two children are one reactor object
    When the program runs in fast mode with timeout 0 ms
    Then the run fails with an error that mentions "is used at more than one place"
