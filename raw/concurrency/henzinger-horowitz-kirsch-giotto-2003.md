# Giotto: A Time-Triggered Language for Embedded Programming (Henzinger, Horowitz, Kirsch)

> Source: https://www.cs.uni-salzburg.at/~ck/content/publications/journals/ProcIEEE03-Giotto.pdf (Proc. IEEE 91(1):84-99)
> Collected: 2026-12-02
> Published: 2003-01

_Note: Full text extracted with `pdftotext`._

Giotto: A Time-Triggered Language for
Embedded Programming
THOMAS A. HENZINGER, MEMBER, IEEE, BENJAMIN HOROWITZ, MEMBER, IEEE, AND
CHRISTOPH M. KIRSCH
Invited Paper

Giotto provides an abstract programmer’s model for the
implementation of embedded control systems with hard real-time
constraints. A typical control application consists of periodic software tasks together with a mode-switching logic for enabling and
disabling tasks. Giotto specifies time-triggered sensor readings,
task invocations, actuator updates, and mode switches independent
of any implementation platform. Giotto can be annotated with
platform constraints such as task-to-host mappings, and task and
communication schedules. The annotations are directives for the
Giotto compiler, but they do not alter the functionality and timing
of a Giotto program. By separating the platform-independent from
the platform-dependent concerns, Giotto enables a great deal of
flexibility in choosing control platforms as well as a great deal
of automation in the validation and synthesis of control software.
The time-triggered nature of Giotto achieves timing predictability,
which makes Giotto particularly suitable for safety-critical applications.
Keywords—Control systems, embedded software, programming
languages, real-time systems.

I. INTRODUCTION
Giotto provides a programming abstraction for hard
real-time applications that exhibit time-periodic and
multimodal behavior, as in automotive, aerospace, and
manufacturing control.

Manuscript received December 20, 2001; revised August 31, 2002. This
work was supported in part by the Air Force Office of Scientific Research
Multidisciplinary University Research Initiative under Grant F49620-00-10327; in part by the Defense Advanced Research Projects Agency Software Enabled Control program under Grant F33615-C-98-3614; in part by
the MARCO Gigascale Silicon Research Center under Grant 98-DT-660;
and in part the National Science Foundation under Grant CCR-0208875.
A preliminary version of this paper appeared in Lecture Notes in Computer
Science, Embedded Software, Heidelberg, Germany: Springer-Verlag, 2001,
vol. 2211, pp. 166–184.
The authors are with the Department of Electrical Engineering and
Computer Sciences, University of California, Berkeley, CA 94720-1770
USA (e-mail: tah@eecs.berkeley.edu; bhorowit@cs.berkeley.edu;
cm@eecs.berkeley.edu).
Digital Object Identifier 10.1109/JPROC.2002.805825

Traditional control design happens at a mathematical level
of abstraction, with the control engineer manipulating differential equations and mode-switching logic using tools such
as Matlab or MatrixX. Typical activities of the control engineer include modeling of the plant behavior and disturbances, deriving and optimizing control laws, and validating
functionality and performance of the model through analysis
and simulation. If the validated design is to be implemented
in software, it is then handed off to a software engineer who
writes code for a particular platform (we use the word “platform” to stand for a hardware configuration together with a
real-time operating system). Typical activities of the software
engineer include decomposing the necessary computational
activities into periodic tasks, assigning tasks to CPUs and
setting task priorities to meet the desired hard real-time constraints under the given scheduling mechanism and hardware
performance, and achieving the desired degree of fault tolerance through replication and error correction. While limited automation for these activities is available in the form
of code-generation tools, the software engineer has final authority over putting the implementation together through an
often iterative process of code integration, testing, and optimization.
Giotto provides an intermediate level of abstraction, which
1) permits the software engineer to communicate more effectively with the control engineer; and 2) keeps the implementation and its properties more closely aligned with
the mathematical model of the control design. Specifically,
Giotto defines a software architecture of the implementation
which specifies its functionality and timing. Functionality
and timing are sufficient and necessary for ensuring that the
implementation is consistent with the mathematical model.
On the other hand, Giotto abstracts away from the realization of the software architecture on a specific platform, and
frees the software engineer from worrying about issues such
as hardware performance and scheduling mechanism while
communicating with the control engineer. After writing a

0018-9219/03$17.00 © 2003 IEEE

84

PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

Giotto program, the second task of the software engineer
remains, of course, to implement the program on the given
platform. In Giotto, this second task, which requires no interaction with the control engineer, is effectively decoupled
from the first, and can in large parts be automated by increasingly powerful compilers. Giotto compilation guarantees the
preservation of functionality and timing, and thus removes
the need for a tedious and error-prone iteration of code evaluation and optimization.
The Giotto design flow is shown in Fig. 1. The separation
of logical correctness concerns (functionality and timing)
from physical realization concerns (mapping and scheduling)
has the added benefit that a Giotto program is entirely platform independent and can be compiled on different, even heterogeneous, platforms.
Motivating Example.
Giotto is designed specifically for embedded control applications. Consider a typical fly-by-wire flight control system
[1], [2], which consists of three types of interconnected components (see Fig. 2): sensors, CPUs for computing control
laws, and actuators. The sensors include an inertial measurement unit (IMU), for measuring linear acceleration and angular velocity; a global positioning system (GPS), for measuring position; an air data measurement system, for measuring such quantities as air pressure; and the pilot’s controls,
such as the pilot’s stick. Each sensor has its own timing properties: the IMU, for example, outputs its measurement 1000
times/s, whereas the pilot’s stick outputs its measurement
only 500 times/s. Three separate control laws—for pitch, lateral, and throttle control—need to be computed. The system
has four actuators: two for the ailerons, one for the tailplane,
and one for the rudder. The timing requirements on the control laws and actuator tasks are also shown in Fig. 2. The
reader may wonder why the actuator tasks need to run more
frequently than the control laws. The reason is that the actuator tasks are responsible for the stabilization of quickly
moving mechanical hardware, and thus need to be an order
of magnitude more responsive than the control laws.
We have just described one operational mode of the
fly-by-wire flight control system, namely, the cruise mode.
There are four additional modes: the takeoff, landing,
autopilot, and degraded modes. In each of these modes,
additional sensing tasks, control laws, and actuating tasks
need to be executed, as well as some of the cruise tasks
removed. For example, in the takeoff mode, the landing gear
must be retracted. In the autopilot mode, the control system
takes inputs from a supervisory flight planner, instead of
from the pilot’s stick. In the degraded mode, some of the
sensors or actuators have suffered damage; the control
system compensates by not allowing maneuvers which are
as aggressive as those permitted in the cruise mode.
The Giotto Abstraction.
Giotto provides a programmer’s abstraction for specifying control systems that are structured like the previous
fly-by-wire example. The basic functional unit in Giotto
is the task, which is a periodically executed piece of, say,
C code. Several concurrent tasks make up a mode. Tasks
can be added or removed by switching from one mode to

Fig. 1. Giotto-based control-systems development.

another. Tasks communicate with each other, as well as with
sensors and actuators, by so-called drivers, which is code
that transports and converts values between ports. While a
task represents application-level computation that consumes
a nonnegligible amount of CPU time, a driver is bounded
code that can be executed essentially instantaneously on
the system level, with environment interrupts disabled
(more precisely, drivers satisfy the synchrony assumption
[3], that they can be executed before the environment state
changes1 ). In this way, the Giotto abstraction integrates
scheduled computation (tasks) and synchronous communication (drivers). The periodic invocation of tasks, the
reading of sensor values, the writing of actuator values,
and the mode switching are all triggered by real time.
may be invoked every 2 ms and
For example, one task
read a sensor value on each invocation;2 another task
may be invoked every 3 ms and write an actuator value on
each completion; and a mode switch may be contemplated
every 6 ms. This time-triggered semantics enables efficient
reasoning about the timing behavior of a Giotto program, in
particular, whether it conforms to the timing requirements of
a mathematical (e.g., Matlab) model of the control design.
A Giotto program does not specify where, how, and when
tasks are scheduled. The Giotto program with tasks and
can be compiled on platforms that have a single CPU
(by time sharing the two tasks) as well as on platforms with
two CPUs (by parallelism); it can be compiled on platforms
with preemptive priority scheduling (such as most real-time
operating systems) as well as on truly time-triggered platforms [such as the time-triggered architecture (TTA) [4]].
All the Giotto compiler needs to ensure is that the semantics of the program—i.e., functionality and timing—is preserved. To this end, the compiler needs to solve a possibly
distributed scheduling problem. This can be difficult, and to
make the job of the compiler easier, a Giotto program can be
annotated with compiler directives in the form of platform
constraints. A platform constraint may map a particular task
to a particular CPU, assign a particular priority to a particular
task, or schedule a particular communication event between
tasks in a particular time slot. Such annotations, however, in
1Since drivers cannot depend on each other, no issues of fixed-point semantics arise.
2While any choice of time unit is possible, we use milliseconds throughout
the paper.

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

85

Fig. 2.

A fly-by-wire flight control system.

no way modify the functionality and timing of a Giotto program; they simply aid the compiler in realizing the semantics
of the program.
Outline of the Paper.
We first give an informal introduction to Giotto in Section II, followed by a formal definition of the language in
Section III. In Section IV, we define an abstract version of
the scheduling problem that needs to be solved by the Giotto
compiler, and we illustrate how a program can be annotated
to guide distributed code generation. In Section V, we give
pointers to current Giotto implementations and relate Giotto
to the literature.
II. INFORMAL DESCRIPTION OF GIOTTO
Ports.
In Giotto all data is communicated through ports. A port
represents a typed variable with a unique location in a globally shared name space. We use the global name space for
ports as a virtual concept to simplify the definition of Giotto.
An implementation of Giotto is not required to be a sharedmemory system. Every port is persistent in the sense that the
port keeps its value over time, until it is updated. There are
mutually disjoint sets of sensor ports, actuator ports, and task
ports in a Giotto program. The sensor ports are updated by the
environment; all other ports are updated by the Giotto program. The task ports are used to communicate data between
concurrent tasks. Task ports can also be used to transfer data
from one mode to the next: task ports can be designated as
mode ports of a given mode, and assigned a value every time
the mode is entered.
Tasks.
A typical Giotto task is shown in Fig. 3. The task has a
of two output ports, all
set of two input ports and a set
of which are depicted by bullets. The input ports of are distinct from all other ports in the Giotto program. The output
ports of may be shared with other tasks as long as the tasks
are not invoked in the same mode. In general, a task may
have an arbitrary number of input and output ports. A task
may also maintain a state, which can be viewed as a set of
86

Fig. 3.

A task t.

Fig. 4. An invocation of task t.

private ports whose values are inaccessible outside the task.
. Finally, the task has a funcThe state of is denoted by
tion from its input ports and its current state to its output
ports and its next state. The task function is implemented
by a sequential program, and can be written in an arbitrary
programming language. It is important to note that the execution of has no internal synchronization points and cannot
be terminated prematurely; in Giotto all synchronization is
specified explicitly outside of tasks. For a given platform, the
Giotto compiler will need to know the worst case execution
time of on each available CPU.
Task Invocations.
Giotto tasks are periodic tasks: they are invoked at regularly spaced points in time. An invocation of a task is
shown in Fig. 4. The task invocation has a frequency
given by a nonzero natural number; the real-time frequency
will be determined later by dividing the real-time period of
. The task invocation specifies a
the current mode by
driver which provides values for the input ports . The
first input port is loaded with the value of some other port ,
and the second input port is loaded with the constant value
. In general, a driver is a function that converts the values
of sensor ports and mode ports of the current mode to values
for the input ports, or loads the input ports with constants.
Drivers can be guarded: the guard of a driver is a predicate
on sensor and mode ports. The invoked task is executed only
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

Fig. 5. The time line for an invocation of task t.

if the driver guard evaluates to true; otherwise, the task execution is skipped.
The time line for an invocation of the task is shown
with a
in Fig. 5. The invocation starts at some time
communication phase in which the driver guard is evaluated
and the input-port values are loaded. The Giotto semantics
prescribes that the communication phase—i.e., the execution of the driver —is performed in logically zero time. In
other words, a Giotto driver is an atomic unit of computation that cannot be interrupted. The synchronous communication phase is followed by a scheduled computation phase.
the state
The Giotto semantics prescribes that at time
and output ports of are updated to the (deterministic) result
. The
of applied to the state and input ports of at time
and
is determined
length of the interval between
. We say that the task is logically
by the frequency
to time
. The Giotto logical abrunning from time
straction does not specify when, where, and how the actual
and
computation of is physically performed between
. However, the time at which the task output ports are updated is determined; and, therefore, for any given real-time
trace of sensor values, all values that are communicated between tasks and to the actuator ports are determined [5]. Instantaneous communication and time-deterministic computation are the two essential ingredients of the Giotto logical
abstraction. A compiler must be faithful to this abstraction;
, and
for example, task inputs may be loaded after time
the execution of may be preempted by other tasks, as long
the values of the task output ports are those
as at time
specified by the Giotto semantics.
Modes.
A Giotto program consists of a set of modes, each of which
repeats the invocation of a fixed set of tasks. The Giotto program is in one mode at a time. Possible transitions from
a mode to other modes are specified by mode switches. A
mode switch can remove some tasks, and add others.
Formally, a mode consists of a period, a set of mode ports,
a set of task invocations, a set of actuator updates, and a set
which contains
of mode switches. Fig. 6 shows a mode
and . The period of
is
invocations of two tasks,
10 ms; that is, while the program is in mode , its execution
repeats the same pattern of task invocations every 10 ms. The
task has two input ports, and , two output ports, and
, a state
, and a function . The task is defined
in a similar way. Moreover, there is one sensor port , one
actuator port , and a mode port , which is not updated by
any task in mode . The value of stays constant while the

m.

Fig. 6.

A mode

Fig. 7.

The time line for a round of mode

m.

program is in mode ; it can be used to transfer a value from
a previous mode to mode . In addition to , all output ports
of tasks invoked in the mode— , , , and —are, by
default, also mode ports; they must be initialized on entering
mode . The mode ports are visible outside the scope of ,
as indicated by the dashed lines. A mode switch may copy the
values at these ports to mode ports of a successor mode. The
,
invocation of task in mode has the frequency
which means that is invoked once every 10 ms while the
program is in mode . The invocation of in mode has
the driver , which copies the value of the mode port
into and the value of the output port of into . The
, which means
invocation of task has the frequency
that is invoked once every 5 ms as long as the program is
has the driver , which
in mode . The invocation of
of to , the sensor port to
connects the output port
, and the output port
of to . The mode has one
actuator update, which is a driver that copies the value of
the output port of to the actuator port with the actuator
; that is, once every 10 ms.
frequency
Fig. 7 shows the exact timing of a single round of mode
, which takes 10 ms. As long as the program is in mode
, one such round follows another. The round begins at the
time instant with an instantaneous communication phase
for the invocations of tasks and , during which the two
and
are executed. The Giotto semantics does
drivers

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

87

Fig. 9. A mode switch  from mode m to mode m .

Fig. 8. A mode m .

not specify how the computations of the task functions
and are physically scheduled; they could be scheduled in
any order on a single CPU, or in parallel on two CPUs. The
Giotto semantics specifies only that after 5 ms, at time instant
, the results of the scheduled computation of
are made
available at the output ports of . The second invocation of
begins with another execution of driver , still at time ,
which samples the most recent value from the sensor port
. However, the two invocations of
start with the same
is not
value at input port , because the value stored in
ms, no matter whether or
updated until time instant
finishes its actual computation before . According
not
to the Giotto semantics, the output values of the invocation of
must not be available before . Any implementation that
schedules the invocation of before the first invocation of
must therefore keep available two sets of values for the output
ports of . The round is finished after writing the output
values of the invocation of and of the second invocation
of to their output ports at time , and after updating the
actuator port at the same time. The beginning of the next
is loaded with the new
round shows that the input port
value produced by .
Mode Switches.
To give an example of mode switching, we introduce a
second mode , shown in Fig. 8. The main difference beis that
replaces the task by a new task
tween and
, which has a frequency
of 4 in
. Note that
has
a new output port , but also uses the same output port
as . Moreover, has a new driver , which connects the
output port of to the input port , the sensor port to
, and the output port of to . The task in mode
has the same frequency and uses the same driver as in mode
. The period of , which determines the length of each
round, is again 10 ms. This means that in mode , the task
is invoked once per round, every 10 ms; the task is invoked four times per round, every 2.5 ms; and the actuator
is updated once per round, every 10 ms.
A mode switch describes the transition from one mode to
another mode. For this purpose, a mode switch specifies a
switch frequency, a target mode, and a driver. Fig. 9 shows
to target mode
with the
a mode switch from mode
and the driver . The guard of
switch frequency
the driver is called the exit condition, as it determines whether
88

Fig. 10.

The time line for the mode switch  at time  .

or not the switch occurs. The exit condition is evaluated periodically, as specified by the switch frequency. As usual, the
switch frequency of two means that the exit condition of
is evaluated every 5 ms, in the middle and at the end of each
round of mode . The exit condition is a Boolean-valued
condition on sensor ports and the mode ports of . If the exit
condition evaluates to true, then a switch to the target mode
is performed. The mode switch happens by executing the
;
driver , which provides values for all mode ports of
specifically, loads the constant into , the value of the
into , and ensures that , , and
keep
mode port
their values (this is omitted from Fig. 9 to avoid clutter). Like
all drivers, mode switches are performed in logically zero
time.
Fig. 10 shows the time line for the mode switch peruntil
and
formed at time . The program is in mode
then enters mode . Note that until time , the time line
corresponds to the time line shown in Fig. 7. At time , first
the invocation of task is completed, then the mode driver
is executed. This finishes the mode switch. All subsequent
indepenactions follow the semantics of the target mode
just now through
dently of whether the program entered
a mode switch, at 5 ms into a round, or whether it started the
. Specifically, the driver
current round already in mode
for the invocation of task is executed, still at time . Note
of
has just received the value of
that the output port
from task
by the mode driver . At
the output port
time , task is invoked a second time, and at time , the
round is finished, because this is the earliest time after the
can
mode switch at which a complete new round of mode
begin. Now the input port of task is loaded with the constant from the mode port . In this way, task can detect
that a mode switch occurred.
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

A mode switch may occur while a task is logically running; in this case, we say that the mode switch logically interrupts the task invocation. For a mode switch to be legal,
the target mode is constrained so that all task invocations that
may be logically interrupted by a mode switch can be continued in the target mode. In our example, the mode switch
can occur at 5 ms into a round of mode , while the task
is logically running. Hence the target mode
must also
is 10 ms, as for
invoke . Moreover, since the period of
must be identical to the
mode , the frequency of in
frequency of in , namely, one. If, alternatively, the pewere 20 ms, then the frequency of in
would
riod of
have to be two.

all driver names are uniquely declared, and we write
for the set of declared driver names.
4) A set of mode declarations. A mode declaration
,
,
,
)
( , ,
consists of a mode name , a positive mode pe, a set
of
riod
of task invocations, a set
mode ports, a set
of actuator updates, and a set
of
mode switches. We require that all mode names are
for the set of
uniquely declared, and we write
declared mode names.
a) Each

invocation
consists of a task frequency
, a task
such
, and a
that
such that
task driver

III. FORMAL DEFINITION OF GIOTTO

task

A. Syntax
Rather than specifying a concrete syntax for Giotto, we
formally define the components of a Giotto program in
a more abstract way. In practice, Giotto programs can be
written in a concrete, C-like syntax.
A Giotto program consists of the following components.
1) A set of port declarations. A port declaration
consists of a port name , a type
, and an initial value
. We require
that all port names are uniquely declared; that is, if
and
are distinct port declarations,
. The set
of declared port names
then
of sensor ports,
is partitioned into a set
of actuator ports, a set
of
a set
of task output ports,
task input ports, a set
of task private ports. Given a
and a set
, we use notation such as
for
port
for the initial value of . A
the type of , and
of ports is a function
valuation for a set
to a value in
. We
that maps each port
for the set of valuations for .
write
2) A set of task declarations. A task declaraconsists of a task
tion
of input ports,
name , a set
of output ports, a set
a set
of private ports, and a task
.
function :
and
If
are distinct task declarations, then we require that
and
. Tasks may
share output ports as long as the tasks are not invoked
in the same mode, as discussed later. We write
for the set of declared task names.
3) A set of driver declarations. A driver declaraconsists of a driver name
tion
, a set
of source ports, a driver
, a set
guard :
of destination ports, and a driver function :
. When the driver
is
called, the guard is evaluated, and if the result is
true, then the function is executed. We require that

and
. The invoked task only
updates mode and private ports; the task driver
reads only mode and sensor ports, and updates
and
are
the input ports of . If
, then
distinct task invocations in
; that is,
we require that
tasks sharing output ports must not be invoked
in the same mode.
b) Each actuator update
consists of an actuator frequency
,
and an actuator driver
such that
and
. The actuator driver
reads only mode ports, no sensor ports, and
and
updates only actuator ports. If
are distinct actuator updates in
,
; that
then we require that
is, in each mode, an actuator can be updated by
at most one driver.
c) Each mode switch
consists of a mode-switch
, a target mode
frequency
, and a mode driver
such
that
and
. The mode
reads only mode and sensor ports,
driver
and updates the mode ports of the target mode
. If
and
are distinct mode
, then we require
switches in
either
that for all valuations
false or
false. It follows
that all mode switches are deterministic.
5) A start mode

.

,
The program is well-timed if for all modes
, and
all task invocations
,
all mode switches
, then there exists a task invocaif
with
tion
. The well-timedness condition ensures that
mode switches do not terminate tasks: if a mode switch

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

89

occurs when a task is logically running, then the same task
must be present also in the target mode.
B. Semantics
conA program configuration
, a mode time
, a valuation
sists of a mode
for all ports, a set
of ac. The set
tive tasks, and a time stamp
contains all tasks that are logically running, whether or not
they are physically running by expending CPU time. The
measures the amount of time that has elapsed
number
since the last mode switch, unless some tasks were logically
running at the time of the last mode switch, in which case
“dates back” the mode switch to the closest time instant
before the mode switch when the current mode could have
started from its beginning with all its tasks. For a program
, we write
for the
configuration and a set
that agrees with on the values of all
valuation in
ports in .
include:
The mode frequencies of a mode
for all task invocations
1) the task frequencies
; 2) the actuator frequencies
for all actuator updates
; and 3)
for all mode switches
the mode-switch frequencies
. Let
be the least
common multiple of the mode frequencies of . During
an execution, as long as the program is in mode , the
time
program configuration is updated every
units. Each update results from a sequence of five types of
events: first, some tasks are completed (i.e., removed from
the active set); second, some actuators are updated; third,
some sensors are read; fourth, a mode switch may occur;
fifth, some new tasks are activated.
Let us be more precise. Consider a program configuration
. We need the following auxiliary
definitions.
is com1) A task invocation
, and is an
pleted at configuration if
.
integer multiple of
is eval2) An actuator update
uated at configuration if is an integer multiple of
.
is
3) A mode switch
evaluated at configuration if is an integer multiple
.
of
is eval4) A task invocation
uated at configuration if is an integer multiple of
.
, mode switch
,
The actuator update
is enabled at configuration
or task invocation
if it is evaluated at and
true.
is a successor configuraThe program configuration
results from by the following nine steps,
tion of if
called Giotto micro steps. These are the steps a Giotto pro,
gram performs whenever it is invoked, initially with
, and
.
90

1) [Update Task Output and Private Ports] Let
be the set of tasks such that a task
invocation of the form
is completed at configuration . Consider a port
. If
for some task
, then define
; other. This gives the new
wise, define
values of all task output and private ports. Note that
ports are persistent in the sense that they keep their
be the
values unless they are modified. Let
on the values of
configuration that agrees with
, and otherwise agrees with
.
2) [Update Actuator Ports] Consider a port
. If
for some actuator update
that is enabled at configuration
, then define
;
. This gives the new
otherwise, define
be the configuravalues of all actuator ports. Let
on the values of
,
tion that agrees with
.
and otherwise agrees with
3) [Update Sensor Ports] Consider a port
. Let
be any value in
;
that is, sensor ports change nondeterministically.
This is not done by the Giotto program, but by the
environment. All other parts of a configuration are
updated deterministically, by the Giotto program. Let
be the configuration that agrees with
on
, and otherwise agrees with
the values of
.
4) [Update Mode] If a mode switch
is enabled at configuration
, then
; otherwise, define
. This
define
determines if there is a mode switch. Recall that at
most one mode switch can be enabled at any configube the configuration with mode
ration. Let
that otherwise agrees with
.
.
5) [Update Mode Ports] Consider a port
for some mode switch
If
that is enabled at configuration
,
;
then define
.
otherwise, define
This gives the new values of all mode ports of the
target mode. Note that mode switching updates also
the output ports of all tasks that are logically running. This does not affect the execution of . When
completes, its output ports are again updated, by . Let
be the configuration that agrees with
on
, and otherwise agrees with
the values of
.
6) [Update Mode Time] If no mode switch in
is enabled at configuration
,
then define
. Otherwise, suppose that a mode
to the
switch is enabled at configuration
target mode . Let
.
, then define
. Otherwise,
If
let
be the least common multiple of the set
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

Fig. 11.

The abstract syntax of a Giotto program with two modes.

for some
of task periods for running tasks; then
is the time it takes during a round of mode
to complete all running tasks simultaneously. Let
be the least integer multiple of such that
;
then
is the time until the next simultaneous
. Thus,
completion point. Define
a mode switch always jumps as close as possible to
be
the end of a round of the target mode. Let
that otherwise
the configuration with mode time
agrees with
.
7) [Update Task Input Ports] Consider a port
. If
for some task
that is
invocation
enabled at configuration
, then define
; otherwise,
. This gives the new values of
define
all task input ports. Let
be the configuration
on the values of
, and
that agrees with
otherwise agrees with
.
be the set
8) [Update Active Tasks] Let
of tasks such that a task invocation of the form
is enabled at config. The new set of active tasks is
uration
. Let
be the configuration with the set
of
active tasks that otherwise agrees with
.
be the least integer multiple
9) [Advance Time] Let
such that
; this is the
of
time of the next event (task invocation, actuator update,
or mode switch) in mode . The next time instant at
which the Giotto program is invoked is
time
units in the future; an implementation may use a timer
. Let
interrupt for this. Let

be the configuration with mode time
and time
that otherwise agrees with
.
stamp
An execution of a Giotto program is an infinite sequence
of program configurations
such that: 1)
with
for all ports
; and 2)
is a successor configuration of
for all
. Note that there can be a mode switch at the
start time of the program, but there can never be two mode
switches in a row without any time passing.
C. Example
We use the simple Giotto program from Fig. 11 to illustrate Giotto’s semantics. This program contains two modes,
and
. Mode
has a period of 6 ms, and invokes
and , with frequencies of one and two, retwo tasks,
has a period of 12 ms, and invokes
spectively. Mode
and the task , with frequencies of two and three, respecand
tively. The tasks and both read the sensor port
write to the same output port . This is possible because
and are invoked in different modes. The task reads
and writes to the output port , which is read by the actuator driver to write the actuator port . In both modes, the
evaluates a posactuator update occurs every 6 ms. Mode
every 3 ms;
contemplates
sible mode switch to mode
every 4 ms. These mode switches are
switching back to
controlled by the driver , which reads the sensor port .
A mode change occurs if contains the value 1. Both mode
and . We asswitches, when enabled, write the ports
sume that with the exception of , the guards of all other
drivers are always true. The initial values of the sensor and
input ports are omitted from the figure, as they are written
before being read.
To illustrate the semantics of this program, consider an exthat begins with the following
ecution

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

91

Fig. 12.

The time line for an execution of the program from Fig. 11.

program configurations:

The execution
starts in mode
, but switches imme. At configuration
, the execution
diately to mode
(note that a mode switch in a
switches back to mode
is reflected only in the successor configconfiguration
). The execution remains in mode
until
uration
configuration .
Fig. 12 shows an initial segment of the time line for . At
is used to update the actuator port . The
0 ms, the port
sensor port is read by the mode driver . The guard of
evaluates to true, indicating a mode change; thus, the port
is updated (port is also updated but not used; therefore, it
is omitted in the figure). Port provides the input to task .
The sensor provides the input to task . At 4 ms, task
completes; the sensor port is updated, but no mode change
occurs; and the sensor provides input to a new invocation
of task . At 6 ms, task completes; the actuator port is
updated using the output of ; and a new invocation of task
starts. At 8 ms, task completes; sensor is updated; and
evaluates to true, indicating
the guard of the mode driver
and updating ports
and
(neither
a switch to mode
port is used; therefore, both are omitted in the figure). At 9
ms, sensor is updated again, but no mode change occurs;
sensor is updated; and an invocation of task begins. At
are all
12 ms, both tasks and complete; , , and
updated; and new invocations of and start. Note that at
the time of the mode switch at 8 ms, the mode time of the
is 2 ms, because task has been logically
target mode
running for 2 ms. For the duration of 1 ms, task is the only
running task, until at mode time 3 ms (real time 9 ms), an
invocation of task is added. At mode time 6 ms (real time
is finished, and a new
12 ms), the partial round of mode
round begins.
92

IV. PLATFORM CONSTRAINTS FOR GIOTTO
To compile a Giotto program, the compiler needs two additional pieces of information: 1) a platform specification,
which defines the number and topology of hosts (CPUs), and
worst case execution times for all Giotto activities (tasks,
drivers, and sensor readings); and 2) a jitter tolerance, which
specifies how much the actual timing can deviate from the
Giotto semantics. The jitter tolerance is needed because it
may be impossible to implement the Giotto semantics exactly. For example, if according to Giotto semantics, several
actuators are written at the same point in time, and there
is only one host, then the actual writes cannot all occur exactly at time . The Giotto compiler takes a Giotto program,
a platform specification, and a jitter tolerance, and if possible, generates platform code that lies within the jitter tolerance of Giotto semantics. Specifically, for every program
execution, the compiler must attempt to produce a schedule
that indicates when and where the Giotto activities are performed. Such a schedule may not exist, because the scheduling problem can be overconstrained. An overconstrained
scheduling problem may become solvable without changing
the Giotto program, by a combination of the following: increase the number of hosts, decrease the worst case execution times, or increase the jitter tolerance.
A. Scheduling Giotto
We define an abstract Giotto scheduling problem. The
problem is abstract, as we include only scheduling constraints that need to be met by all Giotto implementations.
Any particular, concrete implementation may have to take
into account additional scheduling constraints.
Jobs.
conLet be a Giotto program. A job of is a pair
, chosen
sisting of a job action and a job instance
from some index set . We distinguish between computation jobs and communication jobs. The action of a computa, or true
or false
tion job is either a task
for a driver
, or read
for a sensor port
. The action executes the task ; the acand false
represent the execution of driver
tions true
in cases where the outcome of the driver guard is true or false,
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

respectively; the action read
the port . We write

true
read

loads a new sensor value into

false

for the set of computation actions. For every computation
, the set
of read ports and the
action
of written ports are defined as follows.
set
for
, then
1) If
and
.
true , then
and
2) If
.
false , then
and
.
3) If
read , then
and
.
4) If
The action of a communication job has the form send , for
, and its purpose is to broadcast the value of
a port
over a network to all hosts of the platform. Other models
of communication are possible, but not addressed here.
be an execution of . For each
Let
and
, we write
for the program
position
by performing the Giotto
configuration obtained from
micro steps 1 through , as defined in Section III-B. The exeof computation jobs. For these
cution gives rise to a set
,
jobs we use the index set
refers to the program configuration
where the index
. We write for the lexicographic order on ; that is,
if either
, or both
and
. The set
is the smallest set of jobs containing the
following.
is a task invocation that is com1) [Task Jobs] If
.
pleted at configuration , then
is an actuator update that is en2) [Actuator Jobs] If
, then true
.
abled at configuration
is evaluated but not enabled at
, then
If
false
.
is a mode switch that is eval3) [Sensor Jobs] If
, or
is a task inuated at configuration
, and
vocation that is evaluated at configuration
for a sensor port
, then
read
.
is a mode switch that
4) [Mode-Driver Jobs] If
, then true
is enabled at configuration
. If
is evaluated but not enabled at config, then false
.
uration
is a task invocation that
5) [Task-Driver Jobs] If
, then true
is enabled at configuration
. If
is evaluated but not enabled at
,
.
then false
are called the computation jobs induced by
The jobs in
the execution of the program .
constrains the
The interaction between the jobs in
suporder in which these jobs can be performed: if job
via a port, then
must finish before
plies a value to job
can begin. For two jobs
and
in
and a port
, we say that
writes to
(in symbols,
) if: 1)
and

Fig. 13.
jobs.

The precedence and timing constraints for computation

; and 2) there is no job
in
such that
and
. We write
if there
. Note from the definition
is some port such that
that a task job
is added to
with set to the
of
configuration number of the job’s completion in order to
capture the fact that the output ports
make the relation
of are written when the task completes. Fig. 13 shows the
.
precedence constraints between the jobs in
Platform Specifications.
A Giotto program can in principle be run on a single
sufficiently fast CPU, independent of the number of modes
and tasks. However, taking into account performance
constraints, the timing requirements of a program may
or may not be achievable on a single CPU. We therefore
consider distributed platforms. For simplicity, we restrict
our attention to platforms that connect a set of hosts through
a broadcast channel, called the network; for example, all
hosts may be on a common bus. A platform specification for
.
the program is a triple
is a finite set of hosts, which represent the pro1)
cessing elements on which computation jobs may exefor the set of
cute. We write
hosts together with the network, which is denoted .
:
is a function that assigns
2)
, where is a computation action and
to each pair
is a host, a worst case execution time, which represents an upper bound on the time required for proon host . For driver jobs
cessing a job of the form
, the worst case execution time
of the form true
takes into account both the guard and the function of
, only
driver ; for driver jobs of the form false
the driver guard. Methods for obtaining worst case execution times can be found, for example, in [6], [7].
:
is a function that assigns to each
3)
port a worst case communication time, which represents an upper bound on the time required for broadcasting the value of over the network.
Jitter Tolerance.
is a positive rational number.
A jitter tolerance
Intuitively, represents the maximal tolerable difference between the actual time of an actuator write (or sensor read),
and the time at which the write (or read) is supposed to occur
according to the Giotto semantics. In particular, if Giotto
specifies an actuator write at 12 ms, then an implementation that conforms with the jitter tolerance must write the
; and if Giotto specifies
actuator in the interval

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

93

a sensor read at 12 ms, then a conforming implementation
(cf. Fig. 13).
must read the sensor in the interval
Schedules.
A schedule specifies a possible timing for the jobs that are
induced by a program execution. Formally, a schedule of the
is a function :
program on the set
that maps every time
and host
(including the network) to a job in some set . An element in
may represent a computation or communication job of , or
a non-Giotto activity. We require that jobs do not migrate be, then
. We also retween hosts: if
,
quire that schedules are finitely varying: for all
of
there is no bounded infinite sequence
.
reals such that
, we say that occurs in
Given a schedule and job
if there exist
and
such that
; in this case, we define host
and the following.
of the job in the schedule
1) The start time start
is
. The start time may be
.
of the job in the schedule
2) The finish time fin
is
. The finish time may be
.
of the job
in the
3) The execution time exec
is
. The execution
schedule
time may be infinite.
be an execution of the program , and let
be
Let
a platform specification for . The schedule realizes the
on a platform specified by
if the
program execution
following conditions hold.
occurs in and
1) [Computation Jobs] Every job
. Second, if
and host
,
host
. Third, for all jobs ,
then exec
, if
and host
host
,
start
.
then fin
, if
2) [Communication Jobs] For all jobs ,
and host
host
, then there exsend
such that:
ists a communication job
; 2) exec
1) occurs in and host
; and 3) fin
start
and fin
start
. In this case, we say that is a communication predecessor of .
Note that because is a schedule, rather than an actual run of
the Giotto program, it allocates the worst case execution time
for each computation job, and the worst case communication
time for each communication job. The schedule conforms
to the jitter tolerance if the following conditions hold.
1) [Actuator Timing] For every actuator job
true
or
false
in
, where is
start
and
an actuator driver, we have
. Here,
is the time stamp of the th
fin
configuration of the program execution .
2) [Sensor Timing] For every sensor job
read
in
, where is a sensor port, we
start
and fin
.
have
Given a Giotto program , a platform specification ,
and a jitter tolerance , a scheduling function maps every
94

execution
of
to a schedule
that realizes
on
in conformance with . The scheduling function
is
and
that agree on
feasible if for any two executions
the values of all sensor ports up to time , the schedules
and
are identical up to time ; more precisely,
and
and
if
for all
, then
for all
and all
,
is the time stamp of configuration
. Feasibility
where
rules out clairvoyant scheduling functions, which can predict future sensor values. The abstract Giotto scheduling
problem asks, given , , and , if there exists a feasible
scheduling function. If not, then the scheduling problem
is overconstrained.
The scheduling constraints presented in this section are intended to capture a minimal set of constraints: precedences,
sensor and actuator timing, and execution and communication times. These constraints are necessary for any implementation of Giotto, but they may not be sufficient. For example, a particular implementation may restrict the amount
of information on which a scheduler can base its decisions
(according to our definitions, a scheduling decision may depend on all past sensor values), or it may bound the buffer
size for storing previous values of a port (according to our
definitions, a schedule may send any number of values of a
port over the network before any of the values is used), or it
may require the transmission of mode-change messages between hosts, etc. By considering the constraints of concrete
implementations, the abstract Giotto scheduling problem can
be refined into a number of different concrete scheduling
problems.
B. Giotto Annotations
An ideal compiler must solve a Giotto scheduling problem
by producing a feasible scheduling function or determining
that the given problem instance is overconstrained. However, for distributed platforms, the abstract Giotto scheduling
problem is NP-hard (it is a generalization of multiprocessor
scheduling [8]). Algorithms and heuristics for solving similar
distributed scheduling problems can be found, for example,
in [9]–[12]. In practice, a compiler will have a third outcome,
namely, that it succeeds neither in generating code nor in
proving nonschedulability. To aid the compiler in finding a
feasible scheduling function in difficult situations, we introduce the concept of Giotto annotations.
The most basic Giotto annotation is the mapping annotation. A particular application may require that tasks be located on specific hosts, e.g., close to the physical processes
that the tasks control, or on processors particularly suited for
the operations of the tasks. A mapping annotation can be used
to express such constraints, and also to reduce the size of the
space in which the compiler must look for a feasible schedbe a
uling function. Let be a Giotto program, and let
platform specification for . A mapping annotation for
on is a partial function
:
that assigns
a host of to some computation actions of . The mapping
is total. Consider
annotation is complete if the function
a schedule that realizes an execution of on . The
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

schedule
all jobs

conforms to the mapping annotation
if for
, if
and host
is defined, then
.
A more detailed Giotto annotation is the scheduling
annotation. The exact form of scheduling annotations
depends on the platform: a scheduling annotation specifies
task priorities, relative deadlines, or time slots, depending
on whether the underlying real-time operating system
uses a priority-driven, deadline-driven, or time-triggered
scheduler. We choose an uncomplicated platform—with
preemptive priority scheduling of tasks, and round-robin
time-slice scheduling of messages on the network—in
order to demonstrate that a precise definition of scheduling
annotations is possible; more elaborate annotations would
require longer definitions, but not a fundamental change in
approach. One can define partial scheduling annotations,
which leave some decisions to the system scheduler, but for
simplicity, we define only a complete form of scheduling
annotation. To be precise, a scheduling annotation for
on a platform specified by
is a tuple
the program
.
:
is a
1) [Mapping] The function
complete mapping annotation for on .
:
2) [Task Priorities] The function
assigns a priority to every task.
3) [Communication Times] For simplicity, we assume that all communication proceeds in rounds,
with each round providing a time slot to every
can be broadcast
port. The value of a port
once per round, in the slot provided to . Let
be the number of ports. The function
:
is a bijection
that assigns a slot number to every port. The positive
is the duration of each time slot. We
rational
assume that only one broadcast is possible per time
for all ports
.
slot; that is,

Consider a schedule that realizes an execution of on
. The schedule conforms to the scheduling annotation
if conforms to the mapping
and the following conditions hold.
annotation
1) [Task Priorities] Consider a job that occurs in the
schedule . The job is completed in at time if
. The job is enabled in at time if
fin
that occur in , if
or
is a
for all jobs
communication predecessor of , then is completed
, all hosts
, and all
at . For all times
and
in
, if
task jobs
and
and
is enabled in
at time , then
.
2) [Communication Times] For every communication job
send
that occurs in , there exists a round
such that
number
start
and fin
.
A Giotto program with annotations is a formal refinement
of the program: the Giotto semantics, as defined in Section
III-B, is not changed by the annotations, but the number of
feasible scheduling functions may be reduced. The annotated

Giotto scheduling problem asks, given a Giotto program ,
a platform specification , a jitter tolerance , and a (mapping or scheduling) annotation , if there is a feasible scheduling function such that for every execution of , the
conforms to the annotation . If the abstract
schedule
has a solution, but the
Giotto scheduling problem
does not, then the annotaannotated problem
tion is invalid. Invalid annotations constrain the program
in a way that rules out all feasible scheduling functions.
Mapping and scheduling annotations, as previously defined, provide only one example of how a Giotto program
can be mapped onto a particular kind of platform. According
to the definitions, mapping annotations occur strictly prior to
scheduling annotations. In general, we believe that it is advantageous to arrange Giotto annotations in multiple levels.
Such a structured view supports the incremental refinement
of a Giotto program into an executable image. The multilayered approach suggests a modular architecture for the Giotto
compiler with separate modules for, say, mapping and scheduling. The compiler may attempt to solve the scheduling
problem on any annotation level, and if it fails to do so, it
may ask for more detailed annotations at a lower level. At
every level, the annotation must be checked for validity, that
is, for consistency with the annotations at the higher levels
and with the Giotto semantics. Such a compiler can be evaluated along several dimensions: 1) how many annotations it
requires to generate code; and 2) what the cost is of the generated code. For instance, a compiler can use a cost function
that minimizes jitter of the actuator updates.
C. Example
To illustrate the flexibility afforded to the Giotto compiler,
we present several possible schedules for an execution of
the Giotto program from Fig. 11. The platform specificaconsists of a single host
tion
and the following worst case execution
times:

read
read

true
true
true
true
true

false

Since
is a singleton set, we need not define
. The
.
jitter tolerance is
Consider the sample execution pictured in Fig. 12. In
, sensors are read and actuators are written at precisely the
time instants specified by the Giotto semantics. This precision is clearly impossible to attain if sensor reads and actuator writes take a nonnegligible amount of time. Further,

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

95

Fig. 14. The precedence and timing constraints for the program execution of Fig. 12. Here R is
an abbreviation for read (s )[0; 3]. Similarly, R ; . . . ; R are, respectively, abbreviations
for read (s )[0; 3], read (s )[2; 3], read (s )[2; 3], read (s )[4; 3], read (s )[5; 3], and
read (s )[5; 3].

Fig. 15.

A schedule for the program execution of Fig. 12.

in , the second invocation of task
executes between 6
and 12 ms. This requirement may be too strict, and if insisted upon would prevent some Giotto programs from being
schedulable. Instead, what is required is that the second invocation of executes after all its input port values are available, and before any job that needs its output port values.
Fig. 14 shows the constraints on timing and precedences
for the computation jobs that are induced by the execution ;
these are the constraints that appear in the definition of the
realization of an execution, and in the definition of conformance with the jitter tolerance. Boxes with a double border
represent sensor and actuator jobs. These jobs are special,
because their execution is constrained to happen at specific
times. The remaining boxes are jobs that execute tasks,
mode drivers, and task drivers. These jobs may execute at
any time, provided they meet all precedence constraints. For
precedes true
, because
example, read
provides the sensor value to
the sensor job read
. Note also that in Fig. 14,
the task-driver job true
do not precede other jobs,
jobs of the form false
as a driver does not write any ports if its guard evaluates to
false.
Fig. 15 shows a schedule that realizes the execution on a
platform specified by and conforms to the jitter tolerance
. To understand what Fig. 15 represents, consider the
96

interval from
to 3.5. First the actuator job true
executes; this job updates the actuator port . Then the sensor
and read
execute; these jobs
jobs read
update the sensor ports and . Next, the mode-driver job
true
executes, indicating a mode change, followed
.
by the task-driver jobs true d1 0 7 and true d
and
, corresponding to
Finally, the task jobs
and , execute. Note that
the first invocations of tasks
the driver job for the second invocation of task , namely
true
, as well as the task itself,
, execute in
advance of 6 ms. This is permissible, because true
needs only the value of port
produced by the first invoof task , which is complete at 3.5 ms. The
cation
schedule of Fig. 15 conforms to a scheduling annotation with
: for example, at 2.25 ms,
and
are both enabled, but
executes.
Fig. 16 shows a second schedule that realizes the
on a platform specified by
and conexecution
. The schedule
forms to the jitter tolerance
of Fig. 16 conforms to a scheduling annotation with
. Fig. 17 shows a third
schedule for the same execution, conforming to a scheduling
. In this
annotation with
is preempted at 2.5 ms by the driver for
schedule, task
task and then by task itself.
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

Fig. 16.

A second schedule for the program execution of Fig. 12.

Fig. 17.

A third schedule for the program execution of Fig. 12.

V. DISCUSSION
While many of the individual elements of Giotto are derived from the literature, we believe that the study of strictly
time-triggered task invocation together with strictly timetriggered mode switching as a possible organizing principle
for abstract, platform-independent real-time programming is
an important step toward separating reactivity from schedulability. The term reactivity expresses what we mean by control-systems aspects: the system’s functionality, in particular,
the control laws, and the system’s timing requirements. The
term schedulability expresses what we mean by platformdependent aspects, such as platform performance, platform
utilization (scheduling), and fault tolerance. Giotto decomposes the development process of embedded control software into high-level real-time programming of reactivity and
low-level real-time scheduling of computation and communication. Programming in Giotto is real-time programming
in terms of the requirements of control designs, i.e., their reactivity, not their schedulability.
The strict separation of reactivity from schedulability is
achieved in Giotto through time- and value-determinism:

given a real-time trace of sensor valuations, the corresponding real-time trace of actuator valuations produced by
a Giotto program is uniquely determined [5]. The separation
of reactivity from schedulability has several important
ramifications. First, the reactive (i.e., functional and timing)
properties of a Giotto program may be subject to formal
verification against a mathematical model of the control
design [13]. Second, a Giotto program specifies reactivity
in a modular fashion, which facilitates the exchange and
addition of functionality. For example, functionality code
(i.e., tasks and driver functions) can be packaged as software
components and reused. Third, as increasingly powerful
Giotto compilers become available, the embedded-software
development effort is significantly reduced. The tedious
programming of scheduling code is replaced by compilation,
which eliminates a common source of errors. Fourth, Giotto
is compatible with any scheduling strategy, which therefore
becomes a parameter of the Giotto compiler. There are
essentially two reasons why even the best Giotto compiler
may fail to generate executable code: 1) not enough platform
utilization; or 2) not enough platform performance. Then,
independently of the program’s reactivity, utilization can be

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

97

improved by a better scheduling module, and performance
can be improved by faster or more parallel hardware or
leaner functionality code.
A. Current Giotto Implementations
We briefly review the existing Giotto implementations.
The first implementation of Giotto was a simplified Giotto
run-time system on a distributed platform of Lego Mindstorms robots. The robots used infrared transceivers for communication. Then we implemented a full Giotto run-time
system on a distributed platform of Intel x86 robots running
the real-time operating system VxWorks. The robots used
wireless Ethernet for communication. We also implemented
a Giotto program running on five robots, three Lego Mindstorms and two x86-based robots, to demonstrate Giotto’s
applicability for heterogeneous platforms. The communication between the Mindstorms and the x86 robots was done
by an infrared-Ethernet bridge implemented on a PC. An informal discussion of these implementations, and embedded
control-systems development with Giotto in general, can be
found in [14].
In collaboration with Marco Sanvido and Walter
Schaufelberger at ETH Zürich (Zürich, Switzerland), we
built a high-performance implementation of a Giotto system
on a single StrongARM SA-110 processor that controls
an autonomously flying model helicopter [15]. We started
from an existing implementation of the helicopter control
system [16], which included a custom-designed real-time
operating system called HelyOS and control software
written in a subset of Oberon [17] suited for embedded
real-time systems. We reimplemented the existing software
as a combination of a Giotto program and Oberon code
that implements the task and driver functions. Much of the
existing functionality code could be reused. The Giotto
program for the helicopter consists of six Giotto modes such
as “takeoff” and “hover.” The hover mode, for example,
contains a 40-Hz controller task and a 200-Hz data-fusion
task.
For this project, we developed a Giotto compiler that
targets a virtual real-time machine, called the Embedded
Machine [5]. Embedded Machine code, also called E code,
supervises the timing of functionality code, which can be
written in any conventional programming language such as
C. An Embedded Machine–based Giotto run-time system
consists of an implementation of the Embedded Machine
together with the scheduler of a real-time operating system.
While E code is interpreted by the Embedded Machine,
functionality code is native code that is scheduled for execution by the system scheduler. For E code that is generated
from a Giotto source program, the scheduling problem
is more constrained than the abstract Giotto scheduling
problem defined in Section IV-A, but still independent of
any particular system scheduler; it is only required that the
scheduler be compatible with the schedulability test of the
Giotto compiler [18]. E code produced by the compiler
can be executed on any platform for which an Embedded
Machine implementation is available. For the helicopter
98

project, we implemented the Embedded Machine on top of
HelyOS.
We also implemented a Giotto-based electronic throttle
controller on a single Motorola MPC-555 processor running
the real-time operating system OSEKWorks. For this purpose, we ported the Embedded Machine to OSEKWorks,
which is widely used in the automotive industry. In addition to these real-time versions of the Embedded Machine,
non-real-time implementations of the Embedded Machine
are available for Linux and Windows.
B. Related Work
Giotto is inspired by the TTA [4], which first realized
the time-triggered paradigm for meeting hard real-time constraints in safety-critical distributed settings. However, while
the TTA encompasses a hardware architecture and communication protocols, Giotto provides a hardware-independent
and protocol-independent abstract programmer’s model for
time-triggered applications. Giotto can be implemented on
any platform that provides sufficiently accurate clock primitives or supports a clock synchronization scheme. The TTA
is thus a natural platform for Giotto programs.
Giotto is similar to architecture description languages
(ADLs) [19]. Like Giotto, ADLs shift the programmer’s perspective from small-grained features such as lines of code to
large-grained features such as tasks, modes, and inter-component communication, and they allow the compilation of
scheduling code to connect tasks written in conventional
programming languages. The design methodology for the
Mars system, a predecessor of the TTA, distinguishes in a
similar way “programming in the large” from “programming
in the small” [20]. The inter-task communication semantics
of Giotto is particularly similar to the MetaH language [21],
[22], which is designed for real-time, distributed avionics
applications. MetaH supports periodic real-time tasks, multimodal control, and distributed implementations. Giotto can
be viewed as capturing a time-triggered fragment of MetaH
in an abstract and formal way. Unlike MetaH, Giotto does
not constrain the implementation to a particular scheduling
scheme.
The goal of Giotto—to provide a platform-independent
programming abstraction for real-time systems—is shared
also by the synchronous reactive programming languages
[3], such as Esterel [23], Lustre [24], and Signal [25].
While the synchronous reactive languages are designed
around zero-delay value propagation, Giotto is based on the
formally weaker notion of unit-delay value propagation,
because in Giotto, scheduled computation (i.e., the execution
of tasks) takes time, and synchronous computation (i.e., the
execution of drivers) consists only of independent, noninteracting processes. This decision shifts the focus and the level
of abstraction in essential ways. In particular, for analysis
and compilation, the burden for the well-definedness of
values is shifted from logical fixed-point considerations to
physical scheduling constraints (in Giotto all values are,
semantically, always well-defined). Thus, Giotto can be seen
as identifying a class of synchronous reactive programs that
PROCEEDINGS OF THE IEEE, VOL. 91, NO. 1, JANUARY 2003

support typical real-time control applications and efficient
code generation [5].
ACKNOWLEDGMENT
The authors would like to thank R. Majumdar for implementing a prototype Giotto compiler for Lego Mindstorms
robots. They would like to thank D. Derevyanko and W.
Williams for building the Intel x86 robots; and E. Lee and X.
Liu for help with implementing Giotto as a “model of computation” in Ptolemy II [26]. Finally, they would also like to
thank M. Sanvido for his suggestions on the design of the
Giotto drivers; and P. Griffiths for implementing the functionality code of the electronic throttle controller.
REFERENCES
[1] D. Langer, J. Rauch, and M. Rößler, “Fly-by-wire systems for military high-performance aircraft,” in Real-Time Systems: Engineering
and Applications. Norwell, MA: Kluwer, 1992, pp. 369–395.
[2] R. Collinson, “Fly-by-wire flight control,” Comput. Contr. Eng., vol.
10, no. 4, pp. 141–152, 1999.
[3] N. Halbwachs, Synchronous Programming of Reactive Systems. Norwell, MA: Kluwer, 1993.
[4] H. Kopetz, Real-Time Systems: Design Principles for Distributed
Embedded Applications. Norwell, MA: Kluwer, 1997.
[5] T. Henzinger and C. Kirsch, “The Embedded Machine: Predictable,
portable real-time code,” in Proc. ACM SIGPLAN Conf. Program.
Lang. Design Implementation, 2002, pp. 315–326.
[6] S. Malik and Y.-T. Li, Performance Analysis of Real-Time Embedded
Software. Norwell, MA: Kluwer, 1999.
[7] H. Theiling, C. Ferdinand, and R. Wilhelm, “Fast and precise WCET
prediction by separated cache and path analyzes,” Real-Time Syst.,
vol. 18, no. 2–3, pp. 157–179, 2000.
[8] M. Garey and D. Johnson, Computers and Intractability: A Guide to
the Theory of NP-Completeness. New York: Freeman, 1979.
[9] K. Tindell and J. Clark, “Holistic schedulability analysis for distributed hard real-time systems,” Microprocess. Microprogram., vol.
40, pp. 117–134, 1994.
[10] P. Eles, K. Kuchcinski, Z. Peng, A. Doboli, and P. Pop, “Process
scheduling for performance estimation and synthesis of hardware/software systems,” in Proc. EUROMICRO Conf., 1998, pp.
168–175.
[11] P.
Brucker, Scheduling
Algorithms. Berlin,
Germany:
Springer-Verlag, 2001.
[12] M.
Pinedo,
Scheduling:
Theory,
Algorithms,
and
Systems. Englewood Cliffs, NJ: Prentice-Hall, 2002.
[13] T. Henzinger, “Masaccio: A formal model for embedded components,” in Lecture Notes in Computer Science, Theoretical
Computer Science: Exploring New Frontiers of Theoretical Informatics. Heidelberg, Germany: Springer-Verlag, 2000, vol. 1872,
pp. 549–563.
[14] T. Henzinger, B. Horowitz, and C. Kirsch, “Embedded control systems development with Giotto,” in Proc. ACM SIGPLAN Workshop
Lang., Compilers, Tools Embedded Sys., 2001, pp. 64–72.
[15] C. Kirsch, M. Sanvido, T. Henzinger, and W. Pree, “A Giotto-based
helicopter control system,” in Lecture Notes in Computer Science,
Embedded Software. Heidelberg, Germany: Springer-Verlag,
2002, vol. 2491, pp. 46–60.
[16] J. Chapuis, C. Eck, M. Kottmann, M. Sanvido, and O. Tanner, “Control of helicopters,” in Control of Complex Systems. Berlin, Germany: Springer-Verlag, 1999, pp. 359–392.
[17] N. Wirth and J. Gutknecht, Project Oberon: The Design of an Operating System and Compiler. New York: ACM, 1992.
[18] T. Henzinger, C. Kirsch, R. Majumdar, and S. Matic, “Time-safety
checking for embedded programs,” in Lecture Notes in Computer Science, Embedded Software. Heidelberg, Germany:
Springer-Verlag, 2002, vol. 2491, pp. 76–92.
[19] P. Clements, “A survey of architecture description languages,” in
Proc. Int. Workshop Software Specification Design, 1996, pp. 16–25.

[20] H. Kopetz, R. Zainlinger, G. Fohler, H. Kantz, P. Puschner, and W.
Schütz, “The design of real-time systems: From specification to
implementation and verification,” Softw. Eng. J., vol. 6, no. 3, pp.
72–82, 1991.
[21] S. Vestal and P. Binns, “Scheduling and communication in MetaH,”
in Proc. 14th Annu. Real-Time Syst. Symp., 1993, pp. 194–200.
[22] S. Vestal, “MetaH support for real-time multi-processor avionics,” in
Proc. 5th Int. Workshop Parallel Distributed Real-Time Syst., 1997,
pp. 11–21.
[23] G. Berry, “The foundations of Esterel,” in Proof, Language and Interaction: Essays in Honor of Robin Milner, G. Plotkin, C. Stirling, and M. Tofte, Eds. Cambridge, MA: MIT Press, 2000, pp.
425–454.
[24] N. Halbwachs, P. Caspi, P. Raymond, and D. Pilaud, “The synchronous dataflow programming language Lustre,” Proc. IEEE,
vol. 79, pp. 1305–1320, Sept. 1991.
[25] A. Benveniste, P. Guernic, and C. Jacquemot, “Synchronous programming with events and relations: The Signal language and its
semantics,” Sci. Comput. Program., vol. 16, pp. 103–149, 1991.
[26] J. Davis, M. Goel, C. Hylands, B. Kienhuis, E. Lee, J. Liu, X. Liu,
L. Muliadi, S. Neuendorffer, J. Reekie, N. Smyth, J. Tsay, and Y.
Xiong, “Ptolemy II: Heterogeneous concurrent modeling and design
in Java,” Univ. California, Berkeley, Tech. Rep. UCB/ERL-M99/44,
1999.

Thomas A. Henzinger (Member, IEEE) received
the Dipl.-Ing. degree in computer science from
Kepler University, Linz, Austria; the M.S. degree
in computer and information sciences from the
University of Delaware, Newark; and the Ph.D.
degree in computer science from Stanford University, Stanford, CA, in 1991.
From 1992 to 1995, he was an Assistant Professor of Computer Science at Cornell University, Ithaca, NY. In 1999, he was a Director of
the Max-Planck Institute for Computer Science,
Saarbrücken, Germany. He is currently a Professor of Electrical Engineering
and Computer Sciences at the University of California, Berkeley. His research interests are formalisms and tools for the design, implementation,
and verification of reactive, real-time, and hybrid systems.

Benjamin Horowitz (Member, IEEE) received
the B.A. degree in philosophy from Wesleyan
University, Middletown, CT, in 1994. From 1995
to 1997, he was in the Department of Computer
Science, University of Massachusetts, Amherst.
He is currently a Ph.D. degree candidate in
the Department of Electrical Engineering and
Computer Sciences, University of California,
Berkeley.
His research interests include real-time
programming languages, scheduling theory, and
the design of embedded systems.

Christoph M. Kirsch received the Dipl.-Inform.
degree and the Ph.D. degree in computer science
from the University of the Saarland, Saarbrücken,
Germany, in 1996 and 1999, respectively.
He was with the Max-Planck Institute for
Computer Science, Saarbrücken, Germany.
He is currently a Postdoctoral Researcher in
the Department of Electrical Engineering and
Computer Sciences, University of California,
Berkeley. His research interests are formalisms
and tools for the design and implementation of
real-time and embedded systems.

HENZINGER et al.: A TIME-TRIGGERED LANGUAGE FOR EMBEDDED PROGRAMMING

99
