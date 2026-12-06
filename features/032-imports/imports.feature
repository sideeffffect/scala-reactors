Feature: Imports
  `import A, B as C from "path.lf"` makes reactor classes of another file visible, under their
  names or aliases. The path is relative to the importing file; an imported file's own imports
  resolve from that file, and its file-level preambles are visible to the importer. A missing file,
  a missing class and a clash of names are errors. Unused imports: feature 022.
  Spec: specs/032-imports.allium. Document: docs/features/032-imports.md.

  @obligation:rule-success.ImportResolved @obligation:rule-entity-creation.ImportResolved.1
  Scenario: rule ImportResolved — a class that itself imports a class, by paths relative to each file
    When the LF program "imports/Import" runs
    Then the example port "main.a.a.got" carries the values:
      | 42 |

  @obligation:rule-success.ImportResolved @obligation:rule-failure.AliasBindsName.1
  Scenario: rule ImportResolved, AliasBindsName — without an alias the class is visible under its own name, from the importing file's directory
    Given the LF file "lib/sub/Leaf.lf":
      """
      target Scala
      reactor Leaf { }
      """
    And the LF file "lib/Mid.lf":
      """
      target Scala
      import Leaf from "sub/Leaf.lf"
      reactor Mid { l = new Leaf() }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import Mid from "lib/Mid.lf"
      main reactor { m = new Mid() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then the loaded program validates without errors
    And in the loaded program, "Mid" is the class "Mid" of "Mid.lf"

  @obligation:rule-success.AliasBindsName @obligation:rule-entity-creation.AliasBindsName.1
  Scenario: rule AliasBindsName — one class under two aliases, another under a third; each instance runs the imported class
    When the LF program "imports/ImportRenamed" runs
    Then the example port "main.a.a.got" carries the values:
      | 42 |
    And the example port "main.b.a.got" carries no value
    And the example port "main.c.got" carries no value

  @obligation:rule-success.AliasBindsName
  Scenario: rule AliasBindsName — an alias replaces the name
    Given the LF file "lib/A.lf":
      """
      target Scala
      reactor A { }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import A as B from "lib/A.lf"
      main reactor { b = new B() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then the loaded program validates without errors
    And in the loaded program, "B" is the class "A" of "A.lf"
    And in the loaded program, no class is named "A"

  @obligation:rule-success.MissingFileRejected @obligation:rule-entity-creation.MissingFileRejected.1 @obligation:rule-failure.ImportResolved.1
  Scenario: rule MissingFileRejected, ImportResolved — a missing file is an error at the import
    Given the LF file "Top.lf":
      """
      target Scala
      import A from "lib/Nowhere.lf"
      main reactor { a = new A() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then loading fails with an error that mentions "file not found: lib/Nowhere.lf"
    And the loading error is reported at line 2 of "Top.lf"

  @obligation:rule-failure.MissingFileRejected.2
  Scenario: rule MissingFileRejected — a package import is not a file import
    Given the LF file "Top.lf":
      """
      target Scala
      import A from <somepkg/A.lf>
      main reactor { }
      """
    When the LF file "Top.lf" is loaded and validated
    Then the loaded program validates without errors

  @obligation:rule-success.MissingClassRejected @obligation:rule-entity-creation.MissingClassRejected.1 @obligation:rule-failure.ImportResolved.2
  Scenario: rule MissingClassRejected, ImportResolved — a name that the file does not define is an error at the import
    Given the LF file "lib/A.lf":
      """
      target Scala
      reactor A { }
      """
    And the LF file "Top.lf":
      """
      target Scala

      import A, Nope from "lib/A.lf"
      main reactor { a = new A() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then loading fails with an error that mentions "no reactor class Nope in lib/A.lf"
    And the loading error is reported at line 3 of "Top.lf"

  @obligation:rule-failure.MissingClassRejected.1 @obligation:rule-failure.MissingFileRejected.1
  Scenario: rule MissingClassRejected, MissingFileRejected — an existing file with the class loads; the class may come from the file's own import
    Given the LF file "lib/Leaf.lf":
      """
      target Scala
      reactor Leaf { }
      """
    And the LF file "lib/Mid.lf":
      """
      target Scala
      import Leaf from "Leaf.lf"
      reactor Mid { }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import Leaf from "lib/Mid.lf"
      main reactor { l = new Leaf() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then the loaded program validates without errors
    And in the loaded program, "Leaf" is the class "Leaf" of "Leaf.lf"

  @obligation:rule-failure.MissingClassRejected.2
  Scenario: rule MissingClassRejected — a missing file is reported as missing, not as a missing class
    Given the LF file "Top.lf":
      """
      target Scala
      import A from "Nowhere.lf"
      main reactor { }
      """
    When the LF file "Top.lf" is loaded and validated
    Then loading fails with an error that mentions "file not found"

  @obligation:rule-success.ImportedPreambleVisible
  Scenario: rule ImportedPreambleVisible — a type of a file imported through another file is visible
    When the LF program "imports/ImportedType" runs
    Then the example port "main.b.out" carries the values:
      | 42.0 |

  @obligation:rule-failure.ImportedPreambleVisible.1
  Scenario: rule ImportedPreambleVisible — the generated Scala imports the preamble names that the file uses, and no others
    Given the LF file "lib/WithPreamble.lf":
      """
      target Scala
      preamble {=
        type Celsius = Double
        object Units { val zero: Celsius = 0.0 }
        type Unused = Int
      =}
      reactor P { }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import P from "lib/WithPreamble.lf"
      main reactor { state t: Celsius = {= Units.zero =}  p = new P() }
      """
    When lfs runs "gen-scala --tree . --package app --out gen" in the import directory
    Then the generated file "gen/Top.scala" of the import directory contains "import app.lib.withpreamble.{Celsius, Units}"
    And the generated file "gen/Top.scala" of the import directory does not contain "Unused"
    And the generated file "gen/Top.scala" of the import directory does not contain "zero}"

  @obligation:rule-success.ImportCycleAllowed
  Scenario: rule ImportCycleAllowed — two files that import each other load, generate and run
    When the LF program "imports/ImportCycle" runs
    Then the example port "main.a.p.out" carries the values:
      | 2 |
    And the example port "main.b.p.out" carries the values:
      | 1 |

  @obligation:rule-success.InstantiationCycleRejected @obligation:rule-entity-creation.InstantiationCycleRejected.1
  Scenario: rule InstantiationCycleRejected — classes of two files that instantiate each other are an error
    Given the LF file "lib/A.lf":
      """
      target Scala
      import B from "B.lf"
      reactor A { b = new B() }
      """
    And the LF file "lib/B.lf":
      """
      target Scala
      import A from "A.lf"
      reactor B { a = new A() }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import A from "lib/A.lf"
      main reactor { a = new A() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then validation reports an error that mentions "Imported reactor 'A' has cyclic instantiation in it."

  @obligation:rule-failure.InstantiationCycleRejected.1
  Scenario: rule InstantiationCycleRejected — files that import each other without a cycle of instances are valid
    When the LF program file "imports/ImportCycle" is loaded and validated
    Then the loaded program validates without errors

  @obligation:rule-success.ImportNameConflictRejected @obligation:rule-entity-creation.ImportNameConflictRejected.1
  Scenario: rule ImportNameConflictRejected — an imported name may not be a local class or another import
    Given the LF file "lib/A.lf":
      """
      target Scala
      reactor A { }
      reactor B { }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import A from "lib/A.lf"
      import B as C from "lib/A.lf"
      import A as C from "lib/A.lf"
      reactor A { }
      main reactor { a = new A() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then validation reports an error that mentions "imported class A conflicts with the reactor class A"
    And validation reports an error that mentions "two imports under the name C"

  @obligation:rule-failure.PackageImportUnsupported.1
  Scenario: rule PackageImportUnsupported — an import from a file gives no package-import warning
    Given the LF file "lib/A.lf":
      """
      target Scala
      reactor A { }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import A from "lib/A.lf"
      main reactor { a = new A() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then the loaded program validates without errors
    And loading reports no warning that mentions "package import"

  @obligation:rule-failure.ImportNameConflictRejected.1
  Scenario: rule ImportNameConflictRejected — distinct names do not conflict
    Given the LF file "lib/A.lf":
      """
      target Scala
      reactor A { }
      """
    And the LF file "Top.lf":
      """
      target Scala
      import A as X from "lib/A.lf"
      import A as Y from "lib/A.lf"
      main reactor { x = new X()  y = new Y() }
      """
    When the LF file "Top.lf" is loaded and validated
    Then the loaded program validates without errors

  @obligation:rule-success.PackageImportUnsupported @obligation:rule-entity-creation.PackageImportUnsupported.1
  Scenario: rule PackageImportUnsupported — an import from a package is a warning
    Given the LF file "Top.lf":
      """
      target Scala
      import A from <somepkg/A.lf>
      main reactor { }
      """
    When the LF file "Top.lf" is loaded and validated
    Then loading reports a warning that mentions "package import <somepkg/A.lf> is not supported"

  @obligation:invariant.ImportIsTransparent
  Scenario: invariant ImportIsTransparent — an imported composite runs as the same composite declared in the file
    When the LF program "imports/ImportComposition" runs
    Then the example port "main.r.seen" carries, at times in ms:
      | 55 | 168 |
    And the run of "imports/ImportComposition" has the trace of "imports/ImportCompositionLocal"
