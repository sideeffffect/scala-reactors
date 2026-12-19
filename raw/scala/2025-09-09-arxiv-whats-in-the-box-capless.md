# What's in the Box: Ergonomic and Expressive Capture Tracking over Generic Data Structures (Xu, Bračevac, Pham, Odersky), OOPSLA 2025

> Source: https://arxiv.org/abs/2509.07609 (PDF: https://arxiv.org/pdf/2509.07609v1; published version: PACMPL OOPSLA2 2025, https://doi.org/10.1145/3763112)
> Collected: 2026-12-19
> Published: 2025-09-09 (arXiv v1); OOPSLA 2025 (talk 2025-10-16)

Verbatim excerpts (PDF text via pdftotext; running heads and page numbers removed). Sections: abstract; §2.1.1–2.2.3 (implicit effect polymorphism via `cap`/`any`, boxes, explicit capture-set parameters `C^`, reach capabilities `xs*`, deep capture sets, `@use`). This paper defines System Capless, the foundation of the current Scala 3 capture checker. `cap` here is today's `any`. The current Scala reference pages (2026-12-19) do not mention `@use`; check the compiler before relying on it.

## Abstract

Capturing types in Scala unify static effect and resource tracking with object capabilities, enabling lightweight effect polymorphism with minimal notational overhead. However, their expressiveness has been insufficient for tracking capabilities embedded in generic data structures, preventing them from scaling to the standard collections library -- an essential prerequisite for broader adoption. This limitation stems from the inability to name capabilities within the system's notion of box types. This paper develops System Capless, a new foundation for capturing types that provides the theoretical basis for reach capabilities (rcaps), a novel mechanism for naming "what's in the box." The calculus refines the universal capability notion into a new scheme with existential and universal capture set quantification. Intuitively, rcaps witness existentially quantified capture sets inside the boxes of generic types in a way that does not require exposing existential capture types in the surface language. We have fully mechanized the formal metatheory of System Capless in Lean, including proofs of type soundness and scope safety. System Capless supports the same lightweight notation of capturing types plus rcaps, as certified by a type-preserving translation, and also enables fully optional explicit capture-set quantification to increase expressiveness. Finally, we present a full reimplementation of capture checking in Scala 3 based on System Capless and migrate the entire Scala collections library and an asynchronous programming library to evaluate its practicality and ergonomics. Our results demonstrate that reach capabilities enable the adoption of capture checking in production code with minimal changes and minimal-to-zero notational overhead in a vast majority of cases.

## From §2 A Tale of Names and Boxes

2.1.1 Lightweight Effect Polymorphism. CT supports implicit effect polymorphism. For higher-order
functions, classical effect systems have to use explicit effect binders to track effects like in the list
map example from Section 1.
   At its core, the issue with effect binders is about naming. When writing a higher-order function,
a name is needed to account for the effect produced by the argument. Failing to do so leads to
either a restrictive or an imprecise type.
   By contrast, in CT, the signature of the list map method stays unchanged:
trait List[+A] { def map[B](f: A => B): List[B] }
It is effect-polymorphic yet stays identical to the original signature. Under the hood, A => B expands
to A ->{cap} B which itself is a shorthand for (A -> B)^{cap}. This type is a function from 𝐴 to 𝐵
capturing at most {cap} where cap is the universal capability.
2.1.2 Universal Capability as a Device for Effect Polymorphism. In CT, every capability is derived
from a set of existing ones, forming a hierarchy of authority. The universal capability cap is the
root of this capability hierarchy. E.g., the following Logger class writes logging messages to both a
file and the console:
class Logger(f: File^) { def log(msg: String): Unit = { f.write(msg); console.log(msg) } }
val f: File^ = ...
val logger: Logger^{f,console} = Logger(f)
Here, File^ (short for File^{cap}) is a capability for file I/O. The logger capability obtains access to
the file and the console from existing capabilities f and console, i.e., deriving from f and console.
Furthermore, the sayHi function whose type is String ->{console} Unit can be viewed as a capability
derived from console.
  CT introduces subcapturing, a subtyping relation between capture sets. It augments set inclusion
with the capability hierarchy. A capability is a subcapture of the capabilities it derives from. For
instance, the following subcapturing relations hold for the Logger example:
             {} <: { logger } <: {f , console }             {} <: { f } <: { cap }
Subtyping between capturing types is defined by the combination of regular subtyping between
shape types and subcapturing. Since all capabilities are ultimately derived from the universal
capability, any capture set is a subcapture of {cap}. Therefore, subcapturing and the universal
capability cap can be used as a device for effect polymorphism. Going back to List.map, the argument
type A => B indicates that map takes functions performing arbitrary effects: it is effect-polymorphic.
This is analogous to using Any as the top type for subtype polymorphism.
  In fact, the argument f of map itself is a capability, thus f becomes a name of its effects. We do not
need an extra name! For example, the following function takes an operation and returns an iterator
that repeatedly applies that operation:
def repeated[T](f: () => T): Iterator[T]^{f} = new Iterator[T]:
  def next(): T = f()
  def hasNext(): Boolean = true
The signature reads that, given any operation f, the function returns an iterator with f’s effects.
2.1.3 What’s in the Box? Another challenge in supporting capture tracking in Scala is the interac-
tion between capturing types and generics, which is a fundamental part of functional programming.
Consider the following generic function that transforms the first element of a pair:
def mapFirst[A, B, C](p: Pair[A, B], f: A => C): Pair[C, B] = Pair(f(p.x), p.y)
What should be the signature of this function under CT? Without any restrictions, the type variables
A, B, and C could be instantiated to capturing types. This means that the pair p could capture arbitrary
capabilities through its fields. Consequently, the parameter p needs to be annotated with {cap}:
def mapFirst[A, B, C](p: Pair[A, B]^{cap}, f: A => C): Pair[C, B]^{cap} = ...
The resulting Pair also needs to be annotated with {cap} because there is no account of what C
captures: it can be anything. This is an unacceptably imprecise signature.
  The solution in CT is to keep generic types pure and introduce boxes to recover expressiveness.
This simplifies generic functions, as they do not need to account for potential effects from their type
arguments. With this restriction, the mapFirst function works without any capture annotations:
def mapFirst[A, B, C](p: Pair[A, B], f: A => C): Pair[C, B] = ...
Intuitively, parametricity ensures that mapFirst cannot inspect the contents of the pair, so the
captures of the generic field types should be irrelevant to this function.
  To handle capturing types in generic contexts, CT introduces boxes, which encapsulate impure
values as pure ones. To access a boxed value, it needs to be unboxed, which “pops out” the captures
that were previously hidden. For example:
val consoleOps: List[box () ->{console} Int]^{} = List(box () => console.readInt())
val f: () ->{} Boolean = () => consoleOps.isEmpty
val g: () ->{console} Int = () => (unbox consoleOps.head)()
Even though elements of consoleOps are effectful, they are all boxed and the list consoleOps is pure.
The function f is pure since it does not access the elements of consoleOps. Conversely, g does access
the elements of consoleOps and unboxes its element, which pops out the captured capabilities hidden
by the box. Therefore, g captures the previously hidden capability console.
  As a rule of thumb, whenever we see a capturing type in type-argument position, there is
implicitly a box. For instance, the type List[() => Int] expands automatically to List[box () => Int].
We will nevertheless show boxes in examples for pedagogical reasons. In fact, the Scala 3 compiler
implements complete box inference, so boxes are transparent to users [56] and the language does
not even have a surface syntax for them.2
  Now we can see how the mapFirst function works with boxed impure values. Consider a pair
containing a file capability and an operation:
val p: Pair[box File^{f}, box () ->{f} Unit] = ...
val q = mapFirst(p, f => box (new Logger(unbox f))) // : Pair[box Logger^{f}, box () ->{f} Unit]
val useLogger = () => (unbox q.fst).log("test")     // : () ->{f} Unit
The generic function mapFirst operates on this pair with all the impure values boxed. The transfor-
mation function creates a new Logger by unboxing the file, and the result is re-boxed to maintain
purity. When the logger is finally used, unboxing it reveals the capability f in the capture set. This
demonstrates the idea of capture tunnelling [5]: captures are tunneled through generic contexts via
boxes and only surface when the boxed values are accessed. This reflects the relational parametricity
[50] of generic functions, and allows CT to stay concise and practical [5].
2 Unlike the “boxing” in the JVM, boxes in CT are purely a compile-time construct with no runtime overhead.
   Furthermore, boxes play a crucial role in ensuring the scope safety of capabilities: a boxed value
capturing cap (e.g. box File^{cap} where ^ binds tighter than the box) cannot be unboxed, as it
typically represents a capability that has escaped from its defining scope [5]. The following example
tries to leak a File out of its defining local scope:
def withFile[T](f: File^ => T): T = { val l: File^ = new File; val r = f(l); l.close(); r }
val leakedBox: box File^{cap} = withFile[box File^{cap}](file => box file)
val leakedFile = unbox leakedBox // error: unboxing value capturing {cap}
Note the type parameter to withFile has to be instantiated with box File^{cap}, as the local parameter
file is out of scope. Consequently, the unbox operation fails due to the above restriction.
   Despite these properties, boxes introduce a fundamental limitation: they cut the tie between the
name of a generic data structure and the effects of its elements, making them untrackable.
   For instance, given ops: List[() => Int], we cannot use ops to name the effects of the list elements:
def mkIterator[T](ops: List[() => T]): Iterator[T]^{cap} = ...
Here, mkIterator creates an iterator from a list of closures, running them one by one. This function
cannot be expressed in the previous CT system [5] due to the scope safety restriction mentioned
above. Furthermore, even if we had sacrificed scope safety and lifted the restriction, we are only able
to type the result at Iterator[T]^{cap} since we have no means to name the effects of the elements
in ops. This is again utterly imprecise: even if only pure operations are passed in, the result is
considered performing arbitrary effects. The following definition of pure has a pure RHS, but will
fail to type-check:
val pure: () ->{} Int = () => mkIterator(List(() => 1)).next() // error: using value capturing {cap}
The root cause lies in the mkIterator example itself. The argument ops (of type List[box () => T]^{}) is
pure: {ops} <: {}, since list elements are boxed. Therefore, the list’s capture set becomes completely
disconnected from the capture sets of its elements. Hence, we cannot name what’s in the box
of a generic data structure! This inability to characterize the contents of boxes is precisely the
underlying problem that this paper addresses.
2.2   Naming What’s in the Box
The problem of naming capabilities inside boxes can be solved by extending the type system with
explicit quantification over capture sets. This is supported by our new foundational calculus, System
Capless, which provides a sound and principled basis for explicit capture quantifications. We can
give a precise type to our mkIterator example:
def mkIteratorExplicit[T, C^](ops: List[() ->{C} T]): Iterator[T]^{C} = ...
Here, [..., C^] introduces a universal capture set variable C. The signature now precisely states
that for any capture set C, if mkIterator is given a list of operations that all at most capture C, it
returns an iterator that also captures C.
mkIteratorExplicit[Int, {}](List(() => 1, () => 2)) // : Iterator[Int]^{}
mkIteratorExplicit[Int, {console}](consoleOps)      // : Iterator[Int]^{console}
When called with pure operations, c can be instantiated to the empty set {}, and the resulting
iterator is pure. When called with consoleOps of type List[() ->{console} Int], c is instantiated to
{console}, and the result captures {console}.
   While expressive, this explicit style can be verbose: every function that maps generic collections
of capabilities has to be annotated with explicit capture variables. This deviates from the lightweight
philosophy that makes CT appealing for established languages like Scala. We therefore propose to
keep explicit quantification as an optional feature, and introduce reach capabilities, an ergonomic
and lightweight mechanism for naming “what’s in the box”. Reach capabilities allow us to write
the mkIterator signature as follows, with minimal disruption to the original code:
def mkIterator[T](@use ops: List[() => T]): Iterator[T]^{ops*} = ...
Reach capabilities can be understood by translating them to explicit capture variables. For instance,
the reach capability ops* directly corresponds to the variable c in the explicit version. It serves as
a name for the capabilities that can be reached through the boxes of ops. Similar to the explicit
version, the following is well-typed:
mkIterator(List(() => 1, () => 2)) // : Iterator[Int]^{}
mkIterator(consoleOps)             // : Iterator[Int]^{console}
Reach capabilities are realized through three core mechanisms: reach refinement (Section 2.2.1),
deep capture sets (Section 2.2.2), and the @use annotation (Section 2.2.3).
2.2.1 Reach Refinement. To introduce rcaps, the type-checker performs reach refinement. When
a variable ops is used, this process replaces certain occurrences of the universal capability cap in
its type with the reach capability ops*. This essentially gives a name to the capabilities inside the
boxes, which is analogous to how a variable names the capabilities it directly captures. For instance,
given ops: List[() ->{cap} T], reach refinement infers its type as List[() ->{ops*} T]. Let’s inspect
the mkIterator function as an example:
def mkIterator[T](@use ops: List[box () => T]): Iterator[T]^{ops*} = new Iterator[T]:
  var current: List[box () ->{ops*} T] = ops
  def next(): T =
    val f: () ->{ops*} T = unbox (current.head : box () ->{ops*} Unit)
    current = current.tail
    f()
  def hasNext(): Boolean = current.nonEmpty
This type-checks thanks to reach refinement:
• In the definition of current, ops is accepted because its type is refined from List[box () ->{cap} Int]
   to List[box () ->{ops*} Int].
• On the RHS of the variable definition f, current.head has type box () ->{ops*} Int.
• The unboxing then propagates the reach capability ops* to the capture set of the iterator’s closure.
• The resulting iterator correctly captures ops*.
From an explicit-quantification perspective, the parameter ops has the type ∃𝑐. List[box () ->{𝑐} T],
and ops* corresponds directly to the witness of 𝑐.
   Understanding rcaps in terms of a translation to quantification is essential for a sound design.
The earlier, ad-hoc implementation of rcaps suffered from soundness issues precisely because it
lacked this foundation [43, 44, 23]. The central question is: which occurrences of the universal
capability cap in a type should be refined to a reach capability? The initial, intuitive answer was
“all covariantly-occurring caps”. This is unsound, accepting the following code:
val map: [T] -> (files: List[box File^]) -> (op: (box File^) => T) -> List[T] =
  files.map(op) // a function that maps a list of files
val makeFilePure: File^ -> File^{map*} = (f: File^) => map[box File^{map*}](List(f))(x => x).head
The makeFilePure function is problematic: it converts an arbitrary File^ capability (which can perform
file I/O) to one that only captures map*. Since map is a pure function, map* is empty, meaning the
resulting File is considered pure, despite being the same impure File that was given!
   The problem lies within map’s reach refinement:
  [T] -> (files: List[box File^{cap}]) -> (op: (f: box File^{map*}) => T) -> T
It becomes clear that this is absurd when we translate the type of map into explicit quantification:3
  [T] -> (files: ∃𝑐 1 . List[box File^{𝑐 1 }]) -> (op: (f: ∃𝑐 2 . box File^{𝑐 2 }) => T) -> T
3 For clarity, we show existential quantifiers on parameters, which are trivially convertible into universal quantifiers.
map* witnesses the existential scoped at the outermost level of map (in this case, there is no existential
bound at this level), and clearly does not witness 𝑐 2 . The unsound reach refinement principle
implicitly assumes map’s type translates to:
  ∃𝑐 2 . [T] -> (files: ∃𝑐 1 . List[box File^{𝑐 1 }]) -> (op: (f: box File^{𝑐 2 }) => T) -> T
It confuses the scope of the existential variable 𝑐 2 . Our principled approach avoids such confusion
by ensuring that each cap is mapped to an existential in the closest enclosing scope, and reach
capabilities always witness the outermost existential.
2.2.2 Deep Capture Sets. At function call sites, reach capabilities of parameters are instantiated
with the deep capture sets of the corresponding argument types. The deep capture set of a type
collects all capabilities that occur covariantly in that type. It provides a concrete witness for the
existential quantification that reach capabilities represent.
   Let us revisit our mkIterator example with its explicit quantification version:
def mkIteratorExplicit[T, c^](ops: List[() ->{c} T]): Iterator[T]^{c} = ...
When calling mkIteratorExplicit[Int, {console}](consoleOps), the capture variable c is explicitly in-
stantiated to {console}. Deep capture sets achieve the same for reach capabilities: when calling
mkIterator(consoleOps), the reach capability ops* (which witnesses the explicit variable c) is instanti-
ated with the deep capture set of List[() ->{console} Int], which yields {console}, correctly typing
the result as Iterator[Int]^{console}. Deep capture sets collect only covariantly-occurring capture
sets because these represent capabilities that can flow “outward” – the capabilities “in the box” that
can be accessed when using a value. Contravariant positions, by contrast, represent capabilities
flowing “inward” – requirements for using the value rather than capabilities it captures.
2.2.3 The @use Annotation. The @use annotation on a function parameter signifies that the parame-
ter’s reach capability is used by the function. This annotation is needed to ensure that function
applications are tracked correctly. Normally, the capabilities captured by an application f(x) are
simply {f,x}. However, this is unsound for functions that use their parameters’ reach capabilities:
def runOps(@use ops: List[() => Unit]): Unit = ops.foreach(op => op()) // run each op in list
val ops: List[() ->{console} Unit] = List(() => console.log("Hello"))
val r2 = () => runOps(ops)
Without a special rule for @use parameters, the body of r2 would only capture {runOps, ops}, which is
pure. As a result, r2 would be incorrectly typed as () ->{} Unit, even though it performs console I/O.
The @use annotation signals that the call site must account for the capabilities inside the argument.
The general rule is that for @use parameters, the call captures the deep capture set of the argument,
whereas for normal parameters only its (shallow) capture set is used. For runOps(ops), the captured
set is the union of {runOps} and the deep capture set of ops’s type, which is {console}. This correctly
gives r2 the type () ->{console} Unit.
