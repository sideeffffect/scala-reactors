# Reactors: A Deterministic Model of Concurrent Computation for Reactive Systems (Lohstroh, PhD thesis): excerpts

> Source: https://www2.eecs.berkeley.edu/Pubs/TechRpts/2020/EECS-2020-235.pdf (Technical Report UCB/EECS-2020-235)
> Collected: 2026-12-02
> Published: 2020-12-21

The full extracted text is 386 KB, so this file keeps only: the abstract, Section 2.7 "Execution Algorithm", and Chapter 4 Sections 4.1 to 4.4 (deadlines, runtime scheduling, levels, EDF, chain IDs, further optimizations, static scheduling note). Everything else was cut. Extracted with `pdftotext` (no layout); algorithm listings lose their layout.

## Abstract

```text
Abstract

Reactors: A Deterministic Model of Concurrent Computation
for Reactive Systems
by
Hendrik Marten Frank Lohstroh
Doctor of Philosophy in Computer Science
University of California, Berkeley
Professor Edward A. Lee, Chair
Actors have become widespread in programming languages and programming frameworks
focused on parallel and distributed computing. While actors provide a more disciplined
model for concurrency than threads, their interactions, if not constrained, admit nondeterminism. As a consequence, actor programs may exhibit unintended behaviors and are less
amenable to rigorous testing. The same problem exists in other dominant concurrency models, such as threads, shared-memory models, publish-subscribe systems, and service-oriented
architectures.
We propose “reactors,” a new model of concurrent computation that combines synchronousreactive principles with a sophisticated model of time to enable determinism while preserving
much of the style and performance of actors. Reactors promote modularity and allow for distributed execution. The relationship that reactors establish between events across timelines
allows for:
1. the construction of programs that react predictably to unpredictable external events;
2. the formulation of deadlines that grant control over timing; and
3. the preservation of a deterministic distributed execution semantics under quantifiable
assumptions.
We bring the deterministic concurrency and time-based semantics of reactors to the
world of mainstream programming languages through Lingua Franca (LF), a polyglot
coordination language with support (so far) for C, C++, Python, and TypeScript. In LF,
program logic is given in one or more of those target languages, enabling developers to use
familiar languages and integrate extensive libraries and legacy code.
The main contributions of this work consist of a formalization of reactors, the implementation of an efficient runtime system for the execution of reactors, and the design and
implementation of LF.

i

To Rusi and Luka.

ii

Contents
Contents

ii

List of Algorithms

iii

List of Figures

v

List of Code Listings

vii

List of Tables

ix

1 Introduction
1.1 Motivation . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.2 Background . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.3 Contributions . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.4 Related Work . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.5 Outline . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .

1
1
4
11

```

## Section 2.7 Execution Algorithm

```text
2.7

Execution Algorithm

The execution of reactors in a reactor runtime is based on a discrete-event model of
computation that guarantees determinacy, a property that can be proven by showing the
existence of unique fixed points over generalized ultrametric spaces given that the reaction
graph that governs the execution (see Definition 16 in Section 2.6) contains no directed cycles
[140, 157].

CHAPTER 2. REACTORS

45
RockPaperScissors
Player
observe

1
2

Player
reveal

observe

1
2

reveal

Figure 2.5: A filtered version of diagram in Figure 2.4.
The execution environment keeps a notion of a global event queue QE that tracks events
scheduled to occur in the future, and a reaction queue QR for queueing reactions to be
executed at the current logical time, in precedence order.
The execution of a reactor is captured in the execute procedure in Algorithm 11. At
the beginning of execution, logical time starts at a value of g = (T, 0), and it may increase as
execution progresses. Logical time increases step-wise. A step starts when the previous step
has concluded (if there is one) and there is an event in QE with a tag greater than or equal
to the current physical time T . A step ends when QR is empty and all triggered reactions
have finished executing. Execution can be subjected to a timeout by assigning a value gstop
that is offset with respect to (T, 0). If no timeout applies, gstop = (∞, 0).
Algorithm 11 Execute top-level reactor r
1: procedure execute(r)
2:
g = (T, 0)
3:
start(r)
4:
doStep(r)
5:
while true do
6:
next(r)
7:
end while
8: end procedure

. Set logical time equal to physical time
. Trigger startup reactions
. Perform the first step
. Handle the subsequent events

Start of Execution
All reactors have a special startup trigger •. It is present only at the logical time instant at
which the reactor is created. It serves as a trigger for reactions that carry out initialization
tasks. The invocation of start will push all reactions triggered by • onto the reaction queue
QR . Before entering the main loop, we call doStep to perform the first step in which the
queued reactions will get executed (as well as any subsequent reactions triggered in effect).
The logic of doStep procedure is described in Algorithm 12 and can be summarized as
follows:

CHAPTER 2. REACTORS

46

Algorithm 12 Execute triggered reactions until QR is empty
1: procedure doStep(r)
2:
if g = gstop then
3:
shutdown(r)
. Trigger all shutdown reactions
4:
end if
5:
repeat
6:
for all n ∈ execSet do
7:
if isDone(n) then
. Check whether executing element is done
8:
doneSet ← doneSet ∪ {n}; execSet ← execSet \ {n}
9:
end if
10:
end for
11:
if QR 6= ∅ then
. Execute something, if possible
12:
if threadIsAvailable() then
13:
P ← QR ∪ execSet
14:
readyForExec ← {p ∈ P | 6 ∃p0 ∈ P . p0 ≺r p)} \ execSet
15:
if readyForExec 6= ∅ then
16:
n ← Select(readyForExec); execSet, QR ← execSet ∪ {n}, QR \ {n}
17:
if ∆(n) = ⊥ ∨ π1 (currentTag()) + ∆(n) < physicalTime() then
18:
runInThread(n)
19:
else
20:
runInThread(B∆ (n))
21:
end if
22:
else
23:
waitUntilNumberOfIdleThreadsHasIncreased()
24:
end if
25:
else
26:
waitUntilThreadHasBecomeAvailable()
27:
end if
28:
else
29:
if execSet 6= ∅ then
30:
waitUntilNumberOfIdleThreadsHasIncreased()
31:
end if
32:
end if
33:
until QR ∪ execSet = ∅
34:
cleanup ()
. Remove defunct reactors and dangling connections
35:
if g = gstop then
36:
exit
37:
end if
38: end procedure

CHAPTER 2. REACTORS

47

• L5-10. If a reaction that has been under execution is done, move that reaction to
doneSet and remove it from execSet.
• L12–21. The routine threadIsAvailable reports whether the runtime system has
a thread available for executing the selected reaction of mutation. If this is the case,
on L16, select one reaction from the set of ready-to-execute reactions. None of these
reactions have any dependencies on other reactions that have been triggered but have
yet to execute or finish executing at this logical time instant. For a definition of the
predicate ≺r , see Definition 17. If the selected reaction is on time (L18), then execute
it in the available thread. If the reaction is late (L20), then execute the reaction’s
deadline miss handler instead.
• L23. If all pending tasks have dependencies on currently-executing tasks, wait until one
of the currently-executing tasks concludes, freeing up a thread. With POSIX threads,
waitUntilNumberOfIdleThreadsHasIncreased could be implemented using
pthread cond wait.
• L26. If there are pending tasks, but the runtime system does not have resources to accept a new task, then wait until it can accept a new task. Again, pthread cond wait
could be used to implement the wait.
• L30. If there are no pending tasks, but there are tasks currently in execution, then
wait until at least one of the tasks under execution finishes.
• L33. We iterate the loop L5-33 until there remain no reactions to be executed, and
there are none currently under execution.
• L34: At the end of every step, remove all defunct reactors without leaving any dangling
connections.
The cleanup procedure invoked on Line 34 of doStep is shown in Algorithm 13. The
order in which reactors are removed guarantees that no reactor gets removed before its
contained reactors are removed first.

End of Execution
The logical time that marks the last step performed in the execution of a reactor is determined
by gstop , which is ∞ by default. This variable can either be set prior to execution as a means
to enforce a timeout, or it can be set during execution through a call to requestStop.
Before doStep starts executing reactions, it first checks whether the current logical time g
is equal to gstop (Lines 2–4) of doStep, in which case it invokes shutdown which puts all
reactions triggered by  on the reaction queue. If gstop is found to be equal to the start time
(T, 0), then doStep will execute exactly once and both • and  will be present for each
reactor during this step. If g = gstop , doStep will exit the program rather than return (see
Lines 35–37).

CHAPTER 2. REACTORS

48

Algorithm 13 Detach and remove defunct reactors from reactor r
1: procedure cleanup(r)
2:
while SD 6= ∅ do
3:
F ← {r ∈ SD | @r0 ∈ SD . r0 ∈ R(r)}
4:
b ← {set(p0 , get(p))}
. Relay reaction body
5:
D←∅
. Build set of dangling connections
6:
D ← D ∪ {n ∈ N (C(r)) | p ∈ I(C(r)) ∧ p0 ∈ I(r) ∧ B(n) = b}
0
7:
D ← D ∪ {n
n ∈ N (C(r)) | p ∈ O(r)
 ∧ p ∈ O(C(r))
 ∧ B(n) = b}
o

S
0
D ← D ∪ n ∈ N (C(r)) p ∈
r∈R(C(r)) O(r) ∧ p ∈ I(r) ∧ B(n) = b
n
S

o
9:
D ← D ∪ n ∈ N (C(r)) p ∈ O(r) ∧ p0 ∈
I(r)
∧
B(n)
=
b
r∈R(C(r))
10:
N (C(r)) \ D
. Remove dangling connections
11:
for all r ∈ F do
12:
free(r); SD ← SD \ {r}
13:
end for
14:
end while
15: end procedure
8:

Algorithm 14 Stop the execution of reactor r
1: procedure shutdown(r)
2:
QR ← QR ∪ T ((r))
3:
for each r0 ∈ R(r) do
4:
shutdown(r0 )
5:
end for
6: end procedure

. Enqueue all reactions triggered by (r)

Processing Events
Once the first invocation of doStep has concluded and execution has not terminated, the
main event loop is entered (Algorithm 11, Lines 5–7), which consists of repeatedly invoking
next. The next procedure (Algorithm 15) is summarized as follows:
• L9-17. Determine what the next logical time should be, based on the event in QE that
has the smallest tag, and wait for physical time to match its time value. The procedure timedWaitForEventQueueChange blocks until either the event queue was
modified or the specified physical time was reached, whichever comes first. Upon being
called, timedWaitForEventQueueChange is expected to release the mutex and
reacquire it after receiving a signal that an event has been added to QE . This allows
concurrent invocations of schedule to proceed while next is waiting. In an implementation based on POSIX threads, pthread cond timedwait could be used for this.
In a single-threaded runtime a routine like nanosleep (POSIX) or clock nanosleep
(Linux) could be used. A bare-iron runtime will have to implement its own timer
routine.

CHAPTER 2. REACTORS

49

Algorithm 15 Process the next event(s) for a top-level reactor r
1: procedure next(r)
2:
lock(mutex)
. Mutual exclusivity with concurrent schedule
3:
if (QE = ∅ ∧ ¬keepAlive) then
4:
g ← g + (0, 1)
. Increment the microstep
5:
gstop ← g
. End execution after completing a last step
6:
unlock(mutex)
7:
doStep(r)
. Execute final step
8:
end if
9:
while true do
10:
T ←physicalTime()
11:
gnext ← min(g(peek(QE ), gstop ))
. Obtain the tag of the first-in-line event
12:
if (T, 0) ≥ gnext then
13:
break
14:
else
. Wait until QE changes or physical time matches tag
15:
timedWaitForEventQueueChange(π1 (gnext ))
16:
end if
17:
end while
18:
g ← gnext ; QR , doneSet, execSet ← ∅, ∅, ∅
. Advance logical time
19:
E ← {e ∈ QE | g(e) = g}; QE ← QE \ E
. Gather events for current time t
20:
unlock(mutex)
. Release mutex
21:
clearAll()
. Clear all inputs, outputs, actions
22:
for all e ∈ E do
23:
v(a(e)) ← v(e)
. Set the value of the associated action a(e)
24:
end for
S
25:
QR ← e∈E T (a(e))
. Enqueue reactions triggered by events
26:
doStep(r)
27: end procedure

Algorithm 16 Recursively reset the values of all ports and actions of reactor r to absent
1: procedure clearAll(r)
2:
for all p ∈ I(r) ∪ O(r) do
3:
v(p) = ε
4:
end for
5:
for all a ∈ A(r) do
6:
v(p) = ε
7:
end for
8:
for all r0 ∈ R(r) do
9:
clearAll(r0 )
10:
end for
11: end procedure

CHAPTER 2. REACTORS

50

• L18. Advance logical time to match the smallest tag currently in QE .
• L21. Set the values of all ports and actions to ε.
• L19. Obtain events to process at the current logical time.
• L20. Release the mutex, allowing concurrent calls to schedule to proceed.
• L22-24. Set triggers according to the value of the events pulled from QE .
• L25. Obtain all reactions triggered by any of the events with a tag equal to the current
logical time and insert them into QR .
• L26: Perform another step.
The clearAll procedure invoked on Line 34 of next is given in Algorithm 16. It simply
ensures that any values that were set during a previous step are cleared.


```

## Chapter 4, Sections 4.1-4.4

```text
Chapter 4
Concurrency and Timing
Precise timing plays an important role in cyber-physical systems [124]. With their increasing
computational demand, so is efficient exploitation of parallelism [12]. In order to effectively
program these systems, there is a need for models with semantics that includes time, and
we need runtime systems that are capable of harnessing the computing power of modern
multi-core systems. The Reactor model and its Lingua Franca implementation is aimed
at meeting these demands. Our approach is in contrast with today’s general-purpose hardware and programming languages, where timing properties of software are emergent rather
than specified, and exploiting concurrency is tedious due to the intrinsic difficulties dealing
with threads [128] or endemic nondeterminism in coordination models like actors or serviceoriented architectures [162]. The state-of-the-art in engineering realtime systems (which
has not changed much since the early 2000s) relies heavily on overly detailed modeling and
analysis or testing for the verification of timing properties [138, 47], but effectively testing
software in the face of nondeterminism is challenging and sometimes infeasible.
Our goal is to chart a path toward a practice where timed behavior can be specified
explicitly and its feasibility assessed statically, at compile-time. We are not there yet, but
we see LF with its ability to specify timing behavior using first-class language constructs
as an important step toward that goal. The key feature of the reactor model that enables this is its multiplicity of timelines and the relationship is establishes between them.
Reactors leverage logical time, following classical synchronous-reactive principles, to cater
deterministic responses to external stimuli that register as events with a tag derived from
physical time (i.e., wall-clock time). This allows for the formulation of deadlines, which are
bounds on the physical time permitted to elapse while reacting to events. While the LF
toolchain currently performs no static WCET-analysis [180] or schedulability analysis [69,
18]—capabilities worth developing in the future—reactors are equipped with a fault handling
mechanism for handling runtime violations of timing constraints. As faults can never be ruled
out completely, we consider static analysis and fault handling complementary approaches to
achieving robustness in time-critical systems.
The deterministic concurrency model of reactors is useful not only for systems that are
time-critical. Any application that seeks to utilize multi-core architectures—even if it does
83

CHAPTER 4. CONCURRENCY AND TIMING

84

not care about timing at all—could benefit from the way reactors transparently exploit
concurrency and help achieve reproducible program behavior.

4.1

Physical Actions in Reactive Systems

The use of physical actions and the distinction between physical and logical actions is sufficiently subtle that we feel compelled to offer an example illustrating the use of both. The
example in Listing 4.1, which can be found in the Lingua Franca GitHub repository1 ,
implements a “reflex game” (a similar example was used by Berry and Gonthier [25]), where
a user is presented with a prompt at a random time and asked to respond to the prompt by
typing Return or Enter on the keyboard. The game then reports the number of milliseconds
that elapsed between the prompt and the Return. If the user attempts to cheat by hitting
return before seeing the prompt, the program detects it.
ReflexGame
RandomSource
1
GetUserInput
1

P

L

2

out

2secs

2

3
another

another

3
prompt

Figure 4.1: Diagram generated from the LF code in Listing 4.1.
The program consists of two reactors. RandomSource is responsible for generating a
prompt at a random time. On Line 6, in response to startup, it uses the logical action
named prompt to schedule a prompt to occur after two seconds plus an additional random
delay specified by the function rnd time. When that action occurs, it will print a prompt
(Line 9). When an input event another occurs, it will schedule another instance of the
prompt action (line 13). Using a logical action in this reactor makes sense because the
reactor itself, not its physical environment, controls the timing of events.
The second reactor, GetUserInput, uses the pthreads library to start a thread that listens
for keyboard inputs. The thread is started on Line 28 in response to startup. The new
thread will, upon detecting that the user has typed Return, schedule the physical action
rspns (Line 21). That action will be assigned a tag based on the current physical time
as reported by the operating system or other time service on the execution platform. The
reaction to rspns (Line 30) checks to see whether the user cheated and, if not, reports the
response time. It then issues a request for another prompt (Line 38).
1

https://repo.lf-lang.org/

CHAPTER 4. CONCURRENCY AND TIMING

Listing 4.1: Reflex game written in LF
1
2
3
4
5
6
7
8
9
10
11
12
13

target C ;
reactor RandomSource {
input another : bool ; output out : bool ;
logical action prompt (2 secs ) ;
reaction ( startup ) -> prompt {=
schedule ( prompt , rnd_time () , NULL ) ;
=}

reaction ( prompt ) -> out , prompt {=
printf ( " Hit Return ! " ) ;
set ( out , true ) ;

=}

reaction ( another ) -> prompt {=
schedule ( prompt , rnd_time () , NULL ) ;

14
=}
15 }
16 reactor GetUserInput {
17
preamble {=
18
void * read ( void *
19
20
21
22
23
24
25
26
27
28
29
30

rspns ) {
while (1) {
... wait for Return key ...
schedule ( rspns , 0 , NULL ) ;
}

}
=}

input prompt : bool ; output another : bool ;
physical action rspns ; state prompt_time : time (0) ;
reaction ( startup ) -> rspns {=
pthread_create (... , & read , rspns ) ;
=}

reaction ( rspns ) -> another {=
if ( self - > prompt == 0 LL ) {
printf ( " YOU CHEATED !\ n " ) ;
} else {
int t = ( get_logical_time () - self - > prompt ) / MSEC (1) ;
printf ( " Time in ms : % d \ n " , t ) ;
self - > prompt_time = 0 LL ;
}
set ( another , true ) ;

31
32
33
34
35
36
37
38
39
40
41
42

=}

reaction ( prompt ) {=
self - > prompt = get _physi cal_t ime () ;

=}

43 }
44 main reactor ReflexGame {
45
p = new RandomSource () ; g = new
46
p . out -> g . prompt ; g . another ->
47 }

GetUserInput () ;
p . another ;

85

CHAPTER 4. CONCURRENCY AND TIMING

86

Using a physical action for the second reactor makes sense because the timing of the
events of this action are determined by the physical environment, not by the reactor itself.
LF ensures that the tags assigned to these events will not appear “in the past.” In other
words, it ensures that all reactors see events in timestamp order. The precision with which
these logical timestamps match physical time, of course, will depend on the properties of the
real-time clock on the execution platform.

Deadlines
The GetUserInput reactor in Listing 4.1, which turns keystrokes into tagged events through
a physical action, is an example of a reactor that wraps a sensor. A typical use case for such
a component would be to integrate it into a control system such that it triggers some computation, the result of which ultimately drives an actuator. In our reflex game, the “actuator”
just prints to stdout. (Line 35). Such control systems are prevalent in automotive applications, fly-by-wire systems in aircraft, and really any kind of cyber-physical system. What
these applications typically have in common is that they are subject to a specification that
imposes bounds on the maximum latency between sensing and actuation. In an automotive
brake system, for instance, the physical time that elapses between the moment of pressing
the brake pedal and the brakes being applied has to be bounded in order to guarantee a
braking distance that is considered safe (see Section 2.4).
sensor
ISR

Controller c
deadline

logical time
Actuator a

physical time

(max. 100 msec)

Figure 4.2: A deadline defines the maximum delay between the logical time of an event and
the physical time of the start of a reaction that it triggers.
We call these bounds deadlines. A deadline ∆ specifies a time interval such that the
reaction to the input in with tag g = (t, m) is required to be invoked before physical time,
as measured on the local platform, exceeds t+∆. In other words, before invoking the reaction
to input in at a logical time g, the LF runtime system checks the local physical time T ; if
T ≤ t + ∆, then it invokes the reaction as usual (Line 13). Otherwise, it invokes the code at
Line 15 that handles a deadline miss. That code could, for example, raise an alarm and/or
change the system to operate in some sort of safe degraded mode.
The program in Listing 4.2 illustrates how the end-to-end latency between a sensor and
an actuator can be bounded by a deadline. The program instantiates two reactors c and a,
instances of Controller and Actuator respectively. The physical action sensor on Line 2
will be triggered by an asynchronous call to the schedule procedure, for example, within
an interrupt service routine (ISR) handling the sensor (that code is not shown). The action
will be assigned a tag based on what the physical clock indicates when the ISR is invoked.

CHAPTER 4. CONCURRENCY AND TIMING

87

Listing 4.2: Bounded end-to-end delay between a sensor and an actuator
1
2
3
4
5
6
7
8
9
10
11

reactor Controller {
physical action sensor : int ;
output y : int ;
// ...

reaction ( sensor ) -> y {=
int control = calculate ( sensor_value ) ;
set (y , control ) ;

=}
}

reactor Actuator {
input x : int ;
reaction ( x ) {=

12
13
14
15
16
17

}

18
19
20
21
22

}

// Time - sensitive code
=} deadline (100 msec ) {=
printf ( " *** Deadline miss detected .\ n " ) ;
=}

main reactor Composite {
c = new Controller () ;
a = new Actuator () ;
c . y -> a . x ;

That tag, therefore, is a measure of the physical time at which the sensor triggered. The
reaction to sensor, on Line 6, performs some calculation and sends a control messages to
its output port. Line 21 connects that output to the input x of the actuator.
The actuator’s reaction to the input x declares a deadline of 100 ms on Line 14 followed
by a deadline violation handler. If this reaction is not invoked within 100 ms of the tag of the
input, as measured by the local physical clock, then rather than executing the time-sensitive
code in the reaction, the deadline violation is handled. The deadline, therefore, is expressing
a requirement that the calculation on Line 6 (plus any overhead) not take more than 100 ms
(in physical time). This relation across timelines is illustrated in Fig. 4.2.
A deadline in an LF program has two roles. First, it provides a hint to the scheduler. Our
multi-core scheduler for the C target implements an earliest-deadline-first (EDF) scheduling
strategy [39], where every reaction upstream of a reaction with a deadline inherits its deadline
(or an earlier deadline if there are more than one downstream reactions with deadlines).
Second, it provides a mechanism for providing a fault handler, a body of target code to invoke
if the deadline is violated. Note that the deadline construct in LF admits nondeterminism.
The program will be deterministic only if the deadlines are not violated. Whether the
deadline is violated or not depends on factors outside the semantics of LF.
If the tag g for the event presented to input in was ultimately derived from a physical
action, then the deadline in Listing 4.2 specifies an end-to-end deadline between sensing

CHAPTER 4. CONCURRENCY AND TIMING

88

and actuation. The deadline may be violated, for example, by excessive execution times of
reactions in the path to in, or by poor scheduling decisions that failed to take into account
the deadline. To provide assurance that deadlines are not violated requires estimates of
worst-case execution time (WCET) of code fragments. LF’s architecture naturally breaks
down code into fragments, the reactions, that may prove more amenable to WCET analysis
than arbitrary programs. An excellent survey of the state of the art in WCET analysis is
provided by Wilhelm et al. [216]. We have not implemented such analysis, but see adding
WCET estimation tools to our compiler toolchain as potential future work.

Logical Time Delays
A logical time delay between two reactions can be implemented using a logical action. As
a convenience, LF allows for connections to be annotated with an after-clause that specifies
a time delay. Such delay effectively shifts a produced output along the logical time line. As
such, this mechanism can be used to reduce the amount by which logical time lags physical
time, and account for the execution time of reactions. By choosing the logical delay between
two reactions connected to one another via ports—a producer and a consumer—such that
the logical delay exceeds the worst-case execution time (WCET) of the producer, the tags
of the events are always greater than the physical time at which they are produced. This
effectively assigns a logical execution time (LET) [93] to the producer, allowing the execution
of the consumer to be timed more precisely with respect to physical time.

4.2

Runtime Scheduling and Real-Time Constraints

The execution algorithm for reactors explained in Section 2.7 honors the data dependencies
that exist between reactions, but it leaves room for scheduling decisions that may affect
the system’s performance, both in terms of latency, throughput, and its ability to meet
deadlines. Specifically, on Line 16 of Algorithm 12 (the doStep procedure), the select
procedure that picks the next reaction to be executed from the pool of “ready” reactions
remains unspecified.
More generally, several key implementation details of the runtime algorithms discussed
in Section 2.7 are intentionally abstracted with mathematical notation. To get a better
understanding of some trade-offs an actual runtime scheduler is able to make, a bit more
detail is needed. Let us first assume that event queue QE and reaction queue QR are
implemented as a priority queue Using priority queues allows us to efficiently ordering
events and reactions, without having to perform expensive graph searches at runtime, for
instance. While QE simply has to order events by their tag, it is less clear how the priority
of reactions in QR should be encoded. There are several options. The most straightforward
way to prioritize reactions is to assign them a numerical value based on their position in
what is called a topological sort. A topological sort of the reaction graph γN (r) of some
top-level reactor r consists of a linear ordering of the graph’s vertices such that for every

CHAPTER 4. CONCURRENCY AND TIMING

89

directed edge (n0 , n) from reaction n0 to reaction n, n comes before n0 in the ordering. There
is often more than one ordering possible that satisfies this topological sorting constraint.
Algorithm 17 Assign levels to all reactions in a top-level reactor r
1: procedure assignLevels(r)
2:
(V, E) ← γN (r)
. Reaction graph; vertices are reactions and edges denote dependencies
3:
for each n ∈ V do
4:
l(n) ← 0
. Initialize the level of all nodes to zero
5:
end for
6:
S ← list({n ∈ V | @n0 ∈ V . (n, n0 ) ∈ E})
. Create list of start nodes
7:
while |S| > 0 do
8:
n ← pop(S)
. Remove one element from the list of start nodes
0
0
9:
for each n ∈ V . (n , n) ∈ E do
. Iterate over reactions that depend on n
10:
l(n0 ) ← max(l(n0 ), l(n) + 1))
. Assign level one higher than upstream neighbor
11:
E ← E \ {(n0 , n)}
. Remove visited edge from the graph
12:
if @n0 ∈ V . (n, n0 ) ∈ E then . Check whether unvisited upstream neighbors exist
13:
push(S, n)
. If not, add the node to the start list
14:
end if
15:
end for
16:
end while
17:
if |E| > 0 then
. If edges remain in the graph, there must be a cycle
18:
error: Cycle in graph.
19:
end if
20: end procedure

Since we are interested in executing reactions in parallel whenever the absence of data
dependencies allows us to do so, we are more interested in establishing a partial order than the
total order that we would obtain from an ordinary topological sort. With a slight adjustment
of any ordinary topological sort algorithm, we can assign levels instead of positions in a list.
This increases parallelism because any two reactions of equal depth can now execute in
parallel. In the LF compiler, we use an adapted variant of Kahn’s algorithm, shown in
Algorithm 17, to assign levels to reactions. This is still a conservative approximation of
the dependencies in our reaction graph, however. If there exists a dependency between n0
and n, then the level of n must be less than the level of n0 , denoted as l(n) < l(n0 ), but
if l(n) < l(n0 ), then this does not imply that there must exist a dependency (n0 , n) in the
reaction graph. More parallelism can be exposed through a more advanced encoding, which
we discuss in Section 4.3.
Levels alone, however, are already sufficient to exploit parallelism in common patterns
such as fork-join parallelism and pipelines. Figure 4.3 shows a typical scatter/gather pattern,
where all the Computation reactors can be executed in parallel provided there is a sufficient
number of worker threads to do so. In Fig. 4.4, a chain of reactions is triggered by a
timer with a specified period. Each reaction produces an output event that is logically
simultaneous with its input, but each stage of the pipeline is broken up by a delay specified

CHAPTER 4. CONCURRENCY AND TIMING

90

Figure 4.3: A diagram of an LF program realizing a typical scatter/gather pattern.
by the parameter period. This effectively breaks up the reaction graph into disconnected
subgraphs. At each tag, there is no dependency between any two reactions in the pipeline,
so they can all be executed in parallel.

Figure 4.4: A diagram of a pipeline pattern in LF; each stage executes in parallel.

Earliest-deadline-first Scheduling
While ordering reactions by level accounts for their dependencies, it does not account for
deadlines. If there is no risk of violating any dependencies, then it would pay off it execute a
reaction with an earlier deadline, because this would make it more likely for the deadline to
be met. This strategy was formalized by Liu and Layland [136] in 1973 and is since known
as Earliest Deadline First (EDF) scheduling, probably the most common dynamic priority
scheduling algorithm for real-time systems.
We have implemented a non-preemptive version of EDF scheduling in our C-based runtime by changing the sorting criterion of QR to take into account deadlines. To do this, a
preprocessing step is carried out in the compiler to ensure that each reaction inherits the earliest deadline among all of its downstream reactions in the reaction graph. The propagation
algorithm used for this is provided in Algorithm 18. Reactions without a specified deadline
and no downstream deadlines will have a deadline of ∞ (which in any practical realization
is the maximum value that can be expressed with the used data type).
For efficiency, we pack the deadline and the level in a single unsigned 64-bit integer. The
most significant 48 bits are reserved for the deadline and the remaining 16 bits are used for
the level. All time values in the C runtime have a nanosecond precision, meaning that with
48 bits a deadline can range from 10−9 s to roughly 2.8 × 105 s (almost half a week). With 16
bits to encode the level, we allow a maximum of 65536 levels.

CHAPTER 4. CONCURRENCY AND TIMING

91

Algorithm 18 Propagate deadlines between reactions in top-level reactor r
1: global variables
2:
(V, E) ← γN (r)
. Reaction graph; vertices are reactions and edges denote dependencies
3: end global variables
4: procedure assignDeadlines(r)
5:
for each n ∈ V . ∆(n) = ⊥ do
6:
∆(n) ← ∞
. Assign default deadline to reactions without a deadline
7:
end for
8:
for each n ∈ V . ∆(n) 6= ∞ do
9:
propagateDeadline(n)
. Propagate specified deadlines upstream
10:
end for
11: end procedure
12: procedure propagateDeadline(n)
13:
for each n0 ∈ V . (n, n0 ) do
14:
if ∆(n) = ⊥ then
15:
∆(n0 ) ← min(∆(n0 ), ∆(n))
. Inherit deadline if smaller than the current
16:
end if
17:
propagateDeadline(n0 )
. Continue to propagate upstream
18:
end for
19: end procedure

Preemption
The scheduler in the C runtime is currently non-preemptive, meaning that once started,
each reaction runs to completion without any interruptions from other reactions. This can
negatively impact the feasibility of schedules (i.e., the ability to meet deadlines). Specifically,
without preemption, there is no possibility to suspend the execution of reactions with a later
deadline in favor of ones with an earlier deadline that may be released while all worker
threads are occupied by less urgent reactions. When combined with a preemptive thread
scheduler (and a number of worker threads that exceeds the number of cores), the runtime
could dynamically change thread priorities to achieve preemption.

4.3

Exposing More Parallelism

It would be prohibitively expensive to walk the reaction graph at runtime to discover dependencies between any two reactions that are ready to execute, and ordering reactions by their
level (i.e., a reaction with no dependencies has level 0, it’s immediate downstream neighbors
have level 1, etc.) does not expose all parallelism. For instance, could add a parallel path
from the Source to Destination reactor that has not one but two reactions (n1 and n2 ) in
sequence, which jointly would take about as much compute time as the single reaction in
each Computation reactor. In that case, level l(n1 ) = 1 and thus would be allowed to execute
in parallel with the other reactions from Computation, but l(n2 ) = 2, meaning the second

CHAPTER 4. CONCURRENCY AND TIMING

92

reaction would be forced to wait for all parallel reactions to conclude, even though there
clearly is no dependency that would require this.
We can improve on this with a scheme similar in spirit as the fast dynamic casting
algorithm by Gibbs and Stroustrup [83]. Where the correctness of dynamic casting depends
on the existence a certain inheritance relationship, the correctness of selecting a next reaction
to execute hinges on the absence of certain data dependencies. Rather than walking the
inheritance tree, Gibbs and Stroustrup assign cleverly chosen IDs (prime numbers) to each
class, and use the modulo operator at runtime to figure out whether a cast is legal or not,
which is obviously much cheaper. Similarly, we assign IDs to reactions at compile time in
our scheme. But instead of primes, we use carefully chosen binary numbers, and instead
of the modulo operator, we use a bitwise AND to determine whether two reactions have a
directed path between each other; if they do, we say they are part of the same chain. We
denote the chain ID of a reaction n as i(n). A reaction n0 only truly depends on another
reaction n if the following predicate is true:
l(n) < l(n0 ) ∧ (i(n) & i(n0 )) 6= 0,
where & denotes bitwise AND. The cost of evaluating this predicate at runtime is extremely
low, and it can be evaluated lazily, meaning that the right-hand side only has to be evaluated
when the left-hand size evaluates to true.
Whereas the algorithm for assigning levels works from the roots of the dependency tree
toward its leaves, the traversal that assigns chain IDs (see Algorithm 19) works in the opposite
direction. The goal is to compute a path cover that consists of all paths between any pair of
vertices in the reaction graph consisting of a leaf node (a reaction that no reaction depends
on) and a root node (a reaction with no dependencies), and to assign a unique ID to each
such path. First, we assume some value for w, the width of the bitstring that encodes the
chain ID. We use 64 bits in our C runtime. Furthermore, we maintain a counter, c, that
we increment with each new leaf node that we visit. For each leaf, we create a fresh chain
ID that is simply 2c mod w , or, using binary operators: 1 << c % w. We then recursively
propagate that ID in a depth-first fashion. During that process, a mask gets constructed for
every visited node based on a bitwise OR of the masks constructed by subsequently visited
nodes. For any dependency that a node has beyond one, a new chain ID is allocated (i.e., c is
incremented), and then that new chain ID gets propagated. No new chain IDs are allocated
during the traversal unless branching occurs. When all the masks have returned after visiting
a node’s dependencies, its current ID is combined with the constructed mask, again using a
bitwise OR. This step ensures that each reaction has at least one bit in common with the
ID of reactions that it depends on.
Let us consider the dependency graph depicted in Figure 4.5. Assuming we have already
assigned a level to each node in the graph using Algorithm 17, we now need to assign IDs.
We start out with c = 1, and first visit H, because l(H) is greater than the level of any other
leaf node in the graph. We then proceed to visit F , E, C, and B. Once we reach B, we stop
the traversal and start backtracking. The reason for this is that there are other paths from

CHAPTER 4. CONCURRENCY AND TIMING

l=0
i = 10b

93

l=0
i = 100b

l=3
i = 111b

I

E

l=2
i = 11b
X

l=4
i = 1111b
C

F

A

B

D

G

H

l=0
i = 11001b

l=1
i = 11001b

l=2
i = 11000b

l=3
i = 10000b

l=5
i = 11111b

Figure 4.5: An example reaction graph with assigned levels and IDs.
H that lead to B—these paths have to be explored first. Before doing that, we temporarily
assign i(B) ← 1b .
Arriving back in C, we explore a new branch, meaning we increment c, visit X, and assign
i(X) ← 10b . We return 10b back to C and assign i(C) ← 11b . We then further backtrack to
E, visit I to which we assign i(i) ← 100b after having incremented c. Then 100b is returned,
so we assign i(E) ← 111b . Arriving back at F , we have another branch to explore, hence
we increment c and visit D. But D has a remaining visit count of 1, so we temporarily set
i(D) ← 1000b . We return, backtrack to F , and assign i(F ) ← 1111b .
Finally, we backtrack to H, after which we explore the last path. We increment c once
more, and we visit G, and then D. All paths to D have now been covered, so we continue
to visit B, which now also has a visit count of zero, meaning we proceed to A and assign
i(A) ← 11001b , which is a combination of 1b that was stored in F , 1000b that was stored
in G, and 10000b the identifier associated with the current path. As we backtrack, the
last assignments to be made are i(B) ← 11001b , i(D) ← 11000b , i(G) ← 10000b , and
i(H) ← 11111b . The longest chain in graph in Figure 4.5 consists of the shaded nodes H, F ,
E, C, B, and A. We have four more chains: (H, G, D, B, A), (H, F, D, B, A) (H, F, E, C, X),
and (H, F, E, I).
For a reaction graph that has more than w chains in it, the modulo operator used on
Lines 15 and 37 facilitates the reuse of chain IDs, which could limit the amount of exposed
parallelism. In a less conservative approach, one could simply use a larger w, which would
come at the cost of having to do multiple bitwise ANDs at runtime if w exceeds the word
size of the architecture. Heuristics could also be used to find with a more economical assign-

CHAPTER 4. CONCURRENCY AND TIMING

94

ment than the one achieved with Algorithm 19. Specifically, our algorithm would naively
assign different IDs to each chain in the reaction graph of the example in Figure 4.3, which
is unnecessary because the reactions of each Computation reaction can already execute in
parallel by virtue of them all having the same level. We leave the implementation of such
improvements for further work.
Note that we avoid visiting chains more than once by breaking off the recursion when
there are still other paths left that need to be visited in order to determine all bits in the
chain ID that is to be propagated to upstream reactions. Each leaf node is visited once,
and every other node will be visited once for each path from a leaf node that reaches it.
Only after all dependent reactions have been visited will the propagation of chain IDs to
upstream reactions continue. Since the number of nodes to visit is bounded by the number
dependencies that each node has (and in the worst case each node depends on every other
node), the worst-case complexity of Algorithm 19 is O(|V |2 ).

4.4

Further Optimizations

There are more opportunities for runtime optimizations. We discuss some of them.

Immediate Reactions
When a reaction sets a value on a port, any reactions that are triggered as a consequence
are added to the reaction queue QR . Once the reaction concludes, QR is checked to find
out which reaction to execute next. Sometimes the next reaction is precisely the reaction
that was pushed onto QR a moment earlier by the preceding reaction. If the preceding
reaction triggered exactly one reaction, then the overhead associated with interacting with
QR can be avoided by executing the triggered immediately, bypassing QR altogether. In
the multi-threaded runtime, this avoids acquiring a mutex lock—if there are no deadlines in
the program. If there are deadlines, then the queue still must be checked to determine the
earliest deadline in QR (or else this optimization could violate the EDF scheduling policy).
This optimization has been implemented in the C runtime.

Reacting Ahead of Physical Time
Generally, an event should not trigger any reaction before physical time has surpassed the
time value of its tag. This prevents a scenario where an event gets scheduled with a tag
smaller than the tag of an event that has already been released into the runtime system. This,
however, is a conservative rule that can be relaxed under certain circumstances. For instance,
if there are no physical actions in the program, then this scenario will simply never occur.
But even if there are physical actions, their minimum spacing might present opportunities
for safely moving ahead of physical time for limited time intervals. For example, if a physical
action a has a minimum spacing s(a) of 20 ms, and the last event L(a) = g, then we know

CHAPTER 4. CONCURRENCY AND TIMING

95

Algorithm 19 Assign chain identifiers to reactions in a top-level reactor r
1: global variables
2:
(V, E) ← γN (r)
. Reaction graph; vertices are reactions and edges denote dependencies
3:
c←0
. Global branch count; increases during graph traversal
4:
const w ← 64
. Word size; 64 bits by default
5: end global variables
6:
7: procedure assignChainIDs(r)
8:
for each n ∈ V do
9:
visitCount(n) ← | {n0 ∈ V | (n0 , n) ∈ E} |
. Initialize visit count
10:
end for
11:
leafs ← {n ∈ V | @(n0 , n) ∈ E}
12:
while leafs 6= ∅ do
13:
highest ← {n ∈ leafs | ∀n0 ∈ leafs . l(n) ≥ l(n0 )}
. Next nodes to visit
14:
for each n ∈ highest do
. Visit leaf nodes, highest level first
15:
propagateID(n, 2 c mod w )
. Propagate ID based on branch count
16:
end for
17:
leafs ← leafs \ highest
18:
end while
19: end procedure
20: procedure propagateID(current, chainID)
21:
c←c+1
. Increment branch count
22:
mask ← chainID
. Bitmask to be adjusted based on upstream chainIDs
23:
upstream ← {n ∈ V | (n, current) ∈ E}
. Find upstream neighboring nodes
24:
first ← true
25:
id ← i(current) | chainID
. Bitmask to be passed as chainID to upstream nodes
26:
visitCount(n) ← visitCount(n) − 1
27:
if visitCount(n) > 0 then
28:
i(current) ← id
. Update node and return
29:
return chainID
30:
end if
31:
while upstream 6= ∅ do
32:
nearest ← {n ∈ upstream | ∀n0 ∈ upstream . l(n) ≥ l(n0 )}
. Next nodes to visit
33:
for each node ∈ nearest do
. Visit upstream neighbors, highest level first
34:
if first then
35:
first ← f alse
36:
else
37:
id ← 2 c mod w
. Recalculate chainID passed to upstream neighbors
38:
end if
39:
mask ← mask | propagateID(node, id)
. Update mask (bitwise OR)
40:
end for
41:
upstream ← upstream \ nearest
42:
end while
43:
i(current) ← i(current) | mask
. Update chainID of current node (bitwise OR)
44:
return mask
45: end procedure

CHAPTER 4. CONCURRENCY AND TIMING

96

that no event will appear on a with a tag earlier than g 0 = g + (20 ms, 0), meaning it would
be safe to handle an event with a tag g 00 provided that g 00 < g. When this optimization is
applied, triggered reactions of realtime reactors (see Section 3.5) would simply have to wait
in the reaction queue until T > π1 (g 00 ), also blocking progress of any triggered reactions that
depend on them. This would still allow for an amount of “precomputation” upstream of
realtime reactors, thereby tightening the realtime reactors’ synchronization to physical time.

Relaxing the Barrier Synchronization
Another aspect of the default execution algorithm for reactors that limits the amount of
work that can be done in parallel is the barrier synchronization that occurs after each
synchronous-reactive step. While effective, this is relatively crude measure to ensure that
each reactor observes events in tag order and has its reactions triggered accordingly. For
instance, a reaction with no dependencies (e.g., driven by a timer) could, in principle, ignore
the barrier and precompute future output values as long as it would not present those to
downstream receivers ahead of time. And by “ahead of time” we mean “before its reactions
to events with earlier tags have concluded.” What events with earlier tags may appear (and
whether these, too, can be precomputed) depends on information that can be gleaned from
the structure of the program. Again, the minimum spacing property of actions can open up
a time window during which it is known that particular events will be absent. A reaction
could safely bypass the barrier if all its dependencies are either precomputed or known to be
absent.
It remains an open question how opportunities for precomputation can be exploited efficiently. To an extent, the decentralized coordination scheme for federated reactors described
in Section 5.2 already realizes some of these optimizations. Under decentralized coordination,
federates advance time independently (albeit subject to constraints), but all reactors within
each federate are still synchronized using a barrier. Of course, federated execution also comes
at the cost of serialized communication through sockets instead of communication through
shared memory. Thus, if this kind of approach were to be leveraged for performance gain,
then the amount of extra parallel computation would have to outweigh the communication
overhead of federated execution.

Static Scheduling
For programs that are limited to a restricted subset of behaviors, such as synchronous
dataflow [120], an optimized static schedule could substitute the dynamic runtime scheduler. This could be done automatically in the LF compiler directed by some target property.
We leave this for future work.

CHAPTER 4. CONCURRENCY AND TIMING


```
