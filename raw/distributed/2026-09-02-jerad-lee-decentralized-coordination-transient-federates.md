# Decentralized Coordination in LF: Timing Correctness and Transient Federate Support

> Source: https://doi.org/10.1109/LES.2026.3729918 (PDF: https://ieeexplore.ieee.org/stampPDF/getPDF.jsp?tp=&arnumber=11676219)
> Collected: 2026-12-06
> Published: 2026-09-02 (IEEE Embedded Systems Letters, accepted author version, early access; CC BY 4.0)

_Note: Open-access PDF converted with pdftotext. Repeated page header/footer lines and the reference list are removed. Figure text is garbled by extraction._

---

JOURNAL OF LATEX CLASS FILES, VOL. 14, NO. 8, AUGUST 2021

1

Decentralized Coordination in LF: Timing
Correctness and Transient Federate Support
Chadlia Jerad and Edward A. Lee

Abstract—Distributed cyber-physical systems increasingly demand peer-to-peer operation to avoid single-point-of-failure bottlenecks in centralized coordination. However, extending deterministic semantics to decentralized systems where federates
dynamically join and leave remains open. This paper extends
our prior work on transient federates in Lingua Franca (LF) to
decentralized coordination, which eliminates the central RunTime Infrastructure (RTI) as the time arbiter. We analyze
the interactions between timing constructs in decentralized LF
federations, characterize the conditions under which a transient
federate may safely join a running federation and validate both
experimentally. A key finding is that the join protocol shifts most
coordination work from the RTI to the joining federate itself.
Index Terms—Distributed Systems, Real-time Systems, Reactor
Model, Reconfiguration, Decentralized Coordination.

I. I NTRODUCTION
ISTRIBUTED cyber-physical systems increasingly demand coordination architectures that are simultaneously
deterministic, real-time, and resilient to structural changes at
runtime, requirements that are difficult to satisfy.
A foundational result framing this challenge is the CAL
theorem [1], a quantitative generalization of Brewer’s CAP
theorem [2]. Rather than treating network partitioning as a
binary property, Lee et al. replace the “P” in CAP with
L, a numerical measure of apparent latency, and establish
a relationship between three quantities: inconsistency C̄ (the
timestamp interval over which replicas may disagree), unavailability Ā (the physical time elapsed between a request
and its response), and apparent latency L: as apparent latency
increases, either inconsistency or unavailability or both must
also increase. The CAP theorem is recovered as the limiting
case L → ∞. The CAL theorem parametrizes a continuous
design space between two canonical coordination strategies.
Centralized coordination bounds C̄ at the cost of unbounded
Ā under partitioning: consistency is preserved, availability
is sacrificed, while decentralized coordination can bound Ā
at the cost of unbounded C̄ under partitioning: availability
is preserved, consistency is sacrificed. Both are formalized
and implemented in the Lingua Franca (LF) coordination
language [3], where apparent latency L aggregates network
latency, clock synchronization error, and computation time.
This paper focuses on decentralized coordination in LF
programs, called federations. LF defines maxwait and
absent_after, which are the explicit parameters through
which a designer controls Ā. The deadline construct operates at a different level. It is a correctness predicate on

D

Chadlia Jerad is with ENSI, University of Manouba, Manouba, Tunisia
(e-mail: chadlia.jerad@ensi-uma.tn).
Edward A. Lee is with the University of California, Berkeley, U.S.A (email: eal@berkeley.edu).

reaction initiation. Though sounding simple at first glance,
these constructs become challenging to reason about once one
considers how they interact and shape behavior.
So far, decentralized LF assumes the federate set is fixed.
Transient federates relax this: they may join, leave, and re-join
the federation at runtime without halting the system or violating the determinism guarantees of the remaining federation.
Jerad and Lee [4] introduced transient federate support for
centralized LF coordination, where a dedicated RTI mediates
logical time advancement. This paper addresses the same problem under decentralized coordination. This setting introduces
new difficulties. Without mechanisms to maintain semantic
invariants across topology changes, decentralized coordination
either admits causality violations or blocks indefinitely, both
degenerate corners of the CAL tradeoff.
This paper makes the following contributions. First, we
provide a basis for reasoning about the interactions between
federates’ decentralized timing construct values, showing how
their combined effect determines timing correctness at each
connection and how violations manifest as Safe to Process
(STP) errors by construction (Sec. III). Second, we extend
this analysis to transient federates, characterizing the timing and liveness conditions that must hold across federation
topology changes to preserve determinism under the CAL
theorem (Sec. IV). We ground both contributions in a concrete
distributed sensor fusion based example (Sec. II), and validate
both experimentally in Sec. V. Sec. VI concludes.
II. D ECENTRALIZED SFWT S YSTEM IN LF
This section illustrates LF through SFWT (SensorFusionWithTransience), a decentralized system structured after an
error-state extended Kalman filter: a nominal state, propagated at high frequency from nonlinear dynamics (here, an
Inertial Measurement Unit, IMU), and an error state, tracked
separately to capture small deviations (drift) that correct the
nominal state when available. In SFWT, an IMU produces the
nominal state at federate i, and a LiDAR rangefinder produces
the correcting observation at federate l. A Fuse federate f
integrates both into a pose estimate, a Control federate c
acts on that estimate, and a Persistence federate p stores
l’s calibration across its joins and leaves, as well as pose logs.
Fig. 2 shows the resulting LF program graph: five federates,
each executing as a separate OS process (indicated by the
cloud icon), connected by directed, named ports.
Fig. 1 gives key parts of the corresponding source. A
reactor (e.g. IMU) is a unit of encapsulated state and
named input/output ports; a reaction, depicted in the
graph by a chevron, is an atomic handler triggered by a port,

JOURNAL OF LATEX CLASS FILES, VOL. 14, NO. 8, AUGUST 2021

1 target C {coordination: decentralized}
2 reactor IMU(period: time = 25 ms) {
3 // Declarations (I/O, state, timer)
4 reaction(t) -> out {= ... =}
5}
6 reactor Persistence {
7 // Declarations (I/O, state, timer)
8 reaction(join) -> calib {= ... =}
9 reaction(pose) {= ... =}
10 }
11 reactor LiDAR(period: time = 200 ms) {
12 // Declarations (I/O, state, timer)
13 reaction(startup) -> join {= ... =}
14 reaction(calib) {= ... =}
15 reaction(t) -> out {= ... =}
16 }
17 reactor Fuse {
18 // Declarations (I/O, state, timer)
19 reaction(imu) {= ... =}
20 reaction(t, lidar) -> pose {= ...
21 =} tardy {= /*handle*/ =}
22 }
23 reactor Control {
24 // Declarations (I/O, state, timer)

2

25 reaction(ctrl) {= ...
26 =} deadline(30 ms) {= /*handle*/ =}
27 }
28 federated reactor {
29 i = new IMU()
30 @maxwait(25ms)
31 f = new Fuse()
32 c = new Control()
33 @maxwait(10 ms)
34 p = new Persistence()
35 @transient
36 @maxwait(0)
37 l = new LiDAR()
38 i.out -> f.imu
39 l.out -> f.lidar
40 f.pose -> c.ctrl
41 @absent_after(30ms)
42 f.pose -> p.pose
43 l.join -> p.join
44 @absent_after(15 ms)
45 p.calib -> l.calib
46 }

Fig. 1. Snippet of the SFWT program.
SensorFusionWithTransience
absent_after: 15 ms

i : IMU
out
(0, 25 ms)

maxwait: 10 ms

maxwait: 0

p : Persistance
join

l : LiDAR
1
calib

join

maxwait: 25 ms
absent_after: 30 ms

f : Fuse

2

imu

3

out

1

lidar

pose

1

calib

2

c : Control
2

pose

ctrl

30 ms

(0, 200 ms)
(0, 200 ms)

Fig. 2. LF Graph of the SFWT system.

timer, or action, and reactions of the same reactor execute

in their lexical order at the same tag. This mechanism makes
concurrent firings deterministic. Federated reactors communicate with each other using (tagged) messages. A tag g is a
pair (t, m) of a metric time t and a microstep m encoding
superdense time, so two events at the same t but different m
remain logically distinct and causally ordered.
The LF runtime decides when a federate may safely advance
its logical clock to a tag g. Under centralized coordination, the
Run-Time Infrastructure (RTI) arbitrates. Under decentralized
coordination (line 1 in Fig. 1), the RTI is removed from this
loop: each federate decides locally, using its own maxwait and
absent_after contracts with each upstream peer, when to
commit to a tag. In SFWT, only l is declared transient (line 35
of Fig. 1, and green outline in the graph of Fig. 2). Its process
may be killed or relaunched at runtime, to conserve power
for example, and may rejoin later. On each join, l notifies p
(line 43 in Fig. 1), which replies with the calibration saved
from l’s previous run, so at re-joining l does not need to
recalibrate from scratch. The remaining four federates are persistent, and the system must remain operational and produce
deterministic output as l’s presence changes at runtime.
III. T IMING A NALYSIS OF THE SFWT S YSTEM
Federate f consists of two reactions. Reaction 1, denoted
as r1f , integrates each IMU sample into the pose by deadreckoning but does not send outputs. Reaction r2f , driven by
f’s own 200 ms timer, adds l’s correction, if present, and
emits the fused pose. Both reactions communicate through
shared state. But how does r2f know whether l’s correction

for that same tag is truly absent or still in transit? Firing r2f
immediately and declaring the LiDAR absent would silently
discard a concurrent but causally earlier sample (the distributed
analog of a read-after-write race). This is exactly the question
maxwait and absent_after answer.
Paladino et al. [5] and Lee [6] showed how maxwait is
a generalized mechanism for distributed time-sensitive systems. When maxwait = 0, federates advance immediately
without waiting for any inbound input, yielding asynchronous
execution (full availability, at the risk of missing in-transit
messages). When maxwait = forever, federates advance to
a tag g only when all inbound inputs are known up to tag g.
Full consistency is guaranteed, but with potentially unbounded
unavailability. When maxwait ∈ (0, ∞), federates absorb
bounded network, clock, and execution jitter while setting time
limits. We denote by mwf the maxwait value of federate f .
E.g., mwf = 25 ms means that f waits at most until physical
time t + 25ms before assuming that inputs are absent at tag
g = (t, m). In contrast, the maxwait for i and c does not
matter because everything is known when they are ready to
advance to a tag g. Reactor l has @maxwait(0), mwl = 0, but
this is effectively overridden for its only inbound connection
calib by absent_after, denoted as aal.calib
p.calib . We explain
this later.
Even a well-chosen maxwait can be violated occasionally,
e.g. the network glitches and l’s message to f arrives late.
LF calls such a message tardy: the receiving federate’s logical
time has already advanced past the message’s intended tag,
an STP violation [5]. A tardy handler, attached to f’s r2f
(line 21), runs instead of the normal body and can inspect the
message’s tardiness. Without such a body, LF logs a warning.
Maxwait controls whether to advance to a logical time.
Absent_after optionally adds additional waiting before
declaring an input absent at that advanced logical time. SFWT
uses it twice, for two different reasons. First, l and p exchange
messages in both directions at the same tag: l.join ->
p.join on every join, answered by p.calib -> l.calib.
This forms a zero-delay loop: a cycle in the connection
graph with no after delay anywhere along it. Decentralized
coordination cannot resolve such a cycle without an explicit
wait bound on at least one of its edges [6]. The aal.calib
p.calib
gives that bound: l waits at most 15 ms for its calibration
before proceeding uncalibrated, rather than blocking indefinitely. @absent_after(forever) would be the consistencypreferring alternative, but at the cost of l delaying starting
if p is slow or absent. Second, f.pose -> p.pose carries
@absent_after(30 ms), adding additional waiting time to
p’s maxwait of 10 ms. Without it, the program had a structural
tardy problem: f may legitimately use its full 25 ms maxwait
waiting on l before firing r2f and emitting pose, but p’s default
10 ms bound is shorter than that. Consequently, on every cycle
f uses it, p would already have advanced past the tag and
flagged the arriving pose as tardy. Raising the connection’s
bound to 30 ms, 5 ms above f’s maxwait, removes the STP
violation of r2p by construction, assuming the 5 ms budget
covers the execution time of r2f , plus the communication cost.
Reactor c’s reaction r0c has a deadline of 30 ms (denoted
c
as dr0 , line 26 in Fig. 1). It constrains the initiation (in physical

JOURNAL OF LATEX CLASS FILES, VOL. 14, NO. 8, AUGUST 2021

time) relative to logical time, decoupling timing correctness
from execution duration. If this bound is violated, LF invokes a
user-defined deadline handler in place of the nominal reaction
body, thus enabling graceful degradation. Unlike maxwait,
absent_after, and tardy, which are specific to federated
execution, deadline applies to centralized and non-federated
LF programs as well. It differs fundamentally from a relative
deadline in classical real-time scheduling theory [7], where a
deadline constrains completion relative to job arrival.
It is worth noting that the specific values of the timing
constructs assigned in the SFWT example are not the only
combination that yields correct timing behavior: under the
stated assumptions, any assignment satisfying the stated relationships at every connection, and bounding the end-to-end lag
c
within dr0 , will also deliver a structurally sound system. This
observation suggests the existence of equivalence classes of
configurations over the same design, all guaranteeing correctness while potentially differing in latency, resource usage, or
robustness to jitter. Characterizing these classes and exploring
the tradeoffs is left for future work.
IV. S UPPORTING T RANSIENT F EDERATES IN
D ECENTRALIZED C OORDINATION
How can timing determinism survive federates joining,
leaving, and re-joining at runtime, as l does in SFWT? With
no shared state, correctness rests entirely on the timing of
exchanged messages.
A. Requirements for Decentralized Transient Support
Jerad and Lee [4] identified five requirements (Req. #1–#5)
governing transient federate support under centralized coordination. We now state the requirements for the decentralized
case as a self-contained list. Req. #D1 says that logical time
chases physical time. Formally, ∀e ∈ Σ, τt (e) ≤ ϕ(e), where
Σ is the set of events, and ϕ and τt map each event to the
physical and logical time, respectively, at which it occurred.
Req. #D2 says that clocks are synchronized with bounded error
E. Req. #D3 is stated as a safety invariant on tag advancement.
When federate f advances to tag g, no message with tag < g
from any upstream peer may still arrive at f unprocessed,
and f will send no further messages with tag < g to any
downstream peer. Violation of the first condition is precisely
what triggers an STP violation at the receiver.
We relate now this list to the centralized requirements
of [4]. Req. #D1 and #D2 carry over unchanged respectively
to Req. #1 and Req. #2. Req. #D2 remains necessary since
maxwait subsumes the clock error E into its budget, see
Sec. III). Req. #3–#5, which concern RTI-mediated tag advancement signals, have no counterpart. The underlying intent,
however, survives in the form of Req. #D3. Under centralized
coordination it is enforced exactly by the RTI’s grant protocol;
under decentralized coordination, it is enforced only up to
the maxwait bound. This is why SFWT overrides p’s default
bound through aap.pose
f.pose (Sec. III). A connection bound that is
smaller than the sender’s actual wait violates Req. #D3 every
time that wait is used in full.

3

B. Absence Handling Under Decentralized Coordination
In decentralized coordination, each federate advances its
logical clock autonomously, based only on its own maxwait
contract, without consulting the RTI.
1) Upstream Peers of a Transient Federate: When a transient federate f is absent, its upstream peers detect the missing
socket connection and simply stop sending: no message is
queued or buffered. This matches the semantics of Jerad and
Lee [4]: an absent transient federate neither sends nor receives
messages during its absence, and these absent intervals are
well-defined with respect to logical time. In SFWT, this is p:
its only output to l, calib, fires solely in response to l’s own
join message, so when l is absent it simply never fires: no
message is ever queued for a vanished destination.
2) Downstream Peers of a Transient Federate: Let fo be a
downstream peer of a transient federate f (i.e. f sends to fo ).
How fo behaves while f is absent depends on mwfo , repeating
the three maxwait regimes of Sec. III (0, finite, ∞):
f
• mw o = 0: fo advances immediately at every tag, never
waiting on f . Whether f is present or absent makes no
difference to fo ’s execution
f
f
• mw o ∈ (0, ∞): fo waits up to mw o physical time units
past each logical time g before declaring the input from f
absent and advancing. Without transient support, when f
is absent, fo exhausts this wait on every single tag, paying
a fixed overhead of mwfo each cycle. The system stays
live, but the overhead is often avoidable. With transient
support, once fo notices f has no active connection, it can
skip the remaining wait as soon as every other connected
input port has delivered its value for the current tag. This
is a latency optimization, not a correctness requirement.
In SFWT, f is exactly this case (mwf = 25 ms): while l
is absent, f does not pay the full 25 ms wait every 200 ms
cycle before proceeding on dead-reckoning alone.
f
• mw o = ∞: fo waits indefinitely for input from f at
every tag. Since f produces nothing while absent, and
without transient support, fo blocks forever, a liveness
violation, not merely lost performance. Here, skipping the
wait once all other connected ports have delivered is not
an optimization but a correctness requirement: without
transient support, the federation deadlocks the moment
any transient federate goes absent.
C. Effective Joining Time
In the centralized case of [4], establishing the effective start
tag g of a joining transient federate f requires the RTI to
take the maximum of all pending grant signals and all intransit message tags, work the RTI must do on f ’s behalf.
In decentralized coordination, this computation moves almost
entirely to f itself; the RTI’s role after registration is limited
to advertising IP addresses and port numbers between f and
its peers, and, in one case, adding a small offset to g. We
describe the join protocol in the order it executes.
1) Connecting Downstream Peers: Every federate, transient
or not, must locate the federates it sends messages to before
it can start. It repeatedly requests their IP address and port
from the RTI until each one is available, then opens a direct

JOURNAL OF LATEX CLASS FILES, VOL. 14, NO. 8, AUGUST 2021

connection to each. If f is persistent, this is all that is needed:
the federation start time is decided once every persistent
federate has connected to its downstream peers and reported
its local physical time to the RTI, which then broadcasts
the maximum (plus a fixed offset) as the start time. If f
is transient, the same downstream connection step happens,
but each downstream peer fo attaches its current tag go to
the connection acknowledgment. From these, f computes a
candidate effective start tag gj :



gj = max ϕ(j), 0 , max go + 1 microstep , (1)
fo

where ϕ(j) is f ’s physical time at the moment of joining.
Taking one microstep past every downstream peer’s current
tag guarantees that f ’s logical start tag lies strictly past each
downstream peer’s current tag, thus satisfying Req. #D3.
2) Connecting Upstream Peers: If f also has upstream
peers (federates that send messages to f ), the RTI adds a fixed
offset δ to gj that covers network latency and broadcast delay,
then sends the augmented gj together with f ’s connection
credentials to every upstream peer. The value of δ, typically
derived from the RTI-to-peer round-trip bound and the clocksynchronization error E, is configurable at compile time to
accommodate different deployment environments. After the
connection is established, each upstream peer will only forward a message to f once that message’s tag is ≥ gj . By
Req. #D1 and Req. #D2, gj lies in each upstream peer’s future
at the moment it is received, so Req. #D3 is preserved.
3) Starting: Once f has received acknowledgment from the
RTI confirming that all upstream peers have been notified of
gj , it begins execution at tag gj .
This is simpler than the centralized case, where establishing
gj requires the RTI to inspect pending grants and in-transit
messages across the federation. Here, f computes its own join
tag, leaving to the RTI the only decision to add δ. Beyond the
join instant, the maxwait mechanism takes over and absorbs
ordinary running-time coordination delay.
V. I MPLEMENTATION AND VALIDATION
The mechanisms of Sec. IV are implemented in
the C and Python targets of LF and shipped in
release 0.13. The SFWT example is available in
lf-lang/playground-lingua-franca#165. Fig. 3 shows
a recorded trace of l re-joining the running federation, rendered with fedsd, the LF trace visualizer. The three steps
of Sec. IV-C are directly observable. We measure the join
cost: the physical time from l’s first connection request on
its second join to its startup firing, minus δ = 1 s. Over
20 runs on a Core i5, it is 1.199 ± 0.094 ms under nominal
load and 2.596 ± 1.40 ms under stress-ng. Supporting the
timing correctness claims of Secs. III and IV, we perturb
one parameter of the baseline configuration at a time, with
l leaving and re-joining. Table I shows that each change
produced the predicted behavior.
VI. C ONCLUSION AND F UTURE W ORK
This paper has addressed two interrelated challenges in
decentralized LF federations. First, we described informally

4

i

f

RTI

l

p

IMU data @ (4.850 s, 0)
Step 1: Connect to outbound peers, and collect their current tags

connection request
acknowledgement
advertise ip adr/port

setup
tag negotiation
data
commit to a tag

request ip adr/port(f)
request reply
connection request
current tag(f) = (4.850 s, 0)
request ip adr/port(p)
request reply

connection request
current tag(p)=(4.800 s, 0)
Step 2: Compute the effective start tag of l, notify inbound peer

proposed tag = (4.8667 s, 0)
downstream l connected
effective_start_tag = (5.8667 s, 0)
connection request
acknowledgement
δ = 1 s elapses

Step 3: l starts at tag (5.8667 s, 0)

l commits to tag (5.8667 s, 0)

join message
p commits to tag (5.8667 s, 0)
calibration data

IMU data @ (5.875 s, 0)

Fig. 3. Adapted visualization of the recorded trace of l re-joining the running
SFWT federation. Vertical lines are federates; time flows downward.
TABLE I
O BSERVED BEHAVIOR UNDER DIFFERENT CONFIGURATIONS OF SFWT
Configuration

Observation & Comment

Baseline
c
dr0 : 30 → 25 ms
mwf : 25 ms → ∞

No violations
Repeated deadline violation of r0c on l re-join
STP violation at r2p + STP and deadline violation at r0c on l re-join
Transitory STP violation at r2f on l re-join
No violations
Transitory STP violation at r2p on l re-join

aal.calib
p.calib : 15 → 5 ms
aal.calib
p.calib : 15 → 30 ms
aap.pose
f.pose : 30 → 20 ms

how maxwait, absent_after, tardy, and deadline interact to determine timing correctness at each connection,
showing that STP violations are structural consequences of
misconfigured wait bounds. Second, we extended prior work
on transient federates, identifying the conditions under which
a federate may safely join a running decentralized federation
with reduced RTI-mediated negotiation. The SFWT example
demonstrates both contributions, with a LiDAR federate leaving and re-joining at runtime. Our implementation validates the
