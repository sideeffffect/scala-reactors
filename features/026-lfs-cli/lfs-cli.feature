Feature: The lfs command-line tool
  `lfs` parses, formats, validates, prints levels and diagrams, and generates Scala from LF and LF
  from Scala. Each library family has its own tool (`lfs-typelevel`, `lfs-zio`) with its own
  parser and runtime. Exit codes: 0 success, 1 bad input, 2 bad command line.
  Spec: specs/026-lfs-cli.allium. Document: docs/features/026-lfs-cli.md.

  Background:
    Given the lfs input file "Top.lf":
      """
      target Scala

      reactor Src {
        output out: Int

        reaction(startup) -> out {= (s, _) => (s, out := 1) =}
      }

      main reactor Top {
        s = new Src()
      }
      """

  @obligation:rule-success.HelpShown @obligation:config-default.help_flags
  Scenario: rule HelpShown — --help, -h and help print the usage of the family's tool
    When lfs runs "--help"
    Then lfs exits with code 0
    And the lfs output is the usage of the family's tool
    When lfs runs "-h"
    Then lfs exits with code 0
    And the lfs output is the usage of the family's tool
    When lfs runs "help"
    Then lfs exits with code 0
    And the lfs output is the usage of the family's tool

  @obligation:rule-success.UsageError @obligation:rule-failure.HelpShown.1 @obligation:config-default.commands
  Scenario: rule UsageError, HelpShown — no command, an unknown command or a wrong file count gives code 2
    When lfs runs ""
    Then lfs exits with code 2
    And the lfs error output is the usage
    When lfs runs "bogus Top.lf"
    Then lfs exits with code 2
    And the lfs output is empty
    And the lfs error output is the usage
    When lfs runs "parse"
    Then lfs exits with code 2
    And the lfs error output is the usage
    When lfs runs "parse Top.lf Top.lf"
    Then lfs exits with code 2
    When lfs runs "gen-lf"
    Then lfs exits with code 2

  @obligation:rule-success.ParseAccepts @obligation:rule-failure.ParseRejects.1
  Scenario: rule ParseAccepts, ParseRejects — a file that parses prints ok
    When lfs runs "parse Top.lf"
    Then lfs exits with code 0
    And the lfs output is the line "ok"
    And the lfs error output is empty

  @obligation:rule-failure.UsageError.1 @obligation:rule-failure.InputNotFound.1
  Scenario: rule UsageError, InputNotFound — a known command with one existing file is no usage error and finds its input
    When lfs runs "parse Top.lf"
    Then lfs exits with code 0
    And the lfs error output is empty

  @obligation:rule-success.ParseRejects @obligation:rule-failure.ParseAccepts.1
  Scenario: rule ParseRejects, ParseAccepts — a parse error gives code 1 and the error with its position
    Given the lfs input file "Bad.lf":
      """
      target Scala
      main reactor {
      """
    When lfs runs "parse Bad.lf"
    Then lfs exits with code 1
    And the lfs output is empty
    And the lfs error output contains "Bad.lf:3:"

  @obligation:rule-success.InputNotFound
  Scenario: rule InputNotFound — a missing file or directory gives code 1 and names it
    When lfs runs "parse Missing.lf"
    Then lfs exits with code 1
    And the lfs error output contains "Missing.lf: file not found"
    When lfs runs "fmt Missing.lf"
    Then lfs exits with code 1
    And the lfs error output contains "Missing.lf: file not found"
    When lfs runs "check Missing.lf"
    Then lfs exits with code 1
    And the lfs error output contains "Missing.lf: file not found"
    When lfs runs "gen-scala --tree nowhere --out gen"
    Then lfs exits with code 1
    And the lfs error output contains "nowhere: directory not found"

  @obligation:rule-success.FmtPrints @obligation:rule-failure.FmtRejectsParseErrors.1
  Scenario: rule FmtPrints, FmtRejectsParseErrors — fmt prints the formatted text of each file
    Given the lfs input file "Ugly.lf":
      """
      target Scala
      main   reactor   Ugly{timer t
      reaction(t){= =}}
      """
    When lfs runs "fmt Ugly.lf"
    Then lfs exits with code 0
    And the lfs output is:
      """
      target Scala

      main reactor Ugly {
        timer t

        reaction(t) {= =}
      }

      """
    And the lfs input file "Ugly.lf" is unchanged

  @obligation:rule-success.FmtRejectsParseErrors @obligation:rule-failure.FmtPrints.1 @obligation:rule-failure.FmtWrites.1
  Scenario: rule FmtRejectsParseErrors, FmtPrints, FmtWrites — a file that does not parse gives code 1 and is not rewritten
    Given the lfs input file "Bad.lf":
      """
      target Scala
      main reactor {
      """
    When lfs runs "fmt Bad.lf"
    Then lfs exits with code 1
    And the lfs error output contains "Bad.lf:3:"
    When lfs runs "fmt --write Bad.lf"
    Then lfs exits with code 1
    And the lfs input file "Bad.lf" is unchanged
    When lfs runs "fmt --check Bad.lf"
    Then lfs exits with code 1

  @obligation:rule-success.FmtCheckPasses @obligation:rule-failure.FmtCheckFails.1
  Scenario: rule FmtCheckPasses, FmtCheckFails — fmt --check on formatted files succeeds and prints nothing
    When lfs runs "fmt --check Top.lf"
    Then lfs exits with code 0
    And the lfs output is empty
    And the lfs error output is empty

  @obligation:rule-success.FmtCheckFails @obligation:rule-failure.FmtCheckPasses.1
  Scenario: rule FmtCheckFails, FmtCheckPasses — fmt --check names each file that is not formatted
    Given the lfs input file "Ugly.lf" is "Top.lf" with "  s = new Src()" replaced by "s=new Src( )"
    When lfs runs "fmt --check Top.lf Ugly.lf"
    Then lfs exits with code 1
    And the lfs error output is the line "not formatted: Ugly.lf"

  @obligation:rule-success.FmtWrites
  Scenario: rule FmtWrites — fmt --write rewrites the file; then fmt --check passes
    Given the lfs input file "Ugly.lf" is "Top.lf" with "  s = new Src()" replaced by "s=new Src( )"
    When lfs runs "fmt --check Ugly.lf"
    Then lfs exits with code 1
    When lfs runs "fmt --write Ugly.lf"
    Then lfs exits with code 0
    When lfs runs "fmt --check Ugly.lf"
    Then lfs exits with code 0
    And the lfs input file "Ugly.lf" equals the lfs input file "Top.lf"

  @obligation:rule-success.CheckAccepts @obligation:rule-failure.CheckRejects.1
  Scenario: rule CheckAccepts, CheckRejects — a valid file prints ok
    When lfs runs "check Top.lf"
    Then lfs exits with code 0
    And the lfs output is the line "ok"

  @obligation:rule-success.CheckRejects @obligation:rule-failure.CheckAccepts.1
  Scenario: rule CheckRejects, CheckAccepts — an invalid file gives code 1 and one diagnostic per problem
    Given the lfs input file "Unknown.lf":
      """
      target Scala
      main reactor R { reaction(nope) {= =} }
      """
    When lfs runs "check Unknown.lf"
    Then lfs exits with code 1
    And the lfs output is empty
    And the lfs error output is the line "error: Unknown.lf:2:27: unknown trigger nope"

  @obligation:rule-success.LevelsListed @obligation:rule-failure.AssemblyFails.1
  Scenario: rule LevelsListed, AssemblyFails — levels prints each reaction with its level
    When lfs runs "levels Top.lf"
    Then lfs exits with code 0
    And the lfs output contains "L0 main.s.reaction_1"
    When lfs runs "levels Top.lf --class Src"
    Then lfs exits with code 0
    And the lfs output is the line "L0 main.reaction_1"

  @obligation:rule-success.AssemblyFails @obligation:rule-failure.LevelsListed.1 @obligation:rule-failure.DiagramDrawn.1
  Scenario: rule AssemblyFails, LevelsListed, DiagramDrawn — levels and diagram of a causality loop give code 1
    Given the lfs input file "Loop.lf":
      """
      target Scala

      reactor A {
        input i: Int
        output o: Int

        reaction(i) -> o {= =}
      }

      main reactor M {
        a = new A()
        a.o -> a.i
      }
      """
    When lfs runs "levels Loop.lf"
    Then lfs exits with code 1
    And the lfs error output contains "causality loop: main.a.reaction_1 -> main.a.reaction_1"
    When lfs runs "diagram Loop.lf"
    Then lfs exits with code 1
    And the lfs error output contains "causality loop"

  @obligation:rule-success.DiagramDrawn
  Scenario: rule DiagramDrawn — Graphviz by default, Mermaid with --mermaid
    When lfs runs "diagram Top.lf"
    Then lfs exits with code 0
    And the lfs output starts with "digraph"
    When lfs runs "diagram --mermaid Top.lf"
    Then lfs exits with code 0
    And the lfs output starts with "flowchart"
    When lfs runs "diagram --precedence Top.lf"
    Then lfs exits with code 0
    And the lfs output starts with "digraph"

  @obligation:rule-success.ScalaGenerated @obligation:rule-failure.OtherTargetRejected.2 @obligation:config-default.default_package
  Scenario: rule ScalaGenerated, OtherTargetRejected — gen-scala prints the Scala, in package generated by default
    When lfs runs "gen-scala Top.lf"
    Then lfs exits with code 0
    And the lfs output contains "package generated"
    And the lfs output contains "class Top() extends Reactor"

  @obligation:rule-success.ScalaGenerated
  Scenario: rule ScalaGenerated — with --out, one file per LF file, the imported ones too, and the main object in its own file
    Given the lfs input file "lib/Src.lf":
      """
      target Scala
      reactor Src { output out: Int }
      """
    And the lfs input file "App.lf":
      """
      target Scala
      import Src from "lib/Src.lf"
      main reactor App { s = new Src() }
      """
    When lfs runs "gen-scala App.lf --package p --out gen"
    Then lfs exits with code 0
    And lfs wrote the files "gen/App.scala, gen/App.main.scala, gen/Src.scala"
    And the lfs generated file "gen/App.scala" contains "package p"
    And the lfs generated file "gen/App.main.scala" contains "object AppMain:"
    And the lfs generated file "gen/Src.scala" contains "package p"

  @obligation:rule-failure.ScalaGenerated.1 @obligation:rule-failure.OtherTargetRejected.1
  Scenario: rule ScalaGenerated, OtherTargetRejected — a file that does not parse gives code 1 and a parse error
    Given the lfs input file "Bad.lf":
      """
      target Scala
      main reactor {
      """
    When lfs runs "gen-scala Bad.lf"
    Then lfs exits with code 1
    And the lfs error output contains "Bad.lf:3:"
    And the lfs error output does not contain "is not Scala"

  @obligation:rule-success.OtherTargetRejected @obligation:rule-failure.ScalaGenerated.2
  Scenario: rule OtherTargetRejected, ScalaGenerated — gen-scala rejects a target other than Scala
    Given the lfs input file "C.lf":
      """
      target C
      main reactor { timer t }
      """
    When lfs runs "gen-scala C.lf"
    Then lfs exits with code 1
    And the lfs error output contains "target C is not Scala"

  @obligation:rule-success.ScalaGenerated @obligation:rule-success.CheckRejects
  Scenario: rule ScalaGenerated, CheckRejects — gen-scala does not run the validator; check finds the error
    Given the lfs input file "Unknown.lf":
      """
      target Scala
      main reactor R { reaction(nope) {= =} }
      """
    When lfs runs "gen-scala Unknown.lf"
    Then lfs exits with code 0
    When lfs runs "check Unknown.lf"
    Then lfs exits with code 1

  @obligation:rule-success.TreeGenerated
  Scenario: rule TreeGenerated — gen-scala --tree keeps the tree, one package per file, imports resolved
    Given the lfs input file "src/lib/Src.lf":
      """
      target Scala
      reactor Src { output out: Int }
      """
    And the lfs input file "src/Top.lf":
      """
      target Scala
      import Src from "lib/Src.lf"
      main reactor Top { s = new Src() }
      """
    When lfs runs "gen-scala --tree src --package p --out gen"
    Then lfs exits with code 0
    And lfs wrote the files "gen/Top.scala, gen/Top.main.scala, gen/lib/Src.scala"
    And the lfs generated file "gen/Top.scala" contains "package p.top"
    And the lfs generated file "gen/Top.scala" contains "p.lib.src"
    And the lfs generated file "gen/lib/Src.scala" contains "package p.lib.src"

  @obligation:rule-failure.TreeGenerated.1
  Scenario: rule TreeGenerated — --tree without --out is a usage error
    When lfs runs "gen-scala --tree src --package p"
    Then lfs exits with code 2
    And the lfs error output is the usage

  @obligation:rule-failure.TreeGenerated.2
  Scenario: rule TreeGenerated — one file with another target fails the tree, and nothing is written
    Given the lfs input file "src/Top.lf":
      """
      target Scala
      main reactor Top { timer t }
      """
    And the lfs input file "src/C.lf":
      """
      target C
      main reactor { timer t }
      """
    When lfs runs "gen-scala --tree src --out gen"
    Then lfs exits with code 1
    And the lfs error output contains "target C is not Scala"
    And lfs wrote no file under "gen"

  @obligation:rule-success.LfExported @obligation:rule-failure.ExportFails.1
  Scenario: rule LfExported, ExportFails — gen-lf exports a generated Main object or a Reactor class to LF
    When lfs runs "gen-lf examples.helloworld.HelloWorldMain"
    Then lfs exits with code 0
    And the lfs output contains "main reactor HelloWorld {"
    And the lfs output contains "timeout: 3 s"
    When lfs runs "gen-lf examples.helloworld.HelloWorld --out Hello.lf"
    Then lfs exits with code 0
    And the lfs generated file "Hello.lf" contains "main reactor HelloWorld {"
    When lfs runs "parse Hello.lf"
    Then lfs exits with code 0

  @obligation:rule-success.ExportFails @obligation:rule-failure.LfExported.1
  Scenario: rule ExportFails, LfExported — gen-lf of an unknown class or a class that is not a reactor gives code 1
    When lfs runs "gen-lf no.such.Clazz"
    Then lfs exits with code 1
    And the lfs error output contains "no.such.Clazz"
    When lfs runs "gen-lf java.lang.StringBuilder"
    Then lfs exits with code 1
    And the lfs error output contains "java.lang.StringBuilder"

  @obligation:invariant.GeneratedMainUsesOwnRuntime
  Scenario: invariant GeneratedMainUsesOwnRuntime — the generated main runs on the family's runtime
    When lfs runs "gen-scala Top.lf"
    Then the lfs output calls the LfMain of the family's runtime
    Given the lfs input file "src/Top.lf" is "Top.lf"
    When lfs runs "gen-scala --tree src --out gen"
    Then the lfs generated file "gen/Top.main.scala" calls the LfMain of the family's runtime

  @obligation:invariant.ExitCodes @obligation:invariant.UsageOnlyOnUsageError
  Scenario: invariant ExitCodes — for any command line, the code is 0, 1 or 2, and 2 prints only the usage
    Then for any lfs command line, the exit code is 0, 1 or 2, and code 2 prints only the usage
