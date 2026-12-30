# Scala 3 capture checking: changes on main (nightly) since 3.10.1

> Source: https://github.com/scala/scala3/tree/main/docs/_docs/reference/experimental/capture-checking compared with https://github.com/scala/scala3/tree/3.10.1/docs/_docs/reference/experimental/capture-checking ; commit lists from https://api.github.com/repos/scala/scala3/commits?path=compiler/src/dotty/tools/dotc/cc&since=2026-09-30T11:30:00Z
> Collected: 2026-12-19
> Published: 2026-12-19 (main head of the docs: 9579fa0, 2026-12-17; nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY)

Raw `diff -u` output (3.10.1 tag on the `-` side, main on the `+` side) for every reference page that differs, then the commit titles on main that touch the capture checker since the 3.10.1 branch point (2026-09-30). Pages not listed are identical in both: basics, checked-exceptions, classes, internals, overview, polymorphism, safe, separation-checking. The experimental directory on main also has one new page, `relaxed-null-checks.md` (saved as `2026-12-19-nightly-relaxed-null-checks.md`).

## Reference page diffs

### advanced.md
```diff
@@ -1,6 +1,7 @@
 ---
 layout: doc-page
 title: "Capability Polymorphism"
+redirectFrom: /experimental/cc-advanced.html
 nightlyOf: https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/advanced.html
 ---
 
```
### classifiers.md
```diff
@@ -34,8 +34,9 @@
 Then we have the guarantee that any actual `async` argument can only capture
 capabilities that have types extending `Control`. No other capabilities such as mutation or I/O are allowed.
 
-A class or trait becomes a classifier by extending directly the marker trait
+A capability class or trait becomes a classifier by extending directly the marker trait
 `caps.Classifier`. So with the definitions above, `Control` is a classifier trait, but `Async` is not, since it extends `Classifier` only indirectly, through `Control`.
+A class or trait that extends `Classifier` directly must also extend another capability class (such as `caps.SharedCapability` or `caps.Control`); otherwise it is rejected, since it would not belong in the classifier hierarchy.
 
 Classifiers are unique: a class cannot extend directly or transitively at the same time two unrelated classifier traits. So if a class transitively extends two classifier traits `C1` and `C2` then one of them must be a subtrait of the other.
 
```
### how-to-use.md
```diff
@@ -49,6 +49,9 @@
 Scaladoc supports capture checking. The nightly standard library API docs have it enabled by default:
 https://nightly.scala-lang.org/api/
 
+Pages containing capture-checking syntax have a *Show tracked capabilities* switch below their signature.
+Turning it off renders signatures the way code without capture checking sees them, e.g. pure arrows `->` as `=>` and without capture sets. Your browser remembers the choice.
+
 ## Compilation Options
 
 The following options are relevant for capture checking.
```
### scoped-capabilities.md
```diff
@@ -1,6 +1,7 @@
 ---
 layout: doc-page
 title: "Scoped Capabilities"
+redirectFrom: /experimental/capture-checking/scoped-caps.html
 nightlyOf: https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/scoped-capabilities.html
 ---
 
```
### mutability.md
```diff
@@ -114,19 +114,25 @@
     to.incr(from.value)
 ```
 
-A slightly more elaborate example is to update a variable in an surrounding registry object by
-storing a reference to that registry in a constructor parameter:
+Classes nested in a `Stateful` class are treated like its ordinary methods:
+they may observe the state of the enclosing object, but they may not mutate it.
+An `update` modifier on a nested class or trait lifts that restriction.
+For instance, we can define counter objects that update a shared variable of
+an enclosing registry object:
 
 ```scala sc-compile-with:mut-caps-context
 object Registry extends Stateful:
   var sharedCount = 0
 
-  class CounterX(reg: Registry.type):
+  update class CounterX uses Registry:
     def next: Int =
-      reg.sharedCount += 1
-      reg.sharedCount
+      sharedCount += 1
+      sharedCount
 ```
 
+Creating an instance of an `update` class counts as an update of the enclosing object.
+So it is only allowed where calling an `update` method of that object would be allowed.
+
 Normal methods of `Stateful` classes cannot call `update` methods. Otherwise, the exclusive accesses performed by the callee would also be charged to the caller, so the caller would no longer be read-only.
 
 This distinction also affects overriding. An `update` method cannot implement or override a normal method, whereas normal methods may implement or override `update` methods. Since methods such as `toString` or `==` inherited from Object are normal methods, it follows that none of these methods may be implemented as an `update` method.
@@ -151,6 +157,19 @@
 
 The idea is that when we upcast a reference to a type extending `Stateful` to a type that does not extend `Stateful`, we should not thereby gain access to methods that can use exclusive capabilities. By the previous restriction, such a class must be read-only, which means that none of the code it implements can on its own access exclusive capabilities. Nor can one override any of its methods with a method that does so, since such a method would have to be an `update` method, and `update` methods are not allowed to override regular methods.
 
+**Note:** One might think that we don't need a base trait `Stateful` since in any case
+a stateful type is defined by the presence of `update` methods, not by what it extends. In fact the importance of `Stateful` is that it defines _the other methods_ as read-only methods that _cannot_ access exclusive capabilities. For types not extending `Stateful`, this is not the case. For instance, the `apply` method of a function type is not an `update` method and the type itself does not extend `Stateful`. But `apply` may well be implemented by a method that accesses exclusive capabilities:
+
+```scala sc-compile-with:mut-counter-context
+def tick(c: Counter^): () ->{c} Int =
+  () =>
+    c.incr(c.value + 1)
+    c.value
+```
+
+A mutable class such as a reference cell or a mutable array or matrix is clearly a stateful type.
+But it also has two other aspects that are explained in the following: it is typically classified as `Unscoped`, and this common combination is expressed by the trait `Mutable`.
+<!--
 **Example:**
 
 Consider the traits `IterableOnce` and `Iterator` from the standard library. To make state and mutation tracking explicit, one could model them like this:
@@ -182,18 +201,8 @@
 Here, `Iterable` is not a stateful type since it has no `update` method as member.
 All inherited `update` methods are (re-)implemented by normal methods.
 
-**Note:** One might think that we don't need a base trait `Stateful` since in any case
-a stateful type is defined by the presence of `update` methods, not by what it extends. In fact the importance of `Stateful` is that it defines _the other methods_ as read-only methods that _cannot_ access exclusive capabilities. For types not extending `Stateful`, this is not the case. For instance, the `apply` method of a function type is not an `update` method and the type itself does not extend `Stateful`. But `apply` may well be implemented by a method that accesses exclusive capabilities:
 
-```scala sc-compile-with:mut-counter-context
-def tick(c: Counter^): () ->{c} Int =
-  () =>
-    c.incr(c.value + 1)
-    c.value
-```
-
-A mutable class such as a reference cell or a mutable array or matrix is clearly a stateful type.
-But it also has two other aspects that are explained in the following: it is typically classified as `Unscoped`, and this common combination is expressed by the trait `Mutable`.
+-->
 
 <!--
 ## Separate Classes
@@ -488,7 +497,7 @@
 ```
 Note that `Cache` is not declared as a `Stateful` class, even though it has mutable fields. In this case, the mutable field `x` is used to store the result of a pure function `eval` and field `known` reflects whether `eval` was called. This is equivalent to just calling `eval()` directly but can be more efficient since the cached value is evaluated at most once. So from a semantic standpoint, it should not be necessary to make `Cache` a `Stateful` class with `force` as an `update` method, even though `force` does assign to `x`.
 
-We can avoid the need for stateful classes and `update` methods by annotating mutable fields with `@untrackedCaptures`. Assignments to untracked mutable fields are then not checked for read-only restrictions. The `@untrackedCaptures` annotation can be imported from the `scala.caps.unsafe` object. It is up to the developer
+We can avoid the need for stateful classes and `update` methods by annotating mutable fields with `@untrackedCaptures`. Assignments to untracked mutable fields are then not checked for read-only restrictions. If an untracked field holds an array, updates of the array's elements through the field, such as `this.table(i) = x`, are not checked either. The `@untrackedCaptures` annotation can be imported from the `scala.caps.unsafe` object. It is up to the developer
 to use `@untrackedCaptures` responsibly so that it does not hide visible side effects on mutable state.
 
 Note that there are no restrictions on assignments to local mutable variables, which are not fields of some class. So `@untrackedCaptures` is disallowed for such local variables.
```

## Commits on main touching compiler/src/dotty/tools/dotc/cc since 2026-09-30

```
3030ddf2 2026-12-17 Respect @uncheckedCaptures on symbols from class files
f515e1d0 2026-12-17 Check returned expressions against the declared result type
ee402677 2026-12-17 Let override checks constrain capture set variables
b26570ca 2026-12-17 Charge lazy vals and objects in enclosing scopes as paths
9579fa08 2026-12-17 Don't check updates of arrays in @untrackedCaptures fields
0679fd8e 2026-12-17 Keep <fluid> capture sets on stateful types
a92b1fad 2026-12-17 Don't reveal opaque aliases when adding implied capture sets
9d21e95d 2026-12-17 Don't widen `this` when boxing or adapting singleton results
e5ce92f4 2026-12-17 Don't charge untracked parent constructor arguments to the class
8c985e03 2026-12-17 CC: Fix two crashes in capture checking (#27847)
7232d74a 2026-12-15 Fix separation checking for recursive and forward references
ee3246d6 2026-12-14 Move up CC phases to after PostTyper (#27643)
e2330e15 2026-12-10 Let polymorphic functions charge captures when applied (#27774)
4a876682 2026-12-09 Charge polymorphic functions when they are applied
77425bf0 2026-12-07 Fix #27741: Compute classifiers of union types from their alternatives
ec90b736 2026-12-07 do not map over the type twice in cc.Setup (#27730)
63e18ece 2026-12-04 SymDenotations: list every overridden overload (#27719)
d83db466 2026-12-02 Refactoring: Moving some classes and objects into companions (#27704)
35adb511 2026-12-02 Enable capture checking in Function3..22 (#27696)
4dba2ce9 2026-12-01 trust the self type if it was not defined in the current run
1254c389 2026-11-24 Avoid cyclic type aliases for F-bounded wildcards in argDenot (#27632)
4c826400 2026-11-17 CC: Compare inferred types with externally visible types in both directions (#27550)
2614f470 2026-11-16 CC: Split a capability across projections of roots
f8350e68 2026-11-16 CC: Classify a projection by the meet with its base
43a780b0 2026-11-16 CC: Check classifiers when propagating back through projections
2abfb96f 2026-11-16 CC: Do not let non-capability classifier traits empty a classifier
cec3a007 2026-11-16 CC: Check that externally visible types conform to inferred types
8be20d11 2026-11-16 CC: Keep declared parts in the externally visible types of definitions
9f99f8bd 2026-11-16 CC: Show capture sets in bound errors for capture set arguments
10ac1476 2026-11-16 CC: Declare formals of closures in inferred type arguments
3b18f49b 2026-11-16 CC: Freeze the capture sets of checked definitions (#27438)
cfc2936a 2026-11-16 Two fixes to capture inference (#27364)
f685c76e 2026-11-16 CC: Keep capture sets in parts of type arguments for pure bounds (#27551)
ed7250c3 2026-11-10 CC: Keep root capabilities in bounds of type parameters
35107e81 2026-11-10 CC: Infer upper bounds of type parameters in inferred types
0459cad4 2026-11-10 CC: Compare bounds of polymorphic function types
61a9f9b9 2026-11-10 CC: Keep capture sets in parts of type arguments for pure bounds
38ec5796 2026-11-10 Avoid widening to info of capabilities in Setup phase (#27539)
9f4a9357 2026-11-10 Properly implement update classes (#27543)
3bc894c3 2026-11-10 Freeze classifier on impliedCaptures and creationCapset (#27531)
8abc9ddd 2026-11-10 Two fixes for intersections of capturing types (#27532)
d49f51c8 2026-11-10 Fix subsumes test for GlobalCap subsumes derived capability (#27535)
681d301b 2026-11-10 Avoid widening to info of capabilities in Setup phase
1e98e504 2026-11-09 Generalize snippet recognizer
06c46100 2026-11-09 Properly implement update classes
3f912f5e 2026-11-08 Fix under-approximation of capture sets of intersections
8388a456 2026-11-08 Two fixes for intersections of capturing types
2104d2b8 2026-11-08 Fix subsumes test for "GlobalCap subsumes derived capability"
a546d9df 2026-11-08 Freeze classifier on impliedCaptures and creationCapset
9567d89c 2026-11-08 Make selection narrowing depend on read-only context (#27527)
1fca4d83 2026-11-08 Skip anonymous functions in consume check (#27526)
eef956ac 2026-11-08 Tweak associateWithStateful (#27528)
de3a4e1d 2026-11-07 Fix #27521: Detect overlap of exclusive root with read-only path in separation checking (#27524)
263b97d3 2026-11-07 Update compiler/src/dotty/tools/dotc/cc/CaptureSet.scala
6ee32266 2026-11-07 Drop private flags for retainsByName parameters too
3e003afb 2026-10-30 CC: fix incorrect `greatestClassifier` (#27478)
54792beb 2026-10-27 CC: Do not summarize variables inside a summary (#27401)
0033a28d 2026-10-26 Use `mutable.{Map,Set}` everywhere, remove `util.Hash{Map,Set}` (#27252)
beea181b 2026-10-25 CC: Do not summarize variables inside a summary
cea772c9 2026-10-23 More progress on capture-checking stdlib (#26727)
34abdd74 2026-10-23 CC: Implement Classifier Exclusion Pt. 3 (#26409)
bbbb2a5d 2026-10-22 CC: Unbox the reducts of match types at use sites (#27371)
f8b19f80 2026-10-21 Minor collection-related optimizations (#27353)
6b4d38ba 2026-10-21 Two fixes to capture inference
6aced0c6 2026-10-16 Shrink overhead of compiler representation of capability sets via a holder class (#27315)
35b7dbfc 2026-10-05 Change the representation of polymorphic function types
7ed11810 2026-10-05 Drop skolem prefixes from capture refinements (#27230)
```

## Commits on main touching library/src/scala/caps since 2026-09-30

```
9579fa08 2026-12-17 Don't check updates of arrays in @untrackedCaptures fields
2abfb96f 2026-11-16 CC: Do not let non-capability classifier traits empty a classifier
```
