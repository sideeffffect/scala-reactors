# Patil on Determinate Systems and Their Interconnection (1970)

> Source: https://ftp.mirrorservice.org/sites/www.bitsavers.org/pdf/mit/lcs/tr/MIT-LCS-TR-0072.pdf
> Collected: 2026-12-02
> Published: 1970-06

Note: the requested paper, S. S. Patil, "Closure properties of interconnections of determinate
systems", Record of the Project MAC Conference on Concurrent Systems and Parallel Computation,
Woods Hole, June 1970, pp. 107-116, https://dl.acm.org/doi/10.1145/1344551.1344561, could not be
downloaded (ACM PDF route blocked by a Cloudflare challenge). Instead this file quotes Patil's
own PhD thesis of the same month: Suhas S. Patil, "Coordination of Asynchronous Events", MIT
Project MAC TR-72, June 1970, Chapter 7. It states his definition of a determinate system and
summarizes the closure result. A 1977 secondary source on Patil's model follows.

## Section 7.3 "Is Functionality an Appropriate Characterization of Systems?" (pp. 216-217)

> A determinate system is one whose input-output relation is a many to one mapping, that is, the
> relation is a function. Still another way of stating this is that a determinate system gives
> the same output for repeated execution of a given program for given data, and therefore a
> determinate computation is also referred to as a reproducible computation. There is no doubt
> that reproducibility of computations is important. For it is very difficult for a system
> programmer to debug a faulty system whose activity is not reproducible. While there is no
> question that determinate systems are important, to say that only determinate systems are
> useful systems and that the systems which are not determinate are useless is a mistake.
> Consider an information retrieval system which has names of students from all schools. The
> system is a question/answer system. A news reporter is interested in talking to a student from
> M.I.T., and makes the following request of the system, "Give me the name of a student from
> M. I. T.". It happens that the system is implemented using a drum that continuously rotates and
> on which the names of the students together with the school they belong to are written. Upon
> receiving the request from the reporter, the system picks the first name of a student from
> M.I.T. that comes under the reading head and gives it to the reporter. It is clear that the
> system is not determinate (i.e. reproducible) as there is more than one student at M.I.T., and
> the reporter may get the name of some other student should he make the same request once
> again. But the system has answered his request to his complete satisfaction and he should have
> no complaints about it. One could say that even though the input-output relation of this
> system is not a functional relationship, its behavior can be still described by a function
> whose one parameter is the position of the drum at the time the request is made. Implicit in
> this, however, is the assumption that one can have a complete information about the state of
> the universe.

> [...] Functions are not adequate for representing systems, they are at best adequate for
> representing systems without interaction. Interaction involves concurrency, and functions are
> not an adequate characterization of concurrent systems. Therefore the study of
> characterizations for concurrent systems is important.

## Section 7.4 "Hardware Systems" (p. 220)

> Another important requirement of hardware design is that one should be able to construct a
> larger system by interconnecting smaller systems. Therefore it is of particular interest to know
> what behavior will emerge when a number of systems are interconnected. In general, behavior of
> both determinate and non-determinate system is important. Many a time, however, one wishes to
> construct a larger determinate (functional) system by interconnecting a number of smaller
> determinate systems. The ideal case would be that in which any interconnection of a number of
> determinate systems resulted in a determinate system. However, this is not true in general,
> i.e., an interconnection of a number of determinate systems need not result in a determinate
> system. Some recent work of the author [21] states constraints on interconnecting links that
> are both necessary and sufficient for the interconnection of a number of determinate systems to
> be determinate. This is a step towards understanding the influence of interaction on the
> behavior of a system of interconnected systems.

Reference [21] in the thesis:

> 21. Patil, Suhas S., "Communication Requirement for Determinacy of a System of Determinate
> Systems," Project MAC, Computation Structures Group Memo No. 44, November 1969.

## Section 7.5 "Related Theories" (pp. 220-221)

> In particular the theory should provide effective means for deriving the behavior of a system
> of interconnected systems from the behavior of individual systems. Since not all useful systems
> are determinate systems, the theory must concern itself with non-determinate systems as well.

## Secondary: Keller 1977 on Patil's model

Source: Robert M. Keller, "Semantics of Parallel Program Graphs", University of Utah UUCS-77-110,
July 22, 1977, p. 2.
https://collections.lib.utah.edu/dl_files/89/87/89877d420945b896062e1e278621a00a9b97f7b7.pdf

> The framework in which our ideas will be expressed is that of a network of operators. Such
> networks have been studied by numerous authors, e.g. [Karp and Miller 66], [Adams 68],
> [Seror 70], [Patil 67], [Patil 70], and [Kahn 74]. In all cases mentioned, the concern was with
> stream data types. That is, communication between operators was carried out by sending a
> stream of objects selected from a (possibly-infinite) set of atoms from one operator to
> another. Certain streams could also be designated as input streams or output streams.
> Of the authors mentioned in the preceding paragraph, only Patil and Kahn dealt with
> "denotational" models, i.e. models in which the operators were specified in terms of their
> action on the entire history of a stream. The other authors dealt with "operational"
> approaches, in which an operator was defined in terms of state changes.
