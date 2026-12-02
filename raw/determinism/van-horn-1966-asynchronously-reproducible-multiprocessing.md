# Computer Design for Asynchronously Reproducible Multiprocessing (Van Horn, MIT PhD thesis, MAC-TR-34)

> Source: https://ftp.mirrorservice.org/sites/www.bitsavers.org/pdf/mit/lcs/tr/MIT-LCS-TR-0034.pdf (DSpace records: https://dspace.mit.edu/handle/1721.1/13476 and https://dspace.mit.edu/handle/1721.1/149356)
> Collected: 2026-12-02
> Published: 1966

Note: Earl Cornelius Van Horn, Jr. Thesis supervisor: Jack B. Dennis. Submitted to the MIT
Department of Electrical Engineering on August 22, 1966; issued as Project MAC TR-34 in
November 1966. The PDF is a scan. The text below is the OCR output, with obvious OCR character
errors corrected (for example "ot" -> "of", "canputation" -> "computation"). Wording is unchanged.

## Abstract (p. ii)

> A concept is presented for designing either a computing system, or a programming language
> system, so that the following problem is avoided: during a multiprocess computation in which
> several processes communicate, and in which the relative timing of the performance of the
> processes is arbitrary, the output produced by the computation might not be a function of
> only the initial computation state, i.e., of only the inputs and initial program of the
> computation. The design concept for avoiding this problem is explained by defining an
> apparently new class of abstract machines called machines for coordinated multiprocessing, or
> MCM's. Processes are coordinated in an MCM by means of a count matrix, which may be modified by
> actions of processes, and which determines the processes enabled to proceed at any instant.
> Remarks are made to suggest that a computing facility which behaves like an MCM can be both
> constructed and programmed at reasonable cost. It is proved that every MCM has the properties
> of output functionality and output assuredness. Output functionality means that each symbol in
> every output stream is a function only of the initial computation state. Output assuredness
> means that for each output stream the maximum number of symbols produced in the stream, or the
> fact that the number of such symbols has no upper bound, is a function only of the initial
> computation state.

## Chapter I: "Arbitrarily-Timed Cooperative Multiprocessing" (pp. 7-8)

> A multiprocess program is executed in an arbitrarily-timed manner just when there is at least
> one computation state for which the set of the program's clerks accomplishing the transition
> to the next computation state is at least partially determined by influences other than the
> current computation state. If a program's execution is arbitrarily-timed, then knowledge of
> the current computation state generally does not imply knowledge of the next computation
> state, because the next computation state can depend on the set of the program's clerks that
> happen to accomplish the next computation state transition.

> An arbitrarily-timed facility is one that might execute a multiprocess program in an
> arbitrarily-timed manner. A facility might be arbitrarily-timed because of slight variations
> in the speeds of autonomous processing units, because of replacement of one system component by
> another of different speed, because of variations in the duration of i/o activity, or, perhaps
> most significantly, because of the scheduling strategy of a multiprogrammed system.
> Arbitrarily-timed facilities are assumed throughout the present study.

## Chapter I: "Output Functionality" (pp. 9-12)

> A facility is output-functional just when each symbol produced in every output stream is a
> function only of the initial computation state.

> An alternate description of an output-functional facility gives two intermediate
> definitions. A facility is (s, i, j)-output-definite just when s is an initial computation
> state and each s-initiated computation producing a j-th symbol in output stream i produces the
> same j-th symbol in output stream i. A facility is s-output-definite just when it is
> (s, i, j)-output-definite for each output stream, i, and each positive integer, j. Finally, a
> facility is output functional just when it is s-output-definite for each initial computation
> state, s.

> The present study describes methods for making the s-output-definite subset of a facility's
> initial computation states equal to the set of all the facility's initial computation states,
> so that computations will produce deterministic outputs regardless of programming mistakes or
> improper input data.

> The following two examples show that, in the absence of inter-clerk coordination constraints
> such as will be proposed, cooperative multiprocessing performed by an arbitrarily-timed
> facility is nondeterministic in a way that can permit the symbol at some position in an output
> stream to depend on factors other than the initial computation state. In the first example,
> two clerks are ready to write different symbols into the same output stream. If the clerks'
> order of execution is arbitrary, then either symbol can appear as the next symbol in the output
> stream.

> No one ever questions the output functionality of facilities that execute only single-process
> programs, because single-process computing is inherently deterministic. Unfortunately, the
> term "computer" has been associated for so many years with single-process computing that users
> sometimes expect any apparatus bearing the stamp "computer" to exhibit a functional
> relationship between initial state and output streams. Thus the term "multiprocess computer"
> has a deterministic connotation, which is often misleading.

> The seeking of deterministic outputs through the skillful programming of an
> output-nonfunctional facility is undesirable because the detection and the diagnosis of
> programming mistakes, i.e., bugs, are much more difficult in an output-nonfunctional facility
> than in an output-functional facility.

## Chapter VI: "Asynchronous Reproducibility" (pp. 216-218)

> In showing that an MCM is both output-functional and output-assured, it has actually been
> shown that an MCM has the properties of complete functionality and complete assuredness. Let
> us sum up these latter properties using the term asynchronous reproducibility: to say that the
> behavior of an MCM is asynchronously reproducible is to say that the MCM has both the property
> of complete functionality and the property of complete assuredness.

> The fact that an MCM's behavior is asynchronously reproducible means that if one starts up an
> MCM on two different occasions from the same arbitrary initial computation state, then [for
> each cell, one will — scan illegible here, words reconstructed] observe the same sequence of words written into the cell during both
> computations, provided one does not prematurely abort either or both of the computations. The
> adjective "asynchronous" means "without regard to the relative timing among them". Thus
> asynchronous reproducibility means that the sequence of words written into each cell is
> reproducible, but that the relative timing of the production of such sequences for several
> cells is not necessarily reproducible.

(The heading "The Conditional Nature of Asynchronous Reproducibility" follows; its first lines
are badly scanned. The readable part continues:)

> Consider a facility in which a clerk is able to obtain from a clock device the date and time
> of day. It is possible for the behavior of such a facility to be asynchronously reproducible,
> even though any given instance of its behavior cannot actually be reproduced. The sequence of
> values read from the clock device constitutes an input stream to the facility. In deciding
> whether the facility has asynchronously reproducible behavior, we must ask ourselves, "If the
> clock input stream were reproduced, along with all other initial conditions, would the
> facility's cell histories be reproduced?" If and only if for all initial conditions, including
> clock input streams, the answer to this question is "yes", then the facility has
> asynchronously reproducible behavior.

## "Repeatable Input Streams" (p. 218)

> To prevent the occurrence of lurking bugs of the two types mentioned in Chapter I, it is
> sufficient to construct a facility with asynchronously reproducible behavior. In practice,
> however, a user of such a facility will not benefit from the facility's asynchronously
> reproducible behavior unless he is able to repeat at will the initial conditions of a
> computation. Thus, when a facility is constructed to have asynchronously reproducible
> behavior, it is a practical necessity that the facility also be constructed to allow a user to
> provide, say, a previously prepared tape as a substitute for any input stream not normally
> under the user's control. Such an input stream might be, for example, the sequence of values
> read from a clock, or the sequence of responses obtained from requests for access to a "common
> file" shared by several users.
