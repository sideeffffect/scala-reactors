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

  @obligation:rule-success.EffectsWithinDeclaredEffects
  Scenario: rule EffectsWithinDeclaredEffects — the effects joined with ++ commit together at the tag
    Given a reactor whose body writes 1 and 2 to its two effects in one result
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 1 to port "main.a" at the tags (0 ms, 0)
    And the run writes 2 to port "main.b" at the tags (0 ms, 0)

  @obligation:rule-failure.EffectsWithinDeclaredEffects.1
  Scenario: rule EffectsWithinDeclaredEffects — a result whose ++ joins an undeclared effect does not compile
    Given a capture-checked reaction whose body "joins an undeclared effect with ++"
    Then the program does not compile, with an error that contains "X.this.out2"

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

  @obligation:rule-success.UndeclaredWriteFailsAtRunTime
  Scenario: rule UndeclaredWriteFailsAtRunTime — a declared write through an untracked path takes effect
    Given a parent that writes 5 to the input of its child through the child's reactor view, declaring the input as an effect
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 5 to port "main.c.out" at the tags (0 ms, 0)

  @obligation:rule-failure.UndeclaredWriteFailsAtRunTime.1
  Scenario: rule UndeclaredWriteFailsAtRunTime — an undeclared write through an untracked path compiles, and the run fails
    # The program is in the test sources (capture-checked, safe mode): the write compiles (register S5-3).
    Given a parent that writes 5 to the input of its child through the child's reactor view, without declaring it
    When the program runs in fast mode with timeout 0 ms
    Then the run fails with an error that mentions "writes main.c.in, which is not among its effects"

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
