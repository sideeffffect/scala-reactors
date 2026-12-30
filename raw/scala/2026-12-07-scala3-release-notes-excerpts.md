# scala/scala3 GitHub release notes 3.8.0 .. 3.10.2-RC2 (excerpts: cc, safe mode, nulls, erased, into)

> Source: https://github.com/scala/scala3/releases
> Collected: 2026-12-07
> Published: 2026-01-22 .. 2026-11-28

- 3.10.2-RC2 published 2026-11-28T11:19:26Z prerelease=true
- 3.10.2-RC1 published 2026-11-28T11:18:48Z prerelease=true
- 3.10.1 published 2026-11-11T11:26:35Z prerelease=false
- 3.10.1-RC2 published 2026-11-11T11:29:28Z prerelease=true
- 3.3.9 published 2026-10-28T09:24:27Z prerelease=false
- 3.10.1-RC1 published 2026-10-25T22:48:55Z prerelease=true
- 3.3.9-RC2 published 2026-10-09T17:21:29Z prerelease=true
- 3.10.0 published 2026-10-12T07:29:30Z prerelease=false
- 3.10.0-RC3 published 2026-09-25T11:44:50Z prerelease=true
- 3.10.0-RC2 published 2026-09-11T12:42:11Z prerelease=true
- 3.3.9-RC1 published 2026-09-11T11:12:55Z prerelease=true
- 3.10.0-RC1 published 2026-09-03T17:12:53Z prerelease=true
- 3.9.0 published 2026-09-03T09:31:57Z prerelease=false
- 3.9.0-RC6 published 2026-08-19T15:55:37Z prerelease=true
- 3.9.0-RC5 published 2026-08-19T13:25:10Z prerelease=true
- 3.9.0-RC4 published 2026-07-23T14:19:56Z prerelease=true
- 3.9.0-RC3 published 2026-07-23T14:19:47Z prerelease=true
- 3.9.0-RC2 published 2026-07-23T14:19:34Z prerelease=true
- 3.3.8 published 2026-06-11T17:48:52Z prerelease=false
- 3.9.0-RC1 published 2026-06-10T21:55:43Z prerelease=true
- 3.8.4 published 2026-06-05T16:16:51Z prerelease=false
- 3.3.8-RC2 published 2026-06-03T11:37:19Z prerelease=true
- 3.8.4-RC3 published 2026-05-26T23:27:38Z prerelease=true
- 3.3.8-RC1 published 2026-05-06T12:30:44Z prerelease=true
- 3.8.4-RC2 published 2026-04-22T09:49:35Z prerelease=true
- 3.8.4-RC1 published 2026-04-09T13:24:30Z prerelease=true
- 3.8.3 published 2026-03-31T16:29:40Z prerelease=false
- 3.8.3-RC3 published 2026-03-23T10:00:17Z prerelease=true
- 3.8.3-RC2 published 2026-03-16T08:33:01Z prerelease=true
- 3.8.3-RC1 published 2026-02-25T19:11:14Z prerelease=true

## 3.8.0

- Add explicit null checks to Scala 3 Standard Library [#23566](https://github.com/scala/scala3/pull/23566)
- Add capture-checking to Scala 3 Standard Library [#23688](https://github.com/scala/scala3/pull/23688)
- Add capture-checking to Scala 2 collections [#23769](https://github.com/scala/scala3/pull/23769)
- SIP-62: Make `better-fors` a stable feature [#23630](https://github.com/scala/scala3/pull/23630)
- Preview SIP-71: Make `into`  preview feature [#24090](https://github.com/scala/scala3/pull/24090)
- Make `scala.caps.Pure` non-experimental [#23745](https://github.com/scala/scala3/pull/23745)
## Annotations
## Experimental: Capture Checking
- Make `scala.caps.Pure` transparent [#23914](https://github.com/scala/scala3/pull/23914)
- Make `scala.caps.Capability` non-experimental [#23507](https://github.com/scala/scala3/pull/23507)
- Check conformance to `scala.caps.Pure` upper bound only under cc [#23784](https://github.com/scala/scala3/pull/23784)
- Skip capture sets in checkNoPrivateLeaks and drop them in posttyper when cc is not enabled [#23886](https://github.com/scala/scala3/pull/23886)
- Changes around reaches and uses [#23584](https://github.com/scala/scala3/pull/23584)
## Experimental: Explicit Nulls
- Only nullify tasty if `Yflexify-tasty` is set; Refine FlexibleType nullification rules [#23938](https://github.com/scala/scala3/pull/23938)
- Apply flexible types to files compiled without explicit nulls [#23386](https://github.com/scala/scala3/pull/23386)
- Fix captureWildcards with FlexibleType [#24070](https://github.com/scala/scala3/pull/24070)
- Fix #24440: Do not check public flexible types on artifact symbols or inside anonymous classes [#24471](https://github.com/scala/scala3/pull/24471)
## Experimental: Global Initalization
- Fix selection on safe value in the global object initialization checker [#23860](https://github.com/scala/scala3/pull/23860)
## Experimental: Into
- Allow into on enums [#23795](https://github.com/scala/scala3/pull/23795)
## Experimental: Modularity
- Simpler inference for tracked [#22972](https://github.com/scala/scala3/pull/22972)
## Implicits
## JVM Backend
## Linting
## Match Types
## Metaprogramming
## Packaging
- Actively remove Scala 2 pickles and emit synthetic TASTy attribute for copied stdlib .class files [#24846](https://github.com/scala/scala3/pull/24846)
## Parser
## Pattern Matching
## Performance
## Pickling
## Presentation Compiler
- Add unsafe RawPresentationCompiler implementation [#24133](https://github.com/scala/scala3/pull/24133)
## Reporting
## Reflection
## REPL
## Scala Runner
## Scaladoc
- Add FlexibleType support for scaladoc [#23320](https://github.com/scala/scala3/pull/23320)
## Scala.js
- Port scala-stdlib for Scala.js  [#24115](https://github.com/scala/scala3/pull/24115)
## Settings
## Specification
## Standard Library
- Embed the history of the scala 2 stdlib [#23099](https://github.com/scala/scala3/pull/23099)
- Add language import in stdlib [#23102](https://github.com/scala/scala3/pull/23102)
- Do not patch stdlib symbols anymore [#23193](https://github.com/scala/scala3/pull/23193)
- Stabilise `Predef.runtimeChecked` too [#23917](https://github.com/scala/scala3/pull/23917)
- Standard Library Sync: September 24th, 2025 [#24063](https://github.com/scala/scala3/pull/24063)
- Drop redundant `scala.caps.Pure` parent traits in stdlib [#24149](https://github.com/scala/scala3/pull/24149)
- Fix the dependencies of the bootstrapped stdlib [#24379](https://github.com/scala/scala3/pull/24379)
- Deprecate the content of the `scala.runtime.stdLibPatches` package [#24587](https://github.com/scala/scala3/pull/24587)
- Make `scala.Predef` capture checked [#24643](https://github.com/scala/scala3/pull/24643)
- Make style-only changes to doc comments for the standard library. [#24754](https://github.com/scala/scala3/pull/24754)
- Synchronize standard library sources with Scala 2.13.18 [#24788](https://github.com/scala/scala3/pull/24788)
- Use up-to-date sources of Scala 2.13 stdlib when patching Scala 3 bytecode [#24855](https://github.com/scala/scala3/pull/24855)
## Quotes
- Stabilise Quotes reflect methods used for creating new classes/objects [#23826](https://github.com/scala/scala3/pull/23826)
## TASTy Format
## Testing
## Transform
- Replace sun.misc.Unsafe used in LazyVals with VarHandles [#24109](https://github.com/scala/scala3/pull/24109)
- Handle FlexibleTypes in asContextFunctionType [#23865](https://github.com/scala/scala3/pull/23865)
## Typeclass Derivation
## Typer
## Union types
- Discard `scala.caps.Pure` in the erasure of union and intersection types [#24151](https://github.com/scala/scala3/pull/24151)

## 3.8.3

- Add safe mode capture checking extension [#25307](https://github.com/scala/scala3/pull/25307)
## Desugaring
## Documentation
## Enums
## Experimental: Capture Checking
- Rename caps.cap to caps.any [#24923](https://github.com/scala/scala3/pull/24923)
- Fix Crashes when Capture-set Parameters Conflict with Terms [#25029](https://github.com/scala/scala3/pull/25029)
- Replace "cannot be included in" by "cannot flow into" in error messages [#25155](https://github.com/scala/scala3/pull/25155)
- CC: Add field captures to self-type constraints [#24984](https://github.com/scala/scala3/pull/24984)
- Warn if reach capability in result will likely cause leakage [#24860](https://github.com/scala/scala3/pull/24860)
- Make `<fluid>` decorations replace existing capture sets [#25012](https://github.com/scala/scala3/pull/25012)
- For a limited time, also recognize caps.cap [#25076](https://github.com/scala/scala3/pull/25076)
- Map class capture sets via as-seen-from with prefix of created types [#24830](https://github.com/scala/scala3/pull/24830)
- Drop SafeMode attribute in Tasty [#25357](https://github.com/scala/scala3/pull/25357)
- Fix @assumeSafe addition in safe mode [#25364](https://github.com/scala/scala3/pull/25364)
- Disallow @assumeSafe under safe mode [#25462](https://github.com/scala/scala3/pull/25462)
## Experimental: Modularity
## Exports
## Inline
## JDK
## JVM Backend
## Linting
## Metaprogramming
## Named Tuples
## Overloading
## Parser
## Pattern Matching
## Presentation Compiler
## REPL
## Reporting
## Runner
## Rewrites
## Scaladoc
## Scala.js
## Settings
## Standard Library
## TASTy format
## Tooling
## Typer
## Quotes

## 3.8.4

## Annotations
## Backend
## Compiler Phases
## Context Functions
## Coverage
- Scoverage: do not instrument erased values. [#25298](https://github.com/scala/scala3/pull/25298)
## Default parameters
## Documentation
- Fix capture checking doc links in language.scala [#25498](https://github.com/scala/scala3/pull/25498)
## Enums
## Extension Methods
## GADTs
## Implicits
## Inline
## Linting
## Match Types
## Named Tuples
## Nullability
## Opaque Types
## Overloading
## Parser
## Pattern Matching
- Use MatchCaseUnreachable [#24829](https://github.com/scala/scala3/pull/24829)
- Fix false-positive pat mat unreachable case warning [#25978](https://github.com/scala/scala3/pull/25978)
## Positions
## Presentation Compiler
## Quotes
## Reflection
## Reporting
## REPL
## Rewrites
## Runner
## Scala.js
## Scaladoc
- Scaladoc: Take title from sidebar.yml into account [#18997](https://github.com/scala/scala3/pull/18997)
## SemanticDB
## Standard Library
## Syntax
## TASTy
## Tooling
## Transform
## Tuples
## Typeclass Derivation
## Typer
## Experimental: Capture Checking
- Distribute capture set into and-type on RHS of comparison [#25509](https://github.com/scala/scala3/pull/25509)
- Improve capture-error precision for lambdas [#25583](https://github.com/scala/scala3/pull/25583)
- Delay normalization of capture sets of vals and defs [#25640](https://github.com/scala/scala3/pull/25640)
- Fixes for capture checking case class methods [#25278](https://github.com/scala/scala3/pull/25278)
- Don't add capture variables for type arguments with pure upper bounds [#25316](https://github.com/scala/scala3/pull/25316)
- Fixed #25430: Add missing CaptureChecked flag during ExpandSAMs [#25443](https://github.com/scala/scala3/pull/25443)
- Capture check `Try` [#25072](https://github.com/scala/scala3/pull/25072)
- Make Capability types have implied capture sets for new [#25346](https://github.com/scala/scala3/pull/25346)
## Experimental: Safe Mode
- Enhance safe mode [#25638](https://github.com/scala/scala3/pull/25638)
- Fixes to Safe Mode Checking [#25603](https://github.com/scala/scala3/pull/25603)
- Reject scala.runtime's mutable refs in safe mode [#25749](https://github.com/scala/scala3/pull/25749)
- Tweak SafeRefs allow list for java.util classes [#25783](https://github.com/scala/scala3/pull/25783)
- Tune SafeRefs allow list for scala.util classes [#25787](https://github.com/scala/scala3/pull/25787)
- Require explicit types in assumeSafe definitions in the empty package [#25795](https://github.com/scala/scala3/pull/25795)
- Skip checkSafeAnnots for synthetic symbols [#25773](https://github.com/scala/scala3/pull/25773)
## Experimental: Explicit Nulls
- Recognize Nullable annotations in explicit nulls [#25237](https://github.com/scala/scala3/pull/25237)

## 3.9.0

- SIP-71 - Allow fully implicit conversions in Scala 3 with `into` is now stable [#26184](https://github.com/scala/scala3/pull/26184)
- Restore `Automatic-Module-Name` in standard library's manifest [#26218](https://github.com/scala/scala3/pull/26218)
    * Stable WebAssembly backend
    * Sloth support - patch Scala 3.0-3.7 lazy vals on classpath using `sun.misc.Unsafe` to JDK 24+ compatible implementation  (experimental)
## Annotations
- Unify annotation handling for thread-safe & -unsafe lazy vals [#24907](https://github.com/scala/scala3/pull/24907)
## JVM Backend
## Constructors
## Coverage
- Scoverage: refrain from lifting closures for capture calculus compatibility [#26067](https://github.com/scala/scala3/pull/26067)
## Desugaring
## Directives Parser
## Documentation
- Fix secondary constructor capture checking [#25841](https://github.com/scala/scala3/pull/25841)
## Enums
## Erasure
- Preserve erased flags on synthetic context-function parameters [#25751](https://github.com/scala/scala3/pull/25751)
- Fix a couple issues related to erased value types [#26213](https://github.com/scala/scala3/pull/26213)
## Expression Compiler
## Extension Methods
## GADTs
## Implicits
## Incremental Compilation
## Inline
## Lambda Lift
## Linting
## Opaque Types
## Parser
## Pattern Matching
## Pickling
## Presentation Compiler
## Quotes
## Releases
## REPL
## Reporting
## Rewrites
## Scala-JS
## Scaladoc
## Standard Library
- Optimize the standard library in bootstrapped compilation [#25689](https://github.com/scala/scala3/pull/25689)
- Safer equalsNumChar [#25962](https://github.com/scala/scala3/pull/25962)
## TASTy
## Transform
## Typeclass Derivation
## Typer
- Preserve type info when lifting stable arguments [#26063](https://github.com/scala/scala3/pull/26063)
## Value Classes
## Experimental: Capture Checking
- Refine isStatic test in SafeRefs.isSafe [#25708](https://github.com/scala/scala3/pull/25708)
- Go back to explicit `@retains` instead of uses_init in stdlib [#25719](https://github.com/scala/scala3/pull/25719)
- Fix #25388: Enhance safe check for synthetic annotations [#25883](https://github.com/scala/scala3/pull/25883)
- Properly solve capture set during box adaptation [#25902](https://github.com/scala/scala3/pull/25902)
## Experimental: Erased definitions
- Fix bridge generation when `erased` precedes a non-erased parameter [#25923](https://github.com/scala/scala3/pull/25923)
- Fix bridge typing when `erased` precedes a non-erased parameter [#26047](https://github.com/scala/scala3/pull/26047)
## Experimental: Explicit Nulls
## Experimetnal: Safe Mode
- Assume safe IllegalArgumentException and NoSuchElementException [#25859](https://github.com/scala/scala3/pull/25859)
## Experimental: Strict Equality

## 3.10.0

## Breaking changes
    * JEP 512 flexible main methods on JDK 25+ (JDK 21+ with `--enable-preview`)
- New preview features:
    - SIP 61: Unroll default arguments for binary compatibliy is now in preview [#24903](https://github.com/scala/scala3/pull/24903)
    - SIP 75: Relaxed lambda syntax is now in preview [#26728](https://github.com/scala/scala3/pull/26728)
    - SIP 68: Referenceable package objects is now preview [#24586](https://github.com/scala/scala3/pull/24586)
## Annotations
## Backend
## Desugaring
## Scaladoc
## Documentation
- Fixes to `into` doc [#26203](https://github.com/scala/scala3/pull/26203)
- Fix scaladoc link check for into [#26207](https://github.com/scala/scala3/pull/26207)
## Extension Methods
## Implicits
## Incremental Compilation
## Inline
- Copy erased flag into inline access proxies [#26191](https://github.com/scala/scala3/pull/26191)
## Java Interop
## JDK
## Standard Library
- Remove all uses of `String.format` from the standard library. [#26568](https://github.com/scala/scala3/pull/26568)
- Perf: ArrayDeque.clear() from O(n) to O(1) with GC-safe nulling [#26288](https://github.com/scala/scala3/pull/26288)
## Linting
## Match Types
- fix: #25843 Don't add capture sets to MatchCase type encodings [#26306](https://github.com/scala/scala3/pull/26306)
## Quotes
## Nullability
- Make stableNull public in the stdlib [#25886](https://github.com/scala/scala3/pull/25886)
- Safe universal methods under -Yexplicit-nulls. [#26771](https://github.com/scala/scala3/pull/26771)
## Parser
## Pattern Matching
## Pickling
## Presentation Compiler
## REPL
## Reporting
## Rewrites
## SBT Bridge
## Scala-JS
## SemanticDB
## Transform
## Tuples
## Typer
- Prohibit Unsafe Wildcard Match-type Applications [#25885](https://github.com/scala/scala3/pull/25885)
- Fixes #24936: "missing outer accessor" crash for static module reached via trait self type [#26355](https://github.com/scala/scala3/pull/26355)
- Fix stable reference check for And types with type params [#25940](https://github.com/scala/scala3/pull/25940)
## Experimental: Capture Checking
- Fix capture checker crash when mapping a Var capture set [#26667](https://github.com/scala/scala3/pull/26667)
- Fixes #26556: Handle flexible types in cc [#26709](https://github.com/scala/scala3/pull/26709)
- Do Not Map Capture Variables in GlobalCapToLocal [#26581](https://github.com/scala/scala3/pull/26581)
- Add missing `& caps.Pure` bounds to the ClassTagSeqFactory family [#26224](https://github.com/scala/scala3/pull/26224)
- Several fixes around `fresh` and `Unscoped`. [#26193](https://github.com/scala/scala3/pull/26193)
- Fix empty capture set handling in CC Setup [#26519](https://github.com/scala/scala3/pull/26519)
- Better handling of nested capture sets [#26547](https://github.com/scala/scala3/pull/26547)
- Drop reach capabilities [#26246](https://github.com/scala/scala3/pull/26246)
## Coverage
- Fix coverage capture for lifted constructor args [#26571](https://github.com/scala/scala3/pull/26571)
- Fix coverage lifting across unsafeDiscardUses [#26601](https://github.com/scala/scala3/pull/26601)
## Experimental: Erased definitions
- Erased vars [#26134](https://github.com/scala/scala3/pull/26134)
- Simplify erased parameters [#26396](https://github.com/scala/scala3/pull/26396)
- Mark erased as always used [#26729](https://github.com/scala/scala3/pull/26729)
## Experimental: Match Subcases
- Improve exhaustivity/reachability checking for sub-cases [#25694](https://github.com/scala/scala3/pull/25694)
## Experimental: Separation Checking
## Experimental: Strict Equality
## Experimental: Unroll
- Make unroll a preview feature [#24903](https://github.com/scala/scala3/pull/24903)
## JVM Backend Optimizer
## Named Tuples
- Make namedTupleCanEqual stable [#26243](https://github.com/scala/scala3/pull/26243)
## Package Manager
## Settings
- Add back and deprecate already stabilised/in-preview language feature flags [#26425](https://github.com/scala/scala3/pull/26425)
- Move relaxedLambdaSyntax from experimental to preview [#26728](https://github.com/scala/scala3/pull/26728)
## Specification
- Preview SIP 68: Referenceable package objects [#24586](https://github.com/scala/scala3/pull/24586)
## Testing
- Add DeterminismTest checking classfile/TASTy stability under recompilation [#26553](https://github.com/scala/scala3/pull/26553)
## Infrastructure
- Use the stdlib more instead of defining methods in `dotc.util` [#24724](https://github.com/scala/scala3/pull/24724)
## Experimetnal: Safe Mode
- Revise SafeRefs checking to make it work for inlined defs [#26154](https://github.com/scala/scala3/pull/26154)
- Disallow dollars in names in safe mode [#25657](https://github.com/scala/scala3/pull/25657)

## 3.10.1

## Annotations
## JVM Backend
## Coverage
## Documentation
## Exports
## Implicits
## Incremental Compilation
## Inline
## JDK
## Parser
## Pattern Matching
## Performance
## Presentation Compiler
## Quotes
## REPL
- Don't try to flexify type lambdas in `FlexibleType.make` [#27057](https://github.com/scala/scala3/pull/27057)
- Don't warn about flexible types in REPL wrapper objects [#27058](https://github.com/scala/scala3/pull/27058)
- Remove uses of unsafeNulls from the REPL [#26954](https://github.com/scala/scala3/pull/26954)
## Reporting
## SBT Bridge
- Fix unstable API markers for secondary type parameters [#27366](https://github.com/scala/scala3/pull/27366)
## Scala JS
## Scaladoc
- Fix Javadoc anchors built from flexible types [#27060](https://github.com/scala/scala3/pull/27060)
## Scripting
## Settings
## Standard Library
- Add `into` modifier to the `Factory` and `BuildFrom` traits [#26326](https://github.com/scala/scala3/pull/26326)
## Transform
## Tuples
## Typeclass Derivation
## Typer
- Don't lose type aliases under annotations in `suppressInto` [#27085](https://github.com/scala/scala3/pull/27085)
## Experimental: Capture Checking
## Experimental: Explicit Nulls
- Fix Java record unapply crash under explicit nulls [#26975](https://github.com/scala/scala3/pull/26975)
- Represent FlexibleType using AppliedType [#27004](https://github.com/scala/scala3/pull/27004)
- Cast pattern matcher throwaway plan to type check under explicit nulls [#27052](https://github.com/scala/scala3/pull/27052)
## Experimentals

## 3.10.2-RC1

- Scaladoc: interactive toggle for capture checking content [#26877](https://github.com/scala/scala3/pull/26877)
- Standard Library - Add `applyUsing` extension methods on function types to the `FunctionN` companion objects [#27295](https://github.com/scala/scala3/pull/27295)
## Transform
## Post Typer
## Syntax
## Annotations
## Backend
## Scaladoc
- Scaladoc: Deduplicate Capture-Checking Definitions [#27233](https://github.com/scala/scala3/pull/27233)
## Documentation
## Extension Methods
## Inference
## Inline
## Quotes
## Named Tuples
## JVM Backend Optimizer
## Parser
## Pattern Matching
- Don't decompose `*:` into its children in the exhaustivity check [#27425](https://github.com/scala/scala3/pull/27425)
## Pickling
## Presentation Compiler
## REPL
- CC: Freeze the capture sets of checked definitions [#27438](https://github.com/scala/scala3/pull/27438)
## SemanticDB
## Typeclass Derivation
## Typer
## Polyfunctions
## Enums
## JDK
- Fix #27273: Mark Java enum constants from classfiles StableRealizable [#27275](https://github.com/scala/scala3/pull/27275)
## Nullability
## Linting
## Reporting
## Positions
## Rewrites
## Coverage
## Settings
## Classpath
## Incremental Compilation
## SBT Bridge
## Tooling
## Standard Library
- Avoid unneeded `@specialized` uses in the stdlib [#27505](https://github.com/scala/scala3/pull/27505)
## Scala-JS
## Performance
## Infrastructure
## Experimental: Capture Checking
- CC: Keep references to capture set parameters in inferred types (v3) [#27443](https://github.com/scala/scala3/pull/27443)
- Properly implement update classes [#27543](https://github.com/scala/scala3/pull/27543)
- Freeze classifier on impliedCaptures and creationCapset [#27531](https://github.com/scala/scala3/pull/27531)
- Fix under-approximation of capture sets of intersections [#27541](https://github.com/scala/scala3/pull/27541)
- Ignore capture sets of match type scrutinees under capture checking [#27180](https://github.com/scala/scala3/pull/27180)
- Drop skolem prefixes from capture refinements [#27230](https://github.com/scala/scala3/pull/27230)
- CC: Omit empty capture sets of pure classes when printing types [#27484](https://github.com/scala/scala3/pull/27484)
- CC: Keep capture sets in parts of type arguments for pure bounds [#27551](https://github.com/scala/scala3/pull/27551)
- Two fixes to capture inference [#27364](https://github.com/scala/scala3/pull/27364)
- More progress on capture-checking stdlib [#26727](https://github.com/scala/scala3/pull/26727)
## Experimental: Erased definitions
- Use placeholder mechanism to check for illegal erased bindings [#27428](https://github.com/scala/scala3/pull/27428)
## Experimental: Inline Traits

