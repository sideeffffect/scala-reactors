# Making reliable distributed systems in the presence of software errors (Joe Armstrong, PhD thesis)

> Source: https://erlang.org/download/armstrong_thesis_2003.pdf
> Collected: 2026-12-06
> Published: 2003-12 (Royal Institute of Technology, Stockholm, TRITA-IMIT-LECS AVH 03:09; exact day unknown)

---

_Note: 295-page PDF converted with `pdftotext -layout`; only selected sections kept, verbatim (line breaks, running headers and page numbers as extracted). The PDF font drops ff/ft ligatures, so the text shows e.g. "sodware" (software), "dicerent" (different), "acect" (affect), "oden" (often), "ocer" (offer)._


## Excerpt: Section 2.3 Philosophy and Section 2.4 Concurrency oriented programming (incl. 2.4.3 Process isolation) (thesis pp. 16-27)

```text
2.3       Philosophy
How can we make a fault-tolerant sodware system which behaves in a
reasonable manner in the presence of sodware errors? Answering this will
take the rest of this thesis. I will start by giving a short answer which will
be refined in the remainder of the thesis.
    To make a fault-tolerant sodware system which behaves reasonably in
the presence of sodware errors we proceed as follows:

     1. We organise the sodware into a hierarchy of tasks that the system has
        to perform. Each task corresponds to the achievement of a number
        of goals. The sodware for a given task has to try and achieve the
        goals associated with the task.
        Tasks are ordered by complexity. The top level task is the most
        complex, when all the goals in the top level task can be achieved
        then the system should function perfectly. Lower level tasks should
        still allow the system to function in an acceptable manner, though it
        may ocer a reduced level of service.
        The goals of a lower level task should be easier to achieve than the
        goals of a higher level task in the system.

     2. We try to perform the top level task.

     3. If an error is detected when trying to achieve a goal, we make an
        attempt to correct the error. If we cannot correct the error we imme-
        diately abort the current task and start performing a simpler task.

  Programming a hierarchy of tasks needs a strong encapsulation method.
We need strong encapsulation for error isolation. We want to stop pro-
2.3. PHILOSOPHY                                                             17

gramming errors in one part of the system adversely acecting sodware in
other parts of the system.
    We need to isolate all the code that runs in order to achieve a goal in
such a way that we can detect if any errors occurred when trying to achieve
a goal. Also, when we are trying to simultaneously achieve multiple goals
we do not want a sodware error occurring in one part of the system to
propagate to another part of the system.
    The essential problem that must be solved in making a fault-tolerant
sodware system is therefore that of fault-isolation. Dicerent programmers
will write dicerent modules, some modules will be correct, others will have
errors. We do not want the errors in one module to adversely acect the
behaviour of a module which does not have any errors.
    To provide fault-isolation we use the traditional operating system no-
tion of a process. Processes provide protection domains, so that an error in
one process cannot acect the operation of other processes. Dicerent pro-
grammers write dicerent applications which are run in dicerent processes;
errors in one application should not have a negative influence on the other
applications running in the system.
    This is, of course, only true to a first approximation. Since all processes
use the same CPU, and memory, processes which try to hog the CPU or
which try to use excessive memory can negatively acect other processes in
the system. The extent to which processes can interfere with each other
depends upon the design characteristics of the operating system.
    In our system processes, and concurrency, are part of the programming
language and are not provided by the host operating system. This has a
number of advantages over using operating system processes:


   • Concurrent programs run identically on dicerent OSs—we are not
     limited by how processes are implemented on any particular operat-
     ing system. The only observable dicerence when moving between
     OS’s, and processors should be due to dicerent CPU speeds and
     memory sizes etc. All issues of synchronization, and inter-process
     interaction should be the same irrespective of the properties of the
     host operating system.
18                      CHAPTER 2. THE ARCHITECTURAL MODEL

     • Our language based processes are much lighter-weight than conven-
       tional OS processes. Creating a new process in our language is a
       highly eecient operation, some orders of magnitude faster than pro-
       cess creation in most operating systems[12, 14], and orders of mag-
       nitude faster than thread creation in most programming languages.

     • Our system has very little need of an operating system. We make
       use of very few operating system services, thus it is relatively easy
       to port our system to specialised environments such as embedded
       systems.

   Our applications are structured using large numbers of communicating
parallel processes. We take this approach because:

     1. It provides an architectural infrastructure — we can organize our sys-
        tem as a set of communicating processes. By enumerating all the
        processes in our system, and defining the message passing channels
        between the processes we can conveniently partition the system into
        a number of well-defined sub-components which can be indepen-
        dently implemented, and tested. This is the methodology implied
        by the top level of the SDL [45] system design methodology.

     2. Potential eeciency — a system which is designed to be implemented
        as a number of independent concurrent processes can be imple-
        mented on a multi-processor or run on a distributed network of
        processors. Note that the eeciency is only potential, and works best
        when the application can be partitioned into a number of truly in-
        dependent tasks. If there are strong data dependencies between the
        tasks this might not always be possible.

     3. Fault isolation — concurrent processes with no data sharing provide
        a strong measure of fault isolation. A sodware error in a concurrent
        process should not influence processing in the other processes in the
        system.
2.4. CONCURRENCY ORIENTED PROGRAMMING                                                           19

    Of these three uses of concurrency, the first two are non-essential char-
acteristics and can be provided by some kind of in-built scheduler which
provides various forms of pseudo-parallel time sharing between processes.
    The third characteristic is essential for programming fault-tolerant sys-
tems. Each independent activity should be performed in a completely
isolated process. Such processes should share no data, and only commu-
nicate by message passing. This is to limit the consequences of a sodware
error.
    As soon as two processes share any common resource, for example,
memory or a pointer to memory, or a mutex etc the possibility exists that
a sodware error in one of the processes will corrupt the shared resource.
Since eliminating all such sodware errors for large sodware systems is an
unsolved problem I think that the only realistic way to build large reliable
systems is by partitioning the system into independent parallel processes,
and by providing mechanisms for monitoring and restarting these pro-
cesses.


2.4         Concurrency oriented programming
In our system concurrency plays a central role, so much so that I have
coined the term Concurrency Oriented Programming to distinguish this style
of programming from other programming styles.2
    In Concurrency Oriented Programming the concurrent structure of
the program should follow the concurrent structure of the application. It
is particularly suited to programming applications which model or interact
with the real world.
    Concurrency Oriented Programming also provides the two major ad-
vantages commonly associated with object-oriented programming. These
are polymorphism and the use of defined protocols having the same mes-
sage passing interface between instances of dicerent process types.
    When we partition a problem into a number of concurrent processes
we can arrange that all the processes respond to the same messages (ie
   2
     Such as Object Oriented programming which models the world in terms of Objects, Functional Pro-
gramming which uses functions, or Logic Programming with uses relations.
20                    CHAPTER 2. THE ARCHITECTURAL MODEL

they are polymorphic,) and that they all follow the same message passing
interface.
    The word concurrency refers to sets of events which happen simulta-
neously. The real world is concurrent, and consists of a large number
of events many of which happen simultaneously. At an atomic level our
bodies are made up of atoms, and molecules, in simultaneous motion.
At a macroscopic level the universe is populated with galaxies of stars in
simultaneous motion.
    When we perform a simple action, like driving a car along a freeway,
we are aware of the fact that there may be several hundreds of cars within
our immediate environment, yet we are able to perform the complex task
of driving a car, and avoiding all these potential hazards without even
thinking about it.
    In the real world sequential activities are a rarity. As we walk down the
street we would be very surprised to find only one thing happening, we
expect to encounter many simultaneous events.
    If we did not have the ability to analyze and predict the outcome of
many simultaneous events we would live in great danger, and tasks like
driving a car would be impossible. The fact that we can do things which
require processing massive amounts of parallel information suggests that
we are equipped with perceptual mechanisms which allow us to intuitively
understand concurrency without consciously thinking about it.
    When it comes to computer programming things suddenly become
inverted. Programming a sequential chain of activities is viewed the norm
, and in some sense is thought of as being easy, whereas programming
collections of concurrent activities is avoided as much as possible, and is
generally perceived as being diecult.
    I believe that this is due to the poor support which is provided for con-
currency in virtually all conventional programming languages. The vast
majority of programming languages are essentially sequential; any concur-
rency in the language is provided by the underlying operating system, and
not by the programming language.
    In this thesis I present a view of the world where concurrency is pro-
vided by the programming language, and not by the underlying operating
system. Languages which have good support for concurrency I call Concur-
2.4. CONCURRENCY ORIENTED PROGRAMMING                                      21

rency Oriented Languages, or COPLs for short.


2.4.1     Programming by observing the real world
We oden want to write programs that model the world or interact with the
world. Writing such a program in a COPL is easy. Firstly, we perform an
analysis which is a three-step process:

   1. We identify all the truly concurrent activities in our real world activ-
      ity.

   2. We identify all message channels between the concurrent activities.

   3. We write down all the messages which can flow on the dicerent
      message channels.

    Now we write the program. The structure of the program should
exactly follow the structure of the problem. Each real world concurrent
activity should be mapped onto exactly one concurrent process in our
programming language. If there is a 1:1 mapping of the problem onto the
program we say that the program is isomorphic to the problem.
    It is extremely important that the mapping is exactly 1:1. The reason
for this is that it minimizes the conceptual gap between the problem and
the solution. If this mapping is not 1:1 the program will quickly degenerate,
and become diecult to understand. This degeneration is oden observed
when non-CO languages are used to solve concurrent problems. Oden
the only way to get the program to work is to force several independent
activities to be controlled by the same language thread or process. This
leads to a inevitable loss of clarity, and makes the programs subject to
complex and irreproducible interference errors.
    In performing our analysis of the problem we must choose an appro-
priate granularity for our model. For example, if we were writing an instant
messaging system, we might choose to use one process per user and not
one process for every atom in the user’s body.
22                      CHAPTER 2. THE ARCHITECTURAL MODEL

2.4.2       Characteristics of a COPL
COPLs are characterised by the following six properties:

     1. COPLs must support processes. A process can be thought of as a
        self-contained virtual machine.

     2. Several processes operating on the same machine must be strongly
        isolated. A fault in one processe should not adversely ecect another
        process, unless such interaction is explicitly programmed.

     3. Each process must be identified by a unique unforgeable identifier.
        We will call this the Pid of the process.

     4. There should be no shared state between processes. Processes inter-
        act by sending messages. If you know the Pid of a process then you
        can send a message to the process.

     5. Message passing is assumed to be unreliable with no guarantee of
        delivery.

     6. It should be possible for one process to detect failure in another
        process. We should also know the reason for failure.

    Note that COPLs must provide true concurrency, thus objects repre-
sented as processes are truly concurrent, and messages between processes
are true asynchronous messages, unlike the disguised remote procedure
calls found in many object-oriented languages.
    Note also that the reason for failure may not always be correct. For
example, in a distributed system, we might receive a message informing
us that a process has died, when in fact a network error has occurred.


2.4.3 Process isolation
The notion of isolation is central to understanding COP, and to the con-
struction of fault-tolerant sodware. Two processes operating on the same
2.4. CONCURRENCY ORIENTED PROGRAMMING                                    23

machine must be as independent as if they ran on physically separated
machines.
     Indeed the ideal architecture to run a CO program on would be a
machine which assigned one new physical processor per sodware process.
Until this ideal is reached we will have to live with the fact that multiple
processes will run on the same machine. We should still think of them as
if they ran on physically separated machine.
     Isolation has several consequences:

   1. Processes have “share nothing” semantics. This is obvious since they
      are imagined to run on physically separated machines.

   2. Message passing is the only way to pass data between processes.
      Again since nothing is shared this is the only means possible to
      exchange data.

   3. Isolation implies that message passing is asynchronous. If process
      communication is synchronous then a sodware error in the receiver
      of a message could indefinitely block the sender of the message
      destroying the property of isolation.

   4. Since nothing is shared, everything necessary to perform a dis-
      tributed computation must be copied. Since nothing is shared, and
      the only way to communicate between processes is by message pass-
      ing, then we will never know if our messages arrive (remember we
      said that message passing is inherently unreliable.) The only way to
      know if a message has been correctly sent is to send a confirmation
      message back.

   Programming a system of processes subject to the above rules may
appear at first sight to be diecult—ader all most concurrency extensions to
sequential programming languages provide facilities for almost exactly the
opposite providing things like locks, and semaphores, and provision for
shared data, and reliable message passing. Fortunately, the opposite turns
out to be true—programming such a system turns out to be surprisingly
24                     CHAPTER 2. THE ARCHITECTURAL MODEL

easy, and the programs you write can be made scalable, and fault-tolerant,
with very little ecort.
    Because all our processes are required to be complete isolated adding
more processes cannot acect the original system. The sodware must have
been written so as to handle collections of isolated processes, so adding a
few more processors is usually accomplished without any major changes
to the application sodware.
    Since we made no assumptions about reliable message passing, and
must write our application so that it works in the presence of unreliable
message passing it should indeed work in the presence of message passing
errors. The initial ecort involved will reward us when we try to scale up
our systems.

2.4.4     Names of processes
We require that the names of processes are unforgeable. This means that it
should be impossible to guess the name of a process, and thereby interact
with that process. We will assume that processes know their own names,
and that processes which create other processes know the names of the
processes which they have created. In other words, a parent process knows
the names of its children.
    In order to write COPLs we will need mechanisms for finding out the
names of the processes involved. Remember, if we know the name of a
process, we can send a message to that process.
    System security is intimately connected with the idea of knowing the
name of a process. If we do not know the name of a process we cannot
interact with it in any way, thus the system is secure. Once the names of
processes become widely know the system becomes less secure. We call
the process of revealing names to other processes in a controlled manner
the name distribution problem— the key to security lies in the name distribu-
tion problem. When we reveal a Pid to another process we will say that
we have published the name of the process. If a name is never published
there are no security problems.
    Thus knowing the name of a process is the key element of security.
Since names are unforgeable the system is secure only if we can limit the
2.4. CONCURRENCY ORIENTED PROGRAMMING                                     25

knowledge of the names of the processes to trusted processes.
    In many primitive religions it was believed that humans had powers
over spirits if they could command them by their real names. Knowing
the real name of a spirit gave you power over the spirit, and using this
name you could command the spirit to do various things for you. COPLs
use the same idea.

2.4.5     Message passing
Message passing obeys the following rules:

   1. Message passing is assumed to be atomic which means that a mes-
      sage is either delivered in its entirety or not at all.
   2. Message passing between a pair of processes is assumed to be or-
      dered meaning that if a sequence of messages is sent and received
      between any pair of processes then the messages will be received in
      the same order they were sent.
   3. Messages should not contain pointers to data structures contained
      within processes—they should only contain constants and/or Pids.

    Note that point two is a design decision, and does not reflect any under-
lying semantics in the network used to transmit messages. The underlying
network might reorder the messages, but between any pair of processes
these messages can be bucered, and re-assembled into the correct order
before delivery. This assumption makes programming message passing
applications much easier than if we had to always allow for out of order
messages.
    We say that such message passing has send and pray semantics. We
send the message and pray that it arrives. Confirmation that a message has
arrived can be achieved by returning a confirmation message (sometimes
called round-trip confirmation.) Interestingly many programmers only be-
lieve in round-trip confirmation, and use it even if the underlying transport
layers are supposed to provide reliable data transport, and even if such
checks are supposedly irrelevant.
26                     CHAPTER 2. THE ARCHITECTURAL MODEL

   Message passing is also used for synchronisation. Suppose we wish to
synchronise two processes A, and B. If A sends a message to B then B
can only receive this message at some point in time ader A has sent the
message. This is known as casual ordering in distributed systems theory.
In COPLs all interprocess synchronisation is based on this simple idea.

2.4.6     Protocols
Isolation of components, and message passing between components, is
architecturally suecient for protecting a system from the consequences of
a sodware error, but it is not suecient to specify the behaviour of a system,
nor, in the event of some kind of failure to determine which component
has failed.
     Up to now we have assumed that failure is a property of a single
component, a single component will either do what it is supposed to do or
fail as soon as possible. It might happen, however, that no components are
observed to fail, and yet the system still does not work as expected.
     To complete our programming model, we add therefore one more
thing. Not only do we need completely isolated components that com-
municate only by message passing, but also we need to specify the com-
munication protocols that are used between each pair of components that
communicate with each other.
     By specifying the communication protocol that should be obeyed be-
tween two components we can easily find out if either of the components
involved has violated the protocol. Guaranteeing that the protocol is en-
forced should be done by static analysis, if possible, or failing this by
compiling run-time checks into the code.

2.4.7     COP and programmer teams
Building a large system involves the work of many programmers, some-
times many hundreds of programmers are involved. To organise their
work these programmers are organised into smaller groups or teams. Each
group is responsible for one or more logical component in the system. On
a day-to-day basis, the groups communicate by message-passing (e-mail
2.5. SYSTEM REQUIREMENTS                                                 27

or phone) but do not regularly meet. In some cases the groups work in
dicerent countries, and never meet. It is amusing to note that not only
is the organisation of a sodware system into isolated components which
communicate by pure message passing desirable for a number of reasons,
but also that it is the way that large programming groups are organised.


```

## Excerpt: Section 4.3 Error handling philosophy and Section 4.4 Let it crash (thesis pp. 104-109)

```text
4.3        Error handling philosophy
Error handling in Erlang is radically dicerent to error handing in most
other programming languages. The Erlang philosophy for handling errors
can be expressed in a number of slogans:
      • Let some other process do the error recovery.
      • If you can’t do what you want to do, die.
      • Let it crash.
      • Do not program defensively.

4.3.1       Let some other process fix the error
How can we handle errors in a distributed system? To handle hardware
errors we need replication. To guard against the failure of an entire com-
puter we need two computers.
4.3. ERROR HANDLING PHILOSOPHY                                             105



               Computer 1                         Computer 2


      If computer 1 fails, computer 2 notices the failure and corrects
      the error.

    If the first computer crashes the failure is noticed by the second com-
puter which will try to correct the error. We use exactly the same method
in Erlang, only instead of computers we use pairs of processes.

                               {’EXIT’,Pid,Why}
                      Pid 1                        Pid 2



      If process 1 fails, process 2 notices the failure and corrects the
      error.

    If the process Pid1 fails and if the processes Pid1 and Pid2 are linked
together and if process Pid2 is set to trap errors then a message of the
form {’EXIT’,Pid1,Why} will be delivered to Pid2 if Pid1 fails. Why
describes the reason for failure.
    Note also that if the computer on which Pid1 executes dies, then an
exit message {’EXIT’,Pid1,machine_died} will be delivered to Pid2.
This message appears to have come from Pid1, but in fact comes from
the run-time system of the node where Pid2 was executing.
    The reason for coercing the hardware error to make it look like a
sodware error is that we don’t want to have two dicerent methods for
dealing with errors, one for sodware errors and the other for hardware er-
rors. For reasons of conceptual integrity we want one uniform mechanism.
This, combined with the extreme case of hardware error, and the failure
of entire processors, leads to the idea of handling errors, not where they
occurred, but at some other place in the system.
    Thus under all circumstances, including hardware failure it is Pid2’s
job to correct the error. This is why I say “let some other process fix the
error.”
106                    CHAPTER 4. PROGRAMMING TECHNIQUES

    This philosophy is completely dicerent to that used in a sequential
programming language where there is no alternative but to try and handle
all errors in the thread of control where the error occurs. In a sequential
language with exceptions, the programmer encloses any code that is likely
to fail within an exception handling construct and tries to contain all errors
that can occur within this construct.
    Remote handling of error has several advantages:

   1. The error-handling code and the code which has the error execute
      within dicerent threads of control.

   2. The code which solves the problem is not cluttered up with the code
      which handles the exception.

   3. The method works in a distributed system and so porting code from
      a single-node system to a distributed system needs little change to
      the error-handling code.

   4. Systems can be built and tested on a single node system, but de-
      ployed on a multi-node distributed system without massive changes
      to the code.


4.3.2     Workers and supervisors
To make the distinction between processes which perform work, and pro-
cesses which handle errors clearer we oden talk about worker and super-
visor processes:
    One process, the worker process, does the job. Another process, the
supervisor process. observes the worker. If an error occurs in the worker,
the supervisor takes actions to correct the error. The nice thing about this
approach is that:

   1. There is a clean separation of issues. The processes that are sup-
      posed to do things (the workers) do not have to worry about error
      handling.
4.4. LET IT CRASH                                                       107

   2. We can have special processes which are only concerned with error
      handling.

   3. We can run the workers and supervisors on dicerent physical ma-
      chines.

   4. It oden turns out that the error correcting code is generic, that is,
      generally applicable to many applications, whereas the worker code
      is more oden application specific.

   Point three is crucial—given that Erlang satisfies requirements R3 and
R4 (see page 27) then we can run worker and supervisor processes on
dicerent physical machines, and thus make a system which tolerates hard-
ware errors where entire processes fail.


4.4      Let it crash
How does our philosophy of handling errors fit in with coding practices?
What kind of code must the programmer write when they find an error?
The philosophy is let some other process fix the error, but what does this
mean for their code? The answer is let it crash. By this I mean that in
the event of an error, then the program should just crash. But what is an
error? For programming purpose we can say that:

   • exceptions occur when the run-time system does not know what to
     do.

   • errors occur when the programmer doesn’t know what to do.

   If an exception is generated by the run-time system, but the program-
mer had foreseen this and knows what to do to correct the condition that
caused the exception, then this is not an error. For example, opening a file
which does not exist might cause an exception, but the programmer might
decide that this is not an error. They therefore write code which traps this
exception and takes the necessary corrective action.
108                      CHAPTER 4. PROGRAMMING TECHNIQUES

    Errors occur when the programmer does not know what to do. Pro-
grammers are supposed to follow specifications, but oden the specification
does not say what to do and therefore the programmer does not know
what to do. Here is a example:
    Suppose we are writing a program to produce code for a microproces-
sor, the specification says that a load operation is to result in opcode 1 and
a store operation should result in opcode 2. The programmer turns this
specification into code like:

            asm(load) -> 1;
            asm(store) -> 2.

   Now suppose that the system tries to evaluate asm(jump)—what should
happen? Suppose you are the programmer and you are used to writing
defensive code then you might write:

            asm(load) -> 1;
            asm(store) -> 2;
            asm(X)     -> ??????

    but what should the ??????’s be? What code should you write? You
are now in the situation that the run-time system was faced with when it
encountered a divide-by-zero situation and you cannot write any sensible
code here. All you can do is terminate the program. So you write:

            asm(load) -> 1;
            asm(store) -> 2;
            asm(X)     -> exit({oops,i,did,it,again,in,asm,X})

      But why bother? The Erlang compiler compiles

            asm(load) -> 1;
            asm(store) -> 2.

      almost as if it had been written:
4.5. INTENTIONAL PROGRAMMING                                               109

          asm(load) -> 1;
          asm(store) -> 2;
          asm(X)     -> exit({bad_arg, asm, X}).

   The defensive code detracts from the pure case and confuses the
reader—the diagnostic is oden no better than the diagnostic which the
compiler supplies automatically.


```

## Excerpt: Chapter 5 Programming Fault-tolerant Systems: 5.1 Programming fault-tolerance, 5.2 Supervision hierarchies, 5.3 What is an error? (thesis pp. 116-125)

```text
5.1 Programming fault-tolerance
To make a system fault-tolerant we organise the sodware into a hierarchy
of tasks that must be performed. The highest level task is to run the ap-
plication according to some specification. If this task cannot be performed
then the system will try to perform some simpler task. If the simpler task
cannot be performed then the system will try to perform an even simpler
task and so on. If the lowest level task in the system cannot be performed
then the system will fail.
    This method is intuitively attractive. It says if we cannot do what we
want to do, then try to do something simpler. We also try to organise the
sodware so that simpler tasks are performed by simpler sodware, so that
the likelihood of success increases as the tasks become simpler.
    As the tasks become simpler, the emphasis upon what operation is
performed changes—we become more interested in protecting the system
against damage than in ocering full service. At all stages our goal is
to ocer an acceptable level of service though we become less ambitious
when things start to fail.
    When failures occur we become interested in protecting the system,
and logging the precise reason for failure, so that we can do something
5.1. PROGRAMMING FAULT-TOLERANCE                                                         117

about the failure in the future. This implies that we need some kind of
stable error log which will survive a crash. In exceptional circumstances
our system might fail, but when this does happen we should never lose the
information which tells us why the system failed.
     To implement our hierarchy of tasks we need some precise notion of
what is meant by the world “failure.” Evaluating a function in Erlang can
result in an exception. But exceptions are not the same as errors, and
all errors do not necessarily lead to failures. So we need to discuss the
distinction between exceptions, errors and failures.
     The distinctions between exceptions, errors and failures largely has
to do with where in the system an abnormal event is detected, how it
is handled and how it is interpreted. We trace what happens when an
abnormal situation occurs in the system—this description is “bottom up” ie
it starts at the point in time where the error is detected.

      • At the lowest level in the system the Erlang virtual machine detects
        an internal error—it detects a divide by zero condition, or a pattern
        matching error or something else. The important point about all of
        these detected conditions is that it is pointless to continue evaluating
        code in the processes where the error occurred. Since the virtual
        machine emulator cannot continue, it does the only thing possible
        and throws an exception.

      • At the next level, the exception may or may not be caught. The
        program fragment which traps the exception may or may not be
        able to correct the error which caused the exception. If the error is
        successfully corrected, then no damage is done and the process can
        resume as normal. If the error is caught, but cannot be corrected,
        yet another exception might be generated, which may or may not
        be trapped within the process where the exception occurred.

      • If there is no “catch handler” for an exception1 then the process itself
        will fail. The reason for failure will be propagated to any processes
        which are currently linked to the process which has failed.
  1
      ie the current function is not evaluating within the scope of a catch statement.
118 CHAPTER 5. PROGRAMMING FAULT-TOLERANT SYSTEMS

   • The linked processes which receive these failure signals may or may
     not intercept and process these signals as if they were normal inter-
     process messages.

    Thus we see that what starts oc as an abnormal condition in the virtual
machine emulator propagates upwards in the system. At every point in
the upwards propagation of the error an attempt might be made to correct
the error. This attempt might succeed or fail, thus we have very fine grain
control over how and where we can handle errors.
    A “corrected” error, that is, a situation which has been foreseen, and
for which corrective code has successfully been executed, is not considered
a fault.
    So far we have just seen how abnormal conditions, lead to exceptions,
how exceptions can be trapped, and how untrapped exceptions can lead
to process failures, and how process failures can be detected by other
processes in the system. These are the available mechanisms with which
we can implement our “hierarchy of tasks.”


5.2 Supervision hierarchies
Recall that at the beginning of this chapter we talked about the idea of a
hierarchy of tasks. The basic idea is:

   1. Try to perform a task.

   2. If you cannot perform the task, then try to perform a simpler task.

    To each task we associate an supervisor process—the supervisor will assign
a worker to try and achieve the goals implied by the task. If the worker
process fails with a non-normal exit then the supervisor will assume that
the task has failed and will initiate some error recovery procedure. The
error recovery procedure might be to restart the worker or failing this try
to do something simpler.
    Supervisors and workers are arranged into hierarchical trees, according
to the following:
5.2. SUPERVISION HIERARCHIES                                          119

  1. Supervision trees are trees of Supervisors.
  2. Supervisors monitor Workers and Supervisors.
  3. Workers are instances of Behaviours.
  4. Behaviours are parameterised by Well-behaved functions.
  5. Well-behaved functions raise exceptions when errors occur.
  Where:
  • Supervision trees are hierarchical trees of supervisors. Each node in
    the tree is responsible for monitoring errors in its child nodes.
  • Supervisors are processes which monitor other processes in the sys-
    tem. The things that are monitored are either supervisors or work-
    ers. Supervisors must be able to detect exceptions generated by the
    things they are monitoring, and be able to start, stop and restart the
    things they are monitoring.
  • Workers are processes which perform tasks.
     If a worker process terminates with a non-normal exit (see page 74)
     the supervisor will assume that an error has occurred and will take
     action to recover from the error.
     Workers in our model are not arbitrary processes, but are instances
     of one of a small number of generic processes (called behaviours).
  • Behaviours are generic processes whose operation is entirely char-
    acterised by a small number of callback functions. These functions
    must be instances of well-behaved functions.
     An example of a behaviour is the the gen_server behaviour which
     is used for programming a distributed fault-tolerant client-server.
     This behaviour is parameterised by a number of WBFs.
     All the programmer has to understand in order to program a fault-
     tolerant distributed client-server is how to write a WBF. The client-
     server behaviour provides a fault-tolerant framework for concurrency
120 CHAPTER 5. PROGRAMMING FAULT-TOLERANT SYSTEMS


                                        T
                           SSRS                 WBF




                                            Worker node

                      Supervisor node


                Figure 5.1: Supervisor and worker symbols


      and distribution. The programmer need only be concerned with
      writing WBFs which parameterise this behaviour.

   For convenience two particular supervision hierarchies are considered,
namely linear hierarchies and AND/OR hierarchy trees. These are shown
diagrammatically in the following sections.


5.2.1     Diagrammatic representation
Supervisors and workers can conveniently be represented using the nota-
tion in figure 5.1.
    Supervisors are draw as rectangles with right-angled corners. In the top
right-hand corner there is a symbol T denoting the type of the supervisor.
The value of T will be one of O meaning “or” supervision, or A meaning
“and” supervision. These supervision types are described later.
    Supervisors can supervise an arbitrary number of workers or supervi-
sors. For each entity that is supervised, the supervisor must know how to
start, stop and restart the entity that it has to supervise. This information
is kept in a SSRS which stands for “Start Stop and Restart Specification.”
The figure on page 148 contains a simple SSRS which specifies how three
dicerent behaviours are to be supervised.
    Each supervisor (apart from the topmost supervisor in a hierarchy) has
exactly one supervisor directly above it in the hierarchy, we call this the
Parent of the supervisor. Conversely, processes below a given supervisor
5.2. SUPERVISION HIERARCHIES                                              121

                                             O
                                   SSRS1


                                      WBF1


                                           O
                                  SSRS2


                                      WBF2


                                           O
                                  SSRS3


                                      WBF3


                 Figure 5.2: A linear supervisor hierarchy


in the hierarchy are referred to as the children of the supervisor. Figure 5.1
shows a supervisor node with one parent and three children.
    Workers are drawn as rectangles with rounded corners (see Figure 5.1).
They are parameterised by well-behaved functions (WBFs in the diagrams).

5.2.2     Linear supervision
I start with a linear hierarchy. Figure 5.2 represents a linear hierarchy of
three supervisors. Each supervisor has a SSRS for each of its children and
obeys the following rules:

   • If my parent stops me then I should stop all my children.

   • If any of my children dies then I must try to restart that child.

    The system is started by starting the topmost supervisor. The top
level supervisor is started first using the SSRS1 specification. The top level
supervisor has two children, a worker and a supervisor. It starts the worker
122 CHAPTER 5. PROGRAMMING FAULT-TOLERANT SYSTEMS

                                               A
                                      SSRS1




                       A      WBF1            WBF2                O
           SSRS2                                          SSRS3



                   O                  O            WBF3      WBF4     WBF5
         SSRS4                SSRS5




                           Figure 5.3: An AND/OR hierarchy


(which is a behaviour) parameterising it with the well-behaved function
WBF1 and it also starts the child supervisor. The lower level supervisors
in the hierarchy are started in a similar manner until the entire system is
running.

5.2.3 And/or supervision hierarchies
We can extend our simple supervision hierarchy into a tree structure con-
taining only AND or OR nodes. Figure 5.3 shows such a tree. The de-
notation A denotes an AND supervisor, and O denotes an OR supervisor.
The rules for a supervisor in an AND/OR tree are as follows:

   • If my parent stops me then I should stop all my children.
   • If any child dies and I am an AND supervisor stop all my children
     and restart all my children.
   • If any child dies and I am an OR supervisor restart the child that
     died.

    AND supervision is used for dependent, or co-ordinated processes.
In the AND tree the successful operation of the system depends upon
the successful operation of all the children—thus if any child dies all the
children should be stopped and then restarted.
5.3. WHAT IS AN ERROR?                                                      123

     OR supervision can be used to co-ordinate the activities of independent
processes. In the OR tree the activities being performed are assumed to be
independent thus the failure of one child has no consequence for the other
children—in the event of a child failure only that child process is restarted.
     In concrete terms our “hierarchy of tasks” is expressed in a “supervi-
sion hierarchy”.
     In our system we equate tasks with goals and goals with invariants2 —
we will say that the goal has been achieved if the invariant associated
with the goal is not false. In most programs the assertion of an invariant
corresponds to the statement that evaluation of a particular designated
function did not yield an exception.
     Similar work has been reported by Candea and Fox [22] who have
made a system based on “recursively-restartable Java components”
     Notice that we distinguish errors into two categories, correctable and
uncorrectable errors. Correctable errors are errors in a component which
have been detected and corrected by the component. Uncorrectable errors
are errors which have been detected but for which no corrective procedure
has been specified.
     The above discussion is all rather vague, since we have never said what
an error is, nor have we said how we can in practice distinguish between a
correctable and an uncorrectable error.
     The situation is complicated by the fact that the vast majority of specifi-
cations only specify what should happen if all the components in a system
work as planned—specifications rarely specify what should be done if a par-
ticular error occurs. Indeed if a specification does say exactly what to do
if a particular error occurs, then it could be argued that this not an error
at all but rather a desired property of the system. This is a consequence
of the rather vague way in which the word “error” is used.


5.3           What is an error?
When we run a program the run-time system has no idea as to what
constitutes an error—it just runs code. The only indication that something
  2
      An invariant is something that is always true.
124 CHAPTER 5. PROGRAMMING FAULT-TOLERANT SYSTEMS

might have gone wrong is when an exception is generated.
    Exceptions are generated automatically by the run-time system when
the run-time system cannot decide what to do. For example, when per-
forming a division the run-time system might detect a “divide by zero” con-
dition in which case it generates an exception, because it does not know
what to do. A complete list of all the conditions which cause exceptions
can be found in section 3.5.1.
    Exceptions do not always correspond to errors. If, for example, a
programmer has written code which can correctly deal with a “divide by
zero” exception then the presence of such an exception may not necessarily
indicate an error.
    It is the programmer who decides if an exception corresponds to an
error—in our system the programmer must explicitly say which functions
in the system are expected to never generate exceptions.
    Schneider gives a number of definitions of fault-tolerance in his 1990
ACM tutorial paper. In this paper he says:
      A component is considered faulty once its behaviour is no
      longer consistent with its specification — [61].
     For our purposes we will define an error as a deviation between the
observed behaviour of a system and the desired behaviour of a system.
The desired behaviour is “the behaviour that the specification says the
system should have.”
     The programmer must ensure that if the system behaves in a way that
deviates from the specification, some kind of error recovery procedure is
initiated, and that some record of this fact is recorded in a permanent error
log, so that it can be corrected later.
     Building real systems is complicated by the fact that we oden don’t have
a complete specification—in this case the programmer has some general
notion as to what constitutes a error, and what does not. In the absence of
an explicit specification we need an implicit mechanism that corresponds
to our intuitive idea that an error is “something that causes the program to
crash.”
     In the OTP system the programmer is expected to write Well-behaved
functions (WBFs)—well-behaved functions are used to parameterise the
5.3. WHAT IS AN ERROR?                                                   125

OTP behaviours. These functions are evaluated by the code in the OTP
behaviours. If the evaluation of a parameterisation function generates an
exception, then this is defined to be an error, and an error diagnostic will
be added to the error log.
   At this point it is important to recall part of the inner loop of the
generic server shown on page 94, it was:


     loop(Name, F, State) ->
         receive
             ...

              {From, Query} ->
                  case (catch F(Query, State)) of
                      {’EXIT’, Why} ->
                          log_error(Name, Query, Why),
                          From ! {Name, crash},
                          loop(Name, F, State);
                      {Reply, State1} ->
                          From ! {Name, ok, Reply},
                          loop(Name, F, State1)
                  end
          end.


    The callback function F is called within a catch statement. If an
exception Why is generated, then this is assumed to be an error, and an
error message is added to the error log.
    This is a very simple example, but it does illustrate the fundamental
principle of error handling used in the OTP behaviours. For example, in
the OTP gen_server behaviour, the programmer must write a callback
module M which is used to parameterise the server. The module M must,
among other things, export the callback function handle_call/2 (an ex-
ample of this is shown in line 23–29 of figure 6.1 on page 136)—this callback
function must be a well-behaved function.
126 CHAPTER 5. PROGRAMMING FAULT-TOLERANT SYSTEMS

5.3.1     Well-behaved functions
A well-behaved function (WBF) is a function which should not normally
generate an exception. If an exception is generated by the WBF then the
exception will be interpreted as an error.
   If an exception occurs while trying to evaluate the WBF the WBF
should try to correct the condition which caused the exception. If an error
occurs within a WBF which cannot be corrected the programmer should
terminate the function with an explicit exit statement.
   Well-behaved functions are written according to the following rules:

 Rule: 1 — The program should be isomorphic to the specification.
      The program should faithfully follow the specification. If the speci-
      fication says something silly then the program should do something
      silly. The program must faithfully reproduce any errors in the speci-
      fication.

 Rule: 2 — If the specification doesn’t say what to do raise an exception.
      This is very important. Specifications oden say what is to be done
      if something happens, but omit to say what to do if something else
      happens. The answer is “raise an exception.” Unfortunately many
      programmers take this as an opportunity for creative guess-work,
      and try to guess what the designer ought to have said.
      If systems are written in this manner then the observation of an
      exception will be synonymous with a specification error.

 Rule: 3 — If the generated exceptions do not contain enough information
     to be able to isolate the error, then add additional helpful informa-
     tion to the exception.
      When programmers write code they should ask themselves what
      information will be written into the error log if an error occurs. If the
      information is insuecient for debugging purposes then they should
      add enough information to the exception to allow the program to
      be debugged at a later stage.
5.3. WHAT IS AN ERROR?                                                127

Rule: 4 — Turn non-functional requirements into assertions (invariants)
    that can be checked at run-time. If the assertion is broken then raise
    an exception.
    An example of this might concern termination of a loop—a program-
    ming error might cause a function to enter an infinite loop causing
    the function never to return. Such an error could be detected by
    requiring that certain functions terminate within a specified time, by
    checking this time and generating an exception if the function did
    not terminate within the specified time.
128 CHAPTER 5. PROGRAMMING FAULT-TOLERANT SYSTEMS
 6               Building an
                 Application

       he previous chapter introduced a general model for programming
T      fault-tolerant systems, and introduced the idea of a “supervision
       tree” which is used to monitor the behaviour of the system. This
chapter moves from a general theory to the specific implementation of
supervisors as implemented in the OTP system.
    To illustrate the supervision principles I build a simple OTP appli-
cation. This application has a single supervisor process which manages
three worker processes. The three worker processes are instances of the
gen_server, gen_event and gen_fsm behaviours.


```

## Excerpt: Appendix B Programming Rules and Conventions, rule 4.2 Identify the error kernel (thesis pp. 228)

```text
228 APPENDIX B. PROGRAMMING RULES AND CONVENTIONS

4.2 Identify the error kernel
One of the basic elements of system design is identifying which part of the
system has to be correct and which part of the system does not have to be
correct.
    In conventional operating system design the kernel of the system is
assumed to be, and must be, correct, whereas all user application programs
do not necessarily have to be correct. If a user application program fails
this will only concern the application where the failure occurred but should
not acect the integrity of the system as a whole.
    The first part of the system design must be to identify that part of the
system which must be correct; we call this the error kernel. Oden the
error kernel has some kind of real-time memory resident data base which
stores the state of the hardware.

```
