# System Capybara: Tracking Capabilities for Separation and Freshness (Extended Version) (Xu, Bračevac, Pham, Zhao, Odersky), arXiv:2607.09383

> Source: https://arxiv.org/abs/2607.09383 (HTML: https://arxiv.org/html/2607.09383; PDF: https://arxiv.org/pdf/2607.09383v1)
> Collected: 2026-12-19
> Published: 2026-07-10 (arXiv v1, cs.PL, extended version; submitted by Yichen Xu)

Condensed full text of the main paper (§1–§9) from the PDF via pdftotext, with appendix headings.
Prose is verbatim or close paraphrase; code examples are verbatim; typing rules are restated in
prose (the PDF math does not survive text extraction). Running heads, page numbers and the
reference list are dropped. The paper does not mention Scala's safe mode
(`language.experimental.safe`), a "Project Capybara", compiler flags or a Scala version number. It
cites the nightly reference pages "Capture checker" and "Separation checking"
(https://nightly.scala-lang.org/docs/reference/experimental/capture-checking/separation-checking.html).
An earlier excerpt file for the same paper: `raw/scala/2026-07-10-arxiv-system-capybara-separation.md`.

Authors: Yichen Xu, Oliver Bračevac, Cao Nguyen Pham, Yaoyu Zhao, Martin Odersky (all EPFL).

## Abstract

Substructural type systems give strong static control over aliasing. Examples include uniqueness,
separation, and borrowing. How can such control be brought to established languages whose
programming models rely on higher-order abstraction, unrestricted aliasing, and pervasive sharing?
We study this problem in the context of Scala. We show how to retrofit these guarantees selectively
instead of globally: ordinary code keeps Scala's usual aliasing discipline, while stronger guarantees
can be enforced where they matter.

Our starting point is Scala's capture checking, whose treatment of capabilities is inspired by the
object-capability tradition: capabilities are ordinary values, and capture sets record, in a value's
type, which capabilities the value may use. We develop System Capybara, which adds a selective
alias-control layer to this mechanism. By tracking separation, consumption, freshness, and read-only
access for capabilities, Capybara recovers key reasoning principles from substructural and
ownership-based disciplines without global invariants.

We give a type-preserving translation from the surface calculus Capybara to CoreCapybara, a core
calculus extending System Capless, the earlier foundation for capture checking. The translation uses
quantifiers for capture polymorphism and freshness, and constraint-indexed modal types for
separation. We prove a semantic soundness result for the core calculus in Lean 4 and derive type
safety, memory safety (no use-after-free or double-free), immutability of read-only computations,
and data-race freedom for well-typed programs. Finally, we implement Scala 3's new separation
checker, which brings higher-order separation reasoning about effects, capabilities, and resources to
ordinary Scala, including fearless concurrency.

## §1 Introduction

Alias control underlies memory safety, deterministic resource management and data-race freedom.
Rust gets it by making exclusivity part of the whole programming discipline; that is hard to
retrofit where sharing is pervasive. Rust example that is safe but rejected:

```rust
let mut v = vec![1, 2, 3];
let log_length = || println!("{}", v.len()); // borrows v
log_length();
v.push(4);
// error: cannot borrow `v` as mutable
log_length();
// ...because this later read still borrows it
```

"The borrow checker rejects the program because of the alias the closure retains, not because the
operations actually interfere." Goal: bring exclusive access and affine ownership to Scala, where
sharing stays the default; require separation or affine use only where a resource-sensitive API
needs it. Base: capturing types (capture checking); capabilities are ordinary values; effects are
bounded by the capabilities code holds; capture sets track where capabilities flow.

"What they do not yet provide is exclusive use. Capture sets record which capabilities a value may
use, but not whether access is read-only or exclusive, or whether a capability has been consumed.
For a parallel combinator, capture sets describe what each closure may touch but cannot prevent both
from writing to the same buffer."

Capybara adds: **separation** (non-interfering memory footprints, e.g. for a parallel combinator),
**read-only capabilities** (read-only uses may overlap; separation rejects an overlap only when one
side may write or consume), **consume** (affinity and ownership transfer: once consumed, all aliases
covered by it become unusable, so a consuming API can treat the capability as fresh). "Aliasing
remains permitted and tracked by default; separation, read-only access, and consumption are enforced
only where an API asks for them." Footnote: the name is a pun for "capabilities and borrowing".

The Rust example in Capybara:

```scala
val v = new Buffer(1, 2, 3)
val logSize = () => println(v.size)   // : () ->{v.rd} Unit
logSize(); v.push(4); logSize()       // ok: sequenced uses
runParallel(logSize, () => v.push(4)) // error: write overlaps read
```

In the core, implicit and explicit capture polymorphism become universal quantification;
consumption and freshness become existential capture; separation obligations become modal types
indexed by explicit constraints. Related practical systems: Linear Haskell, Swift and Mojo
ownership, OxCaml modes. Previous capture-checking work used syntactic soundness; Capybara uses a
semantic (logical-relations) model where a capture set denotes a runtime footprint (locations a term
may read, write or consume). Soundness: well-typed terms produce only traces authorized by their
footprints; with confluence this is the basis of the formal claims.

Contributions: Capybara by example (§2); the surface calculus (§3); CoreCapybara, extending System
Capless, and a type-preserving translation (§4, App. C); semantic soundness in Lean 4: type safety,
memory safety, separation, read-only immutability, and via confluence data-race freedom (§5); the
Scala 3 separation checker and case studies (§6).

## §2 Capybara by Example

### §2.1 Capturing types (recap)

`T^{x1,...,xn}` is a `T` capturing at most `x1..xn`. `() => buf.write("Hello, world!")` has type
`(() -> Unit)^{buf}`, written `() ->{buf} Unit`. Empty capture set = pure, non-empty = impure.
Lightweight effect polymorphism: `List.map` keeps its signature:

```scala
trait List[+A]:
  def map[B](f: A => B): List[B]
```

Subcapturing `{x1..xn} <: {y1..ym}` is subset plus "a variable is below what its type captures":
with `val sayHi = () => buf.write("Hello, world!")`, `{sayHi} <: {buf}`; `{} <: {sayHi} <: {buf, io}`.
The root capability `any` subsumes every capability; `A => B` means `A ->{any} B`. `map`'s result is
pure because `map` is strict. A lazy operation retains the capability:

```scala
def linesIterator(buf: Buffer^): Iterator[String]^{buf} = ...
```

`Buffer^` abbreviates `Buffer^{any}`.

### §2.2 Separating anys from anys

Capture sets track use, not separation or freshness. Every capability subcaptures `any`, so types
alone cannot show two capabilities disjoint.

```scala
def runParallel(op1: () => Unit, op2: () => Unit): Unit = ...
runParallel(() => buf.write("Hello"), () => buf.write("World"))  // data race
```

Capybara reads each `any` in a function's parameters as standing for capabilities separate from those
of the other parameters and of the function itself:

```scala
def runParallel(op1: () ->{any1} Unit, op2: () ->{any2} Unit): Unit = ...
```

(subscripts are expository; source writes plain `any`). The call above is rejected: `any1` and `any2`
both subsume `{buf}`. Separate resources are accepted:

```scala
def alloc(): Buffer^{fresh} = new Buffer
val f1 = alloc(); val f2 = alloc()
runParallel(() => println(f1.read()), () => f2.write("World"))
```

The obligation at call sites becomes a guarantee inside functions:

```scala
def updateBuffers(buf1: Buffer^{any1}, buf2: Buffer^{any2}): Unit =
  runParallel(() => buf1.append("Hello, "), () => buf2.append("World!"))
```

These `any`s are **roots**, treated as separate from every other root in scope. `fresh` of `alloc` is a
root too, a new one per call. "Roots are the minimal units of separation and freshness reasoning:
two capture sets are separate when they trace back to non-interfering roots." Roots correspond to the
quantified capture variables of the core calculus. "A capability may be shared, provided the sharing
is recorded in the types, and exclusivity is demanded only where safety requires it, as at a parallel
call."

```scala
val v = new Buffer(1, 2, 3)
val logSize = () => println(v.size) // : () ->{v.rd} Unit
logSize()
v.push(4)
logSize() // ok
runParallel(logSize, () => v.push(4)) // error
```

"Where Rust rejects the program for the alias that logSize retains, Capybara rejects only the
interfering use." Permissiveness matters for adoption.

### §2.3 Read-only capabilities

```scala
runParallel(() => println(buf.size), () => println(buf(0)))   // two reads: accepted
```

A capturing type carries a permission, a prefix qualifier: `ro Buffer^{...}` restricts to read-only
operations.

```scala
val f1r: ro Buffer^ = f1
f1r.size            // ok, a non-mutating operation
f1r.write("Hello")  // error, write is not permitted through f1r
```

Default permission is read-write. `Buffer^` may be used where `ro Buffer^` is expected, not the
reverse. In the Scala 3 implementation `ro` is never written but inferred (§6.1). Capture sets tag
each element with an access mode, read-only (suffix `.rd`) or read-write: `() => f1.size` has type
`() ->{f1.rd} Int`. Two read-only uses of the same capability do not interfere (like fractional
permissions); read-only concurrent with read-write conflicts.

### §2.4 Always consume your capabilities fresh

Freshness is global: a fresh capability is aliased by nothing. Written `Buffer^{fresh}`; `fresh` appears
only in result types. Two ways to get one: create it (constructor), or consume an existing one. A
`consume` parameter disables every other reference to its argument.

```scala
// Merging two buffers is more efficient if we can reuse the allocated memory
def merge(consume a: Buffer^, consume b: Buffer^): Buffer^{fresh} =
  if a.size <= b.freeSize then b.prepend(a.toSeq)
  else a.append(b.toSeq)
val f1 = alloc()
val f2 = alloc()
val fn = () => f2.write("hello")
val f = merge(f1, f2)
f1.read() // error, f1 was consumed
fn()      // error, f2 was consumed
```

Consuming is allowed only when the capability is fresh (owned). A parameter `Buffer^` is separate but
not fresh:

```scala
def buildStr(acc: Buffer^): Unit =
  acc.append("Hello, ")          // ok: reading and writing acc is allowed
  val res = merge(acc, alloc())  // error: acc cannot be consumed
```

Rust analogy: owned value = fresh capability; consume = move; `&mut Buffer` = tracked read-write
alias `g: Buffer^{f}` (may read/write, not consume, conflicts with every concurrent use of `f`);
`&Buffer` = read-only view `g: ro Buffer^{f.rd}`. Difference: "Rust enforces shared-xor-mutable
throughout each borrow's lifetime; Capybara tracks aliases and demands exclusivity only at a consume
or a separation check."

### §2.5 Under the hood

Core translation of `runParallel` uses capture quantifiers for roots and a modal type for separation
(contextual modal type theory style):

```
def runParallel[c1, c2](op1: () ->{c1} Unit, op2: () ->{c2} Unit): [{c1} ⊲⊳ {c2}] Unit
```

`[Ψ] T` is a `T` usable only under separation constraint Ψ; the caller must prove `{c1} ⊲⊳ {c2}`.
`fresh` in a result is existential: `alloc` returns `∃c. Buffer^{c}`; binding the result unpacks it and
introduces a capture variable nothing else can mention. A consume parameter's `any` is existential:

```
def merge(a: ∃c1. Buffer^{c1}, b: ∃c2. Buffer^{c2}): ∃c. Buffer^{c}
```

`merge(f1, f2)` translates to `merge(⟨{f1}, f1⟩, ⟨{f2}, f2⟩)`; packing consumes the witness and
disables `f1`, `f2`.

## §3 Formalizing Capybara (surface calculus)

### §3.1 Syntax (Fig. 1)

Variant of CC<:□ (capturing types) with mutability permissions, consumption and separation. Monadic
normal form (applications on variables; let-bound intermediates), so dependent result types use exact
substitution `[x := y]U`.

- Terms: variable, value, application `x y`, type application `x[S]`, capture application `x[C]`,
  memory primitives `alloc x | read x | x := y | dealloc x`, `let x = t in u`, parallel `par t1, t2`,
  `if x then t1 else t2`.
- Values: `λ(α x: T)t`, `λ[X <: S]t`, `λ[c <: B]t`, `()`, `true`, `false`.
- Mutability `m := ε | ro`; access mode `μ := m | consume`; consume mode `α := ε | consume`.
- Capture bound `B := C | m` (a concrete set or a mutability: `λ[c <: ro]t` accepts any read-only set).
- Capture `θ := x | c` (term var or capture var; `any`, `fresh` are capture variables).
- Capture set `C := {μ1 θ1, ..., μn θn}` (each element tagged with an access mode).
- Type `T := m S ^ C | S`; shape `S := ⊤ | X | ∀(α x: T)U | ∀[X <: S]U | ∀[c <: B]U | Ref[T] | Bool | Unit`.
- Context `Γ := ∅ | Γ, x: T | Γ, X <: S | Γ, α c <: B`.

Mutabilities are ordered `ro ⪯ ε` (read-only weaker).

### §3.2 Typing, subtyping, subcapturing (Fig. 2), in prose

- Subcapturing is a preorder: transitivity, union, element (set inclusion), `sc-var` (`x: m S^C ∈ Γ`
  gives `{x} <: C`), `sc-mode` (a set may be qualified to a weaker mode), `sc-ro-mono` (congruence
  under `ro`). Qualification restamps elements: `ε C = C`, `ro C = {ro θ}`, `consume C = {consume θ}`.
- Subbounding: mutability bounds ordered by ⪯ (`sb-mode`); `sb-kind`: a set of kind m is below bound m.
- Typing judgment `C; Γ ⊢ t : T`: t evaluates to a T with **use set** C (capabilities exercised).
  `var`: `{x}; Γ ⊢ x : m S ^ {x}`. `readonly`: `{ro x}; Γ ⊢ x : ro S ^ {ro x}` (formalizes `.rd`).
  `sub`: subsumption.
- Root instantiation: `C[any ⇝ D] = (C \ {μ any}) ∪ μ D`; likewise for `fresh`. "any universal and
  instantiated by the caller, fresh existential and witnessed by the function body."
- `abs`: abstracting `λ(α x: T)t` binds a new capture variable `c` (`α c <: ε`) and checks the body
  with `x : T[any ⇝ {c}]`; if `α = consume` the body is also charged `{c, consume c}`. Lambdas have empty
  use set; the body's use set becomes the function's capture annotation.
- `app`: for `x y`, y must have type `T[any ⇝ D]` with D **access-only** and `Γ ⊢ D ⊲⊳ |callee type|`
  (D separated from the callee's **spine capture set**). Use set `{x, y}`.
- `consume-app`: for a consume-mode function, D must also be consumable, and `consume D ⊲ {x}`
  (consuming the argument sequenced before using the callee); use set `{x,y} ∪ D ∪ consume D`.
- `fresh`: a variable declared at `T[fresh ⇝ D1..Dn]` may be typed at T (widening concrete sets to
  fresh) when the Di are access-only, consumable and pairwise disjoint; charges `D ∪ consume D`. This is
  how `merge` returns an argument at `Buffer^{fresh}`.
- `let`: `let x = t in u` binds x at `T[fresh ⇝ {c1}..{cn}]` with new consumable capture vars, one per
  `fresh` in t's type; requires `C1 ⊲ C2` (sequential composition) so nothing t consumes is used in u.
- `tabs/tapp/cabs/capp`: type and capture abstraction/application; `capp` requires the instantiating
  set to be access-only and separated from the callee's footprint, and charges it.
- Curried precision: `λ(z1:Unit) λ(z2:Unit) a z2` has type `∀(z1:Unit) (∀(z2:Unit) Unit) ^ {a}`: the
  outer arrow is pure. Hence the check uses the spine:
  `|⊤| = |X| = |Bool| = |Unit| = {}`, `|m S ^ C| = ⌊C⌋ ∪ |S|`, `|∀(x: m S ^ C)U| = ⌊C⌋ ∪ (|U| \ x)`,
  `|∀[X <: S']U| = |S'| ∪ |U|`, `|∀[c <: B]U| = |U| \ c`, `|Ref[T]| = |T|`; `⌊C⌋` drops `any`/`fresh`.
  "(abs) and (cabs) type a function body treating its parameter as separate from the rest of the
  function. Checking the argument against the whole spine is what makes that assumption good at every
  later application."
- Subtyping: refl, trans, tvar, top; type/capture functions contravariant in bounds, covariant in
  bodies. **Term functions are invariant in their domains**: the body treats the parameter's capture
  set as a separation assumption; narrowing would strengthen it behind the function's back (η-expand
  instead). `capt` keeps the permission m fixed: subtyping never turns read-write into read-only; only
  `readonly` on a variable occurrence and `sc-mode` weaken.
- Capability kinding `Γ ⊢ C : m`: kind `ro` = only read-only uses; every set has kind ε (`k-rw`);
  `ro C : ro` (`k-ro`); `c <: ro ∈ Γ` gives `{c} : ro` (`k-imm`); closed under union and subcapturing.

### §3.3 Separation and consume (Fig. 3), in prose

- **Separation** `Γ ⊢ C1 ⊲⊳ C2`: trace both sets to roots (`sep-sc`: separate a set above in
  subcapturing), symmetric, decompose unions, empty separates from everything. Leaves: `sep-root`
  (two distinct capture-variable roots, any modes, are separate) and `sep-ro` (two sets of kind ro are
  separate).
- **Disjointness** `C1 # C2`: separation without `sep-ro` (two read-only views of one capability are
  separate but not disjoint). Used by `fresh` to keep witnesses apart.
- **Sequential composition** `C1 ⊲ C2` (can a computation using C1 run before one using C2?):
  "reads and writes end with the first computation, but a consumed capability stays gone". Trace C1 to
  roots; an access-only part is harmless (`seq-access-only`); a consuming part must be separated from
  C2 (`seq-sep`).
- **Access-only**: every root is tagged with a mutability, not consume. **Consumable**: every root is
  declared with consume mode (`con-root`). Witnesses that instantiate `any`, `fresh` or a capture binder
  must be access-only: hiding a consume inside a capture variable would make the kill invisible.
- Worked example (Fig. 4): `let f1 = alloc() in let f2 = alloc() in let g = rp f1 in g f2`. `let` gives
  distinct consumable roots c1 ≠ c2. `rp f1`: spine of rp empty, trivial. `g : (∀(op2: X ^ {any}) Unit) ^ {f1}`.
  `g f2` requires `{f2} ⊲⊳ {f1}`: `sc-var` resolves to roots, `sep-root` separates them. Passing the same
  resource twice needs `{f} ⊲⊳ {f}`, which no rule derives.

### §3.4 Mutable state and parallelism (Fig. 5)

- `alloc x : Ref[T] ^ {fresh}`, use `{x}`; the receiving let names the cell by a consumable capture var.
- `read x : T`, use `{ro x}`, accepts either permission.
- `x := y : Unit`, needs read-write permission, use `{x}`.
- `dealloc x : Unit`, needs `{x}` consumable, use `{consume x}`; sequencing then keeps the dead
  reference out of reach.
- `par t1, t2 : Unit` with use `C1 ∪ C2` requires `Γ ⊢ C1 ⊲⊳ C2`: "two computations may run in parallel
  exactly when separation certifies that their capabilities do not interfere."
- `if` standard; use `{x} ∪ C1 ∪ C2`.

## §4 The core calculus CoreCapybara

Variant of System Capless (existential capture types), MNF. "separation becomes modal types,
freshness existential capture types, and read-only views reader values." Delta syntax (Fig. 6):

- Terms add consumer application `x t`, `unlock x` (written with a key symbol), unpack
  `let ⟨c1..cn, x⟩ = t in u`. Values add reader `ro x`, modal `[Ψ, Φ] t`, pack `⟨C1..Cn, x⟩`, consumer
  lambda `λ(⟨c, x⟩ : ∃c. T) t`.
- Consume mode adds `killed`. Capture bound `B := C | ⊤`.
- Shapes add consumer `∀(⟨c, x⟩ : ∃c. T) E` and modal `[Ψ, Φ] E`.
- Existential type `E := T | ∃c1..cn. T`. Separation context `Ψ := C1..Cn`; mode context
  `Φ := C1 : m1, ..., Cn : mn`. Context may contain locks `[Ψ, Φ]`.

§4.1: capture binding is access-only, consumable or killed (killed only during typing). Subcapturing
also resolves access-only capture variables to their bounds and forgets `ro`.

§4.2 Modals and separation. Separation leaves: `sep-ro`; `sep-consumable` (distinct consumable
capture variables are separate; replaces surface `sep-root`); `sep-lock` (entries of a lock's Ψ in
context are pairwise separate; `(C : m) ∈ Φ` bounds C's kind). `lock` types the body under the
assumptions; `unlock` eliminates the modality when `Γ |= [Ψ, Φ]` (`sat`: every pair of distinct Ψ
entries separated, every Φ kind holds). "Locks make surface separation checks compositional. A
translated function assumes that its parameter is separate from the function's footprint; each call
discharges that assumption at an unlock".

§4.3 Consume, freshness, existentials. Kill: `Γ ⊖ C` marks every consumable root of C killed; killed
variables can be neither accessed nor consumed. Core `let` types the continuation in `Γ ⊖ C1`. `pack`
consumes pairwise-disjoint, access-only, consumable witnesses and hides them behind existential
variables (core disjointness drops `sep-lock`: disjointness never rests on modal assumptions).
`unpack` binds witnesses as fresh consumable variables and records a freshness lock
`[({c1..cn}, C2), ∅]` separating them from the continuation's charge. `consumer` binds the witness as a
consumable root; `consumer-app` sequences argument consumption before access to the consumer.

§4.4 References and readers. `alloc x : ∃c. Ref[T] ^ {c}`. `reader`: from `x : Ref[T] ^ C`,
`ro x : ro Ref[T] ^ {ro x}`. Memory operations need accessible (non-killed) references.

§4.5 Dynamic semantics. Heap cells `H(l) ::= v | ref l' | ref† l'` (value, live reference, dead
reference). MNF lifts every intermediate value into its own heap cell. Steps emit traces of events
`ro l | ε l | alloc l | dealloc l`. `s-drop` leaves a dead cell; access and deallocation need a live
cell, so use-after-free and double-free get stuck. Parallel: `par [C1, C2] t1, t2` steps a branch
only if its trace is authorized by its footprint (`τ ⊳ C`: access needs a sufficient mode; dealloc
needs `consume l`; alloc grants `{ε l, consume l}`) and `C1 ⊲⊳ C2` holds at locations (`l1 ≠ l2` or both
`ro`). Footprints grow with allocated cells. Sequential restriction `↠seq` runs the right branch only
after the left finishes; big-step `⇓τ` follows that schedule.

## §5 Metatheory (mechanized in Lean 4)

§5.1 Logical model (Fig. 7): a capture set denotes a footprint `F⟦C⟧_H` over heap locations (a ref
cell contributes itself, a stored value the footprint recorded at lifting; mode restamps). Types
denote predicates over answers relative to a world (store typing Σ, heap H), step-indexed by k
(Kripke worlds; extension preserves store typing and stored values; a ref cell may change content and
die but not revive). Functions: the body is judged in every future world for every argument, within
budget R0 of its capture annotation, requiring captured cells to be live. Existential packages need
pairwise disjoint witness footprints. Expression denotation: evaluates to a value of the type while
accessing only locations in budget R (`τ ⊳ R`), safe within k reads. The model constrains sequential
runs; confluence extends it to interleavings. Semantic typing quantifies over worlds and environments
in which distinct consumable capture variables denote disjoint footprints. Footnote: "The Lean 4
mechanization was developed with AI assistance. It is used to do proof engineering work." App. B.9:
"All results are proved in full. The development contains no unproven obligations."

§5.2 Theorems.
- **5.1 Fundamental**: `C; Γ ⊢ t : E` implies `C; Γ |= t : E` (one compatibility lemma per rule).
- **5.2 Type soundness**: a well-typed term with an initial heap providing its context's
  capabilities never gets stuck.
- **5.3 Memory safety** (corollary): no use-after-free; each allocation freed at most once.
- **5.4 Immutability**: if a well-typed closed program has a use set of kind ro, every run to an
  answer leaves every initial cell unchanged in content and liveness (allocating new cells allowed).

§5.3 Separation and concurrency.
- **5.5 Separation**: `Γ ⊢ C1 ⊲⊳ C2` implies the footprints are non-interfering in every world.
- **5.6 Standardization** (needs only well-formedness, no typing): any run to an answer has a
  sequential run with an equivalent trace (`≃`: same per-location sequence of accesses and
  deallocations, ignoring cells the trace allocated).
- **5.7 Confluence**: two runs from a well-formed state can be joined up to a permutation of locations,
  with equivalent traces and equal read counts; two runs that reach answers reach the same heap and
  answer up to renaming of fresh locations. "Confluence makes scheduling unobservable in well-typed
  runs, yielding data-race freedom."

§5.4 Translation. Two type translations: plain `⟦T⟧` for domains (no fresh there) and result
`⟦T⟧∃ = ∃c1..cn. ⟦T⟨fresh ⇝ {c1}..{cn}⟩⟧` for covariant positions. A function type
`A = (∀(x: T)U) ^ C` becomes `∀[c★ <: ⊤] ∀(x: ⟦T⟨any ⇝ {c★}⟩⟧) ([Ψ_A, Φ_A] ⟦U⟧∃) ^ W_A ^ ⟦C⟧`, with lock
`Ψ_A = ({c★}, ⟨R_A⟩)` (parameter separate from each root the arrow's own annotation and domain reach;
those roots pairwise separate). "The lock is shallow ... a separation that a nested closure relies on
lives in the nested arrow's own lock, paid where that arrow is eliminated." Three binder forms, with
`f : Ref[Bool] ^ {c}`:

```
⟦(∀(x: ⊤ ^ {any}) Unit) ^ {f}⟧ = ∀[c★ <: ⊤] ∀(x: ⊤ ^ {c★}) ([Ψ, ∅] Unit) ^ {c★, c} ^ {f},   Ψ = ({c★}, {c})
⟦(∀[c' <: ro] Unit) ^ {f}⟧    = ∀[c' <: ⊤] ([Ψ, Φ] Unit) ^ {c', c} ^ {f},   Ψ = ({c'}, {c}), Φ = ({c'} : ro)
⟦(∀(consume x: ⊤ ^ {any}) Unit) ^ {f}⟧ = ∀(⟨c★, x⟩ : ∃c★. ⊤ ^ {c★}) ([Ψ, ∅] Unit) ^ {c★, consume c★, c} ^ {f},
                                        Ψ = ({c★, consume c★}, {c})
```

Application translates to `let x1 = x[⟦D⟧] in let x2 = x1 y in unlock x2`; the unlock pays the
separation premise of `app`. `(fresh)` occurrences become packs, fresh-carrying lets unpacks,
`(readonly)` occurrences reader values. **Theorem 5.8 (Typability preservation)**: surface typing
implies core typing of the translation with a use set covered by the translated one. Hence type
soundness, memory safety, immutability and data-race freedom transfer to Capybara.

## §6 Case studies

### §6.1 Implementation

"We implemented Capybara in Scala 3 by extending its capture checker with a separation checker. It
runs after capture-set computation and enforces separation and freshness." Three markers: classes with
tracked mutable state extend `Mutable`; mutating methods are `update`; consuming methods `consume`:

```scala
class Counter extends Mutable:
  private var count: Int = 0
  update def inc(): Unit = count += 1
  def get: Int = count
  consume def finalize(): Int = count
```

`inc : ∀(this: Counter ^ {any}) Unit` (read-write receiver); `get` takes `ro Counter ^ {ro any}` and is
callable through read-only views; `finalize : ∀(consume this: Counter ^ {any}) Int` kills receiver
aliases. **Mode inference**: `ro` is not Scala syntax; a type whose capture set is read-only is itself
read-only: `Counter^{any.rd}` means `ro Counter ^ {ro any}`. A read-only capture set of a `Mutable` type
cannot be widened to a read-write one. The checker resolves every capture set to its **peaks** (the
compiler's term for roots). Two read-only peaks may overlap; an overlap where one side writes is an
error. For consume it keeps a set of killed peaks: a consume call adds the argument's peaks; any later
expression using one is rejected.

### §6.2 Mutable builder of immutable data structures

Immutable lists are pure: no separation constraint, freely shared.

```scala
trait ListBuilder[T]:
  update def append(item: T): Unit
  consume def complete(): List[T]
```

"The update marker on append requires an exclusive, read-write reference, preventing mutable aliases
across the call. complete consumes the builder and disables later access." Freezing (cf. Pony,
Project Verona):

```scala
def freezeBuffer(consume buf: Buffer^): Buffer^{} = ...
```

Result `Buffer^{}` is untracked and freely shareable; safe because the parameter is consumed and mode
inference makes the empty capture set read-only mode.

### §6.3 Fearless concurrency

6.3.1 Structured parallelism: `runParallel` runs its two functions on separate threads, requires
their capture sets separate, and joins before returning.

```scala
class Array[T] extends Mutable:
  update def splitAt(mid: Int)(f: (Array[T]^, Array[T]^) => Unit): Unit

def quickSort[T](arr: Array[T]^, ord: (T, T) ->{any.rd} Boolean): Unit =
  if arr.len > 1 then
    val middle = partition(arr, ord)
    arr.splitAt(middle): (left, right) =>
      runParallel(() => quickSort(left, ord), () => quickSort(right, ord))
```

The halves carry distinct `any`s, so `f` may treat them as separate. Both closures share `ord`, whose
capture set `{any.rd}` is read-only, so it can run in parallel with itself.

6.3.2 Fork-join: a spawned computation may outlive its starter. Spawning f is conceptually
`runParallel(f, rest)` with unbounded `rest`, so nothing the closure captures may be used again:

```scala
def spawn(consume f: () => Unit): ThreadHandle

trait Server:
  def start(address: String) =
    os.listen(address) // open a TCP server
      .onRequest((consume req: Request^) => spawn(() => handleRequest(req)))
  def handleRequest(r: Request^): Unit
```

"The onRequest callback takes ownership of its request (consume req), and spawn consumes the handler
closure together with the request it captures."

## §7 Discussion (limitations, verbatim where quoted)

- Formal scope: "We do not define a separate semantics for the surface calculus or prove semantic
  preservation. The calculi omit Scala features such as classes, variance, exceptions, and concrete
  array layouts." "We do not relate the compiler implementation formally to the declarative calculi,
  nor prove checker completeness or rule decidability." The calculi model only structured parallelism
  (both branches join). "In Scala, APIs such as spawn consume a closure whose thread may outlive the
  call. The checker enforces consumption, but the thread's behavior and synchronization primitives are
  outside the formal model."
- Selective enforcement: "A capability may be consumed only through a fresh, dominating reference, as
  in external uniqueness. A component of a shared structure therefore cannot be consumed directly.
  APIs for such structures must expose operations such as builders, freezing, or disjoint splitting."
  Annotation cost on existing capture-checked code not measured. "Synchronized sharing still requires
  specialized or trusted APIs."
- Why semantic proof: consumption makes contexts non-monotonic (`Γ ⊖ C1`), dead cells stay in the heap.
  Semantic typing is more expressive than syntactic rules, e.g. the following is not syntactically
  well-typed but is semantically:
  `(a: Ref^, b: Ref^) => if a ne b then par (a := 0), (b := 1)`.
- Higher-order store is supported (refs may hold closures and refs); `let a = alloc x in let b = alloc a`
  gives `b : Ref[Ref[T] ^ {a}] ^ {c_b}`. Cyclic reference graphs are not expressible (a reference may
  only contain earlier-allocated references); future work.
- Path-dependent capabilities: the calculi have no path selection. "The Scala 3 checker treats
  capabilities as paths and resolves them by prefix coverage: a covers a.b, while siblings a.b and a.c
  are treated as separate." DOT-based extension is future work.
- Why relational modalities: separation must be invariant under currying; reachability types were
  considered and rejected (formalize only unary application). "Both the calculus and the Scala checker
  handle the full application spine, so f(a, b) and f(a)(b) enforce the same separation." Surface stays
  modality-free; the translation computes every lock and unlock.

## §8 Related work (summary)

Capture checking (Scala 3, exception safety, spores); Degrees of Separation (relative per-binding
constraints, confluence for fork-join) — Capybara instead defines separation through roots, without
per-binding declarations, and adds freshness, consume, read-only and a semantic account. Ownership
and uniqueness (Rust, Swift, Mojo, external uniqueness, Mezzo, adoption and focus, tempered
domination, earlier Scala capabilities for uniqueness and actor isolation). Linear/modal retrofitting
(Linear Haskell, graded modal types, OxCaml modes; CoreCapybara uses Fitch-style locks that
discharge program-specific constraints; whether these admit a standard multimodal account is open).
Capabilities and effects (object capabilities, Wyvern, second-class values, effect handlers).
Separation logic, reference immutability, regions/Cyclone. Data-race freedom via Pony, Verona,
capability-based actors: "Separation is checked per captured capability, rather than per object graph,
actor heap, thread reservation, or region." Future: interpret Capybara in separation logic (implicit
dynamic frames), relate to Iris.

## §9 Conclusion

"Ordinary aliasing remains unrestricted; APIs require separation, read-only access, or consumption
only where needed." "We implement Capybara as the new separation checker in the Scala 3 compiler,
built on its existing capture checker. The implementation gives Scala itself Rust-style resource
safety and fearless concurrency without global ownership invariants: pervasive sharing remains the
default, and substructural constraints fit its generic and higher-order idioms."

## Appendices (headings only)

A: syntax and static semantics of CoreCapybara (follows the Lean development; "The Lean development is
the ground truth"). B: metatheory — B.1 footprints, B.2 worlds, expression relation, semantic typing,
fundamental theorem, B.7 adequacy, B.8 standardization and confluence, B.9 mechanization (modules
Denotation, Fundamental, Safety, SafetyReduce, Semantics). C: translation — capture sets, bounds and
permissions; types; contexts; terms; translation theorem; lemma stack; proof; C.9 example
`runParallel`.
