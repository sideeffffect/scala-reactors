Feature: LF parser
  A parser reads Lingua Franca source text. It gives an AST or the first parse error with its
  line and column. Each family has its own parser; both accept the same language and give the
  same AST, positions included.
  Spec: specs/020-lf-parser.allium. Document: docs/features/020-lf-parser.md.

  # ------------------------------------------------------------ accept

  @obligation:rule-failure.ParseRejects.1
  Scenario: rule ParseRejects — a text in the grammar gives no parse error
    Given the LF text "target C\nreactor R {}"
    When the LF text is parsed
    Then the parser gives no parse error

  @obligation:rule-success.ParseAccepts @obligation:rule-entity-creation.ParseAccepts.1 @obligation:rule-success.TargetIsParsed
  Scenario: rule ParseAccepts, TargetIsParsed — the target configuration keeps keys in order and types each value
    Given the LF text:
      """
      target C {
        timeout: 1 sec,
        fast: true,
        workers: -1,
        files: ["a.c", "b.c"],
        cmake-include: "x.cmake",
        docker: { builder-base: "ubuntu", rti-image: rti },
        logging: debug,
        include: ../include/x.h,
        "quoted": 1.5,
        keepalive: forever,
      }
      reactor R {}
      """
    When the LF text is parsed
    Then the parser gives no parse error
    And the AST matches the parser check "target with nested config"

  @obligation:rule-success.TargetIsParsed
  Scenario: rule TargetIsParsed — a target without configuration may end with a semicolon
    Given the LF text:
      """
      target Python;
      main reactor {}
      """
    When the LF text is parsed
    Then the AST matches the parser check "target without config"

  @obligation:rule-success.TargetIsParsed
  Scenario: rule TargetIsParsed — a file without a target declaration has no target
    Given the LF text "reactor R {}"
    When the LF text is parsed
    Then the AST matches the parser check "no target"

  @obligation:rule-success.ImportsAreParsed
  Scenario: rule ImportsAreParsed — imports from a file with aliases, and from a package path
    Given the LF text:
      """
      target C
      import A, B as C from "lib/X.lf"
      import Foo from <pkg/sub-dir/Foo.lf>;
      reactor R {}
      """
    When the LF text is parsed
    Then the AST matches the parser check "imports"

  @obligation:rule-success.TopLevelAttributesAreParsed
  Scenario: rule TopLevelAttributesAreParsed — attributes before the target and an import (own extension); a reactor after the imports keeps its own
    Given the LF text:
      """
      @allow("target-property-ignored")
      target Scala { build-type: Debug }
      @allow("unused-import", "unused-imported-class") import A from "lib/A.lf"
      import B from "lib/B.lf"
      @label("r") reactor R {}
      """
    When the LF text is parsed
    Then the AST matches the parser check "top-level attributes"

  @obligation:rule-success.TopLevelAttributesAreParsed
  Scenario: rule TopLevelAttributesAreParsed — attributes on the first reactor of a file without target or import stay the reactor's
    Given the LF text:
      """
      @label("m") main reactor {}
      """
    When the LF text is parsed
    Then the AST matches the parser check "attributes of a first reactor"

  @obligation:rule-success.PreamblesAreParsed
  Scenario: rule PreamblesAreParsed — top-level preambles with and without visibility
    Given the LF text:
      """
      target C
      private preamble {=
        #include <stdio.h>
      =}
      preamble {= int x; =}
      reactor R {}
      """
    When the LF text is parsed
    Then the AST matches the parser check "preambles"

  # ------------------------------------------------------------ reactors

  @obligation:rule-success.ReactorsAreParsed
  Scenario Outline: rule ReactorsAreParsed — reactor headers: <what>
    Given the LF text "<text>"
    When the LF text is parsed
    Then the AST matches the parser check "<check>"

    Examples:
      | what                                         | text                                                              | check               |
      | a main reactor without name, with parameters | target C\nmain reactor(n: int = 2, t: time = 1 msec) {}           | main without name   |
      | a federated reactor at a host                | target C\nfederated reactor at user@10.0.0.1:1234 {}              | federated at host   |
      | realtime before main                         | realtime main reactor A {}                                        | realtime main       |
      | realtime after main                          | main realtime reactor A {}                                        | realtime main       |
      | type parameters, a code type parameter, extends | reactor D<T, {= typename U =}>(x: T) extends A, B {}           | generic with extends |

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — realtime may come before or after main
    Then the LF texts "realtime main reactor A {}" and "main realtime reactor A {}" give equal ASTs

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — attributes on reactors, members and parameters
    Given the LF text:
      """
      @label("x")
      @layout(direction = "right", 1 sec, sparse)
      reactor R(@foo n: int = 1) {
        @enclave(each = true)
        c = new C()
      }
      """
    When the LF text is parsed
    Then the AST matches the parser check "attributes"

  @obligation:rule-success.ReactorsAreParsed
  Scenario Outline: rule ReactorsAreParsed — members: <what>
    Given the LF reactor body "<body>"
    When the LF text is parsed
    Then the AST matches the parser check "<check>"

    Examples:
      | what                                                                  | body                                                                                     | check              |
      | semicolons are optional                                               | input x: int; output y: int;\nstate s = 0;                                               | three members      |
      | timers without arguments, with an offset, with offset and period      | timer a\ntimer b(0)\ntimer c(1 sec, period)                                              | timers             |
      | a watchdog with effects and a mode transition                         | watchdog w(10 msec) -> out, reset(M) {= x(); =}                                          | watchdog           |
      | an interleaved and aliased reference                                  | interleaved(a.out) as o -> b.in                                                          | interleaved alias  |
      | a mutation is a reaction marked as mutation                           | mutation(a) -> b {= =}                                                                   | mutation           |
      | deadlines with and without a handler                                  | reaction(a) {= x =} deadline(10 msec) {= miss =}\nreaction(b) {= y =} deadline(d)        | deadlines          |
      | the time values never and forever                                     | timer t(never, forever)                                                                  | forever and never  |
      | an int before a member that starts with an identifier is not a time   | state x = 0\ns = new S()\nstate y = 0\ns.out -> b.in                                      | int before identifier |

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — state variables: reset, types, initializers
    Given the LF reactor body:
      """
      reset state a: int[3] = {1, 2, 3}
      state b: char**
      state c: std::vector<int>{1, 2}
      state d: time = 10 msec
      state e: {= foo_t =}(1)
      state f
      """
    When the LF text is parsed
    Then the AST matches the parser check "state variables"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — methods and const methods
    Given the LF reactor body:
      """
      method add(x: int, y): int {= return x + y; =}
      const method get(): int {= return 1; =}
      """
    When the LF text is parsed
    Then the AST matches the parser check "methods"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — inputs and outputs with width specifications
    Given the LF reactor body:
      """
      mutable input[2] a: int
      input[n] b
      input[] c: int
      output[n + 2 + widthof(c.x)] d: int
      output[{= N =}] e
      """
    When the LF text is parsed
    Then the AST matches the parser check "ports with widths"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — actions: origin, min delay, min spacing, policy, type
    Given the LF reactor body:
      """
      logical action a
      physical action b(0, 10 msec, "drop"): int
      action c(forever): {= x =}
      """
    When the LF text is parsed
    Then the AST matches the parser check "actions"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — instantiations: banks, type arguments, assignments, host
    Given the LF reactor body:
      """
      a = new[4] Foo<int, std::string>(x = 1, v{1, 2}, w(3))
      b = new[widthof(a.out)] Bar()
      c = new Baz() at user@host:80;
      """
    When the LF text is parsed
    Then the AST matches the parser check "instantiations"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — connections: lists, iterated, after, physical, serializer
    Given the LF reactor body:
      """
      a.y, b.y -> c.x after 0
      (a.y)+ -> b.x, c.x
      (a.y, b.y) -> c.x
      x ~> y serializer "proto"
      a.y -> b.x after 10 msec
      """
    When the LF text is parsed
    Then the AST matches the parser check "connections"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — reactions: name, built-in triggers, sources, effects, transitions, no body
    Given the LF reactor body:
      """
      reaction r1(startup, shutdown, reset, a.x) s, c.y -> out, reset(M), history(N) {= =}
      reaction() {= =}
      reaction(t) -> o
      """
    When the LF text is parsed
    Then the AST matches the parser check "reactions"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — STP, STAA and tardy handlers
    Given the LF reactor body:
      """
      reaction(a) {= x =} STP(0) {= late =}
      reaction(a) {= x =} STAA(10 msec) {= late =} deadline(1 sec) {= miss =}
      reaction(a) {= x =} tardy {= t =}
      reaction(a) {= x =} tardy
      """
    When the LF text is parsed
    Then the AST matches the parser check "lateness handlers"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — modes: initial, members, instances inside modes
    Given the LF reactor body:
      """
      initial mode A {
        state s = 0
        timer t(0, 1 sec)
        c = new C()
        c.out -> out
        reaction(t) -> reset(B) {= =}
      }
      mode B {
        reaction(reset) {= =}
      }
      """
    When the LF text is parsed
    Then the AST matches the parser check "modes"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — literals: negative ints, floats, booleans, chars, strings, lists
    Given the LF reactor body:
      """
      state a = -3
      state b = .5
      state c = -1.5e3
      state d = 1.25
      state e = False
      state f = 'x'
      state g = "a\"b"
      state h = '\n'
      state i = [1, "two", {= 3 =}, (4, 5), {}]
      """
    When the LF text is parsed
    Then the AST matches the parser check "literals"

  @obligation:rule-success.ReactorsAreParsed
  Scenario: rule ReactorsAreParsed — a triple-quoted string spans lines
    Given the LF reactor body:
      """
      state s = \"\"\"multi
      line\"\"\"
      """
    When the LF text is parsed
    Then the AST matches the parser check "triple-quoted string"

  # ------------------------------------------------------------ code, comments, positions

  @obligation:invariant.CodeIsKeptExactly
  Scenario: invariant CodeIsKeptExactly — =} inside a string, a character or a comment does not end the code
    Given the LF reactor body:
      """
      reaction(a) {= printf("=}"); char c = '='; /* =} */
        // =}
        x = 1;
      =}
      """
    When the LF text is parsed
    Then the AST matches the parser check "code with =} inside"

  @obligation:invariant.CodeIsKeptExactly
  Scenario: invariant CodeIsKeptExactly — the code keeps its exact inner text; the normalized text drops the common indentation
    Given the LF reactor body:
      """
      preamble {=
          int x;
            int y;
      =}
      """
    When the LF text is parsed
    Then the AST matches the parser check "exact code text"

  @obligation:invariant.CodeIsKeptExactly
  Scenario Outline: invariant CodeIsKeptExactly — the normalized code text of "<raw>"
    Then the code text "<raw>" normalizes to "<normalized>"

    Examples:
      | raw                          | normalized    |
      | \s\sa\n    b\n      c\n\s\s | a\nb\n  c     |
      | \n    a\n\n      b  \n       | a\n\n  b      |
      | \s\s\s                       |               |
      | \ta\n\t\tb                   | a\nb          |

  @obligation:rule-success.CommentsAreKept
  Scenario: rule CommentsAreKept — comments before a member lead it; a comment on the same line trails it
    Given the LF reactor body:
      """
      // line
      # hash
      /* block */
      '''py'''
      input x  // after x
      output y
      """
    When the LF text is parsed
    Then the AST matches the parser check "comments before members"

  @obligation:rule-success.CommentsAreKept
  Scenario: rule CommentsAreKept — comments before the closing brace are kept
    Given the LF text:
      """
      reactor R {
       input x
       // last
      }
      """
    When the LF text is parsed
    Then the AST matches the parser check "comments before closing brace"

  @obligation:rule-success.CommentsAreKept
  Scenario: rule CommentsAreKept — comments at the end of the file are kept
    Given the LF text:
      """
      reactor R {}
      // end
      """
    When the LF text is parsed
    Then the AST matches the parser check "trailing file comments"

  @obligation:rule-success.PositionsAreRecorded
  Scenario: rule PositionsAreRecorded — reactors, members and references have line and column
    Given the LF text:
      """
      target C

      reactor R {
        input x
        reaction(x) {= =}
      }
      """
    When the LF text is parsed
    Then the AST matches the parser check "positions"

  @obligation:invariant.EqualityIgnoresPositions
  Scenario: invariant EqualityIgnoresPositions — equal ASTs at different positions and with different code indentation
    Then the LF texts "reactor R { preamble {= int x; =} }" and "\n\nreactor R {\n  preamble {=\n      int x;\n  =}\n}" give equal ASTs
    And the LF texts "reactor R { preamble {= int x; =} }" and "\n\nreactor R {\n  preamble {=\n      int x;\n  =}\n}" give reactors at different positions

  # ------------------------------------------------------------ reject

  @obligation:rule-success.ParseRejects @obligation:rule-entity-creation.ParseRejects.1 @obligation:rule-failure.ParseAccepts.1
  Scenario Outline: rule ParseRejects, ParseAccepts — <what>: the error is at line <line>, column <column>
    Given the LF text "<text>"
    When the LF text is parsed
    Then the parser gives no AST
    And the parse error is at line <line>, column <column>
    And the parse error message mentions "<message>"
    And the parse error points into the text and shows its line with a caret

    Examples:
      | what                        | text                                                       | line | column | message |
      | a missing closing brace     | target C\nreactor R {\n  input x\n                         | 4    | 1      | '}'     |
      | a bad token inside a member | target C\nreactor R {\n  input x: int\n  timer t(0, ?)\n}  | 4    | 14     |         |
      | an instantiation without new | reactor R {\n  a = Foo()\n}                               | 2    | 7      | 'new'   |

  @obligation:rule-success.ParseRejects @obligation:invariant.ParseError.PointsIntoText
  Scenario: rule ParseRejects — an unterminated code block is an error at its end
    Given the LF text "reactor R {\n  reaction(a) {= x;\n}"
    When the LF text is parsed
    Then the parser gives no AST
    And the parse error is at line 3
    And the parse error points into the text and shows its line with a caret

  @obligation:rule-success.ParseRejects @obligation:invariant.ParseError.PointsIntoText
  Scenario Outline: rule ParseRejects — <what> is not LF
    Given the LF text "<text>"
    When the LF text is parsed
    Then the parser gives no AST
    And the parse error points into the text and shows its line with a caret

    Examples:
      | what                                | text                                 |
      | a mode with an input                | reactor R { mode M { input x } }     |
      | the keyword reset as a state name   | reactor R { state reset = 1 }        |
      | the keyword physical as an input name | reactor R { input physical }       |
      | a file with no reactor (upstream reactors+) | target C                       |
      | imports and preambles but no reactor | import A from <a.lf> preamble {= =} |
      | widthof with a space before the parenthesis (upstream terminal widthof() | reactor R { input[widthof (x)] i: int } |

  # ------------------------------------------------------------ limits (a deviation)

  @obligation:rule-success.LimitExceeded @obligation:rule-entity-creation.LimitExceeded.1 @obligation:rule-failure.LimitExceeded.2
  Scenario Outline: rule LimitExceeded — <what> is an error, not an overflow
    Given the LF text "<text>"
    When the LF text is parsed
    Then the parser gives no AST
    And a parser that checks limits reports an error at column <column>; the cats-parse parser throws "NumberFormatException"

    Examples:
      | what                         | text                                           | column |
      | a time beyond 64 bits        | reactor R { timer t(99999999999999999999 ms) } | 21     |
      | a width beyond 32 bits       | reactor R { input[99999999999] x }             | 19     |
      | an array size beyond 32 bits | reactor R { state x: int[99999999999] }        | 26     |

  @obligation:rule-success.LimitExceeded @obligation:rule-failure.LimitExceeded.2 @obligation:rule-failure.ParseAccepts.2
  Scenario Outline: rule LimitExceeded, ParseAccepts — 5000 levels of <form> are an error, not a stack overflow
    Given the LF text "<prefix>" nested 5000 levels deep in "<form>"
    When the LF text is parsed
    Then the parser gives no AST
    And a parser that checks limits reports "nesting levels"; the cats-parse parser throws "StackOverflowError"

    Examples:
      | form           | prefix                 |
      | parentheses    | reactor R { state x =  |
      | type arguments | reactor R { state x:   |
      | target pairs   | target C {             |

  @obligation:rule-failure.LimitExceeded.1 @obligation:config-default.max_nesting_depth @obligation:derived.LfSource.within_limits
  Scenario: rule LimitExceeded — nesting up to the limit of 256 levels parses
    Given the LF text nested as deep as the nesting limit allows
    When the LF text is parsed
    Then the parser gives an AST

  # ------------------------------------------------------------ invariants over many inputs

  @obligation:invariant.NeverCrashes @obligation:invariant.ParseError.PointsIntoText
  Scenario: invariant NeverCrashes — fuzzing: mutated corpus files, token soup and arbitrary strings
    Then for any mutated corpus file, the parse never throws and an error points into the text
    And for any soup of LF tokens, the parse never throws and an error points into the text
    And for any ASCII string, the parse never throws and an error points into the text

  @obligation:invariant.SameResultAsReference
  Scenario: invariant SameResultAsReference — the vendored corpus gives the reference result
    Then every vendored corpus file gives the reference result

  @obligation:invariant.SameResultAsReference
  Scenario: invariant SameResultAsReference — formatted generated ASTs give the reference result
    Then 300 formatted generated ASTs parse and give the reference result

  @obligation:invariant.SameResultAsReference
  Scenario: invariant SameResultAsReference — edited corpus files: same acceptance and AST as the reference
    Then 500 mutated corpus files give the reference result

  # Runs only when the corpus exists; otherwise the runner skips @lf-corpus with a notice.
  @lf-corpus @obligation:invariant.SameResultAsReference
  Scenario: invariant SameResultAsReference — the LF test corpus (LF_CORPUS) gives the result of the other family's parser
    Then every file of LF_CORPUS gives the reference result
