# System Capybara: Tracking Capabilities for Separation and Freshness (Xu, Bračevac, Pham, Zhao, Odersky), 2026

> Source: https://arxiv.org/abs/2607.09383 (PDF: https://arxiv.org/pdf/2607.09383v1)
> Collected: 2026-12-19
> Published: 2026-07-10 (arXiv v1, extended version)

Verbatim excerpts (PDF text via pdftotext; running heads and page numbers removed; subscripts such as `any1` come out flattened as `any1 `). Sections: abstract; end of §1 (what Capybara adds); §2.2–2.5 (separate `any` roots, read-only `.rd`, `fresh`, `consume`, core translation with modal separation types); §6.1 and §6.3 (Scala 3 implementation: `Mutable`, `update`, `consume`, peaks; `runParallel`, `spawn`). This is the theory behind the Scala 3 separation checker (`import language.experimental.separationChecking`).

## Abstract

Substructural type systems give strong static control over aliasing. Examples include uniqueness, separation, and borrowing. How can such control be brought to established languages whose programming models rely on higher-order abstraction, unrestricted aliasing, and pervasive sharing? We study this problem in the context of Scala. We show how to retrofit these guarantees selectively instead of globally: ordinary code keeps Scala's usual aliasing discipline, while stronger guarantees can be enforced where they matter. Our starting point is Scala's capture checking, whose treatment of capabilities is inspired by the object-capability tradition: capabilities are ordinary values, and capture sets record, in a value's type, which capabilities the value may use. We develop System Capybara, which adds a selective alias-control layer to this mechanism. By tracking separation, consumption, freshness, and read-only access for capabilities, Capybara recovers key reasoning principles from substructural and ownership-based disciplines without global invariants. We give a type-preserving translation from the surface calculus Capybara to CoreCapybara, a core calculus extending System Capless, the earlier foundation for capture checking. The translation uses quantifiers for capture polymorphism and freshness, and constraint-indexed modal types for separation. We prove a semantic soundness result for the core calculus in Lean 4 and derive type safety, memory safety (no use-after-free or double-free), immutability of read-only computations, and data-race freedom for well-typed programs. Finally, we implement Scala 3's new separation checker, which brings higher-order separation reasoning about effects, capabilities, and resources to ordinary Scala, including fearless concurrency.


## From §1 Introduction

   What they do not yet provide is exclusive use. Capture sets record which capabilities a value may
use, but not whether access is read-only or exclusive, or whether a capability has been consumed.
For a parallel combinator, capture sets describe what each closure may touch but cannot prevent
both from writing to the same buffer. Likewise, they can record use of a file handle, but not that it
has been consumed and its old aliases disabled.
   We present System Capybara,1 a calculus built around tracked capabilities. Drawing on linearity,
uniqueness, ownership, and borrowing [9, 51, 83], Capybara adds selective alias control on top
of Scala’s capture checking. Separation requires non-interfering memory footprints, for example
when computations are passed to a parallel combinator. Read-only capabilities distinguish reads
from writes: read-only uses of the same capability may overlap, and separation rejects an overlap
only when one side may write or consume the shared capability. Consume models affinity and
ownership transfer: once a capability is consumed, all aliases covered by it become unusable, so a
consuming API can treat the capability as fresh. Aliasing remains permitted and tracked by default;
separation, read-only access, and consumption are enforced only where an API asks for them.
   The Rust example above, ported to Capybara with a buffer in place of the vector, type-checks in
sequence and is rejected when run in parallel with a write:
    val v = new Buffer(1, 2, 3)
    val logSize = () => println(v.size)            // : () ->{v.rd} Unit
    logSize(); v.push(4); logSize()                // ok: sequenced uses
    runParallel(logSize, () => v.push(4))          // error: write overlaps read

## From §2 Capybara by Example

2.2     Separating Anys From Anys
Capturing types track which capabilities a value uses, not whether they are separate or fresh. Every
capability subcaptures any, so the types alone cannot show two capabilities disjoint.
  This matters wherever non-interference does. For instance, consider a function that runs two
operations in parallel:
    def runParallel(op1: () => Unit, op2: () => Unit): Unit = ...
Capturing types record what the two argument functions may use, but enforce no separation
constraint between them. Nothing prevents passing two closures writing to the same buffer:
    runParallel(() => buf.write("Hello"), () => buf.write("World"))
Each closure captures the mutable buffer buf and writes to it, so running the two in parallel is a
data race. Ruling out such races calls for tracking separation in capturing types.
   This is the gap Capybara closes. On top of capturing types it adds separation checking. It un-
derstands any differently: each any in a function’s parameters stands for capabilities separate from
those of the other parameters and of the function itself. More concretely, Capybara reads the two
anys in runParallel as distinct:
    def runParallel(op1: () ->{any1 } Unit, op2: () ->{any2 } Unit): Unit = ...
The subscripts are for exposition: they show how Capybara reads the signature internally; the
source still writes a plain any. Capybara checks that the capabilities subsumed by the two anys do
not interfere. The earlier call violates this: both closures write to buf, so any1 and any2 each subsume
{buf} and interfere at buf. Capybara rejects the call with a separation error.
  When two operations act on separate resources, Capybara accepts running them in parallel:
 def alloc(): Buffer^{fresh} = new Buffer
 val f1 = alloc(); val f2 = alloc()
 runParallel(() => println(f1.read()), () => f2.write("World"))
Each call to alloc returns a fresh capability (a notion we return to in Section 2.4), distinct from
every other, so {f1} and {f2} are separate. Here any1 subsumes {f1} and any2 subsumes {f2}; the two
do not interfere, so the check succeeds, and the parallel computation is indeed safe at runtime.
  The obligation paid at call sites, that distinct anys stand for separate capabilities, becomes a
guarantee for functions, which may assume distinct anys separate from each other. Consider a
function that receives two buffers and updates them in parallel:
 def updateBuffers(buf1: Buffer^{any1 }, buf2: Buffer^{any2 }): Unit =
   runParallel(() => buf1.append("Hello, "), () => buf2.append("World!"))
Calling runParallel in the body requires buf1 and buf2 to be separate. Capybara accepts the call
because the two buffers capture distinct anys (any1 and any2 ). We call these anys roots. They are
treated as separate from every other root in scope. The fresh of alloc is a root as well, a new one
at each call, which is why f1 and f2 never alias. Roots are the minimal units of separation and
freshness reasoning: two capture sets are separate when they trace back to non-interfering roots.
As Section 2.5 shows, roots correspond to the quantified capture variables of the core calculus.
   Capybara provides statically checked, data-race-free parallelism without giving up flexibility: a
capability may be shared, provided the sharing is recorded in the types, and exclusivity is demanded
only where safety requires it, as at a parallel call.
   The following example adapts the Rust example of Section 1 into Capybara. The closure logSize
reads v.size, so it captures v read-only and has type () ->{v.rd} Unit:
 val v = new Buffer(1, 2, 3)
 val logSize = () => println(v.size) // : () ->{v.rd} Unit
 logSize()
 v.push(4)
 logSize() // ok
 runParallel(logSize, () => v.push(4)) // error
Calling logSize, pushing to v, and calling logSize again all type-check: the three run in sequence,
and nothing interferes. Capturing types record that logSize has a reference to v, but do not reject
the first two uses. Only the last line is rejected, where logSize and the write to v run in parallel and
form a read/write conflict at v: separation is enforced when concurrency makes it matter. Where
Rust rejects the program for the alias that logSize retains, Capybara rejects only the interfering use.
This permissiveness matters for adoption: existing Scala code aliases pervasively, and a discipline
that strictly restricts aliasing would be infeasible to adopt.
2.3   Read-Only Capabilities
Consider the following example, where two parallel operations read from the same buffer:
 runParallel(() => println(buf.size), () => println(buf(0)))
Both closures use buf, but only for reading, so they are data-race-free.
   To accept such programs, Capybara introduces read-only capabilities. A capturing type carries a
permission that limits what its value may be used for. It is written as a prefix qualifier on the type,
as in ro Buffer^{...}. The permission ro restricts a reference to Buffer’s read-only operations:
 val f1r: ro Buffer^ = f1
 f1r.size           // ok, a non-mutating operation
    f1r.write("Hello") // error, write is not permitted through f1r
f1r is a read-only view of f1, exposing its read-only methods but not its mutating ones. By default,
a capability has read-write permission: every Buffer type seen so far omitted the qualifier. A read-
write reference (Buffer^) may be used wherever a read-only one is expected (ro Buffer^), but not
the reverse. In our Scala 3 implementation, the qualifier is never written but inferred (Section 6.1).
   The permission on a type constrains what a value may do. Capture sets instead record how a
capability is used. Concretely, a capture set tags each of its elements with an access mode, which
is either read-only or read-write. We write a read-only use with the suffix .rd. For instance, the
closure () => f1.size calls a read operation of f1, so it has the capturing type () ->{f1.rd} Int.
   Separation checks treat two read-only uses of the same capability as non-interfering, a principle
familiar from fractional permissions [13], so the snippet type-checks. A read-only use concurrent
with a read-write one still conflicts.
2.4     Always Consume Your Capabilities Fresh
Recall the two calls to alloc from before: each returned a fresh capability. Freshness is a global
property. A fresh capability is aliased by nothing, so it is separate from anything else in the
program. Capybara records this guarantee in the capture set with the special element fresh, as in
Buffer^{fresh}. The element appears only in the result type of a function, as in alloc’s signature
() -> Buffer^{fresh}: it states that every call returns a fresh capability.
   There are two ways to obtain a fresh capability. The first is to create one outright: a constructor
can return its newly allocated resource as fresh, since nothing in the program could alias it yet.
   The second is to consume an existing capability. A parameter marked consume disables every other
reference to its argument, so a reference returned by the call may be treated as fresh.
    // Merging two buffers is more efficient if we can reuse the allocated memory
    def merge(consume a: Buffer^, consume b: Buffer^): Buffer^{fresh} =
      if a.size <= b.freeSize then b.prepend(a.toSeq)
      else a.append(b.toSeq)
    val f1 = alloc()
    val f2 = alloc()
    val fn = () => f2.write("hello")
    val f = merge(f1, f2)
    f1.read() // error, f1 was consumed
    fn()       // error, f2 was consumed
The call merge(f1, f2) consumes both buffers, so any later use of f1 or fn is rejected. With f1 and f2
disabled, nothing can reach the buffers through them, so the capability returned as f is fresh: the
implementation of merge can freely assume that no other aliases exist for its two arguments, and
return one of them exactly as if it had just been created.
   Consuming a capability is allowed only when it is fresh. For instance, a parameter typed Buffer^
is separate but not fresh: the caller may still hold other references, so consuming it is rejected.
    def buildStr(acc: Buffer^): Unit =
      acc.append("Hello, ")        // ok: reading and writing acc is allowed
      val res = merge(acc, alloc()) // error: acc cannot be consumed
The parameter grants full read-write access, so the append succeeds. But merge would consume
acc, and buildStr received acc as an argument that other code may still alias. Only a capability the
function owns, one freshly created or passed under consume, may be passed to merge.
   The three disciplines of this section are analogous to Rust’s three kinds of references. An owned
value is a fresh capability: f returned by merge above owns its buffer. Only owned capabilities may be
consumed, which is the counterpart of a move. A mutable borrow &mut Buffer is a tracked read-write
alias, e.g. g: Buffer^{f}: it may read and write the buffer but not consume it, and it conflicts with
every concurrent use of f. A shared borrow &Buffer is a read-only view, e.g. g: ro Buffer^{f.rd}:
it may overlap with other reads, but not with writes. The disciplines differ in how exclusivity is
enforced: Rust enforces shared-xor-mutable throughout each borrow’s lifetime; Capybara tracks
aliases and demands exclusivity only at a consume or a separation check.
2.5     Capybara under the Hood
The language presented so far is a surface language that translates to a core calculus, CoreCapybara,
which gives any, ro, consume, and fresh an explicit semantics. We preview the translation informally.
  In the core, the translation of runParallel uses capture quantifiers for root capabilities and a
modal type for separation, in the style of contextual modal type theory [59]:
    def runParallel[c1 , c2 ](op1: () ->{c1 } Unit, op2: () ->{c2 } Unit): [{c1 } ⊲⊳ {c2 }] Unit
The subscripted any1 and any2 of Section 2.2 are now explicit capture parameters, which a call
instantiates with the arguments’ actual capture sets. The result is a modal type [Ψ] 𝑇 , a 𝑇 usable
only under the separation constraint Ψ, where 𝐶 1 ⊲⊳ 𝐶 2 constrains two capture sets to be separate;
to run the function, the caller must prove {c1 } ⊲⊳ {c2 }. Dually, a fresh in a result type is existentially
quantified: the result type of alloc translates to ∃𝑐. Buffer^{c}, a buffer using some fresh capability,
and binding the result unpacks the package, introducing a capture variable that nothing else in
scope can mention. Appendix C.9 gives the full translation.
   A consume parameter receives an owned capability, so its any is quantified existentially rather
than universally: the function translates to a consumer, whose argument arrives as a package and is
unpacked on entry. The signature of the merge function in Section 2.4 becomes
    def merge(a: ∃𝑐 1 . Buffer^{c1 }, b: ∃𝑐 2 . Buffer^{c2 }): ∃𝑐. Buffer^{c}
The call site types each argument at Buffer^{fresh} and packs it with its capability: merge(f1, f2)
translates to merge(⟨{f1}, f1⟩, ⟨{f2}, f2⟩). Packing consumes the witness, which disables f1 and f2.

## From §6 Case Studies

6.1 Implementation
We implemented Capybara in Scala 3 by extending its capture checker with a separation checker.
It runs after capture-set computation and enforces separation and freshness.
   The surface API uses three Scala markers: classes with tracked mutable state extend Mutable,
mutating methods are marked update, and consuming methods consume:
    class Counter extends Mutable:
      private var count: Int = 0
      update def inc(): Unit = count += 1
      def get: Int = count
      consume def finalize(): Int = count
   With explicit receivers, the markers correspond to the modes of Section 3. inc takes its receiver
at the default read-write permission, inc : ∀(this : Counter ∧ {any}) Unit. get takes it read-only at
ro Counter ∧ {ro any} and is callable through read-only views. finalize takes it at consume mode,
finalize : ∀(consume this : Counter ∧ {any}) Int: a call consumes the receiver and kills its aliases.
   The read-only qualifier ro of Section 2.3 does not appear in Scala syntax. Instead, the checker
infers permissions from capture sets, which we call mode inference. A type whose capture set is
in read-only mode is itself read-only: Counter^{any.rd} is understood as ro Counter ∧ {ro any}. A
read-only capture set of a Mutable type cannot be widened to a read-write one, as this would turn a
read-only view into a read-write reference.
   Separation and consume checking follow the root-based scheme of Section 3.3. The checker
resolves every capture set to its peaks, the compiler’s term for roots (Section 2.2). Two read-only
peaks may overlap; an overlap in which one side writes is an error. For consume, the checker
maintains a set of killed peaks: a consume call adds the peaks of its argument, and any later expression
using one is rejected.
6.3   Fearless Concurrency
6.3.1 Structured Parallelism. The library combinator runParallel of Section 2.2 provides data-race-
free structured parallelism: it runs its two argument functions on separate threads, requires their
capture sets to be separate, and suspends the caller until both return, so the concurrent computations
join before it does.
   As an example, a parallel quicksort uses a primitive that splits a Mutable array into two halves:
 class Array[T] extends Mutable:
   update def splitAt(mid: Int)(f: (Array[T]^, Array[T]^) => Unit): Unit
splitAt passes the two halves of the receiver to f as two array views. Their types carry distinct anys,
so f may treat the halves as separate.
    A parallel quicksort runs its two recursive calls concurrently:
    def quickSort[T](arr: Array[T]^, ord: (T, T) ->{any.rd} Boolean): Unit =
      if arr.len > 1 then
        val middle = partition(arr, ord)
        arr.splitAt(middle): (left, right) =>
          runParallel(() => quickSort(left, ord), () => quickSort(right, ord))
The closures capture left and right read-write. They share ord, whose capture set {any.rd} contains
only read-only capabilities, so it can safely run in parallel with itself.
6.3.2 Fork-Join Parallelism. Fork-join concurrency spawns a computation that outlives the expres-
sion starting it: the new thread runs until it is joined, possibly never. Conceptually, spawning f runs
runParallel(f, rest) against the rest of the program; since rest is unbounded, nothing the spawned
closure captures may ever be used again, so the parameter is marked consume:
    def spawn(consume f: () => Unit): ThreadHandle
A common use case is concurrent request handling in a server:
    trait Server:
      def start(address: String) =
        os.listen(address) // open a TCP server
          .onRequest((consume req: Request^) => spawn(() => handleRequest(req)))
      def handleRequest(r: Request^): Unit
Each request is handled on a thread of its own. The onRequest callback takes ownership of its request
(consume req), and spawn consumes the handler closure together with the request it captures.
