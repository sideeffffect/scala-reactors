# SHIM: A Deterministic Model for Heterogeneous Embedded Systems (Edwards & Tardieu, EMSOFT 2005)

> Source: https://www.cs.columbia.edu/~sedwards/papers/edwards2005shim2.pdf
> Collected: 2026-12-02
> Published: 2005-09

_EMSOFT'05, September 19-22, 2005, Jersey City, NJ, pp. 37-44. A journal version appeared in IEEE Trans. VLSI Systems 14(8):854-867, August 2006. Text extracted with `pdftotext`. Note: the paper uses only "deterministic"/"determinism"; "determinate" does not occur. Its "deterministic" is the Kahn sense (outputs and channel histories fixed by inputs, independent of scheduling)._

## Abstract

Typical embedded hardware/software systems are implemented using a combination of C and an HDL such as Verilog. While each
is well-behaved in isolation, combining the two gives a nondeterministic model whose ultimate behavior must be validated through
expensive (cycle-accurate) simulation.

We propose an alternative for describing such systems. Our SHIM
(software/hardware integration medium) model, effectively Kahn
networks with rendezvous communication, provides deterministic
concurrency. We present the Tiny-SHIM language for such systems
and its semantics, demonstrate how to implement it in hardware
and software, and discuss how it can be used to model a real-world
system.

## 1. Introduction (excerpts)

The third characteristic of SHIM—determinism—is more controversial. While nondeterminism has its place in models of unpredictable systems (e.g., lossy communication systems such as the
Internet), we believe that it is wrong for specification languages
because it makes the already-very-difficult question of functional
verification that much harder.

Systems are invariably validated using simulation. Although simulation provides advantages such as scaling, its Achilles' heel is its
need of appropriate stimulus. While the simulation of deterministic models suffer from this problem, nondeterministic models are
worse because not only do they require the right stimulus, but since
the simulator makes nondeterministic choices, even the right stimulus may not flush out bugs.

Nondeterministic models reduce the assurance a simulator provides from "the system will do that given this stimulus" to "the
system could do that given this stimulus." Such a weak guarantee
seems unacceptable. We believe it is no accident that the two most
widely-used computational models—single-threaded software and
synchronous digital logic—are deterministic.

Determinism also has advantages for formal verification. By reducing the number of possible behaviors the system can exhibit,
determinism reduces the computational burden. [...]

A reviewer correctly noted that these systems' environments are
often nondeterministic and raised the question whether determinism in the model was as important as we make it out to be. We
believe it is: the number of behaviors that need to be considered
grows as the product of the number of behaviors of the environment and the number of behaviors of the system, since the two run
concurrently. For a deterministic system, this number reduces to the
number of behaviors of the environment.

## 2. The SHIM Model

A system in the SHIM model consists of concurrently-running sequential processes that communicate exclusively with rendezvous
through fixed, point-to-point communication channels. This is a restriction of Kahn's networks [18] that uses a style of communication inspired by Hoare's CSP [14].

The processes in SHIM can be described in a classical imperative
way (i.e., think of them as C functions or Java methods). They do
not communicate through shared variables. All processes execute
concurrently and their relative execution speeds are undefined, i.e.,
they execute asynchronously. [...]

THEOREM 1. The sequence of symbols transmitted over each
channel is deterministic.

Proof Follows from SHIM systems being a restriction of Kahn networks. First, interpret the system as a Kahn network (i.e., treat the
communication channels as unbounded buffers and make the write
operations non-blocking). Next, for each channel in the system,
introduce a second "acknowledge" channel going in the opposite
direction. After each receive operation, send on the acknowledge
channel. Similarly, after each send operation, add a receive on the
acknowledge channel. This receive forces the send to be blocking,
just as in our model. Under this transformation, the processes compute continuous functions of their inputs and hence are deterministic since this augmented system fits Kahn's model.

COROLLARY 1. The sequence of states visited by each process
is deterministic.

Proof The states are determined by the structure of the machine
and the data values transmitted on each channel, both of which are
deterministic.

### 2.1 Rationale

Above, we discussed our rationale for wanting determinism: it
greatly simplifies system validation using either simulation or formal techniques. Thus, we felt that nondeterministic models such as
CSP [14] or Petri nets [24] were unsatisfactory.

## 3. (Tiny-SHIM semantics, excerpt)

To guarantee determinism, we require each channel to have a
unique reading process and a unique writing process, an easily-checked syntactic constraint. While such a restriction is stronger
than necessary for determinism—that (sync) has no choice of which
processes may communicate is enough—more liberal rules would
require a more costly analysis.

## 7. Related work (excerpts)

Another troubling aspect of handshake circuits is their inclusion
of arbiters, which break the determinism of the model. While certainly adding to the expressiveness of the model, arbiters make
simulation substantially more difficult. [...]

### 7.1 CSP

SHIM differs from Hoare's CSP [14] primarily in its focus on determinism. Like Hoare, we use a rendezvous model of communication in which two communicating processes can only advance when
they synchronize, which has the advantage of simple semantics yet
can easily model more flexible (and complicated) buffered communication. Hoare's processes also block when waiting for communication, but our insistence that a process may only block on a single
channel is fundamental to guaranteeing determinism.

### 7.4 Synchronous Models

Synchronous models [3] are also concurrent and deterministic.
While attractive, these models place a bigger scheduling burden on
a designer and thus tend to be better-suited for lower-level models. [...]
