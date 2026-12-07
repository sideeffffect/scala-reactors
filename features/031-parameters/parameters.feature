Feature: Parameters
  A parameter is a constant of an instance, fixed when the instance is created: the default, or
  the argument of the instantiation, evaluated in the container. Parameters set state initial
  values, widths, times, deadlines and the arguments of contained instances. The main reactor's
  parameters of a simple type can be set on the command line: `--name value`, `--name value unit`.
  Spec: specs/031-parameters.allium. Document: docs/features/031-parameters.md.

  @obligation:rule-success.DefaultApplies @obligation:rule-entity-creation.DefaultApplies.1 @obligation:rule-success.ParameterSetsDerivedValues
  Scenario: rule DefaultApplies — without an argument a state variable starts at the parameter's default
    When the LF program "parameters/ParameterizedState" runs
    Then the example port "main.a.out" carries the values:
      | 42 |

  @obligation:rule-failure.DefaultApplies.1 @obligation:rule-success.ArgumentOverridesDefault @obligation:rule-entity-creation.ArgumentOverridesDefault.1
  Scenario: rule ArgumentOverridesDefault, DefaultApplies — an argument replaces the default
    When the LF program "parameters/ParameterizedState" runs
    Then the example port "main.b.out" carries the values:
      | 7 |

  @obligation:rule-failure.ArgumentOverridesDefault.1
  Scenario: rule ArgumentOverridesDefault — the elaborated instance without an argument has the default, the other the argument
    Given the LF program for the tools:
      """
      target Scala
      reactor Foo(bar: Int = 42) { state baz: Int = bar }
      main reactor { a = new Foo()  b = new Foo(bar = 7) }
      """
    When the elaborator assembles the program
    Then the elaborated reactor "main.a" has the parameter bar = "42"
    And the elaborated reactor "main.b" has the parameter bar = "7"

  @obligation:rule-success.ArgumentOverridesDefault
  Scenario: rule ArgumentOverridesDefault — arguments of a bank's members see the container's parameters and both bank indices
    When the LF program "parameters/ParentParamsAccessToChildInit" runs
    Then the example port "main.p[0].c[0].out" carries the values:
      | 0/0:1 |
    And the example port "main.p[0].c[2].out" carries the values:
      | 0/2:3 |
    And the example port "main.p[1].c[0].out" carries the values:
      | 1/0:4 |
    And the example port "main.p[1].c[2].out" carries the values:
      | 1/2:6 |

  @obligation:rule-success.ArgumentOverridesDefault
  Scenario: rule ArgumentOverridesDefault — a list parameter with an LF list literal as default and as argument
    Then these LF programs run on this family without a fault:
      | parameters/ArrayAsParameter   |
      | conformance/ParameterOverride |

  @obligation:rule-success.ParameterSetsDerivedValues
  Scenario: rule ParameterSetsDerivedValues — parameters set a bank width and, through a child parameter, a multiport width
    When the LF program "parameters/WidthParameter" runs
    Then the example port "main.sink.sum" carries the values:
      | 3 |

  @obligation:rule-success.ParameterSetsDerivedValues
  Scenario: rule ParameterSetsDerivedValues — main parameters set a child timer, an action's delay and spacing, and a deadline
    When the LF program "parameters/CommandLineParam" runs
    Then the example port "main.p.total" carries the values:
      | 6 |
    When the LF program "parameters/CommandLineAction" runs
    Then the first 3 values of the example port "main.s.elapsed_ns" are "1, 11, 21"
    When the LF program "parameters/CommandLineDeadline" runs
    Then the example port "main.p.violated" carries the values:
      | 1 |

  @obligation:rule-success.CommandLineOverride @obligation:rule-entity-creation.CommandLineOverride.1 @obligation:rule-failure.CommandLineValueRejected.1
  Scenario: rule CommandLineOverride, CommandLineValueRejected — `--period 500 msec --expected 11 --value 2.71828` (upstream CCliTest)
    When the LF program "parameters/CommandLineParam" runs with the arguments "--period 500 msec --expected 11 --value 2.71828"
    Then the example port "main.p.total" carries the values:
      | 11 |
    And the first value of the example port "main.s.out" is "2.71828"

  @obligation:rule-success.CommandLineOverride
  Scenario: rule CommandLineOverride — time overrides of an action and of a deadline (upstream CCliTest)
    When the LF program "parameters/CommandLineAction" runs with the arguments "--min_delay 10 us --min_spacing 100 us"
    Then the first 3 values of the example port "main.s.elapsed_ns" are "10000, 110000, 210000"
    When the LF program "parameters/CommandLineDeadline" runs with the arguments "--execution_time 10 msec --deadline_time 5000 msec --expect_violation 0"
    Then the example port "main.p.violated" carries the values:
      | 0 |

  @obligation:rule-success.CommandLineOverride
  Scenario: rule CommandLineOverride — string and bool overrides; bool takes true, false, 1 and 0
    When the LF program "parameters/CommandLineStringBool" runs with the arguments "--value Goodbye! --use_default false"
    Then the example port "main.p.shown" carries the values:
      | Goodbye! |
    When the LF program "parameters/CommandLineStringBool" runs with the arguments "--value Goodbye! --use_default 1"
    Then the example port "main.p.shown" carries the values:
      | Hello, world! |

  @obligation:rule-success.CommandLineOverride
  Scenario: rule CommandLineOverride — the generated main reads its parameters and the runtime flags
    When the generated main of "parameters/CommandLineParam" runs with the arguments "--period 500 msec --expected 11 --value 2.71828 --trace"
    Then the output of the generated main has a line that contains "main.p.total=11"
    And the output of the generated main has a line that contains "Elapsed logical time: 5 s"

  @obligation:rule-failure.CommandLineOverride.1 @obligation:rule-failure.CommandLineWidthRejected.1
  Scenario: rule CommandLineOverride, CommandLineWidthRejected — a parameter of a contained reactor is not a command-line option
    When the LF program "parameters/WidthParameter" runs with the arguments "--n 4"
    Then the arguments are rejected with an error that mentions "unknown option --n"

  @obligation:rule-failure.CommandLineOverride.2
  Scenario: rule CommandLineOverride — a main parameter of a type that the command line does not parse is not an option
    Then the generated program of "parameters/WidthParameter" offers the parameters "width: Int (width), label: Str"
    When the LF program "parameters/WidthParameter" runs with the arguments "--weights 1"
    Then the arguments are rejected with an error that mentions "unknown option --weights"

  @obligation:rule-success.CommandLineWidthRejected @obligation:rule-entity-creation.CommandLineWidthRejected.1 @obligation:rule-failure.CommandLineOverride.3
  Scenario: rule CommandLineWidthRejected, CommandLineOverride — a parameter that sets a width cannot change on the command line
    When the LF program "parameters/WidthParameter" runs with the arguments "--width 4"
    Then the arguments are rejected with an error that mentions "multiport and bank widths are not supported"

  @obligation:rule-success.CommandLineWidthRejected
  Scenario: rule CommandLineWidthRejected — a width parameter is found through parameters passed down unchanged
    Then the generated program of "conformance/MultiportInParameterized" offers the parameters ""
    And the generated program of "parameters/CommandLineParam" offers the parameters "period: Time, expected: Int, value: Double"
    Given the LF program for the tools:
      """
      target Scala
      reactor Leaf(k: Int = 1) { input[k] in: Int }
      reactor Mid(m: Int = 1) { leaf = new Leaf(k = m) }
      main reactor Top(n: Int = 2, d: time = 1 ms) { mid = new Mid(m = n) }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "LfOptions.Param(\"n\", LfOptions.ParamKind.Int, width = true)"
    And the generated Scala contains "LfOptions.Param(\"d\", LfOptions.ParamKind.Time)"

  @obligation:rule-failure.CommandLineWidthRejected.2
  Scenario: rule CommandLineWidthRejected — a parameter that sets no width can change
    When the LF program "parameters/WidthParameter" runs with the arguments "--label total"
    Then the example port "main.sink.sum" carries the values:
      | 3 |

  @obligation:rule-success.CommandLineValueRejected @obligation:rule-entity-creation.CommandLineValueRejected.1
  Scenario Outline: rule CommandLineValueRejected — a value that does not parse is an error (<args>)
    When the LF program "parameters/<program>" runs with the arguments "<args>"
    Then the arguments are rejected with an error that mentions "<error>"

    Examples:
      | program               | args                  | error                                      |
      | CommandLineParam      | --expected eleven     | invalid int value 'eleven' for --expected  |
      | CommandLineParam      | --value pi            | invalid double value 'pi' for --value      |
      | CommandLineParam      | --period 500          | --period needs a time value and units      |
      | CommandLineParam      | --period 500 lightyrs | invalid time value '500 lightyrs'          |
      | CommandLineStringBool | --use_default yes     | invalid bool value 'yes' for --use_default |
      | CommandLineParam      | --expected            | --expected needs a value                   |

  @obligation:rule-success.ParameterNeedsDefault @obligation:rule-entity-creation.ParameterNeedsDefault.1
  Scenario: rule ParameterNeedsDefault — a parameter without a default is an error, also when every instantiation gives an argument
    Given the LF program for the tools:
      """
      target Scala
      reactor A(p: Int, q: Int = 2) { }
      main reactor { a = new A(p = 1, q = 3) }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Parameter must have a default value: p"

  @obligation:rule-success.ParameterNeedsDefault
  Scenario: rule ParameterNeedsDefault — a main reactor's parameter needs a default
    Given the LF program for the tools:
      """
      target Scala
      main reactor (p: Int) { }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Parameter must have a default value: p"

  @obligation:rule-failure.ParameterNeedsDefault.1
  Scenario: rule ParameterNeedsDefault — a generic parameter takes a code default
    Given the LF program for the tools:
      """
      target Scala
      reactor R<T>(expected: T = {= ??? =}) { }
      main reactor { r1 = new R<Int>(expected = 1)  r2 = new R<String>(expected = "x") }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.DefaultNotFromParameter @obligation:rule-entity-creation.DefaultNotFromParameter.1
  Scenario: rule DefaultNotFromParameter — a default cannot be another parameter
    Given the LF program for the tools:
      """
      target Scala
      reactor A(p: Int = 1, q: Int = p) { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Parameter cannot be initialized using parameter: q"

  @obligation:rule-success.ReservedMainParameterName @obligation:rule-entity-creation.ReservedMainParameterName.1
  Scenario Outline: rule ReservedMainParameterName — a main parameter cannot take the name of a flag (<name>)
    Given the LF program for the tools:
      """
      target Scala
      main reactor (<name>: Int = 1) { }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Parameter '<name>' name conflicts with a built-in command-line option."

    Examples:
      | name      |
      | fast      |
      | timeout   |
      | keepalive |
      | workers   |
      | id        |
      | rti       |
      | help      |
      | trace     |
      | federate  |

  @obligation:rule-failure.ReservedMainParameterName.1
  Scenario: rule ReservedMainParameterName — a parameter of a contained reactor may take such a name
    Given the LF program for the tools:
      """
      target Scala
      reactor A(timeout: time = 1 ms, fast: Boolean = false) { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.ReservedMainParameterName.2 @obligation:rule-failure.ParameterNeedsDefault.1 @obligation:rule-failure.DefaultNotFromParameter.1
  Scenario: rule ParameterNeedsDefault, ReservedMainParameterName, DefaultNotFromParameter — parameters with literal defaults and free names are valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A(p: Int = 1, q: time = 2 ms) { }
      main reactor (period: time = 1 sec, count: Int = 3) { a = new A(p = count, q = period) }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:invariant.SettableParametersOffered
  Scenario: invariant SettableParametersOffered — every generated program offers its settable main parameters
    Then the generated program of every LF example with a main reactor offers exactly its main parameters of a settable type with a default

  @obligation:invariant.CommandLineEqualsDefault
  Scenario: invariant CommandLineEqualsDefault — overrides on the command line give the run of the program with those defaults
    Then the run of "parameters/CommandLineParam" with the arguments "--period 500 msec --expected 11 --value 2.71828" has the trace of "parameters/CommandLineParamTuned"
