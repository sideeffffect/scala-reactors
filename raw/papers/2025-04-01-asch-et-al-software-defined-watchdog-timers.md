# Software-Defined Watchdog Timers for Cyber-Physical Systems

> Source: https://par.nsf.gov/servlets/purl/10554367 (DOI 10.1109/LES.2024.3467332)
> Collected: 2026-12-06
> Published: 2025-04 (IEEE Embedded Systems Letters 17(2); accepted 2024-09)

_Note: Author manuscript PDF from NSF PAR, converted with pdftotext. Reference list omitted; the Fig. 5 code listing after the references is kept. Code line numbers from the PDF are interleaved._

---

Software-Defined Watchdog Timers for
Cyber-Physical Systems
Benjamin Asch

Erling Jellum

Marten Lohstroh

Edward A. Lee

UC Berkeley
Berkeley, CA, USA
benjamintasch@berkeley.edu

NTNU
Tronheim, Norway
erling.jellum@gmail.com

UC Berkeley
Berkeley, CA, USA
marten@berkeley.edu

UC Berkeley
Berkeley, CA, USA
eal@berkeley.edu

Abstract—This paper introduces software-defined watchdogs, a
programming model for handling faults that manifest as delayed
or missing signals. The programming model is implemented
as an extension to the polyglot coordination language L INGUA
F RANCA, where it acts as an eager deadline for delayed inputs.
The technique is compared against hardware-defined watchdogs
and software watchdogs in other reactive languages.
Index Terms—fault-handler, distributed systems, cyberphysical systems, scheduling, reactive programming

I. BACKGROUND AND M OTIVATION
Reactive systems are “supposed to maintain a certain ongoing relationship ... with [their] environment” [6]. Maintaining
an ongoing relationship implies that the system should not
stop responding for any reason other than a total catastrophic
failure. One of the key challenges in ensuring such an ongoing relationship is detecting and reacting to faults that can
prevent it. A family of techniques, often called watchdogs,
involves hardware or software components that monitor other
components by watching for expected signals, such as periodic heartbeats [7]. This paper describes a software-based
watchdog technique and an implementation in the C target
of the L INGUA F RANCA (LF) [9] coordination language. The
main contribution is the general model for software-defined
watchdogs, with the extension to LF being secondary.
L INGUA F RANCA is a polyglot coordination language that
allows developers to quickly write code for multi-threaded
and distributed applications while ensuring deterministic concurrency [10]. It is a coordination language in the sense
that, in comparison to other reactive systems languages like
Esterel [4], it is meant to enrich a pre-existing target language,
like C or Rust, rather than stand alone as its own programming
language. Blocks of target language code are wrapped inside
LF reactions, which are scheduled in response to a trigger.
Watchdog
SometimesSlowSource

Watcher
out in

2

250 msec

(0, 500 msec)

1
out in

4
3

Checker

W

LF employs a reactor-based model of execution. For federated execution [2], each top-level reactor is a node in
a distributed system. Every reactor contains reactions, the
triggers to include inputs from other reactors, self-scheduled
future events, and asynchronous external events. Inputs and
outputs arrive and leave via ports of a reactor. The LF tools
automatically synthesize a diagram from the textual source
code (see Figure 1, where reactions are rendered as gray
chevrons). The reaction body is code in the target language
that is to be executed when the reaction triggers.
Upon being triggered, the reaction executes at a logical time
t. By default, an event with tag t is not executed until the
local physical time T , as measured by some hardware clock,
exceeds the logical time t. Outputs are logically instantaneous
reactions to inputs, as in the synchronous languages [3]. That
is, the output from one reactor serving as the input to another
reactor is considered to have the same logical time as said
input, despite some amount of physical time lapsing in the
computation and communication between these two reactors.1
In general, the LF runtime tries to minimize the difference
between the logical and physical time of the system. We call
the difference between physical time and logical time at which
a reaction is invoked the lag of that reaction invocation.
LF already comes equipped with a timing-centric fault handler. A deadline of time tD can be associated with a reaction.
If the lag of the reaction exceeds tD , then the user-supplied
deadline handler is executed instead of the reaction body. We
refer to these deadlines as lazy because the deadline handler
is not invoked until the reaction is ready to be executed. The
lag of the deadline handler can thus grow unbounded. For
systems not requiring an immediate response to delays or that
may be able to guarantee the eventual triggering of the desired
reaction, this may be sufficient. Systems with more stringent
timing requirements or possible communication failures, e.g.
distributed systems, are unlikely to be able to appropriately
respond using only this mechanism.
II. R ELATED W ORK
Ammendola et al. [1] develop a hardware/software watchdog mechanism for distributed systems. Here, a Host and a
high performance Network Interface Card (NIC) guard each

timeout: 0 msec

Fig. 1. Structure of general watchdog example program

1 A generalized form of logical execution time (LET) is also realizable [8],
but we do not need it in this paper.

1

do

target C;
reactor Watcher {
3
input in: int
4
output out: int
5
watchdog dog(500 ms) {=
6
// Watchdog handler here.
7
=}
8
reaction(startup) -> dog {=
9
lf_watchdog_start(dog, MSEC(250));
10
=}
11
reaction(in) -> dog, out {=
12
lf_watchdog_start(dog, MSEC(250));
13
lf_set(out, in->value);
14
=} deadline(250 ms) {=
15
// React to late input.
16
=}
17
reaction(dog) -> out, dog {=
18
// Recover and produce backup output.
19
lf_set(out, self->count++);
20
// Start another watchdog cycle.
21
lf_watchdog_start(dog, 0);
22
=}
23
reaction(shutdown) -> dog {=
24
lf_watchdog_stop(dog);
25
=}
26 }
1

await BUTTON;
3
emit ACTION
4 watching SECOND
5 timeout emit ALARM
2

Fig. 2. Basic use of Esterel watchdog from [4]

other to detect local faults in a node, and a mesh connecting
nodes enables nodes to guard each other.
In contrast, the LF watchdog described here is a pure
software technique. Using LF’s federated execution with decentralized coordination [2], nodes can monitor each other in
a manner similar to Ammendola et al. For local monitoring,
within a node, our mechanism relies on the underlying operating system’s thread scheduler or, on bare metal, a timerdriven interrupt to execute a high priority watchdog handler
when it becomes enabled. We do not propose hardware in a
customized NIC for local fault detection. However, it would
be fairly easy to append to each node a dedicated processor
that uses our watchdogs to perform local monitoring, thereby
achieving a similar hierarchical structure.
Some microcontrollers provide watchdog hardware peripherals that monitor for the timely arrival of a periodic pulse
signal from a processor [11]. If the pulse fails to arrive in
time, the peripheral resets the processor or performs another
corrective action. The LF watchdog can provide a software
emulation of such functionality, but with much more flexibility.
In many applications, resetting the processor will not be an
appropriate response.
Figure 2 shows basic usage of an Esterel watchdog [4]. In
this example, the signal ACTION is emitted in the normal
instance, where BUTTON is received before SECOND. In the
case that SECOND is triggered before BUTTON, ALARM is
emitted. Esterel watchdogs serve a closely related function to
the LF cousin described here. However, LF is more explicit
about time, vs. the implicit meaning of the SECOND signal.
Moreover, the LF watchdog lies in a coordination language
and potentially guards against a wider range of timing faults,
including for example programming errors that lead to unexpectedly long execution times.
III. WATCHDOGS
We want our watchdog to detect the absence of an input and
to respond to said absence as soon as possible. Fig. 1 shows
the (automatically generated) diagram of a simple watchdog
test program written in LF2 . This program has three reactors,
a SometimesSlowSource, a Watcher, and a Checker. The
SometimesSlowSource sends a sequence of messages to the
Watcher, one every 500 ms in logical time, but on every fourth
run, it experiences a physical delay of 300 ms, so the message
will have a lag of at least 300 ms at the Watcher. The program
is federated, as indicated by the cloud icon next to the name,
which means that each of the three top-level reactors executes
in a separate process and possibly on different machines.
2 Full program at: https://github.com/Benichiwa/Watchdog TCRS/blob/
main/watchdog/Watchdog.lf

2

Fig. 3. Reactor containing LF watchdog in general example

The Watcher code is outlined in Fig. 3. It has a watchdog
named dog, line 5, with a minimum expiration of 500 ms.
The watchdog handler code should be C code inserted where
the comment appears on line 6. This code will be executed as
soon as possible if and when the watchdog expires.
The reaction to the startup event on line 8 (and numbered 1
in Fig. 1) starts the watchdog timer on line 9 with an additional
delay of 250 ms, for a total timeout of 750 ms. If the watchdog
is not stopped or restarted before physical time exceeds the
start time of the program plus 750 ms, then the watchdog
expires and the watchdog handler on line 6 is invoked.
When an input arrives, the reaction on line 11 will be
invoked. This reaction has a deadline of 250 ms, as indicated
on line 14, which means that if the lag exceeds 250 ms
when the input arrives, the deadline handler on line 15 will
be invoked instead of the normal reaction on lines 12 and
13. In the normal case, where the lag is less than 250 ms,
the watchdog will be restarted on line 12, again with a total
timeout delay of 750 ms.
We can now see clearly the difference between a watchdog
and a deadline. The deadline handler on line 15 will be invoked
only after the input arrives. In this example, late inputs are late
by at least 300 ms. The watchdog handler on line 6, however,
will be invoked as soon as the watchdog expires, which is
immediately when the next expected input is known to be late
by at least 250 ms. The watchdog handler therefore reacts to
late inputs sooner than a deadline handler; it even reacts if the
input never arrives, while the deadline handler will not react.
The watchdog handler on line 6 executes as soon as possible, but it is not an ordinary reaction in LF and cannot produce
outputs. Hence, a second reaction is provided on line 17 that
produces a backup output, in this case a prediction of what
it expected to see at its input and expected to forward to the

RedundantRosaceWithWatchdog
Arbitrator
1

delta_thc
delta_ec

Aircraft

Vz
Va
h
az
q

status
Va
h

UserInterface

altitude
airspeed

Vz
Va
h
c
s
az
q
c
s
Vz
Va
h
az
q

delta_thc in

RosaceController

FailSilent

Primary

out

watcher

delta_ec
W
delta_thc1
delta_thc in

RosaceController

status

delta_ec

FailSilent

out

delta_ec1
delta_thc2
delta_ec2

timeout: 250 msec

Backup
watcher

Panic
delta_thc
delta_ec

Fig. 4. Structure of R-Rosace Example with watchdog in LF

Checker on line 13. It also restarts the watchdog, this time with
a total timeout delay of 500 ms. The logical time at which this
reaction executes is the logical expiration time of expiration of
the watchdog, 750 ms after the previous on-time input arrived.
The reaction to the watchdog on line 17 executes at a
predictable logical time. Our implementation also allows the
watchdog handler to schedule an action to trigger a reaction
at a less predictable time, the next available tag when the
watchdog expires.
The Checker simply checks the sequence of inputs and finds
that their values look normal, even though some have arrived
a bit late (about 250 ms) in both logical and physical time.
In general, we start and stop a watchdog from inside a reaction body using the functions lf_watchdog_start(w,
additional_time) and lf_watchdog_stop(w), respectively, where w is a reference to the named watchdog. A
watchdog can be started and stopped by any reaction belonging
to the same reactor for which the watchdog is specified as an
effect (i.e., listed after the arrow -> in the reaction declaration).
IV. I MPLEMENTATION
Our implementation works with the threaded runtime of the
C target of LF on POSIX-compliant platforms, though the
same semantics is implementable on any threaded platform
and on bare metal with timer interrupts. In our prototype, a
high-priority watchdog thread is started (if it is not already
running) when the watchdog is started, and that thread immediately blocks waiting for the physical time to hit the expiration
time. Note that this additional thread and the signaling that
occurs between threads when reloading the watchdog introduces some overhead, but is nonetheless necessary to check
up on the reaction thread. Upon expiration, if the watchdog
has not been stopped or restarted with a later expiration
time, the watchdog thread executes the watchdog handler,
a body of target-language code specified by the watchdog
declaration. In addition, any reaction which lists the watchdog
as a trigger is scheduled to execute at the logical time of
watchdog expiration. This separation of watchdog handler and
reaction trigger is a subtle aspect of our watchdogs and is
crucial for avoiding race conditions and cleanly repairing a
system after watchdog expiration.

Watchdog expiration can occur at any time, even during
the execution of another reaction in the same reactor. If the
watchdog handler accesses state variables in the reactor or
interacts with external devices, this could create dangerous
race conditions. For this reason, we chose in our implementation to use reactor mutex to ensure mutual exclusion of the
watchdog handler and reactions belonging to the same reactor.
This mutex is not strictly necessary, but without it, we cannot
safely give the watchdog handler access to the state variables
of the reactor. Implementing this semantics on bare metal is
tricky, but possible, and is beyond the scope of this paper.
The benefit of having both a watchdog handler and reactions
triggered by the watchdog expiration is now evident. The
watchdog handler is executed as soon as it can safely access
state variables, but it cannot access ports. Reactions triggered
by the watchdog execute later and have full access to all
reactor features, including ports. In this way, we can use
the watchdog handler to take emergency action, while the
triggered watchdog reaction enables the application to work
towards achieving normal operation.
Because the watchdog cannot interrupt a reaction within the
same reactor, one important limitation of the watchdog is that
it has potentially unbounded lag. The watchdog is therefore
clearly unable to recover from all faults, but for those which
it is possible to recover from, the watchdog provides a more
well-defined and disciplined way to recover while avoiding the
need for a system reboot.
V. A N A PPLICATION
To demonstrate the utility of the watchdog mechanism, we
implement a redundant flight controller that uses a watchdog
to react to failures of one or both controllers. The wellstudied Research Open-source Avionics and Control Engineering (ROSACE) case study develops a flight controller using
Matlab/SIMULINK [12]. R-Rosace [5] develops a way of
providing redundant controllers to tolerate a failure of one
controller. Watchdogs are a perfect tool here to handle the
switching from a primary controller to its backup. Contrast
our implementation to Deschamps et al. [5], where no failure
detection mechanism is given; failures are just assumed to be
detectable. Our watchdog provides a detection mechanism.

Figure 4 shows the structure of our test case program. It
has a UserInterface reactor through which a pilot can interact
with a flight controller in a federated scenario. Outputs from
the user interface are copied to all redundant flight controllers.
Our flight controllers turn these commands into information
about change in engine and elevator control, which is then
fed to the Arbitrator before going to the aircraft. The LF code
for the Arbitrator is shown in Fig. 5.3 Our model runs at a 20
ms period, meaning that it is expected that each controller will
produce an output every 20 ms. By default, the Arbitrator will
look at the input from the primary controller. If that controller
goes down, the Arbitrator will switch to the backup controller,
and should that fail, we switch to a Panic mode. We achieve
this behavior through the use of a watchdog. The minimum
expiration of the watchdog associated with the Arbitrator
reactor has an expiration of 250 ms. If we experience a delay of
230 ms from our controller, we trigger a reaction that switches
us to the next mode.
VI. C ONCLUSION
Our watchdog fault-handler for distributed real-time systems
handles cases in which the system must respond to a delayed
input. This delay can result from non-deterministic execution
times, network latencies, or some component failure. We
provide a programming model that has two or more handlers,
one that executes as soon as is safely possible, and the other of
that executes within the normal progression of logical time at
a predictable logical time. We give an implementation that
extends L INGUA F RANCA and show that this extension is

[8] Edward A. Lee and Marten Lohstroh. Generalizing Logical Execution
Time, volume LNCS 13660, pages 1–22. Springer Nature, Switzerland,
2022.
3 Full code at: https://github.com/Benichiwa/Watchdog TCRS/blob/main/
rosace/RedundantRosaceWithWatchdog.lf

reactor Arbitrator(timeout: time = 250 ms) {
input delta_thc1: double // Engine control
3
input delta_ec1: double
// Elevator control
4
input delta_thc2: double // Engine control
5
input delta_ec2: double
// Elevator control
6
output delta_thc: double // Engine control
7
output delta_ec: double
// Elevator control
8
output status: int
9
watchdog watcher(timeout) {=
10
// Watchdog handler here
11
=}
12
reaction(startup) -> status {=
13
lf_set(status, 0);
14
=}
15
initial mode Primary {
16
reaction(delta_thc1, delta_ec1)
17
-> delta_thc, delta_ec, watcher {=
18
if (delta_thc1->is_present
19
&& delta_ec1->is_present) {
20
lf_set(delta_thc, delta_thc1->value);
21
lf_set(delta_ec, delta_ec1->value);
22
lf_watchdog_start(watcher, 0);
23
}
24
=}
25
reaction(watcher)
26
-> reset(Backup), status, watcher {=
27
lf_set(status, 1);
28
lf_watchdog_start(watcher, 0);
29
lf_set_mode(Backup);
30
=}
31
}
32
mode Backup {
33
reaction(delta_thc2, delta_ec2)
34
-> delta_thc, delta_ec, watcher {=
35
if (delta_thc2->is_present
36
&& delta_ec2->is_present) {
37
lf_set(delta_thc, delta_thc2->value);
38
lf_set(delta_ec, delta_ec2->value);
39
lf_watchdog_start(watcher, 0);
40
}
41
=}
42
reaction(watcher) -> reset(Panic), status {=
43
lf_set_mode(Panic); // Both failed.
44
=}
45
}
46
mode Panic {
47
timer t(0, 5 ms)
48
reaction(t) -> delta_thc, delta_ec {=
49
// No controller. Set failsafe outputs.
50
=}
51
}
52 }
1
