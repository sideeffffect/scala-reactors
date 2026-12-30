# Imports

`import A, B as C from "path.lf"` makes reactor classes of another file visible in this file,
under their names or under aliases. The path is relative to the importing file. An imported file's
own imports resolve from that file, and its file-level preambles are visible to the importer.

| Artefact | Path |
|---|---|
| Spec | [`features/032-imports/032-imports.allium`](032-imports.allium) |
| Scenarios | [`features/032-imports/imports.feature`](imports.feature) |
| Code | `modules/lf/src/reactors/tools/LfProgram.scala` (`load`, `classes`, `importedClasses`, `classesOf`), `Validator.scala` (name conflicts, package imports, `checkInstantiationCycles`), `ScalaGenerator.scala` (`header`, `preambleNames`: class imports with aliases, names of imported preambles), `Lfs.scala` (`genTreeOf`, `segment`: keyword package segments); programs `modules/examples-common/lf/imports/` |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Lingua Franca](../../wiki/reactors/lingua-franca.md) |

Parsing of imports is feature 020 (`ImportsAreParsed`); `gen-scala --tree` with imports is
026 (`TreeGenerated`); the Count/Pipeline library is 027; the "unused import" warning is 022.

## Resolution

```mermaid
flowchart LR
  top["imports/Import.lf<br/>import Imported from &quot;lib/Imported.lf&quot;"] --> imp["imports/lib/Imported.lf<br/>import ImportedAgain from &quot;./ImportedAgain.lf&quot;"]
  imp --> again["imports/lib/ImportedAgain.lf<br/>preamble: case class Foo<br/>reactor ImportedAgain"]
  ty["imports/ImportedType.lf<br/>state s: Foo"] --> imp
  ty -. "Foo visible (preamble of a transitively imported file)" .-> again
```

- **ImportResolved**: each path resolves against the directory of the file that has the import.
  The class is visible under its name. A class that the imported file itself imports is visible
  too.
- **AliasBindsName**: `import Imported as X` binds `X`, not `Imported`; one class may have several
  aliases (`ImportRenamed.lf`: `X`, `Y` for `Imported`, `Z` for `ImportedAgain`).
- **MissingFileRejected**: `file not found: lib/Nowhere.lf (resolved to ...)`, at the import.
- **MissingClassRejected**: `no reactor class Nope in lib/A.lf`, at the import. Before this
  feature, such a name was dropped without a message.
- **ImportedPreambleVisible**: definitions of a file-level preamble of an (also transitively)
  imported file are visible, as in C, where all preambles go into one compilation unit. The Scala
  generator imports the top-level names of such a preamble that the file uses
  (`import app.lib.withpreamble.{Celsius, Units}`); a wildcard import would be an unused import,
  a warning that `-Werror` turns into an error.
- A package segment that is a Scala keyword is quoted: `lf/imports/Import.lf` is in the package
  ``examples.imports.`import` ``.
- **ImportCycleAllowed**: `lib/CycleA.lf` and `lib/CycleB.lf` import each other. Loading, class
  lookup (it used to overflow the stack) and generation end.
- **InstantiationCycleRejected**: classes of two files that instantiate each other are an error.
  The validator follows imports into other files (`checkInstantiationCycles`, upstream messages):
  `Imported reactor 'A' has cyclic instantiation in it.` at the import, and
  `Instantiation is part of a cycle: A, B.` at an instantiation inside the cycle.
- **ImportNameConflictRejected**: an imported name that is a local class name, or two imports under
  one name, is an error.
- **PackageImportUnsupported**: `import A from <pkg/A.lf>` is a warning (see the deviations).

```mermaid
sequenceDiagram
  participant V as validator
  participant L as LfProgram.load
  participant F as file system
  L->>F: read Top.lf
  L->>F: read lib/Imported.lf (relative to Top.lf)
  L->>F: read lib/ImportedAgain.lf (relative to lib/Imported.lf)
  L->>L: check every imported name exists
  L-->>V: LfProgram (root + imported models)
  V->>V: name conflicts, package imports, classes, instantiation
```

## Invariant

- **ImportIsTransparent**: `ImportComposition.lf` (imports a composite with delays 10, 30 and
  15 ms) and `ImportCompositionLocal.lf` (the same classes in the file) have one trace; 42 * 2 * 2
  arrives at 55 ms.

## Deviations from upstream

- **Packages.** Upstream resolves `<package/file.lf>` in installed LF packages (Lingo,
  `ImportUtil.buildPackageURIs`). This project has no package manager; the import is a warning and
  its classes are unknown, unless the same package is generated into the same Scala package.
- **Messages.** Upstream reports "Error loading resource." for a missing or broken file and a
  linking error for a missing class; this project names the path or the class.
- **Re-exported classes.** Neither the handbook nor an upstream test says whether `import X from
  "B.lf"` finds a class that `B.lf` only imports. This project allows it (the class of the file
  that defines it is used); a class defined in `B.lf` wins over one that `B.lf` imports.
- **Preamble names.** Upstream C copies all preambles into one unit. This project imports the
  names that the file uses; the scan finds top-level `class`, `object`, `trait`, `enum`, `type`,
  `def`, `val` and `var`, not givens or extensions (import those in the file's own preamble).
- **Name conflicts.** Upstream gives no dedicated message; Xtext scoping takes the first match and
  the C compiler then sees two definitions. This project reports the conflict.
