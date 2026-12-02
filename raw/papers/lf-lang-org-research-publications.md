# Lingua Franca: Publications and Presentations (lf-lang.org/research)

> Source: https://www.lf-lang.org/research/
> Collected: 2026-12-02
> Published: Unknown (living page; snapshot of 2026-12-02)

- Note: page converted from HTML to text; navigation chrome removed; links kept as markdown. Featured abstracts are truncated on the page itself.

Featured Publications

TACO 2023
[High-performance Deterministic Concurrency Using Lingua Franca](https://dl.acm.org/doi/10.1145/3617687)
Christian Menard, Marten Lohstroh, Soroush Bateni, Matthew Chorlian, Arthur Deng, Peter Donovan, Clément Fournier, Shaokai Lin, Felix Suchert, Tassilo Tanneberger, Hokeun Kim, Jeronimo Castrillon, Edward A. Lee
[Download PDF](https://dl.acm.org/doi/pdf/10.1145/3617687)
Actor frameworks and similar reactive programming techniques are widely used for building concurrent systems. They promise to be efficient and scale well to a large number of cores or nodes in a distributed system. However, they also expose programmers to nondeterminism, which often makes implementations hard to understand, debug, and test. The recently proposed reactor model is a promising alternative that enables efficient deterministic concurrency. In this paper, we show that determinacy does neither imply a loss in expressivity nor in performance. To show this, we evaluate Lingua Franca (LF), a reactor-oriented coordination language that equips mainstream programming languages with a concurrency model that automatically takes advantage of opportunities to exploit parallelism that do not introduce nondeterminism. Our implementation of the Savina benchmark suite demonstrates that, in terms of execution time, the runtime performance of LF programs even exceeds popular and highly optimized actor frameworks. We compare against Akka and CAF, which LF outperforms by 1.86x and 1.42x, respectively.

EMSOFT 23
[Consistency vs. Availability in Distributed Cyber-Physical Systems](https://dl.acm.org/doi/10.1145/3609119)

Edward A. Lee, Ravi Akella, Soroush Bateni, Shaokai Lin, Marten Lohstroh, Christian Menard
[Download PDF](https://dl.acm.org/doi/pdf/10.1145/3609119)
In distributed applications, Brewer’s CAP theorem tells us that when networks become partitioned (P), one must give up either consistency (C) or availability (A). Consistency is agreement on the values of shared variables; availability is the ability to respond to reads and writes accessing those shared variables. Availability is a real-time property whereas consistency is a logical property. We extend consistency and availability to refer to cyber-physical properties such as the state of the physical system and delays in actuation. We have further extended the CAP theorem to relate quantitative measures of these two properties to quantitative measures of communication and computation latency (L), obtaining a relation called the CAL theorem that is linear in a max-plus algebra. This paper shows how to use the CAL theorem in various ways to help design cyber-physical systems. We develop a methodology for systematically trading off availability and consistency in application-specific ways and to guide the system designer when putting functionality in end devices, in edge computers, or in the cloud. We build on the Lingua Franca coordination language to provide system designers with concrete analysis and design tools to make the required tradeoffs in deployable embedded software.

TECS 21
[Toward a Lingua Franca for Deterministic Concurrent Systems](https://dl.acm.org/doi/10.1145/3448128)

Marten Lohstroh, Christian Menard, Soroush Bateni, Edward A. Lee.
[Download PDF](https://dl.acm.org/doi/pdf/10.1145/3448128)
Many programming languages and programming frameworks focus on parallel and distributed computing. Several frameworks are based on actors, which provide a more disciplined model for concurrency than threads. The interactions between actors, however, if not constrained, admit nondeterminism. As a consequence, actor programs may exhibit unintended behaviors and are less amenable to rigorous testing. We show that nondeterminism can be handled in a number of ways, surveying dataflow dialects, process networks, synchronous-reactive models, and discrete-event models. These existing approaches, however, tend to require centralized control, pose challenges to modular system design, or introduce a single point of failure. We describe “reactors,” a new coordination model that combines ideas from several of these approaches to enable determinism while preserving much of the style of actors. Reactors promote modularity and allow for distributed execution. By using a logical model of time that can be associated with physical time, reactors also provide control over timing. Reactors also expose parallelism that can be exploited on multicore machines and in distributed configurations without compromising determinacy.
All Publications

TCRS '26: Ehsan Khodadad, Luca Pezzarossa, and Martin Schoeberl. "[Lingua Franca on the Patmos Processor](https://doi.org/10.1109/LES.2026.3731924)." To appear, IEEE Embedd. Syst. Letters, 2026.

TCRS '26: Sebastiano Gaiardelli, Philipp H. Kindt, Samarjit Chakraborty. "[Budget-Conditioned BLE Communication for Federated Reactors](https://doi.org/10.1109/LES.2026.3728232.3729918)." To appear, IEEE Embedd. Syst. Letters, 2026.

TCRS '26: Chadlia Jerad, Edward A. Lee. "[Decentralized Coordination in LF: Timing Correctness and Transient Federate Support](https://doi.org/10.1109/LES.2026.3729918)." To appear, IEEE Embedd. Syst. Letters, 2026.

TCRS '26: Edward A. Lee, Shulu Li. "[Replacing Quorums with Time for Fault-Tolerant Distributed Systems](https://doi.org/10.1109/LES.2026.3726683)." To appear, IEEE Embedd. Syst. Letters, 2026.

arXiv '26: Francesco Paladino, Shulu Li, Edward A. Lee. "[Maxwait: A Generalized Mechanism for Distributed Time-Sensitive Systems](https://arxiv.org/abs/2601.21146)." arXiv:2601.21146 [cs.DC] 29 Jan 2026.

FGCS '25: Vincenzo Barbuto, Claudio Savaglioa, Edward A. Lee, and Giancarlo Fortino. "[Engineering opportunistic digital twins with Lingua Franca](https://doi.org/10.1016/j.future.2025.108262)", in Future Generation Computer Systems 178, 108262, May 2026.

CACM '25: Ang Chen, Sylvia Ratnasamy, Mohammad Alizadeh, Mosharaf Chowdhury, Seth Guikema, Ryan Huang, Suresh Jaganathann, Branko Kerkez, Edward Lee, Steven Low. "[Resilient Infrastructures via Digital Unification](https://doi.org/10.1145/3736713)", in Communications of the ACM Online First.

TOMACS '25: Peter Donovan, Erling Jellum, Byeonggil Jun, Hokeun Kim, Edward A. Lee, Shaokai Lin, Marten Lohstroh, and Anirudh Rengarajan. "[Zero-Delay Cycles in Distributed Discrete-Event Systems using Lingua Franca](https://doi.org/10.1145/3767727)," in ACM Transactions on Modeling and Computer Simulation, Volume 36, Issue 1, pp. 1-26, 2025. ACM. Published online November 19, 2025. DOI: [10.1145/3767727](https://doi.org/10.1145/3767727).

EMSOFT '25:  Jian-Jia Chen, Mario Günzel, Dakshina Dasari, Matthias Becker, Edward A. Lee, Timothy Bourke. "[Special Sessions - Predictable Timing Behavior in Distributed Cyber-Physical Systems](https://doi.org/10.1145/3742874.3757086)", in Proceedings of the International Conference on Embedded Software (EMSOFT) pp 23-32, Oct. 2025.

ESL '25: Dongha Kim and Hokeun Kim. "[Deterministic Modeling and Simulation of Fault-Tolerant Real-Time Software](https://doi.org/10.1109/LES.2025.3595517),"IEEE Embedded Systems Letters, Presented at Time-Centric Reactive Software (TCRS) Workshop at ESWEEK 2025, Oct. 2025.

ESL '25: Wenhung Kevin Huang, Yoshinori Terazawa, Yutaka Matsubara, and Akihito Iwai. "[Software-Defined Vehicles: Challenges and Orchestrating Mixed-Criticality Services Using Lingua Franca](https://doi.org/10.1109/LES.2025.3596675),"IEEE Embedded Systems Letters, Presented at Time-Centric Reactive Software (TCRS) Workshop at ESWEEK 2025, Oct. 2025.

CP '25: Edward A. Lee. "[Logical Time in Actor Systems](https://eecs.berkeley.edu/~eal/publications/LeeTimeAghaFestschriftPreprint2025.pdf)", in Concurrent Programming, Open Systems and Formal Methods: Essays Dedicated to Prof. Gul Agha to Celebrate his Scientific Career, [DOI: 10.1007/978-3-032-05291-9_16](https://doi.org/10.1007/978-3-032-05291-9_16) Springer, LNCS 16120, pp. 371-392 2025.

CP '25: Marjan Sirjani, Edward A. Lee, Zahra Moezkarimi, Bahman Pourvatan, Bjarne Johansson, Stefan Marksteiner, and Alessandro V. Papadopoulos. "[Actors for Timing Analysis of Distributed Redundant Controllers](https://eecs.berkeley.edu/~eal/publications/SirjaniEtal_Gul_Fest_Final.pdf)", in Concurrent Programming, Open Systems and Formal Methods: Essays Dedicated to Prof. Gul Agha to Celebrate his Scientific Career, [DOI: 10.1007/978-3-032-05291-9_8](https://doi.org/10.1007/978-3-032-05291-9_8) Springer, LNCS 16120, pp. 189-214, 2025.

EMSOFT '25: Shaokai Lin, Erling Jellum, Mirco Theile, Tassilo Tanneberger, Binqi Sun, Chadlia Jerad, Yimo Xu, Guangyu Feng, Magnus Mæhlum, Jian-Jia Chen, Martin Schoeberl, Linh Thi Xuan Phan, Jeronimo Castrillon, Sanjit A. Seshia, Edward A. Lee. "[Quasi-Static Scheduling for Deterministic Timed Concurrent Models on Multi-Core Hardware](https://doi.org/10.1145/3767727)", in ACM Transactions on Embedded Computing Systems, Volume 24, Issue 5s, Article No.: 150, Pages 1-25, DOI: 10.1145/3767727, ACM, Presented at EMSOFT 2025, Sep. 29 - Oct. 2, 2025, Taipei, Taiwan.

PADS '25: Byeonggil Jun, Edward A. Lee, Marten Lohstroh, and Hokeun Kim. "[Improving the Efficiency of Coordinating Timed Events in Distributed Systems](https://doi.org/10.1145/3726301.3728399)", in Proceedings of the Conference on Principles of Advanced Discrete Simulation (PADS), ACM, June 23-26,2025.

ESL '25: Francesco Paladino, Erling Jellum, Efsane Soyer, and Edward A. Lee. "[Layered Scheduling: Toward Better Real-Time Lingua Franca](https://doi.org/10.1109/LES.2024.3467992)", IEEE Embedd. Syst. Letters 17(2), pp. 127-130, April, 2025.

ESL '25: Chadlia Jerad and Edward A. Lee. "[Toward Dynamism in Distributed Lingua Franca Programs](https://doi.org/10.1109/LES.2024.3465408)", IEEE Embedd. Syst. Letters 17(2) pp. 111-114, April, 2025.

arXiv '25: Shulu Li and Edward A. Lee. "[A Preliminary Model of Coordination-free Consistency](https://arxiv.org/abs/2504.01141)." arXiv:2504.01141 [cs.DC] 1 Apr 2025.

LNCS '25: Shaokai Lin and Edward A. Lee. "[Verify Engineering Models, not Scientific Models](https://doi.org/10.1007/978-3-031-85134-6_9)." In Lee, E.A., Mousavi, M.R., Talcott, C. (eds), Rebeca for Actor Analysis in Action. Lecture Notes in Computer Science, LNCS vol 15560. Springer, Cham, 2025.

arXiv '24: Jacky Kwok, Shulu Li, Marten Lohstroh, Edward A. Lee. "[HPRM: High-Performance Robotic Middleware for Intelligent Autonomous Systems](https://arxiv.org/abs/2412.01799)." arXiv:2412.01799v1 [cs.RO] 2 Dec 2024.

REC '24: Erling Rennemo Jellum, Martin Schoeberl, Edward A. Lee, Milica Orlandic. "[Codesign of Reactor-Oriented Hardware and Software for Cyber-Physical Systems](https://doi.org/10.1145/3672083)", ACM Transactions on Reconfigurable Technology and Systems (17)4, Nov. 7 2024.

MEMOCODE '24: Byeonggil Jun, Edward A. Lee, Marten Lohstroh, and Hokeun Kim. "[Efficient Coordination for Distributed Discrete-Event Systems](https://doi.org/10.1109/MEMOCODE63347.2024.00019)", in Proceedings of the 22nd ACM-IEEE International Conference on Formal Methods and Models for System Design (MEMOCODE '24). October 2024, 114–118.

FDL '24: Julian Robledo, Christian Menard, Erling Jellum, Edward A. Lee, and Jeronimo Castrillon. "[Timing enclaves for performance in Lingua Franca](https://doi.org/10.1109/FDL63219.2024.10673834)", Forum on Specification & Design Languages (FDL), September 2024.

ESL '24: Benjamin Asch, Erling Jellum, Marten Lohstroh, and Edward A. Lee. "[Software-Defined Watchdog Timers for Cyber-Physical Systems](https://doi.org/10.1109/LES.2024.3467332)", IEEE Embedd. Syst. Letters 18(9), September 2024.

TECS '24: Marten Lohstroh, Soroush Bateni, Christian Menard, Alexander Schulz-Rosengarten, Jeronimo Castrillon, and Edward A. Lee. "[Deterministic Coordination across Multiple Timelines](https://doi.org/10.1145/3615357)", ACM Trans. Embedd. Comput. Syst. 23, 5, Article 77, August 2024.

SPAA '24: Jacky Kwok, Marten Lohstroh, Edward A. Lee. "[Efficient Parallel Reinforcement Learning Framework Using the Reactor Model](https://doi.org/10.1145/3626183.3659967)", Proceedings of the 36th ACM Symposium on Parallelism in Algorithms and Architectures (SPAA), June 2024.

Doctoral Thesis: Christian Menard, "[Deterministic Reactive Programming for Cyber-physical Systems](https://nbn-resolving.org/urn:nbn:de:bsz:14-qucosa2-916872)" , TU Dresden, 03 June 2024.

DDE '24: Peter Donovan, Erling Jellum, Byeonggil Jun, Hokeun Kim, Edward A. Lee, Shaokai Lin, Marten Lohstroh, Anirudh Rengarajan. "[Strongly-Consistent Distributed Discrete-event Systems](https://arxiv.org/abs/2405.12117)." arXiv:2405.12117v1 [cs.DC] 20 May 2024.

Master's Thesis: Samuel Berkun. "[Concurrency Without Threads for Multicore Microprocessors](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2024/EECS-2024-112.html)." , University of California, Berkeley, 2024.

Master's Thesis: Jacky Kwok. "[Towards Efficient and Deterministic Dataflow Systems for Machine Learning](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2024/EECS-2024-76.html)." , University of California, Berkeley, 2024.

Master's Thesis: Efsane Soyer. "[Dealing with Time: Measuring Real-Time Capabilities of Lingua Franca](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2024/EECS-2024-131.html)." , University of California, Berkeley, 2024.

ICSE '24: Alexander Schulz-Rosengarten, Benjamin Asch, Gustavo Quiros, Akash Ahmad, Marten Lohstroh, Ankit Shukla, Malte Clement, Edward A. Lee, and Reinhard von Hanxleden, "[Behavior Trees with Dataflow: Coordinating Reactive Tasks in Lingua Franca](https://dl.acm.org/doi/10.1145/3639478.3643093)", in Companion Proceedings of the International Conference on Software Engineering (ICSE-Companion), Lisbon, Portugal, April 2024.

VSSTE '23: Marcus Rossel, Shaokai Lin, Marten Lohstroh, Jeronimo Castrillon, Andrés Goens."[Provable Determinism for Software in Cyber-Physical Systems](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/publications/2310_Rossel_VSSTE.pdf)," in Proceedings of the 15th International Conference on Verified Software: Theories, Tools, and Experiments, October 2023.

MEMOCODE '23: Soroush Bateni, Marten Lohstroh, Hou Seng Wong, Hokeun Kim, Shaokai Lin, Christian Menard, Edward A. Lee. "[Risk and Mitigation of Nondeterminism in Distributed Cyber-Physical Systems](https://doi.org/10.1145/3610579.3613219)," in Proceedings of the 21st ACM-IEEE International Conference on Formal Methods and Models for System Design (MEMOCODE '23). Association for Computing Machinery, New York, NY, USA, 1–11.

CPS-IoT '23: Henrik Austad, Geir Mathisen. "[Bounding the End-to-End Execution Time in Distributed Real-Time Systems: Arguing the case for Deterministic Networks in Lingua Franca](https://doi.org/10.1145/3576914.3587499)," in Proceedings of Cyber-Physical Systems and Internet of Things Week (CPS-IoT '23). Association for Computing Machinery, New York, NY, USA, 342-348.

TECS '23: Shaokai Lin, Yatin A. Manerkar, Marten Lohstroh, Elizabeth Polgreen, Sheng-Jung Yu, Chadlia Jerad, Edward A. Lee, Sanjit A. Seshia, "[Towards Building Verifiable CPS using Lingua Franca](https://dl.acm.org/doi/10.1145/3609134)," in ACM Transactions on Embedded Computing Systems (TECS), Vol. 22, No. 5s, Sept. 9, 2023.  (Presented at EMSOFT '23, Hamburg, Germany, September, 2023)

EMSOFT '23: Edward A. Lee, Ravi Akella, Soroush Bateni, Shaokai Lin, Marten Lohstroh, Christian Menard, "[Consistency vs. Availability in Distributed Cyber-Physical Systems](https://dl.acm.org/doi/10.1145/3609119)," inACM Transactions on Embedded Computing Systems (TECS), Vol. 22, No. 5s, Sept. 9, 2023.  (Presented at EMSOFT '23, Hamburg, Germany, September, 2023)

TACO '23: Christian Menard, Marten Lohstroh, Soroush Bateni, Matthew Chorlian, Arthur Deng, Peter Donovan, Clément Fournier, Shaokai Lin, Felix Suchert, Tassilo Tanneberger, Hokeun Kim, Jeronimo Castrillon, Edward A. Lee, "[High-Performance Deterministic Concurrency using Lingua Franca](https://dl.acm.org/doi/10.1145/3617687)," inACM Transactions on Architecture and Code Optimization (TACO), Accepted Aug. 29, 2023

CPS-IoT Week '23: Alexander Schulz-Rosengarten, Reinhard von Hanxleden, Marten Lohstroh, Soroush Bateni, Edward A. Lee, "[Polyglot Modal Models through Lingua Franca](https://dl.acm.org/doi/abs/10.1145/3576914.3587498)," inProceedings of Cyber-Physical Systems and Internet of Things Week 2023 (CPS-IoT Week '23). Association for Computing Machinery, New York, NY, USA, 337–342.

PSD '23: Edward A. Lee and Marten Lohstroh, "[Generalizing Logical Execution Time](https://doi.org/10.1007/978-3-031-22337-2_8)," inPrinciples of Systems Design - Essays Dedicated to Thomas A. Henzinger on the Occasion of his 60th Birthday, Lecture Notes in Computer Science, vol 13660. Springer, Cham.

Master's Thesis: Johannes Hayeß, "[Verifying the Rust Runtime of Lingua Franca](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/theses/2303_Hayess_MA.pdf)." , TU Dresden, 06 March 2023.

IC '23: Edward A. Lee, Soroush Bateni, Shaokai Lin, Marten Lohstroh, and Christian Menard, "[Trading Off Consistency and Availability in Tiered Heterogeneous Distributed Systems](https://doi.org/10.34133/icomputing.0013)," inIntelligent Computing, vol. 2, no. Article 0013, pp. 1-23, February 15 2023.

NG-RES '23: Erling Rennemo Jellum, Shaokai Lin, Peter Donovan, Efsane Soyer, Fuzail Shakir, Torleiv Bryne, Milica Orlandic, Marten Lohstroh, Edward A. Lee, "[Beyond the Threaded Programming Model on Real-Time Operating Systems](https://doi.org/10.4230/OASIcs.NG-RES.2023.3)," inWorkshop on Next Generation Real-Time Embedded Systems (NG-RES), January 18 2023.

Master's Thesis: Clément Fournier, "[A Rust Backend for Lingua Franca](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/theses/2112_Fournier_DA.pdf)." , TU Dresden, 06 December 2021.

ISoLA '21: Edward A. Lee and Marten Lohstroh, "[Time for All Programs, Not Just Real-Time Programs](https://doi.org/10.1007/978-3-030-89159-6_15)," in Proc. Int. Symp. on Leveraging Applications of Formal Methods (ISoLA), Rhodes, Greece, October 17-29, 2021.

CAL '21: Edward A. Lee, Soroush Bateni, Shaokai Lin, Marten Lohstroh, Christian Menard, "[Quantifying and Generalizing the CAP Theorem](https://arxiv.org/abs/2109.07771)," arXiv:2109.07771 [cs.DC], Sep. 16, 2021.

TECS '21: Marten Lohstroh, Christian Menard, Soroush Bateni, and Edward A. Lee, "[Toward a Lingua Franca for Deterministic Concurrent Systems](https://dl.acm.org/doi/10.1145/3448128)," in ACM Transactions on Embedded Computing Systems (TECS), 20(4), May 2021.

Doctoral Thesis: Marten Lohstroh, "[Reactors: A Deterministic Model of Concurrent Computation for Reactive Systems](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2020/EECS-2020-235.html)", UC Berkeley, EECS Department.

FDL '20: Marten Lohstroh, Christian Menard, Alexander Schulz-Rosengarten, Matthew Weber, Jeronimo Castrillon, Edward A. Lee, "[A Language for Deterministic Coordination Across Multiple Timelines](https://ieeexplore.ieee.org/abstract/document/9232939)," in Forum on Design Languages (FDL), Kiel, Germany, September, 2020.

Bachelor's Thesis: Marcus Rossel, "[Provable Determinism in Reactors](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/theses/2104_Rossel_BA.pdf)." , TU Dresden, 01 April 2021.

DATE '20: Christian Menard, Andrés Goens, Marten Lohstroh, Jeronimo Castrillon, "[Achieving Determinism in Adaptive AUTOSAR](https://doi.org/10.23919/DATE48585.2020.9116430)," in Proceedings of the 2020 Design, Automation and Test in Europe Conference (DATE), EDA Consortium, Mar 2020.

RTSS '19: Marten Lohstroh and Edward A. Lee, "[Work-in-Progress: Real-Time Reactors in C](https://ieeexplore.ieee.org/document/9052189)," Proceedings of the Real-Time Systems Symposium (RTSS), Hong Kong, Dec. 2019. doi:[10.1109/RTSS46320.2019.00067](https://doi.org/10.1109/RTSS46320.2019.00067).

CyPhy '19: Marten Lohstroh, Iñigo Incer Romeo, Andrés Goens, Patricia Derler, Jeronimo Castrillon, Edward A. Lee, and Alberto Sangiovanni-Vincentelli, "[Reactors: A Deterministic Model for Composable Reactive Systems](https://people.eecs.berkeley.edu/~marten/pdf/Lohstroh_etAl_CyPhy19.pdf)," in Model-Based Design of Cyber Physical Systems (CyPhy'19), Held in conjunction with ESWEEK 2019, New York, NY, Oct. 17-18, 2019.

EMSOFT '19: Marten Lohstroh, Martin Schoeberl, Mathieu Jan, Edward Wang, Edward A. Lee "[Work-in-Progress: Programs with Ironclad Timing Guarantees](https://ptolemy.berkeley.edu/publications/papers/19/LohstrohEtAl_IroncladTiming_EMSOFT_2019.pdf)," in ACM SIGBED International Conference on Embedded Software (EMSOFT), New York, NY, October 13-18, 2019.

FDL '19: Marten Lohstroh and Edward A. Lee, "[Deterministic Actors](https://ptolemy.berkeley.edu/publications/papers/19/Lohstroh_Lee_DeterministicActors_FDL_2019.pdf)," in Forum on Design Languages (FDL), Southampton, UK, September, 2019.

DAC '19 Marten Lohstroh, Martin Schoeberl, Andres Goens, Armin Wasicek, Christopher Gill, Marjan Sirjani, Edward A. Lee, "[Invited: Actors Revisited for Time-Critical Systems](https://ptolemy.berkeley.edu/publications/papers/19/LohstrohEtAl_Reactors_DAC_2019.pdf)," in Design Automation Conference (DAC), June, 2019.
Presentations

[Time for All Programs, Not Just Real-Time Programs](https://youtu.be/WlQ8oXG1K8c), invited talk by Edward A. Lee, Oct. 25 2021, ISoLA, Rhodes, Greece

[Video recordings](https://github.com/lf-lang/lingua-franca/wiki/Tutorial) of a four-hour Lingua Franca Tutorial offered at EMSOFT, Oct. 8, 2021.

[Video recording](https://www.youtube.com/watch?v=vMIrJgZz4G8) of talk by Marten Lohstroh on "[Deterministic Reactive Software for Embedded, Edge, and Cloud Systems](https://www.tecosa.center.kth.se/event/tecosa-seminar-deterministic-reactive-software-for-embedded-edge-and-cloud-systems/)," at KTH, Center for Trustworthy Edge Computing Systems and Applications (TECoSA), June 3, 2021.

[Video recording](https://youtu.be/46OXz55qhFA) of talk by Efsane Soyer on "[Hardware-Supported Timing-Critical Software in Lingua Franca," at [NSF CPS PI Meeting](https://cps-vo.org/group/cps-pimtg21/program-agenda), June 2, 2021. (Received best graduate student presentation award!)

[Video recording](https://www.youtube.com/watch?v=6YBtnBO7wdg) of talk by Marten Lohstroh on Making Mainstream Programming Languages Deterministic Again, at 27th International Open Workshop on Synchronous Programming (Synchron), November 25-27, 2020

Marten Lohstroh, Christian Menard, Alexander Schulz-Rosengarten, Matthew Weber, Jeronimo Castrillon, Edward A. Lee, "[A Language for Deterministic Coordination Across Multiple Timelines](https://github.com/lf-lang/website-lingua-franca/tree/main/packages/lingua-franca/static/assets/slides/Lohstroh_etAl_FDL20.pdf)," (Slides only) Forum on Design Languages (FDL), Kiel, Germany, September, 2020.

[Video recording](https://www.youtube.com/watch?v=DkUjmbUU1zc) of a presentation by Christian Menard, Achieving Determinism in Adaptive AUTOSAR, at virtual 23rd DATE conference 2020.

[Video recording](https://youtu.be/Bk0ST1ckAsI) of a guest lecture by Edward A. Lee, Reactors and Lingua Franca: A Programming Model for Cyberphysical Systems, April 16, 2020.

[Video recording](https://youtu.be/TsE3vEzZFpI) of a presentation by Edward A. Lee of two Lingua Franca examples, Reflex Game and Distributed, at "virtual" group lunch on 04-15-20.

Marten Lohstroh, Iñigo Incer Romeo, Andrés Goens, Patricia Derler, Jeronimo Castrillon, Edward A. Lee, and Alberto Sangiovanni-Vincentelli, "[Reactors: A Deterministic Model for Composable Reactive Systems](https://github.com/lf-lang/website-lingua-franca/tree/main/packages/lingua-franca/static/assets/slides/Lohstroh_etAl_CyPhy19.pdf)," (Slides only) Model-Based Design of Cyber Physical Systems (CyPhy'19), Held in conjunction with ESWEEK 2019, New York, NY, Oct. 18.

Marten Lohstroh, Martin Schoeberl, Mathieu Jan, Edward Wang, Edward A. Lee "[Work-in-Progress: Programs with Ironclad Timing Guarantees](https://github.com/lf-lang/website-lingua-franca/tree/main/packages/lingua-franca/static/assets/slides/Lohstroh_etAl_EMSOFT19.pdf)," (Slides only) ACM SIGBED International Conference on Embedded Software (EMSOFT), New York, NY, October 14.

Marten Lohstroh and Edward A. Lee "[Deterministic Actors](https://github.com/lf-lang/website-lingua-franca/tree/main/packages/lingua-franca/static/assets/slides/Lohstroh_Lee_FDL19.pdf)," (Slides only) Forum on Design Languages (FDL), Southampton, UK, September 3, 2019.

Edward A. Lee, "[Actors Revisited for Predictable Systems](https://github.com/lf-lang/website-lingua-franca/tree/main/packages/lingua-franca/static/assets/slides/Lee_ActorsRevisited_CyPhy.pdf)," (Slides only) Model-Based Design of Cyber-Physical Systems (CyPhy), New York, Oct. 17, 2019.
