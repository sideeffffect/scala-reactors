# Lingua Franca GitHub issues on federate failure handling and reactor-cpp mutations

> Source: https://github.com/lf-lang/lingua-franca/issues/1191 (and the other issues/PRs listed below)
> Collected: 2026-12-06
> Published: Various, 2022-05-24 to 2025-01-20 (dates per item)

_Note: Fetched with gh api (issue/PR body + all comments). Each item starts with its URL._

---

# https://github.com/lf-lang/lingua-franca/issues/1191

## Handling (Network) Failures in LF Federation

_suyourice, 2022-05-24T07:05:36Z, state: open_

### Motivation ###
- In current LF federated programs, when one federate is disconnected or exits the federation unexpectedly, the entire federation does not work correctly. For example, the entire federation stops advancing times because of the failed federates, or just the whole federation freezes.
- Thus, we want to make the federated programs more resilient. To be specific, we want to make the federation advance time or gracefully terminate when there is a network failure.
- We believe there are many ways to achieve this. For example, we can wait for the disconnected federate to rejoin the federation, or we can make the RTI send stop request messages to the federates when there is an unexpected failure in one of the federates.


### Goals ###
- To make an LF federation continue to work or gracefully terminate even when there is a network failure.
- To be specific, we want to add advanced handling for network failures in RTI and federates.
- To explore various error handling options to deal with network failures.
- If the connection is lost, we can make a new connection to fix it like using another federate or mutation function.
- If we want to allow a disconnected federates to rejoin the federation, we will also need to determine the correct logical time for rejoining federates.


### Non-Goals ###
- We do not plan to redesign the current RTI-federate protocols.
- We will not address authentication issues for federates.


### Approach ###
- We can use ChatApplication([https://github.com/lf-lang/examples-lingua-franca/blob/main/C/src/ChatApplication/SimpleChat.lf](https://github.com/lf-lang/examples-lingua-franca/blob/main/C/src/ChatApplication/SimpleChat.lf)) to test the connection and reconnection cases.

#### List of Different Failures ####
1. A federate crashes (unexpected program termination).
2. A federate loses network connection permanently.
3. A federate loses the network connection temporarily (while still executing) and recovers the network connection.
4. A federate experiences a significantly slower network connection (much higher latency).
    - We probably need a threshold to determine the slower connection.
5. If you find any cases more, please leave comments.

#### Implementation Details ####
- We are thinking about two possible error handling mechanisms as follows (We will probably need an additional target property to specify the error handling mechanism.).
1. Stop Request Approach
```
target C {
    federate-failure-handling : StopRequest
}
```

- Add advance error handling code in RTI so that the RTI sends the stop request messages to the entire federation for graceful termination in case of a federate failure.
2. Waiting for Recovery Approach
```
target C {
    federate-failure-handling : WaitForRecovery
}
```

- Make the RTI allow a disconnected federate to rejoin the federation and determine the proper logical time for a rejoining federate by asking existing federates for their current logical time and asking the rejoining federate for its current physical time.
3. Hot Spare Approach
```
target C {
    federate-failure-handling : HotSpare
}
```
- We are thinking of using a federate as a hot spare and using it as a replacement when a failure occurs. A hot spare could be more useful than a cold spare because we can keep the hot spare synchronized with the federation before the failure so that the hot spare joins the federation right away (without additional synchronization). However, a cold spare approach would need synchronization when the cold spare joins the federation.


### Comment by suyourice, 2022-05-24T07:06:42Z

The contents may be updated after more discussion.

### Comment by hokeun, 2022-05-31T07:23:09Z

@Soroosh129 , @lhstrh , do you think you could take a look at this issue (by @suyourice, one of my grad students) describing approaches for making the federation more resilient against (network) failures when you get a chance? Any feedback will be greatly appreciated!

### Comment by Soroosh129, 2022-05-31T15:53:18Z

I think this proposal is a great start! All the listed recovery methods sound good to me.

An important question that I feel is still unanswered is how failures are detected. I think the failure detection might be as hard, if not harder, than recovering from it. Note that failures 1 to 4 could all look the same to the RTI and/or other federates.

Also, it seems like the failure recovery methods are all concentrated on centralized coordination. What should happen in the case of decentralized coordination?

# https://github.com/lf-lang/reactor-cpp/issues/61

## Mutations in reactor-cpp 

_tanneberger, 2024-10-14T16:46:03Z, state: open_

This is the issue tracker for the mutations work inside reactor-cpp. 

## Issues & User Stories
- [ ] 1.) Setting up truly heterogeneous topology
  - [ ] 1.1.) Individually Configuring nested Banked Child Reactors.
  - [ ] 1.2.) Selecting from Interchangeable Reactor Implementations at Runtime
  - [ ] 1.3.) Checking that Reactors have the same Interface. 
- [ ] 2.) Scaling and Updates
  - [ ] 2.1.) Upgrades
  - [ ] 2.2.) Scale up or down 
- [ ] 3.) Inserting new components, simplified wiring with implicit message sharing, reactor state changes on the go
  - [ ] 3.1.) Loading new reactor and connecting them to topology
  - [ ] 3.2.) Telemetry-like mechanism to collect stats
  - [ ] 3.3.) State changes based on analytics feedback
 
(Magnition User Stories)

I plan to start with 1.1.) 1.2.) 1.3.) and 2.2.).

# https://github.com/lf-lang/reactor-cpp/issues/67

## EPIC-2: Upgrades and Scale Handling

_OmerMajNition, 2024-10-17T11:19:31Z, state: closed_

After setting up topology, users may deploy it as a single service or as a group of federates. Once deployed as a production code, users should have control over the deployed reactor components. If users want to reset  a reactor component or make changes to reactor component’s local state variables there should be a mechanism in place. This way users would have total control of their deployment. Leveraging this control users could also handle upgrades of reactor components and scale the topology on the go, adding levels of caches inside a server, or increasing servers inside a POP. One very common case would be to add a new POP (having a new geo-location) to an already running production deployment.

**Note:** This would help users steer, upgrade, and scale a production system without disrupting the services. Users could make decisions based on their traffic changes and business dynamics.

Following user stories explain with examples the need for upgrades and scale handling

**User Stories:**
- [x] https://github.com/lf-lang/reactor-cpp/issues/66
- [x] https://github.com/lf-lang/reactor-cpp/issues/68
- [x] https://github.com/lf-lang/reactor-cpp/issues/69
- [x] https://github.com/lf-lang/reactor-cpp/issues/70

> ### **Upgrades and Scale Handling - Brainstorming**
> **Right time for Upgrades and Topological changes**
> Once we figure out updates in the topology, graph changes and reaction index calculations, we could update to newer topology any moment. But when to trigger updates?
> First natural checkpoint could be when we are done with the current tag (which means all the outputs from reactions are handled).
> What to do with the actions already in the queue, should we process them or flush them?

> **Implementation Considerations:**
> We could implement different algorithms with different behavior:
> 1. Let the user supply a function that mutates events on the event-queue
> 2. Delay the mutation until all events on the event-queue have been processed
> 3. Delete all events on the event-queue and upgrade immediately

> **Upgrades and Topological changes, Handling Mechanism**
> 1. A special “admin” reaction that has a reserved level (like Level 0 for Startup, Level 1 could be reserved for Updates) could be added to the execution queue when a reactor needs an update. Changes to topology change would result in graph change, new calculation of reaction indexes, insert updated reactions to the execution queue and let the system run and update itself. Users may want to add an admin controller which can control updates in topology and the states of reactors through “admin” reactions.

> 2. Another concept is to let the admin reactor receive the LF graph at its nest level and the nest level below as a data structure. Then the admin reactor can use any statistics it has gathered and make changes to the graph using a provided API. This would, for example, allow easy arity changes for scale by letting the admin reactor have a ‘handle’ on the reactors whose arity needs to be changed. This needs further brainstorming.

# https://github.com/lf-lang/reactor-cpp/issues/74

## EPIC-3: Failure Handling

_OmerMajNition, 2024-10-17T11:39:26Z, state: closed_

LF should be resilient enough to take care of failures when production code runs as federates. For example, when a server is unreachable (either a network failure or a machine had a hardware failure) we should be able to spin up another server inside that POP and load-balancer should be informed not to send traffic to non-responding server. If POP goes unreachable due to network failure or some rare hardware fault, system should be able to route and distribute its traffic to other POPs. Users should have support to bring in a secondary machine to a primary role. Not to forget the RTI failures, we should plan to have a resilient mechanism that covers for RTI failures as well.

Following user stories further breakdown areas we need to concentrate to have resiliency in a deployed set of LF reactors.

- [x] https://github.com/lf-lang/reactor-cpp/issues/71
- [x] https://github.com/lf-lang/reactor-cpp/issues/72
- [x] https://github.com/lf-lang/reactor-cpp/issues/73

> ### **Centralized or decentralized Coordination with Fast Mode Support - Brainstorming**
> Centralized coordination solves many of the problems in this Epic, it provides us with consistency, Fast mode support is a huge plus. However, it doesn’t have any notion of handling federate failures. For example a POP running as a federate goes down, the whole topology would come to a halt. RTI is also a single point of failure in centralized coordination.

> On the other hand, if we investigate a decentralized coordinator, it provides us resiliency in terms of federate failures. In case a federate goes down, other federates can still keep on moving making assumptions on physical time. This assumption on physical time takes the Fast mode support out of this decentralized coordination. On top of this, decentralized coordination is also prone to inconsistent behavior, in contrast to centralized coordination.

> We need to think through these coordination techniques and come up with a solution to handle these problems.

# https://github.com/lf-lang/reactor-cpp/pull/75

## Mutations for scaling banks and multiports and adding connections

_tanneberger, 2024-12-09T04:08:12Z, state: closed, merged: 2024-12-30T02:32:22Z_



### Comment by OmerMajNition, 2024-12-23T09:15:43Z

lgtm

# https://github.com/lf-lang/reactor-cpp/pull/77

## Mutation Clean Slate

_tanneberger, 2025-01-20T19:06:37Z, state: open, merged: null_

