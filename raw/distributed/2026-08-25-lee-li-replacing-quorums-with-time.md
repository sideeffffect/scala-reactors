# Replacing Quorums with Time for Fault-Tolerant Distributed Systems

> Source: https://doi.org/10.1109/LES.2026.3726683 (PDF: https://ieeexplore.ieee.org/stampPDF/getPDF.jsp?tp=&arnumber=11666953)
> Collected: 2026-12-06
> Published: 2026-08-25 (IEEE Embedded Systems Letters, accepted author version, early access; CC BY 4.0)

_Note: Open-access PDF converted with pdftotext. Repeated page header/footer lines and the reference list are removed._

---

Replacing Quorums with Time
for Fault-Tolerant Distributed Systems
Edward A. Lee and Shulu Li
EECS, University of California, Berkeley
Berkeley, CA, USA
eal@berkeley.edu, shulu@berkeley.edu

Abstract—Distributed systems often achieve fault tolerance by
waiting for a quorum of replicas to agree before committing
a non-commutative operation. This paper argues for a timingbased approach, where a fault is defined as a timing violation
rather than a node failure. We use the resettable counter of
Zhao and Haller as a running example: a system in which a
shared vector counter forms a CRDT, but an occasional reset
is not commutative and requires consensus. We present two implementations in the Lingua Franca coordination language. The
first reaches consensus by counting acknowledgments. Requiring
unanimity results in deadlock when a node fails; a majority
quorum restores progress but admits inconsistencies that a node
cannot detect on its own and that may persist. The second
schedules a reset at a fixed logical time in the future using
the maxwait mechanism, processing events in timestamp order
around that point. This second approach is more deterministic,
bounds the time to respond to a reset, defines failure precisely
as a timing violation, and excludes slow or failed nodes from the
consensus while allowing them to detect their own failure and
recover.
Index Terms—fault tolerance, quorums, logical time, Lingua
Franca, CRDTs, maxwait

I. I NTRODUCTION
Distributed systems need to be tolerant to node failures,
variability in network delay, and failures in network connectivity (partitioning). Real applications, however, require
consistency (or, if all nodes are required to agree, consensus);
nodes must agree on some aspects of the state of the system.
Otherwise, the system is not a distributed system but rather
a collection of independent nodes. Consistency is hard to
maintain in the presence of node failures and network delays.
The FLP (Fischer, Lynch, and Paterson) impossibility theorem [1] states that in an asynchronous system, it is impossible
to achieve consensus if even one node fails. This is true even
if messages are delivered reliably to non-failing nodes. Here,
“asynchronous” means that there is no bound on the time it
takes for a message to be delivered and that there are no
synchronized clocks (ruling out timeout). But synchronized
clocks are becoming ubiquitous in distributed systems [2]. And
what does it mean for a node to fail? A computer crashing
is indistinguishable from a node that is slow or experiencing
network problems. Hence, node failure is a timing property,
so ruling out timing-based approaches makes little sense.
The well-known CAP theorem [3] states that if the network
is partitioned, the system can only be consistent or available,
but not both. In other words, if consensus (a global consistent

state) is the goal, then availability must be sacrificed. Here,
“availability” is again a timing property: how long does it
take for a system to respond to a request? If the response
must be based on a consistent state, then a partitioned network
makes the response impossible in bounded time. The CAL theorem [4] generalizes this with a quantitative tradeoff between
Consistency and Availability that depends on Latency, where
latency is the sum of network Latency, clock synchronization
Error, and eXecution time (LEX). As LEX increases, either
inconsistency or unavailability must increase.
Here, “failure” means that a node does not respond to
requests in a timely manner, regardless of the cause. A faulttolerant system, therefore, is one that can achieve consensus
among all nodes that respond in a timely manner. Moreover,
a node that fails to respond in a timely manner, if it remains
operable, must detect its own failure and recover.
One way to achieve such tolerance is to limit the agreedupon data to CRDTs (conflict-free replicated data types) [5].
CRDTs are data structures that are updated using operations
that are Associative, Commutative, and Idempotent, ACID
2.0 [6] (the ‘D’ is for ‘distributed’). However, they achieve
only “eventual” consistency. There is no bound on the time it
takes to converge to a consistent state.
A widely used example of a CRDT is a vector counter. N
nodes each maintain a vector of length N , one element per
replica. Each node can increment its own element. When it
does so, it broadcasts the updated vector to all other nodes.
When a node receives a vector, it merges it with its own
by element-wise maximum, an associative and commutative
operation. Such a CRDT is called a state-based CRDT or
CvRDT [7]. A system using such a CRDT is fault-tolerant.
Any node that eventually receives all updated vectors will
eventually converge to the same state. But it is this “eventually” that is the problem. If inputs do not stop arriving, there
is no point in time at which any node can know that it is in a
consistent state (that it has achieved atomic consistency). Even
CRDTs leave a gap when a non-commutative op is needed.
II. E VENTUAL AND ATOMIC C ONSISTENCY
Few applications can use pure CRDTs. Most applications at
least occasionally need atomic consistency, where assurance of
consistency (or consensus) among the nodes is required before
proceeding. Eventual consistency is not sufficient because an
eventually consistent system may actually never be consistent,

and, in any case, there is no way to ascertain whether a given
view of the state is actually consistent.
Zhao and Haller [7] define replicated data types that unify
eventual consistency with observable atomic consistency. They
claim that a resettable counter represents a broad class of
problems where a CRDT works for most normal operations,
but it needs to be combined with a non-commutative operation.
For their resettable vector counter, the system occasionally
needs to reset the counter to zero. Reset is a non-commutative
operation. To maintain consistency, all nodes must agree on
which increments precede the reset and which follow it.
There are many applications that require occasional noncommutative operations. In collaborative editing of documents,
for example, a classic CRDT application, participants will occasionally want to agree on a frozen version of the document.
Systems with modes of operation or dynamic reconfiguration
may need to agree on when to make mode changes. Systems
that create recovery logs may need consistent log entries.
Figure 1 shows a Lingua Franca [8] implementation of the
resettable counter.1 This federated program has a bank of N
nodes, each with a local copy of the vector counter (N = 3
in the figure). Each node has two inputs and two outputs.
The out output broadcasts the current vector counter to all
nodes, including itself. The rst_out output broadcasts a
reset request to all nodes. The broadcasts go over physical
connections, so timestamps are discarded. Decentralized coordination is used, the maxwait parameter [9] is set to 0, and
tardy inputs are handled identically to normal inputs, so the
Node reactors are not synchronized in any way. They handle
inputs as soon as they are received and in nondeterministic
order, as done in Zhao and Haller’s implementation [7].
Each Node reactor in the bank maintains a local copy of
the vector counter and has two modes. In INCREMENTING
mode, reaction 1 handles local user commands that come as
textual input from the UserInput reactor. A user command
i increments the node’s count and broadcasts the updated
vector. A command r broadcasts a reset request, transitions
to QUEUEING mode, and sets the resets_received state
variable to zero. Reaction 2 handles incoming vector updates
from other nodes. It merges the incoming vector with the
node’s own vector by element-wise maximum. Reaction 3
handles incoming reset requests from other nodes. It transitions
to QUEUEING mode, broadcasts a rst_out event, and sets
the resets_received state variable to a count of the
number of simultaneous reset requests received.
In the QUEUEING mode, reaction 4 handles local user commands. Reset requests are ignored because a reset is already in
progress. Increment commands are queued to be handled after
the reset; to queue them, the reaction simply increments its
entry in a shadow vector counter called q_count. Reaction 5
handles incoming vector updates from other nodes by merging
them with its shadow vector counter q_count by elementwise maximum. Reaction 6 handles reset messages from other
nodes and looks like this:
1 Find the full code at https://github.com/lf-lang/playground-lingua-franca.

ResettableCounterZH
maxwait: 0

Node
INCREMENTING
text
rst_inp

rst_inp

text

text

rst_out

3

inp

UserInput

out

1

rst_out

2
text

rst_inp

rst_inp

QUEUEING

inp
text
inp

rst_inp

out

4
5
6

out

3

Fig. 1. Lingua Franca implementation of the nondeterministic resettable
counter inspired by Zhao and Haller [7].

reaction(rst_inp) -> out, reset(INCREMENTING) {=
count = sum(1 for port in rst_inp if port.
is_present)
3
if count > 0:
4
self.resets_received += count
5
if self.resets_received == self.N:
6
# Apply the queued increments.
7
self.count = self.q_count
8
out.set(self.count)
9
INCREMENTING.set()
10 =} tardy # Handle tardy inputs normally.
1
2

It is the most complex reaction in the program, written in
Python. This reaction iterates over channels of the rst_inp
input port and increments the resets_received state
variable for each present port. When the number of resets
received equals N , the node knows that all other nodes are
in the QUEUEING mode, and hence a consensus has been
reached. The reaction then resets the vector to zero, applies
the queued increments, broadcasts the updated vector, and
transitions to the INCREMENTING mode.
This resettable counter achieves consensus if no node fails
and all messages are eventually delivered. However, the consensus reached is nondeterministic in a strong sense: it is not
a function of the inputs. Which increment commands precede
the reset and which follow it are determined by accidents
of timing and message delivery order. Moreover, it is not
fault-tolerant. If any node fails after a reset is initiated, the
system will deadlock. At least some nodes will be stuck in
the QUEUEING mode, waiting for the failed node to respond.
One common solution towards making such a system faulttolerant is to use a quorum of nodes to reach consensus rather
than requiring unanimity. Reaction 6 above can easily be modified to wait for N/2+1 resets to be received before proceeding

ResettableCounterLF
maxwait: 0

Node
UserInput
rst_inp

text

3

inp

out

1

rst_out
L

2

4

before that time arrives. In the code below, the reset time is set
to lex in the future, where lex is a parameter that defaults
to 100 ms. The value of lex should be selected based on the
desired response time of a reset request balanced against the
expected network delay. The reset is actually executed at twice
lex in the future to allow for the propagation of user inputs
that are timestamped before the reset time.
The code implementing this handling of user input is:
reaction(u.text) -> out, rst_out, rst_action {=
if u.text.value[0] == "i":
3
if lf.time.logical() >= self.rst_time:
4
self.q_count[self.bank_index] += 1
5
out.set(self.q_count)
6
else:
7
self.count[self.bank_index] += 1
8
out.set(self.count)
9
elif u.text.value[0] == "r":
10
t = lf.time.logical() + self.lex
11
if t < self.rst_time:
12
self.rst_time = t
13
self.apply_rst = self.rst_time + self.lex
14
rst_action.schedule(self.lex * 2)
15
rst_out.set(self.rst_time)
16 =}
1
2

3

Fig. 2. Time-based resettable counter.

with the reset. However, this introduces a problem. Suppose
that node 1 initiated a reset which was then acknowledged
by node 2. Nodes 1 and 2 are now in the QUEUEING mode
and have a 2-out-of-3 quorum, so both will perform a reset
and transition to the INCREMENTING mode. Suppose that
node 3 has not yet received the reset request from node 1 and
has incremented its own counter and broadcast the updated
vector. Nodes 1 and 2 will apply node 3’s update after the
reset, but node 3 will apply it before the reset. Node 3 has no
way of knowing now that it is in an inconsistent state. Worse,
this inconsistency can persist indefinitely. Recovery will only
occur after nodes 1 or 2 broadcast their own state, at which
point node 3 can detect that those nodes saw its increment
after the reset.
To fix this problem, one approach is to resort to a centralized
solution, electing a leader node that will coordinate the reset.
This could be done using Raft [10] or Paxos [11]. This
solution adds enormous complexity, offers no bounds on
the time it takes to reach consensus, and remains strongly
nondeterministic. Using time offers a cleaner solution.
III. T IME -BASED R ESETTABLE C OUNTER
Figure 2 shows a more deterministic, fault-tolerant alternative. This solution bounds the time it takes to respond to
a reset request and clearly defines a fault to be a timing
violation. Moreover, any node that fails, if it remains operable
or recovers, can detect that it has failed to participate in the
reset and can rejoin the consensus. This solution uses the
timing features of decentralized coordination in Lingua Franca.
To stick as closely as possible to the original implementation, the nodes use a maxwait of 0, so they process inputs
as soon as they are received and in nondeterministic order,
thereby taking advantage of the ACID 2.0 properties of the
vector counter. But the messages are timestamped, and the
nodes use the timestamps. When a reset occurs, the goal is
a consensus on the timestamp of the reset. All user inputs
with timestamps earlier than the reset timestamp are processed
before the reset, and all inputs with timestamps later than or
equal to the reset timestamp are processed after the reset.
When a node receives a reset command from the user, it
proposes a reset time that is sufficiently in the future to allow
for the propagation of the reset request to all non-failing nodes

If the timestamp of an i command is greater than or equal to
the reset time, then the increment is applied not to the regular
count vector, but rather to a shadow count called q_count.
Otherwise, it is applied to the regular count vector.
When a user requests a reset, the node sets the rst_time
state variable to the proposed reset time and broadcasts this
reset time to all nodes. It also schedules a rst_action to
be executed at twice lex in the future. Reaction 2 implements
the reset and restores rst_time to its default, forever:
reaction(rst_action) {=
if self.apply_rst == lf.time.logical():
3
self.count = self.q_count
4
self.q_count = [0] * self.N
5
self.rst_time = FOREVER
6 =}
1
2

If the users at two nodes request resets close to each other
in time, then it is possible for both nodes to schedule reset
actions for different times. The earlier of these will win. To
ensure this, reaction 3 looks like this:
reaction(rst_inp) -> rst_action {=
for i, port in enumerate(rst_inp):
3
if port.is_present and self.bank_index != i:
4
if port.value > lf.time.logical():
5
if port.value < self.rst_time:
6
t = port.value - lf.time.logical() +
self.lex
7
rst_action.schedule(t)
8
self.rst_time = port.value
9
self.apply_rst = port.value + self.lex
10
else:
11
print(f"FAULT: Reset request too late!")
12
self.count = [0] * self.N
13 =} tardy # Handle tardy inputs normally.
1
2

When it receives a reset request from another node, it checks
the proposed reset time against its own rst_time state
variable. If the proposed reset time is earlier than the node’s
own rst_time, then it schedules a reset action for the earlier
time and sets the rst_time state variable to the earlier time.

Reaction 2, therefore, will ignore its triggering event if the
logical time does not match the scheduled reset time. This
effectively cancels any later reset request. If a node receives a
reset request for a time that is later than its own rst_time,
it ignores it.
Note in the code above that the reaction handles tardy
inputs normally. The rst_inp inputs may not be handled
in timestamp order, but the time value carried in the payload
is the critical information.
Finally, reaction 4 handles vector update inputs:
reaction(inp) {=
for i, port in enumerate(inp):
3
if port.is_present and self.bank_index != i:
4
if lf.time.logical() < self.rst_time:
5
# merge into count
6
else:
7
# merge into q_count
8 =} tardy {=
9
... see explanation below.
10 =}
1
2

It merges the incoming vector with either the node’s regular
count vector or its shadow count vector by element-wise
maximum. If the input is not tardy, then it is being handled
in timestamp order relative to the rst_action triggering
reaction 2, and hence the current logical time governs whether
the input should be merged before or after the reset.
If the input is tardy, the situation is more complicated.
Some event (a user input or the reset action) with timestamp
greater than that of the incoming message has already been
processed. The tardy handler checks the intended timestamp of
the input. If it is before rst_time, then the input was meant
to be processed before the reset (or there is no pending reset).
We must check whether the intended timestamp is before
apply_rst, the latest reset time. If it is, then a fault has
occurred. The merge should have occurred before the reset,
but did not. This fault should be handled in an applicationspecific way; in our code, we simply ignore the input.
If the intended timestamp is after rst_time, then it is
meant to be processed after the reset; we merge into count
or q_count depending on whether the reset has been applied.
The two fault detection cases (reactions 3, 4) are triggered
only when the assumed LEX is exceeded. The case in reaction
4 means that the node performed a reset without having
achieved the consensus value of the vector counter before the
reset. The case in reaction 3 means that the node processed a
user input before a reset that should have been processed after
the reset. In both cases, the node quickly recovers.
This time-based approach is more deterministic in the sense
that, when the LEX timing requirements are met, the consensus value of the vector counter before the reset is a function
of the timestamped inputs. If a user requests a reset at time t,
then all increments with timestamps less than t + lex will be
processed before the reset, and all increments with timestamps
greater than or equal to t + lex will be processed after the
reset. Only if the timing requirements are not met does the
program become nondeterministic. In any case, the reset is
executed within bounded time, thereby ensuring availability

at the expense of a possible inconsistency that occurs (and is
detected) only if timing requirements are not met.
IV. C ONCLUSION
We give two approaches to fault tolerance for a distributed
system that mixes commutative operations with an occasional
non-commutative one. Using a resettable counter as a running example, we show that the classical approach forces
an uncomfortable choice. Requiring unanimity is not faulttolerant, since a single failed node can deadlock the system.
Relaxing to a majority quorum restores availability but admits
inconsistencies that a node cannot detect on its own and that
may persist indefinitely. Repairing this with a leader-election
protocol using Raft or Paxos adds substantial complexity,
provides no time bound on reaching consensus, and leaves
the result strongly nondeterministic.
In our time-based approach, the non-commutative operation is assigned a time to occur such that all nodes that
are operating within clearly stated timing bounds achieve
consensus. The time bounds are based on LEX, the sum
of communication latency, clock synchronization error, and
execution time. When the timing requirements are met, the
program is more deterministic, bounds the time to respond to
a reset, and defines a failure to be a timing violation.
