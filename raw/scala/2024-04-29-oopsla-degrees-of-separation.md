# Degrees of Separation: A Flexible Type System for Safe Concurrency (Xu, Boruch-Gruszecki, Odersky), OOPSLA 2024

> Source: https://doi.org/10.1145/3649853 (PACMPL 8, OOPSLA1, 2024); preprint https://arxiv.org/abs/2308.07474 ("Degrees of Separation: A Flexible Type System for Data Race Prevention", v2 2023-09-14)
> Collected: 2026-12-19
> Published: 2024-04-29 (PACMPL OOPSLA1); preprint 2023

Verbatim excerpts. The OOPSLA abstract is from the Semantic Scholar record of the DOI. The rest is from the arXiv v2 preprint PDF (pdftotext, two-column, so line breaks follow the PDF columns; footnotes kept inline): end of §1 and §2 "Key Ideas" (separation degrees `sep{...}`, separation checking, reader capabilities `rdr`, parallel `letpar`). The ACM full text was not fetchable (HTTP 403; EPFL Infoscience shows a bot challenge).

## Abstract (OOPSLA 2024 version)

Data races have long been a notorious problem in concurrent programming. They are hard to detect, and lead to non-deterministic behaviours. There has been a lot of interest in type systems that statically guarantee data race freedom. Significant progress has been made in this area, and these type systems are increasingly usable and practical. However, their adoption in mainstream programming languages is still limited, which is largely attributed to their strict alias prevention principles that obstruct the usage of existing programming patterns. This is a deterrent to the migration of existing code bases. To tackle this problem, we propose Capture Separation Calculus (System CSC), a calculus that models fork-join parallelism and statically prevents data races while being compatible with established programming patterns. It follows a control-as-you-need philosophy: by default, aliases are allowed, but they are tracked in the type system. When data races are a concern, the tracked aliases are controlled to prevent data-race-prone patterns. We study the formal properties of System CSC. Type soundness is proven via the standard progress and preservation theorems. Additionally, we formally verify the data race freedom property of System CSC by proving that the reduction of a well-typed program is confluent.


## From §1 Introduction (arXiv preprint)

Following this paradigm, we propose Capture Separation
Calculus (CSC) as a non-intrusive approach for data race
prevention. It statically prevents data races while being ﬂexible and permissive enough to accommodate common programming patterns. Our approach builds upon Capture Calculus (CC<: ) [13], which is originally proposed as an approach to eﬀect checking. As a lightweight extension to System F<: , CC<: introduces a minimal set of constructs, while
supporting expressive alias tracking with its capturing types.
These characteristics make it an ideal foundation for our
work. CSC introduces aliasing control mechanisms on top
of CC<: , which regulate mutable state aliases when data
races are possible. This aligns with the control-as-you-need
paradigm. In addition, mutable variables and parallelly-executed
let bindings are introduced to model parallel programs with
shared mutable states.
Now we demonstrate the non-intrusiveness of the calculus
with examples. As CSC has been implemented as an extension in the Scala 3 compiler, we show the examples in Scala.
Consider the following Scala code, which is equivalent to
the Rust example provided earlier:
case class Vec2(var x: Int, var y: Int)
def update(p: Vec2,
f: (a: Int) => Int,
g: (a: Int) => Int): Unit =
p.x = f(p.x); p.y = g(p.y)
def main(): Unit =
val p = new Vec2(1, 2)
val sum = new Ref(0)
update(p, x => { sum.update(_ + 1); x + 1 },
y => { sum.update(_ + 1); y + 1 })
This program is well-typed. When CSC is introduced, the
program remains well-typed without any modiﬁcation. The
two aliases to sum are allowed since the two closures are executed sequentially, and no data races can occur. In contrast,
the following program should be rejected as it does incur a
data race:
def parupdate(p: Vec2,
f: (a: Int) => Int,
g: (a: Int) => Int): Unit =
p.x = f(p.x) || p.y = g(p.y)
def main(): Unit =
// ...
parupdate(p, x => { sum.update(_ + 1); x + 1 },
y => { sum.update(_ + 1); y + 1 })
The only diﬀerence between parupdate and update is that
the two closures are executed in parallel in parupdate. In
fact, p.x = f(p.x) || p.y = g(p.y) is ill-typed in CSC
because, to execute two operations in parallel, the separation between them must be established. To ﬁx this error, the
parupdate function should declare its parameters as separated:
def parupdate(p: Vec2,
sep{p} f: (a: Int) => Int,
sep{p,f} g: (a: Int) => Int): Unit = ...
Here, sep{p} f: ... indicates that f should be separated
from p. The set {p} is called the separation degree. In CSC,
separation does not imply that the variables referred to by
two parties are non-overlapping. Instead, it denotes noninterference: if f is separated from p, there is no mutable
state referred to by both f and p and mutated by either of
them. Similarly, the annotation sep{p,f} signiﬁes that g is
separated from both p and f. After annotating the parameters of parupdate with sep, the type error shifts to the call
site: it is required that g is separated from f, but both closures mutate sum.
The two examples highlight the non-intrusiveness of CSC:
for sequential programs where data races cannot occur, they
remain unchanged and well-typed; for parallel programs with
shared mutable states, the alias controlling mechanism ensures data race freedom, and the additional annotations are
concise and informative. Moreover, the experimental implementation of CSC in the Scala 3 compiler supports separation degree inference. In practice, this means that users
are not required to explicitly specify the separation degrees
of the function arguments (colored in gray in the example
above), as the compiler is capable of inferring them automatically. Internally, during the typing process of a function, the compiler gathers the constraints on the omitted
separation degrees and solves the constraints incrementally.
Importantly, the inference is localized. Once a function is
typed, the inferred separation degrees of its arguments are
frozen.
In the metatheory, we establish type safety of the calculus by the standard progress and preservation theorems.
Furthermore, we formally prove data race freedom by establishing the conﬂuence of reductions. Speciﬁcally, despite
the possible arbitrary interleaving of the evaluation of the
binding and the body in a parallel let binding, the program
reduces to a deterministic result.

## §2 Key Ideas (arXiv preprint)

2 Key Ideas
Now we develop the ideas of System CSC informally.
2.1 Capturing Types As an Alias Tracking Device
CC<: tracks eﬀects by tracking in types the capabilities captured by values. Capabilities are just program variables in
the calculus. CC<: introduces capturing types, which are in
the form of 𝑇 ∧ {𝑥 1, · · · , 𝑥𝑛 }, where 𝑇 is a shape type that
describes the shape of the value (e.g. an integer, a function,
etc.), and {𝑥 1, · · · , 𝑥𝑛 } is the capture set which statically predicts an upper bound of the variables captured by the value.
For instance, the following closure performs an I/O eﬀect
via the console capability:
() => console.println("Hello")
Its type is () ->{console} Unit, 1 indicating that the closure at most accesses the capability console. This essentially tracks the eﬀect of the closure.
In CC<: , capabilities form a hierarchy, wherein each capability is derived from some existing and more permissive
capabilities. All capabilities are ultimately derived from the
special root capability cap. For instance, given f : File^{cap}
and logger : Logger^{f}, we say logger is derived from f.
It obtains the permission to access a ﬁle from f and provides
the capability for logging.
Capturing types essentially provide a way to track aliases
to capabilities. To capture a capability is to retain a reference
to it, or to alias it. For instance, by viewing a mutable variable reference as a capability of accessing the mutable state,
capturing types track their aliases. In the Vec2 example, the
closure x => { sum += x; x + 1 } has the capturing type Int
->{sum} Int, indicating that it aliases the mutable state sum.
The aliasing information can then be used to regulate shared
mutable state access in order to prevent data races. We treat
the mutable variable sum as a capability for full access to itself. CSC introduces reader capabilities for readonly access
to mutable states. A reader capability of a mutable state 𝑥
can be naturally expressed as a capability derived from 𝑥,
the full-access capability to the mutable state, in the capability hierarchy.
2.2
Separation Degrees and Separation Checking
Separation degree is attached as an additional set to the bindings, which is the set of variables that a binding is separated
from. Intuitively, it describes the freshness of a variable. For
instance, when we are allocating new mutable states:2
val a = new Ref(0)
// a :{} Ref[Int]^{cap}
val b = new Ref(0)
// ... , b :{a} Ref[Int]^{cap}
val c = new Ref(0)
// ... , c :{a,b} Ref[Int]^{cap}
We can freely specify the separation degree of the newlyallocated variable, since it is known to be fresh, or unaliased.
We have seen in the parupdate example that we can declare a separation degree for function arguments. For instance, in the following function which resets both mutable
integers to zero:
def resetBoth(a: Ref[Int]^{cap},
sep{a} b: Ref[Int]^{cap}): Unit =
a.set(0) || b.set(0)
the second argument is declared to be separated from the
ﬁrst argument. When applying the function, separation checking ensures that the declared separation degree is respected.
Speciﬁcally, separation checking works on two capture sets
1 Here A ->{x1,...,xn}
B. is a shorthand for writing a capturing function type, being translated to (A -> B)^{x1,...,xn}.
2 The new Ref construct used here corresponds to the var 𝑥 := 𝑦 in 𝑡 term
𝐷
in the formalism.
to see whether they are separated from each other, in the
sense that the mutation of a variable does not overlap with
read/write accesses to that variable. For instance, resetBoth(a,
a) is rejected, as {a} possesses the write-access to a which
overlaps with itself.
Separation degrees can be used to establish the separation between variables. For instance, resetBoth(a, b) typechecks since a is in the separation degree of b. Additionally, as the capture set is an upper bound of what a value
may alias, a variable x is separated from another variable y
if what x captures is separated from y.
val d = a
resetBoth(d, b)
// d :{} Ref[Int]^{a}
In this example, d is considered to be separated from b by
inspecting its capture set {a}.
2.3 Reader Capabilities
To diﬀerentiate between readonly and writeable aliases, CSC
incorporates the concept of reader capabilities. This can be
exempliﬁed by:
val cr = c.reader // cr :{} Rdr[Int]^{c}
a.set(cr.get) || b.set(cr.get)
Here, cr is a reader capability associated with c possessing
the permission of reading the value of c. The type Rdr[Int]
marks reader capabilities. Any two reader capabilities are
considered to be separated from each other. This is because
two readonly accesses to mutable states, even if they access
the same mutable state, will not result in data races.
In CSC, there is a special root capability called the reader
root capability rdr. It sits at the top of the capturing hierarchy but below the universal capability cap. The introduction of rdr as a special root capability for readers enhances
the expressiveness of the system in terms of polymorphism.
For example, considering adding a parmap method to lists
which maps the elements of the list using the function in
parallel:
class List[T]:
def map[U](f: T ->{cap} U): List[U] = ...
def parmap[U](f: T ->{rdr} U): List[U] = ...
Since in parmap the function f is run in parallel with itself,
mutating any mutable state from it results in race conditions. Therefore, it is only safe to read from the mutable
states, which is speciﬁed by the capture set {rdr}. In CSC,
T ->{cap} U characterizes the impure functions that perform arbitrary eﬀects and write to any mutable states. These
functions can only be run sequentially. On the other hand, T
->{rdr} U characterizes the read-only functions that can only
read from the mutable states, thus can be run in parallel.
2.4 Parallel Semantics
System CSC introduces parallel let-bindings. Its semantics
are similar to futures: the binding and body terms are evaluated in parallel, until the binding value is needed in the body.
At that point, the body waits for the binding value to be evaluated. When type checking it, the separation between the
binding and the body is required in order to prevent data
races. Note that the parallel operator we have been using in
the above examples t1 || t2 is actually a syntactic sugar
for: letpar _ = t1 in t2.
