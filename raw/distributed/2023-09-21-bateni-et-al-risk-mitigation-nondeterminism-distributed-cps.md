# Risk and Mitigation of Nondeterminism in Distributed Cyber-Physical Systems

> Source: https://doi.org/10.1145/3610579.3613219 (PDF: https://dl.acm.org/doi/pdf/10.1145/3610579.3613219)
> Collected: 2026-12-06
> Published: 2023-09-21 (MEMOCODE '23, Hamburg; ACM DL online 2023-12-08)

_Note: Free-access ACM PDF fetched with headless Chrome (plain HTTP is blocked by Cloudflare), converted with pdftotext. Verbatim excerpts only; two-column extraction interleaves some figure text._

---

## Abstract and Section 1 (Introduction), excerpt

ROS and MQTT, are increasingly used in safety-critical applications such as autonomous driving, where the cost of unintended
behavior is high. The loose coordination between the components
in these frameworks gives rise to nondeterminism, where factors
such as communication timing can lead to arbitrary ordering in the
handling of messages. In this paper, we show that this problem compromises safety and complicates system design in Autoware.Auto
1.0, a popular open-source autonomous driving framework based on
ROS 2. We extend the Lingua Franca coordination language to support distributed execution, port Autoware.Auto to Lingua Franca,
and show that our solution avoids the identified problems. We assess the performance of our federated runtime implementation and
show that it is competitive for this application. We also compare
our achievable throughput to ROS 2 and MQTT using microbenchmarks and find that we can match or exceed the throughput of
those frameworks while preserving determinism.

1

INTRODUCTION

Frameworks such as the Robot Operating System (ROS) [1] and
MQTT [2, 3] are widely used in safety-critical, concurrent, and
often distributed cyber-physical applications such as autonomous
driving and industrial automation [4–6]. These frameworks are convenient, modular, and their underlying asynchronous coordination
mechanism, publish-and-subscribe (pub-sub), is easy to use and not
prone to deadlocks. This paper empirically shows that pub-sub is
ill-suited for such applications and offers an alternative, based on
the open-source coordination language Lingua Franca (LF) [7],
which is underpinned by the reactor model [8]. Reactors borrow the
best semantic features of established models of computation, such
as actors [9], logical execution time (LET) [10, 11], synchronous
reactive languages [12], and discrete event systems [13] such as
DEVS [14] and SystemC [15]. LF is polyglot in the sense that it
mixes LF syntax with target code like C or Python. LF furthers the
state of the art by making time a first-class citizen in the programming model and by enabling deterministic interactions between
multiple physical and logical timelines [7].
Our runtime extensions for federated execution are realized
in C to achieve efficiency and make them available to the C and
Python targets of LF. Applications remain modular, just like ROS
and MQTT, allowing independent processes to be deployed to distributed embedded hardware. Lingua Franca enables predictable
coordination between software components by using explicit logical time semantics that aligns with physical time. Our approach is
realistic about the inability to perfectly control timing and to perfectly synchronize clocks. It is also realistic about the unavoidability
of faults, where parts of a distributed system may independently fail.

CCS CONCEPTS
• Computing methodologies → Distributed programming
languages; • Computer systems organization → Embedded
and cyber-physical systems.

KEYWORDS
Distributed systems, Deterministic models, Languages, Real-time
and embedded systems

Permission to make digital or hard copies of part or all of this work for personal or
classroom use is granted without fee provided that copies are not made or distributed
for profit or commercial advantage and that copies bear this notice and the full citation
on the first page. Copyrights for third-party components of this work must be honored.
For all other uses, contact the owner/author(s).
MEMOCODE ’23, September 21–22, 2023, Hamburg, Germany
© 2023 Copyright held by the owner/author(s).
ACM ISBN 979-8-4007-0318-8/23/09.
https://doi.org/10.1145/3610579.3613219

1


MEMOCODE ’23, September 21–22, 2023, Hamburg, Germany

Bateni et al.

Our emphasis is on detecting timing faults and enabling application
logic to react to them. We do not require real-time network services
such as TSN [16] nor real-time operating system services, but our
implementation can benefit from them to reduce the frequency of
faults, to reduce latencies, or to increase throughput.
We start with an open-source self-driving car application called
Autoware.Auto and identify subtle problems that arise due to the use
of ROS’s pub-sub coordination fabric. We then port Autoware.Auto
to LF, demonstrating that it is equally convenient, modular, and
easy to use, and that ROS apps are not hard to convert. We show
that some of the identified problems disappear and that previously
undetectable faults caused by violations of timing requirements
become detectable, enabling the addition of application logic for
dealing with such faults.
LF uses logical time to provide deterministic concurrency, and
our runtime preserves the deterministic semantics across nodes in a
distributed system, thereby achieving better repeatability than pubsub. LF aligns its logical timeline with measurements of physical
time to facilitate real-time interactions with sensors and actuators.
Our distributed runtime preserves this alignment, but now with a
multiplicity of physical clocks that measure time imperfectly. LF
supports asynchronous injection of external events, and once a
logical time has been assigned to such events, their handling is
deterministic. We show that this determinism does not incur a significant performance cost on three test platforms, a PC, an NVIDIA
Jetson AGX Xavier, and a heterogeneous two-node distributed embedded system.
For distributed embedded systems specifically, how to deal with
faults and degradations is application-dependent. If communication
latency increases, for example, some applications will require timely
reactions even with incorrect or inconsistent data, whereas for other
applications the correctness of responses is more important than
their timeliness. For example, an emergency braking system may
prefer to apply the brakes with incomplete sensor data, whereas a
car may prefer to delay entering an intersection when sensor data
is incomplete or inconsistent.
The tradeoff between timely reactions and consistency in distributed systems is fundamental and unavoidable. Brewer’s CAP
theorem [17] shows that when the network is partitioned, a system must give up consistency (agreement on shared information)
or availability (timely reactions) or both. The CAL theorem [18,
19] quantifies consistency and availability and relates them algebraically to network latency. It shows that as network latency increases, either consistency or availability or both must be reduced.
This paper gives two distributed coordination mechanisms, both
implemented in LF. One emphasizes availability over consistency,
and the other emphasizes consistency over availability when the
network fails or degrades. The first mechanism, our decentralized
coordinator, is an extension of PTIDES [20], a real-time technique
also implemented in Google Spanner [21], a globally distributed
database. This coordinator is also influenced by Lamport [22]. The
second mechanism, our centralized coordinator, is an extension of
the High-Level Architecture (HLA) [23], a distributed discrete-event
simulation standard. Our runtime adapts HLA’s techniques to make
them usable not just for simulation, but also for distributed realtime deployment where unpredictable asynchronous events are

## Section 4.1 (Startup and Shutdown) to Section 4.3 (Fault Handling)


Vehicle
Vehicle
Command

Startup. In LF, there exists a start tag 𝑔𝑠 such that all logical time-

LGSVL
Interface

lines for all reactors of a program start at 𝑔𝑠 . In non-federated LF
implementations, 𝑔𝑠 is set to a reading of a shared physical clock.
This approach does not extend well to a distributed system without
access to a shared clock, where clock synchronization is imperfect
and communication delays have to be accounted for. Instead, we
implement a distributed consensus in which, during a startup stage,
a central coordinator called the RunTime Infrastructure (RTI,
the name adopted from HLA [23]) is started. Each federate first synchronizes its physical clock with the RTI (see Sec. 4.4.3 for details).
Next, each federate reports a reading from its physical clock and
shares it with the RTI. The RTI collects a list Φ𝑔 of proposed start
times and chooses max(Φ𝑔 ) + 𝑑 as the start time for all federates,
where 𝑑 is a value chosen automatically based on measured communication delay and federation size. This becomes the start time
for each federate.

(b)

Figure 4: Multi-node inconsistency in Autoware.Auto.

the same frame of reference [29], but due to the asynchronous
communication between nodes, they typically do not.
In our experimental setup, the Behavior Planner takes an average
of 75 milliseconds to compute a new Trajectory upon receiving a
Vehicle Kinematic State. The Vehicle Kinematic State is produced with
a frequency of 30 Hz, resulting, on average, in 2.48 messages being
received at the MPC Controller for each Trajectory. As a consequence,
the latest Vehicle Kinematic State is always newer than the latest
Trajectory. Therefore, the MPC Controller attempts to transform the
last received Vehicle Kinematic State to the frame of reference of the
last received Trajectory, a costly operation that could be eliminated
if proper alignment was ensured by an underlying framework.
One could argue that transforming inputs to match the desired
frame of reference is a satisfactory solution [29]. While this may be
true for variables such as velocity, which only marginally change
over the span of a few seconds, it is not the case for variables
that encode modes and thus are subject to discrete changes. The
presence of these kinds of variables raises the potential for “mode
confusion” [30] in the control system, a situation where the system
executes invalid logic with respect to its current mode. We found
that such a scenario can also occur in Autoware.Auto.
Consider the subsystem shown in Fig. 4b. Whenever the Behavior
Planner decides to brake and start backing up into a parking space,
it notifies the MPC Controller with a Trajectory that tells it to stop
the vehicle. Simultaneously, the Behavior Planner sends the LGSVL
Interface a “reverse gear” State Command. It would be dangerous if
the vehicle interface were to attempt to change gear before reaching
a full stop. To prevent this error, Autoware.Auto uses a complicated
state machine in the LGSVL Interface that ensures that all Vehicle
Command messages are handled before performing the gear change
requested in the State Command. This needlessly clutters the application with error-prone code. It would be better for the underlying
framework to automatically provide proper alignment.

4

Startup and Shutdown

Shutdown. Deterministic shutdown is especially important in safety-

critical applications (think of an advanced autopilot system being
turned off). Since a federation is already running, the shutdown
problem can be formulated as a logical consensus. If a federate decides to stop the execution, it ceases to advance its tag and notifies
the RTI. The RTI will then ask other federates for an appropriate
final tag (which in turn causes the other federates to pause processing events). After receiving all tags, the RTI picks the maximum tag
and sends it to all federates, which will then process all remaining
events up to and including this tag and then shut down.

4.2

Advancing Logical Time

To honor the semantics of reactors, each federate must see events
in tag order and not start processing events with a tag larger than
events that could later be produced by upstream federates. In ordinary LF programs, all reactors must finish processing events with
tag 𝑔 before any reactor may start processing an event with tag
𝑔 ′ > 𝑔. Such a barrier synchronization would be very costly in a federated implementation. We instead have realized two more loosely
coupled coordination methods: centralized and decentralized.
4.2.1 Centralized Coordination. For each federate 𝑓 , the RTI keeps

track of the following information:
1. LTC 𝑓 : Logical Tag Complete. A record of the most recently
received tag from federate 𝑓 notifying the RTI that it has completed all computation and sent all outgoing messages with
that tag or less. The value of LTC 𝑓 is initially −∞, a special tag
smaller than all other tags.
2. NET 𝑓 : Next Event Tag. This is the most recently received tag
from a federate 𝑓 reporting the earliest event in its event queue.
If a federate’s event queue is empty, it will send ∞, a special
maximal tag. If the RTI has not received a NET message from
the federate, the value is −∞.

FEDERATION IN LINGUA FRANCA

The issues raised in Sec. 3 can be automatically avoided if the semantics of LF is honored in a multi-process or distributed setting.
However, there are several non-trivial challenges involved in making a transition from the previously implemented multithreaded
LF runtimes to multi-process/distributed ones. In this section, we
discuss the design of our main innovation, the federated runtime

5


MEMOCODE ’23, September 21–22, 2023, Hamburg, Germany

Bateni et al.

3. TAG 𝑓 : Tag Advance Grant. This is the tag most recently sent
to federate 𝑓 to permit 𝑓 to advance its current tag to TAG 𝑓 .
The value of TAG 𝑓 is initially −∞.
Each federate 𝑓 conveys the first two quantities to the RTI in a
Next Message Request (NMR 𝑓 ) message at the start of execution
and at the completion of each tag. The payload of the message is
(LTC 𝑓 , NET 𝑓 ), where LTC 𝑓 < NET 𝑓 . The very first NMR message
will carry LTC 𝑓 = −∞ because no event has been processed. The
TAG 𝑓 is sent by the RTI to each federate 𝑓 to permit it to advance
its tag. At all times, the RTI and the federates may have only partial
information, and messages conveying these quantities may be in
flight and not have been recorded.
When the RTI receives an NMR message from federate 𝑓 , it may
respond with a Tag Advance Grant (TAG 𝑓 ) message, possibly
not immediately. It may also send TAG messages to downstream
federates. Let 𝐷 (𝑓 ) be the set of immediate downstream federates
(those that receive messages directly from 𝑓 ), and let 𝑈 (𝑓 ) be the
set of immediate upstream federates (those that send messages
directly to 𝑓 ). Suppose the RTI receives an NMR message from 𝑓
with payload (LTC 𝑓 , NET 𝑓 ). First, it updates its data structure to
register these two new values. Then it does two things:
1. For all 𝑑 ∈ 𝐷 (𝑓 ), let
𝑔𝑑 = min (LTC𝑢 + 𝑎𝑢𝑑 ),

NET(𝑔)

LTC(𝑔)

V𝑔

LGSVL
NET(𝑔)

Safe to process V𝑔 and T𝑔

NET(𝑔)

LTC(𝑔)

MPC
Controller
Behavior
Planner

T𝑔
TAG(𝑔)

TAG(𝑔)

RTI
TAG(𝑔)

Figure 5: Message sequence under centralized coordination
that ensures alignment of vehicle kinematic state V𝑔 and
trajectory T𝑔 for the architecture of Fig. 4a. NMR messages
are split into LTC and NET messages for the sake of clarity.

such a tag (such a message is said to be tardy, and the centralized
controller guarantees that no tardy messages occur).
• Until the federate receives a TAG 𝑓 > LTC 𝑓 , it will not send
an outgoing message with tag 𝑔 < NET 𝑓 . Once it receives a
TAG 𝑓 > LTC 𝑓 , then it can advance its current tag to TAG 𝑓 and
send a message with tag 𝑔 ≥ TAG 𝑓 (it can be TAG 𝑓 +𝑎 𝑓 𝑑 , where
𝑎 𝑓 𝑑 is the “after” delay on the connection to 𝑑).

𝑢 ∈𝑈 (𝑑)

where 𝑎𝑢𝑑 is the minimum “after” annotation on connections
from federate 𝑢 to 𝑑. If 𝑔𝑑 > TAG𝑑 , then the RTI sets TAG𝑑 = 𝑔𝑑
and sends a TAG message to federate 𝑑 with payload 𝑔𝑑 . This
tells the downstream federate 𝑑 that it may advance its current
tag to 𝑔𝑑 and process any events or inputs that it has received
with that tag or any earlier tag. The RTI is sure to have forwarded
all messages to 𝑑 with tags equal to or less than 𝑔𝑑 because all
federates upstream of 𝑑, including 𝑓 , have reported completion
of execution at logical tag 𝑔𝑑 or larger.
2. The RTI determines whether it can grant a tag advance to 𝑓 ,
in which case it will send it a TAG message. If TAG 𝑓 ≥ NET 𝑓 ,
then there is nothing to do because the RTI has already granted
such a tag advance to 𝑓 . Otherwise, if TAG 𝑓 < NET 𝑓 , then the
RTI needs to compute the Earliest Incoming Message Tag
(EIMT 𝑓 ) for federate 𝑓 . This is defined as follows:
EIMT 𝑓 = min (min(EIMT𝑢 , NET𝑢 ) + 𝑎𝑢 𝑓 ).

If federate 𝑓 has no physical actions, then NET 𝑓 is simply the tag
of the earliest event on its event queue, or ∞ if the event queue
is empty. However, if 𝑓 has physical actions, it can make no such
promise until 𝑇𝑓 > NET 𝑓 , where 𝑇𝑓 is the current physical time at
federate 𝑓 , since an event might appear with timestamp 𝑇𝑓 . In this
case, in order to permit downstream federates to advance time, federate 𝑓 needs to repeatedly send NMR messages as its physical time
advances. Here there is an inherent tradeoff between network bandwidth and time granularity. These messages need to be frequent,
but not too frequent.
Fig. 5 shows the sequence of messages under centralized coordination that ensures alignment for the sub-architecture of Autoware
in Fig. 4a. The MPC Controller will not process the received vehicle
kinematic state message V𝑔 until it receives a TAG(𝑔) message from
the RTI. The RTI in turn ensures that the MPC Controller receives
the TAG(𝑔) message only after it has received the trajectory message T𝑔 , allowing the MPC Controller to process V𝑔 and T𝑔 logically
simultaneously at tag 𝑔.

𝑢 ∈𝑈 (𝑓 )

If 𝑈 (𝑓 ) = ∅, then we define EIMT 𝑓 = ∞. Note that because
EIMT appears on both sides, this is a system of equations. As
long as the logical delays satisfy 𝑎𝑢 𝑓 ≥ 0, it is easy to prove
that there is a maximal solution (which may have ∞ for some
federates), even in the presence of cycles, and we have implemented a simple iterative procedure for finding that maximal
solution. If EIMT 𝑓 ≥ NET 𝑓 , then let TAG 𝑓 = NET 𝑓 and send a
TAG message to 𝑓 with payload NET 𝑓 . Otherwise, the RTI does
not reply. The federate will have to wait until it gets a TAG as a
consequence of (1).
When a federate 𝑓 sends to the RTI an NMR with (LTC 𝑓 , NET 𝑓 )
as a payload, it is stating that:

4.2.2 Decentralized Coordination. We give here a realization of

PTIDES [20, 31] with substantial extensions.
For each federate 𝑓𝑖 , we will derive 𝑆𝑖 ∈ T, a safe-to-process
(STP) offset. Given 𝑆𝑖 , a federate will not be able to advance to any
tag 𝑔 = (𝑡, 𝑚) until its physical time 𝑇𝑖 satisfies
𝑇𝑖 ≥ 𝑡 + 𝑆𝑖 ,
(1)
where 𝑇𝑖 is a measurement of physical time on the platform executing 𝑓𝑖 . If 𝑓𝑖 includes any physical action, then 𝑆𝑖 ≥ 0. Otherwise,
it can be positive, negative, or zero. The purpose of 𝑆𝑖 is to ensure
that by the time the physical clock satisfies (1), all events that may
have originated on some other federate with tags less than 𝑔 have
previously arrived at 𝑓𝑖 . This ensures that events are processed in
tag order. Next, we discuss how to determine 𝑆𝑖 .

• It will never again send a message with tag 𝑔 ≤ LTC 𝑓 , and it
would be an error for it to receive any incoming message with

6


Risk and Mitigation of Nondeterminism in Distributed CPS

MEMOCODE ’23, September 21–22, 2023, Hamburg, Germany

Launch Deadline. Assume that a reaction 𝑟 invoked at tag 𝑔 in 𝑓𝑖
is able to send a message to another federate 𝑓 𝑗 . It does this simply
by writing to an output port of 𝑓𝑖 . We assume that 𝑟 is invoked
before physical time 𝑇𝑖 exceeds 𝑡 + 𝐷𝑖 𝑗 , where 𝐷𝑖 𝑗 is the launch
deadline. As mentioned in Sec. 2.3, violation of such a deadline can
be detected using the existing semantics of LF. Also note that it
must be true that 𝐷𝑖 𝑗 ≥ 𝑆𝑖 because no reaction in LF can be invoked
at tag 𝑔 = (𝑡, 𝑚) before physical time 𝑇𝑖 ≥ 𝑡 + 𝑆𝑖 .
Launch Lag. We define the launch lag as
𝐿𝑖 𝑗 = 𝐷𝑖 𝑗 − 𝑆𝑖 .
(2)
The launch lag 𝐿𝑖 𝑗 represents the physical time that elapses between
the start of execution of the step at tag 𝑔 and the invocation of
reaction 𝑟 . It must include the execution time of any reaction(s)
that are invoked before 𝑟 at this tag plus any scheduling overhead,
and hence it must be nonnegative. The launch lag may be zero if
this overhead is negligible.
Communication latency bound. We also need to assume a bound
𝑁𝑖 𝑗 on communication latency (either inter-process or network).
This is defined as the maximum physical time (by the clock at
federate 𝑓𝑖 ) that passes between the invocation of the reaction 𝑟
that sends the message and the receipt of the message at federate
𝑓 𝑗 . This time includes not just the propagation time through the
communication channel (sockets in our case), but also the execution
time of 𝑟 and any overhead in the network stack.
Clock synchronization error bound. We assume a bound 𝐸𝑖 𝑗 on
the clock synchronization error between federates 𝑓𝑖 and 𝑓 𝑗 .
Calculating the Safe To Process Offset. Assume that 𝑓𝑖 ∈ 𝐹
sends an event to federate 𝑓 𝑗 ∈ 𝐹 with tag 𝑔 = (𝑡, 𝑚). With the
aforementioned bounds, 𝑓 𝑗 will receive the message before 𝑓𝑖 ’s
physical clock reaches 𝑡 + 𝐷𝑖 𝑗 + 𝑁𝑖 𝑗 and before its own physical
clock reaches 𝑡 + 𝐷𝑖 𝑗 + 𝑁𝑖 𝑗 + 𝐸𝑖 𝑗 .
The connection from 𝑓𝑖 to 𝑓 𝑗 may alter the tag (using the after
keyword), incrementing it by 𝑎𝑖 𝑗 ≥ 0. Since the event is launched
by a reaction invoked at 𝑡, the event with timestamp 𝑡 ′ = 𝑡 +𝑎𝑖 𝑗 will
be received by 𝑓 𝑗 before its physical clock exceeds 𝑡 + 𝐷𝑖 𝑗 + 𝑁𝑖 𝑗 + 𝐸𝑖 𝑗 .
Equivalently, 𝑓 𝑗 receives an event with tag 𝑔 ′ = (𝑡 ′, 𝑚 ′ ) before its
physical clock exceeds
𝑇 𝑗 = 𝑡 ′ + 𝐷 𝑖 𝑗 + 𝑁𝑖 𝑗 + 𝐸𝑖 𝑗 − 𝑎𝑖 𝑗 .
(3)
If 𝑎𝑖 𝑗 is large enough, it can even be true that 𝑇 𝑗 < 𝑡 ′ , in which
case, at physical time 𝑇 𝑗 , the receiving federate will have received
all messages with timestamps 𝑡 ≤ 𝑇 𝑗 .
We can now generalize to any number of federates. First, let 𝛼𝑖 𝑗
be the minimum delay (specified using after) over all connections
from 𝑓𝑖 to 𝑓 𝑗 . Let
𝑀 𝑗𝑖 = max(0, 𝐷𝑖 𝑗 + 𝑁𝑖 𝑗 + 𝐸𝑖 𝑗 − 𝛼𝑖 𝑗 ).
(4)
Here, if 𝑖 = 𝑗, 𝐸𝑖 𝑗 = 0, and 𝑁𝑖 𝑗 is a bound on the latency with which
the federate sends messages to itself (this could be zero as well). If
there is no connection from 𝑓𝑖 to 𝑓 𝑗 , then 𝛼𝑖 𝑗 = ∞. 𝑀 𝑗𝑖 represents
a relative safe-to-process offset for 𝑓 𝑗 with respect to 𝑓𝑖 .
We can now give the safe-to-process offset 𝑆 𝑗 as,
𝑆 𝑗 = max (𝑀 𝑗𝑖 ).
(5)

this explicit, we get,
𝑀 𝑗𝑖 = max(0, 𝑆𝑖 + 𝐿𝑖 𝑗 + 𝑁𝑖 𝑗 + 𝐸𝑖 𝑗 − 𝛼𝑖 𝑗 ).
To simplify this, let 𝑋𝑖 𝑗 = 𝐿𝑖 𝑗 + 𝑁𝑖 𝑗 + 𝐸𝑖 𝑗 − 𝛼𝑖 𝑗 and write
𝑀 𝑗𝑖 = max(0, 𝑆𝑖 + 𝑋𝑖 𝑗 ).
We can now write
𝑆 𝑗 = max (𝑀 𝑗𝑖 ) = max(0, max (𝑆𝑖 + 𝑋 𝑗𝑖 )).
𝑖 ∈𝐹

𝑖 ∈𝐹

(6)

We now have 𝑛 equations in 𝑛 unknowns.
Max-Plus Formulation. Equation (6) can be written compactly
and solved easily using a Max-Plus formulation [32]. Let X be a
matrix where the 𝑖, 𝑗-th element (row 𝑖, column 𝑗) is 𝑋𝑖 𝑗 . Let S be
a column vector where the 𝑖-th element is 𝑆𝑖 . Then note that in
Max-Plus algebra,
J = XS
is a column vector where the 𝑗-th element is max𝑖 ∈𝐹 (𝑆𝑖 + 𝑋 𝑗𝑖 ). Let
O be a column vector where the 𝑗-th element is 0. Then note that
(6) can be rewritten in Max-Plus algebra as
S = O ⊕ J = O ⊕ XS.
(7)
From [32] (Theorem 3.17), if every cycle of the matrix X has weight
less than zero, the unique solution of this equation is
S = X∗ O,
(8)
where the Kleene star is (Theorem 3.20)
X ∗ = I ⊕ X ⊕ X2 ⊕ · · ·
and this reduces to
X∗ = I ⊕ X ⊕ · · · ⊕ X𝑛−1,
where 𝑛 is the number of federates. Equation (8) gives a solution
only for programs where the cycle weights are negative. Deriving
safe-to-process offsets for other valid LF programs is possible [33],
but beyond the scope of this paper. Our port of Autoware.Auto does
not require this generalization.

4.3

Fault Handling

The correctness of any system depends on assumptions. Violation of
the assumptions leads to a fault condition, which is useful to detect
and react with a fault handler. In LF, for example, one can associate
a deadline with a reaction, along with a fault handler that gets
invoked instead of the reaction when the deadline is violated. With
our centralized coordinator, the deadline fault handler can detect
and react to degradations in the network. A message arrives late,
and reactions triggered by that message miss their deadlines. With
our decentralized coordinator, another type of time-related fault
