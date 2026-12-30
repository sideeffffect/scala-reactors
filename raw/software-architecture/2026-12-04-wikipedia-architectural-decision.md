# Architectural decision (Wikipedia, CC BY-SA 4.0)

> Source: https://en.wikipedia.org/wiki/Architectural_decision
> Collected: 2026-12-30
> Published: 2026-12-04

In [software engineering](https://en.wikipedia.org/wiki/Software_engineering) and [software architecture](https://en.wikipedia.org/wiki/Software_architecture) design, **architectural decisions** are design decisions that address [architecturally significant requirements](https://en.wikipedia.org/wiki/Architecturally_significant_requirements); they are perceived as hard to make[[1]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-1) and/or costly to change.[[2]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-2)

## Characteristics

Architectural decisions influence and impact the [non-functional characteristics](https://en.wikipedia.org/wiki/Non-functional_requirement) of a system. Each architectural decision describes a concrete, architecturally significant design issue (a.k.a. design problem, decision required) for which several potential solutions (a.k.a. options, alternatives) exist. An architectural decision captures the result of a conscious, often collaborative option selection process and provides [design rationale](https://en.wikipedia.org/wiki/Design_rationale) for the decision making outcome, e.g., by referencing one or more of the quality attributes addressed by the architectural decision and answering "why" questions about the design and option selection. Architectural decisions concern a [software system](https://en.wikipedia.org/wiki/Software_system) as a whole, or one or more of the core components of such a system. Types of architectural decisions are the selection of architectural tactics and patterns, of integration technologies, and of [middleware](https://en.wikipedia.org/wiki/Middleware), as well as related implementation strategies and assets (both commercial products and open source projects).[[3]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-3)

Software architecture design is a [wicked problem](https://en.wikipedia.org/wiki/Wicked_problem),[[4]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-4) therefore architectural decisions are difficult to get right. Often, no single optimal solution for any given set of architecture design problems exists. Architectural decision making is a core responsibility of software architects;[[5]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-5) additional motivation for/of the importance of architectural decisions as a first-class concept in software architecture can be found online.[[6]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-6)

## History

Rationale was mentioned in an early definition of [software architecture](https://en.wikipedia.org/wiki/Software_architecture) by Perry/Woolf,[[7]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-7) but not researched much until 2004, when a workshop on architectural decisions and Architectural [Knowledge Management](https://en.wikipedia.org/wiki/Knowledge_management) was held in Groningen, NL. Early publications can be traced back to this workshop.[[8]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-8)[[9]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-9) From 2006 on, the architectural knowledge management and architectural decision research communities gained momentum and a number of papers was published at major software architecture conferences such as European Conference on Software Architecture (ECSA), Quality of Software Architecture (QoSA) and (Working) International Conference on Software Architecture (ICSA). A Springer book summarized the state of the art as of 2009,[[10]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-10) and a systematic mapping study from 2013 [[11]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-11) compiles and analyzes more and more recent research results.

In practice, the importance of making the correct decisions has always been recognized, for instance in software development processes such as OpenUP; many templates and practices for decision documentation exist. Seven of these templates are compared in.[[12]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-12) The most recent standard for architecture descriptions, [ISO/IEC/IEEE 42010:2011](https://en.wikipedia.org/wiki/ISO/IEC_42010) has a dedicated rationale entity, and gives detailed recommendations which architectural decisions to capture and which properties of an architectural decision to record in the decision log.[[13]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-13)

## Decision management steps

### Decision identification

Before a decision can be made, the need for a decision must be articulated: how urgent and how important is the AD? Does it have to be made now or can it wait until more is known about requirements and system under construction? Both personal and collective experience, as well as recognized design methods and practices, can assist with decision identification; it has been proposed that [Agile software development](https://en.wikipedia.org/wiki/Agile_software_development) team should maintain a *decision backlog* complementing the product backlog of the project.[[14]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-14)

### Decision making

Identified decisions can only be made if certain criteria are met, which form a definition of ready for AD making: (1) Stakeholders have been identified, (2) Time is right, (3) Alternatives (aka options) listed, (4) Requirements and other criteria defined, (5) Architecture Decision Template chosen.[[15]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-15)

A number of decision making techniques exists, both general ones and software and software architecture specific ones, for instance, [dialogue mapping](https://en.wikipedia.org/wiki/Dialogue_mapping).[[16]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-16) *Group decision making* is an active research topic.

### Decision documentation

Many templates and tools for decision capturing exist, both in agile communities (e.g., M. Nygard's architecture decision records[[17]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-17)) and in software engineering and architecture design methods (e.g., see table layouts suggested by IBM UMF [[18]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-18) and by Tyree and Akerman from CapitalOne[[19]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-19)). G. Fairbanks included decision rationale in his one-page Architecture Haikus;[[20]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-20) his notation was later evolved into Y-statements. See [[21]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-21) for motivation, examples, comparisons.

One widely used method of documentation for design decisions is the Architecture Decision Record (ADR). ADRs are lightweight files that live as close to the code as possible. They summarize the decision as well as the reasoning behind the decision. If a decision is changed, the original ADR is retained unchanged, and a new ADR is written with the new decision.[[22]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-22)

### Decision enactment (enforcement)

Architectural decisions are used in [software design](https://en.wikipedia.org/wiki/Software_design); hence they have to be communicated to, and accepted by, the stakeholders of the system that fund, develop, and operate it. *Architecturally evident coding styles* [[23]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-23) and [code reviews](https://en.wikipedia.org/wiki/Code_reviews) that focus on architectural concerns and decisions are two related practices.

Architectural decisions also have to be considered when modernizing a software system in [software evolution](https://en.wikipedia.org/wiki/Software_evolution).

### Decision sharing (optional step)

Architectural decisions often recur across projects, so experience from past decisions can be reused within a structured knowledge management approach.[[24]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-24)

It is important to know when a single architectural decision can be considered done. Five elements of a definition of done have been proposed: evidence, criteria, agreement, documentation, realization/review.[[25]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-25)

## Examples

On large scale projects, the number of architectural decisions to be made can exceed 100, including:

- Selection of architectural layering scheme and individual layer responsibilities (when adopting the Layers pattern from [[26]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-26))
- Choice of implementation technology per layer, component, and connector (e.g., programming language, interface contract format, [XML](https://en.wikipedia.org/wiki/XML) vs. [JSON](https://en.wikipedia.org/wiki/JSON) when designing integration interfaces and message exchanges)
- Choice of presentation layer frameworks on client side (e.g., JavaScript frameworks) and on the server side (e.g., Java and PHP frameworks)

Refer to the design concept catalogs in Attribute-Driven Design 3.0 [[27]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-27) and domain-specific decision guidance models [[28]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-28) for more examples.

This is an example of a decision made, which is formatted according to the Y-statement template proposed in:[[29]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-29)

*“In the context of the Web shop service, facing the need to keep user session data consistent and current across shop instances, we decided for the Database Session State Pattern (and against Client Session State or Server Session State)[[30]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-30) to achieve cloud elasticity, accepting that a session database needs to be designed, implemented, and replicated.”*

## Templates

Many templates have been suggested by practicing architects and by software architecture researchers. [GitHub](https://en.wikipedia.org/wiki/GitHub) repositories such as "Architecture decision record (ADR)"[[31]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-31) and "Markdown Architectural Decision Records"[[32]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-32) collect many of them, as well as links to tools and writing hints.

## Software architecture group decision making

Both practitioners and researchers recognize that software architecture decision-making is a group process that involves several stakeholders discussing, evaluating and shortlisting architectural decisions. Studies [[33]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-33)[[34]](https://en.wikipedia.org/wiki/Architectural_decision#cite_note-34) of practitioners found that though groups are ideally sized, a structured approach to decision-making is largely lacking. Specifically:

- There is a predominance of unstructured approach to decision-making. This limits the participation of group members.
- There is a lack of collaborative tool support to assist architects in the decision-making process.
- Architects often experience delays and omissions in the decision-making process due to lack a of a structured approach
- Architecting teams experience challenges including [groupthink](https://en.wikipedia.org/wiki/Groupthink) and [group polarization](https://en.wikipedia.org/wiki/Group_polarization)

These challenges provide good scope for experimentation and research for the software architecture community.

## See also

- [Architectural pattern (computer science)](https://en.wikipedia.org/wiki/Architectural_pattern_(computer_science))
- [Architecturally significant requirements](https://en.wikipedia.org/wiki/Architecturally_significant_requirements)
- [Attribute-driven design](https://en.wikipedia.org/wiki/Attribute-driven_design)
- [Design rationale](https://en.wikipedia.org/wiki/Design_rationale)
- [Knowledge management](https://en.wikipedia.org/wiki/Knowledge_management)
- [Software architecture](https://en.wikipedia.org/wiki/Software_architecture)

## References

- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-1) Fowler, M. (2003). "Design – Who needs an architect?". IEEE Software. 20 (5): 11–44. doi:10.1109/MS.2003.1231144
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-2) Booch, G., [abstracting-the-unknown](https://saturn2016.sched.org/event/63lK/keynote-abstracting-the-unknown), SATURN 2016 keynote
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-3) Page 64 in O. Zimmermann, Architectural Decisions as Reusable Design Assets. IEEE Software, Volume 28, Issue 1, Pages 64-69, Jan./Feb. 2011.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-4) Conklin, Jeffrey (2006). Dialogue mapping : building shared understanding of wicked problems. Chichester, England: Wiley Publishing. [ISBN](https://en.wikipedia.org/wiki/ISBN_(identifier)) [0470017686](https://en.wikipedia.org/wiki/Special:BookSources/0470017686).
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-5) Kruchten, P., [What do software architects really do?](https://pkruchten.files.wordpress.com/2010/05/kruchten_2008_journal-of-systems-and-software.pdf), The Journal of Systems and Software 81 (2008) 2413–2416
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-6) Hohpe, G., [Is This Architecture? Look for Decisions!](https://www.enterpriseintegrationpatterns.com/ramblings/86_isthisarchitecture.html)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-7) Perry, D. E.; Wolf, A. L. (1992). "Foundations for the study of software architecture" (PDF). ACM SIGSOFT Software Engineering Notes. 17 (4): 40. doi:10.1145/141874.141884
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-8) Jansen, A.; Bosch, J. (2005). "Software Architecture as a Set of Architectural Design Decisions". 5th Working IEEE/IFIP Conference on Software Architecture (WICSA'05)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-9) Kruchten, Philippe, Patricia Lago, and [Hans Van Vliet](https://en.wikipedia.org/wiki/Hans_Van_Vliet). "[Building up and reasoning about architectural knowledge](http://www.dimap.ufrn.br/~thais/MES20072/SoftwareArchitecturalGeneralModel.pdf)."* Quality of Software Architectures.* Springer Berlin Heidelberg, 2006. 43-58.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-10) Babar, M.A.; Dingsøyr, T.; Lago, P.; Vliet, H. van (2009). Software Architecture Knowledge Management: Theory and Practice (eds.), First Edition. Springer.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-11) Li, Z., Liang, P., Avgeriou, P., Application of Knowledge-based Approaches in Software Architecture: A Systematic Mapping Study, Information and Software Technology, Volume 55, Issue 5, May 2013, Pages 777-794, Elsevier.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-12) Zimmermann, O., Wegmann, L., Koziolek, H., Goldschmidt, T., [Architectural Decision Guidance across Projects](http://www.ifs.hsr.ch/fileadmin/user_upload/customers/ifs.hsr.ch/Home/projekte/ADMentor-WICSA2015ubmissionv11nc.pdf), Proc. of. IEEE/IFIP WICSA 2015
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-13) [ISO/IEC/IEEE 42010:Templates for using the Standard](http://www.iso-architecture.org/42010/templates/).
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-14) Hofmeister, C., Kruchten, P., Nord, R., Obbink, H.; Ran, A., America, P. (2007), A general model of software architecture design derived from five industrial approaches.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-15) O. Zimmermann (2023). A Definition of Ready for Architectural Decisions, [https://medium.com/olzzio/a-definition-of-ready-for-architectural-decisions-ads-2814e399b09b](https://medium.com/olzzio/a-definition-of-ready-for-architectural-decisions-ads-2814e399b09b)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-16) Conklin, Jeffrey (2006). Dialogue mapping: building shared understanding of wicked problems. Chichester, England: Wiley Publishing. [ISBN](https://en.wikipedia.org/wiki/ISBN_(identifier)) [0470017686](https://en.wikipedia.org/wiki/Special:BookSources/0470017686).
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-17) M. Nygard, [Documenting Architecture Decisions](https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions.html)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-18) Zimmermann, O., [An Architectural Decision Modeling Framework for SOA and Cloud Design](https://resources.sei.cmu.edu/library/asset-view.cfm?assetid=22124), SEI SATURN 2010 presentation.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-19) Tyree, J., Akerman, A., [Architecture decisions: demystifying architecture](https://ieeexplore.ieee.org/xpl/articleDetails.jsp?arnumber=1407822)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-20) G. Fairbanks, Architecture Haiku, [http://www.slideshare.net/matthewmccullough/architecture-haiku](https://www.slideshare.net/matthewmccullough/architecture-haiku)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-21) T. van Lessen, A Brief Introduction to ADRs, [https://speakerdeck.com/vanto/a-brief-introduction-to-architectural-decision-records](https://speakerdeck.com/vanto/a-brief-introduction-to-architectural-decision-records)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-22) Fowler, Martin. ["bliki: Architecture Decision Record"](https://martinfowler.com/bliki/ArchitectureDecisionRecord.html). *martinfowler.com*. Retrieved 2026-12-04.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-23) Fairbanks, G., [An architecturally-evident coding style: making your design visible in your code](http://dl.acm.org/citation.cfm?id=1869542.1869627&coll=DL&dl=GUIDE), Proc. of OOPSLA 2010
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-24) Babar, M.A.; Dingsøyr, T.; Lago, P.; Vliet, H. van (2009). Software Architecture Knowledge Management:Theory and Practice (eds.), First Edition. Springer.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-25) O. Zimmermann (2020). A Definition of Done for Architectural Decisions, [https://medium.com/olzzio/a-definition-of-done-for-architectural-decisions-426cf5a952b9](https://medium.com/olzzio/a-definition-of-done-for-architectural-decisions-426cf5a952b9)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-26) Buschmann, Frank; Meunier, Regine; Rohnert, Hans; Sommerlad, Peter (1996). Pattern-Oriented Software Architecture, Volume 1: A System of Patterns. John Wiley & Sons. [ISBN](https://en.wikipedia.org/wiki/ISBN_(identifier)) [0-471-95869-7](https://en.wikipedia.org/wiki/Special:BookSources/0-471-95869-7).
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-27) H. Cervantes, R. Kazman, Designing Software Architectures: A Practical Approach, Addison-Wesley, 2016.
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-28) Page 21 in Zimmermann, O., Guidance Models and Decision-Making Tooling for SOA, Cloud, and Outsourcing Solution Design, [https://resources.sei.cmu.edu/asset_files/Presentation/2011_017_001_24654.pdf](https://resources.sei.cmu.edu/asset_files/Presentation/2011_017_001_24654.pdf)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-29) Uwe Zdun et al., Sustainable Architectural Design Decisions, IEEE Software, Volume 30, Number 6 (2013), available at [http://www.infoq.com/articles/sustainable-architectural-design-decisions](http://www.infoq.com/articles/sustainable-architectural-design-decisions)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-30) M. Fowler,[Patterns of Enterprise Application Architecture](https://martinfowler.com/eaaCatalog/)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-31) J. Parker-Hernderson, Architecture decision record (ADR), [https://github.com/joelparkerhenderson/architecture_decision_record](https://github.com/joelparkerhenderson/architecture_decision_record)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-32) ADR organization,[Markdown Architectural Decision Records](https://github.com/adr/madr)
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-33) Rekhav, V. Smrithi; Muccini, Henry (April 2014). "A Study on Group Decision-Making in Software Architecture". *2014 IEEE/IFIP Conference on Software Architecture*. pp. 185–194. [doi](https://en.wikipedia.org/wiki/Doi_(identifier)):[10.1109/WICSA.2014.15](https://doi.org/10.1109%2FWICSA.2014.15). [ISBN](https://en.wikipedia.org/wiki/ISBN_(identifier)) [978-1-4799-3412-6](https://en.wikipedia.org/wiki/Special:BookSources/978-1-4799-3412-6). [S2CID](https://en.wikipedia.org/wiki/S2CID_(identifier)) [17362075](https://api.semanticscholar.org/CorpusID:17362075).
- [↑](https://en.wikipedia.org/wiki/Architectural_decision#cite_ref-34) V, Smrithi Rekha; Muccini, Henry (1 September 2018). ["Group decision-making in software architecture: A study on industrial practices"](https://www.sciencedirect.com/science/article/abs/pii/S0950584918300740). *Information and Software Technology*. **101**: 51–63. [doi](https://en.wikipedia.org/wiki/Doi_(identifier)):[10.1016/j.infsof.2018.04.009](https://doi.org/10.1016%2Fj.infsof.2018.04.009). [ISSN](https://en.wikipedia.org/wiki/ISSN_(identifier)) [0950-5849](https://search.worldcat.org/issn/0950-5849). [S2CID](https://en.wikipedia.org/wiki/S2CID_(identifier)) [49384683](https://api.semanticscholar.org/CorpusID:49384683).
