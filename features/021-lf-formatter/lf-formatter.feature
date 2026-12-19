Feature: LF formatter
  The formatter writes an AST as Lingua Franca text in one canonical layout. The text parses back
  to the same AST, and formatting it again changes nothing.
  Spec: specs/021-lf-formatter.allium. Document: docs/features/021-lf-formatter.md.

  # ------------------------------------------------------------ layout

  @obligation:rule-success.FormatWritesCanonicalLayout @obligation:rule-entity-creation.FormatWritesCanonicalLayout.1 @obligation:config-default.indent
  Scenario: rule FormatWritesCanonicalLayout — the canonical layout of a small program
    Given the LF text:
      """
      // Program.
      target C { timeout: 1 sec, files: ["a.c"], docker: { tag: x } }
      import Foo as F from "Foo.lf"
      preamble {=
          #include <stdio.h>
      =}
      @label("Source")
      reactor Source<T>(period: time = 1 sec) extends Base {
      input in: T // the input
          output[2] out: int;
        timer t(0, period)
      reaction(t) -> out {=
              lf_set(out, 1);
              if (x) {
                  y();
              }
          =} deadline(10 msec) {= miss(); =}
      }
      main reactor { s = new[2] Source<int>(period = 2 sec) }
      """
    When the LF text is formatted
    Then the formatted text is:
      """
      // Program.
      target C {
        timeout: 1 sec,
        files: ["a.c"],
        docker: {
          tag: x
        }
      }

      import Foo as F from "Foo.lf"

      preamble {=
        #include <stdio.h>
      =}

      @label("Source")
      reactor Source<T>(period: time = 1 sec) extends Base {
        input in: T  // the input
        output[2] out: int
        timer t(0, period)

        reaction(t) -> out {=
          lf_set(out, 1);
          if (x) {
              y();
          }
        =} deadline(10 msec) {= miss(); =}
      }

      main reactor {
        s = new[2] Source<int>(period = 2 sec)
      }
      """
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-success.FormatWritesCanonicalLayout
  Scenario: rule FormatWritesCanonicalLayout — modes indent their members; code keeps its nested indentation
    Given the LF reactor body:
      """
      initial mode A {
      reaction(t) -> reset(B) {=
        a();
          b();
      =}
      }
      mode B {}
      """
    When the LF text is formatted
    Then the formatted text contains:
      """
        initial mode A {
          reaction(t) -> reset(B) {=
            a();
              b();
          =}
        }
      """
    And the formatted text contains "  mode B {}"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-success.FormatWritesCanonicalLayout
  Scenario: rule FormatWritesCanonicalLayout — Python code keeps its relative indentation
    Given the LF text:
      """
      target Python
      reactor R {
        reaction(x) {=
              if a:
                  b()
              c()
        =}
      }
      """
    When the LF text is formatted
    Then the formatted text contains:
      """
        reaction(x) {=
          if a:
              b()
          c()
        =}
      """
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-success.FormatWritesCanonicalLayout
  Scenario: rule FormatWritesCanonicalLayout — a long header without parameters gets no empty parameter list
    Given the LF text "reactor Rxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx {}\nreactor G<{=\n  a\n  b\n=}> {}"
    When the LF text is formatted
    Then the formatted text contains "reactor Rxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx {}"
    And the formatted text does not contain "(\n"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-success.FormatWritesCanonicalLayout
  Scenario: rule FormatWritesCanonicalLayout — an attribute without arguments before an iterated connection gets ()
    Given the LF reactor body:
      """
      @icon() (a.x, b.y)+ -> c.z
      @label("l") (a.x)+ -> c.z
      """
    When the LF text is formatted
    Then the formatted text contains "  @icon()\n  (a.x, b.y)+ -> c.z"
    And the formatted text contains "  @label(\"l\")\n  (a.x)+ -> c.z"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  # ------------------------------------------------------------ code

  @obligation:rule-success.CodeStaysInline @obligation:rule-failure.CodeGoesOnItsOwnLines.1
  Scenario: rule CodeStaysInline, CodeGoesOnItsOwnLines — single-line code stays inline
    Given the LF reactor body:
      """
      reaction(a) {= x(); =}
      """
    When the LF text is formatted
    Then the formatted text contains "reaction(a) {= x(); =}"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-success.CodeGoesOnItsOwnLines @obligation:rule-failure.CodeStaysInline.1
  Scenario: rule CodeGoesOnItsOwnLines, CodeStaysInline — multi-line code goes on its own lines
    Given the LF reactor body:
      """
      reaction(b) {=
       x();
      =}
      """
    When the LF text is formatted
    Then the formatted text contains "reaction(b) {=\n    x();\n  =}"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-failure.CodeStaysInline.2 @obligation:config-default.max_inline_code @obligation:rule-success.CodeGoesOnItsOwnLines
  Scenario Outline: rule CodeStaysInline — single-line code of <length> characters: <layout>
    Given the LF reactor body "reaction(a) {= <code> =}"
    When the LF text is formatted
    Then the formatted text contains "<expected>"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

    Examples:
      | length | layout                 | code                                                                              | expected                                                                                           |
      | 80 | inline | xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx; | {= xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx; =} |
      | 81 | on its own lines | xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx; | {=\n    xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx;\n  =} |

  @obligation:rule-failure.CodeStaysInline.3 @obligation:rule-success.CodeGoesOnItsOwnLines
  Scenario: rule CodeStaysInline — single-line code with a line comment is not written inline
    Given the formatter AST "a reactor whose preamble code has a line comment"
    When the AST is formatted
    Then the formatted text contains "preamble {=\n    int x; // note\n  =}"
    And the formatted text parses back to the same AST

  # ------------------------------------------------------------ semicolons

  @obligation:rule-success.SemicolonOnlyWhereNeeded
  Scenario: rule SemicolonOnlyWhereNeeded — a semicolon where the next member would continue the current one
    Given the formatter AST "members that need semicolons"
    When the AST is formatted
    Then the formatted text contains "reaction(a);"
    And the formatted text contains "state s;"
    And the formatted text contains "state z = 0;"
    And the formatted text parses back to the same AST

  @obligation:rule-success.SemicolonOnlyWhereNeeded
  Scenario: rule SemicolonOnlyWhereNeeded — no semicolon where none is needed
    Given the LF reactor body:
      """
      state count: int = 0
      s = new S()
      s.out -> t.in after 0
      t = new T()
      """
    When the LF text is formatted
    Then the formatted text does not contain ";"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  # ------------------------------------------------------------ wrapping

  @obligation:rule-success.LongListsWrap @obligation:config-default.max_line_width
  Scenario: rule LongListsWrap — long parameter and argument lists put one item per line
    Given the LF text with a reactor of 12 parameters and an instance that sets all of them
    When the LF text is formatted
    Then the formatted text contains "reactor R(\n    parameter1: int = 1,\n"
    And the formatted text contains "  r = new R(\n    parameter1 = 1,\n"
    And no formatted line is longer than 100 columns
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:rule-success.LongListsWrap @obligation:config-default.max_line_width
  Scenario: rule LongListsWrap — a long list value is packed into lines
    Given the LF text with a state list of 60 numbers
    When the LF text is formatted
    Then the formatted text contains "state xs: int[] = {\n    1000, 2000,"
    And no formatted line is longer than 100 columns
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  # ------------------------------------------------------------ comments

  @obligation:rule-success.CommentsAreWrittenBack
  Scenario: rule CommentsAreWrittenBack — leading, trailing, closing-brace and end-of-file comments
    Given the LF text:
      """
      // file comment
      target C  // trailing target comment
      /* reactor doc */
      reactor R {
        # hash
        input x  /* same line */
        '''py
        doc'''
        output y
        // before brace
      }
      // end of file
      """
    When the LF text is formatted
    Then the formatted text contains "// file comment\ntarget C  // trailing target comment"
    And the formatted text contains "/* reactor doc */\nreactor R {"
    And the formatted text contains "  # hash\n  input x  /* same line */"
    And the formatted text contains "  '''py\n  doc'''\n  output y\n  // before brace\n}"
    And the formatted text contains "// end of file"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  # ------------------------------------------------------------ round trip

  @obligation:rule-success.AttributesOnOwnLines
  Scenario: rule AttributesOnOwnLines — attributes of the target, an import, a reactor and a member go on their own lines
    Given the LF text:
      """
      @allow("target-property-ignored") target Scala { build-type: Debug }
      @allow("unused-import") @x import A from "A.lf"
      @label("m") main reactor { @allow("width-mismatch") a.o -> b.i }
      """
    When the LF text is formatted
    Then the formatted text is:
      """
      @allow("target-property-ignored")
      target Scala {
        build-type: Debug
      }

      @allow("unused-import")
      @x
      import A from "A.lf"

      @label("m")
      main reactor {
        @allow("width-mismatch")
        a.o -> b.i
      }
      """
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:invariant.RoundTrip
  Scenario Outline: invariant RoundTrip — <what>
    Given the LF reactor body "<body>"
    When the LF text is formatted
    Then the formatted text contains "<expected>"
    And the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

    Examples:
      | what                                   | body                                                                                                                                   | expected                                            |
      | an iterated connection with after      | (a.y)+ -> b.x, c.x after 0\nx ~> y serializer \"proto\"\ninterleaved(a.o) as p -> q\n(a, b) -> c                                        | (a.y)+ -> b.x, c.x after 0                          |
      | a physical connection with a serializer | (a.y)+ -> b.x, c.x after 0\nx ~> y serializer \"proto\"\ninterleaved(a.o) as p -> q\n(a, b) -> c                                       | x ~> y serializer \"proto\"                         |
      | an interleaved, aliased reference      | (a.y)+ -> b.x, c.x after 0\nx ~> y serializer \"proto\"\ninterleaved(a.o) as p -> q\n(a, b) -> c                                        | interleaved(a.o) as p -> q                          |
      | a parenthesized list loses its parentheses | (a.y)+ -> b.x, c.x after 0\nx ~> y serializer \"proto\"\ninterleaved(a.o) as p -> q\n(a, b) -> c                                    | a, b -> c                                           |
      | STP with a handler                     | reaction(a) {= x =} STP(0) {= l =}\nreaction(a) {= x =} STAA(1 sec) {= l =} deadline(d)\nreaction(a) {= x =} tardy\nmutation r(a) {= x =} tardy {= t =} | reaction(a) {= x =} STP(0) {= l =}                  |
      | STAA with a deadline                   | reaction(a) {= x =} STP(0) {= l =}\nreaction(a) {= x =} STAA(1 sec) {= l =} deadline(d)\nreaction(a) {= x =} tardy\nmutation r(a) {= x =} tardy {= t =} | reaction(a) {= x =} STAA(1 sec) {= l =} deadline(d) |
      | a mutation with a tardy handler        | reaction(a) {= x =} STP(0) {= l =}\nreaction(a) {= x =} STAA(1 sec) {= l =} deadline(d)\nreaction(a) {= x =} tardy\nmutation r(a) {= x =} tardy {= t =} | mutation r(a) {= x =} tardy {= t =}                 |

  @obligation:invariant.RoundTrip @obligation:invariant.Idempotent
  Scenario: invariant RoundTrip — every member kind
    Given the LF reactor body:
      """
      preamble {= a =}
      private preamble {= b =}
      @a reset state s: int[] = {1, 2}
      state p: std::vector<std::vector<int>>(3)
      const method m(x: int): int {= return x; =}
      mutable input[2 + n] i: int*
      output[] o
      timer t
      physical action pa(0, 1 sec, "replace"): {= foo_t =}
      watchdog w(1 sec) -> history(M) {= =}
      c = new[widthof(i)] C<{= int =}>(x = {= 1 =}, y{1}, z(2)) at 10.0.0.1;
      reaction r(startup, shutdown) -> c.x {= =}
      initial mode M {
        reset state q = 1
        reaction(reset) {= =}
      }
      """
    When the LF text is formatted
    Then the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:invariant.RoundTrip @obligation:invariant.Idempotent
  Scenario: invariant RoundTrip — federated hosts, attributes and generics
    Given the LF text:
      """
      target C
      @label("A") @icon("x.png")
      federated realtime reactor Top<T, U>(@p n: int = -1, f: float = .5) at user@[::1]:8080 extends B, C {
        @enclave(each = true, 1 msec)
        a = new A() at user@host:1234;
      }
      """
    When the LF text is formatted
    Then the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:invariant.Idempotent
  Scenario: invariant Idempotent — formatting already formatted text changes nothing
    Given the LF text "reactor R { input x reaction(x) {= a(); =} }"
    When the LF text is formatted
    Then the formatted text parses back to the same AST
    And formatting the formatted text again changes nothing

  @obligation:invariant.RoundTrip @obligation:invariant.Idempotent
  Scenario: invariant RoundTrip — for any generated AST, the formatted text parses back to it, and formatting is idempotent
    Then for any generated AST, the formatted text parses back to the same AST
    And for any generated AST, formatting the formatted text again changes nothing
    And for any generated member, a reactor with only that member round-trips

  @obligation:invariant.RoundTrip @obligation:invariant.Idempotent
  Scenario: invariant RoundTrip — every vendored corpus file parses, round-trips and formats idempotently
    Then every vendored corpus file parses, round-trips and formats idempotently

  @obligation:invariant.RoundTrip
  Scenario: invariant RoundTrip — the LF test corpus (LF_CORPUS, optional) parses, round-trips and formats idempotently
    Then every file of LF_CORPUS parses, round-trips and formats idempotently, when the directory exists
