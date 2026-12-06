# Lingua Franca GitHub issues and PRs on mutations and dynamic reactor creation

> Source: https://github.com/lf-lang/lingua-franca/issues/259 (and the other issues/PRs listed below)
> Collected: 2026-12-06
> Published: Various, 2019-11-19 to 2025-03-07 (dates per item)

_Note: Fetched with gh api (issue/PR body + all comments). A SonarQube bot comment is removed. Each item starts with its URL._

---

# https://github.com/lf-lang/lingua-franca/issues/211

## Support for dynamic reactor creation

_lhstrh, 2020-09-09T20:40:31Z, state: open_

- [ ] Put reactions in an array
- [ ] Pass parameters to constructor and do initialization that depends on those parameters in the constructor (multiports and backs can be parameterized, and as such `num_outputs` isn't currently known at time of construction)
- [ ] Invoke destructors and make sure things get freed
- [ ] Generate a class struct for each reactor class, with a pointer to its constructor and a factory for default parameters
- [ ] Fix the problems with startup and shutdown so that they register also when a reactor gets instantiated at runtime
- [ ] Create a low-level connect function that we can use to build highlevel API functions, such as "pipeline"
- [ ] Create a higher-order reactor pipeline reactor; it would take as a parameter the aforementioned class struct

# https://github.com/lf-lang/lingua-franca/issues/259

## Combinators and Mutations

_lhstrh, 2021-01-14T20:04:13Z, state: open_

- [ ] Add destructor for reactor instances. First step is to replace ___reaction_i with ___reactions[i] on the self struct.
- [ ] Update the ScatterGather example to use inheritance and type parameters.
- [ ] Add other combinators such as MapReduce, Scan, Fold, Pipelines, etc.

# https://github.com/lf-lang/lingua-franca/pull/1318

## Simplification of grammar that encodes mutations with the same productions as reactions

_Wonseo-C, 2022-08-03T06:17:14Z, state: closed, merged: 2022-09-28T06:15:32Z_

This PR:
* Updates the Lingua Franca grammar to delete the Mutation class, and merge it with the Reaction class. (They have the similar properties `Trigger`, `Source`, `Effect`, `Code`)
* Updates the TypeScript code generator to uses a `WritablePort` for mutations

### Comment by hokeun, 2022-08-08T03:03:02Z

@lhstrh, I talked to @Wonseo-C and we found that [`Reaction`](https://github.com/lf-lang/lingua-franca/blob/master/org.lflang/src/org/lflang/LinguaFranca.xtext#L197) and [`Mutation`](https://github.com/lf-lang/lingua-franca/blob/master/org.lflang/src/org/lflang/LinguaFranca.xtext#L219) have a lot in common. Do you know if we can define a parent of these two objects in [`LinguaFranca.xtext`](https://github.com/lf-lang/lingua-franca/blob/master/org.lflang/src/org/lflang/LinguaFranca.xtext)? If we have a sort of "parent class" of [`Reaction`](https://github.com/lf-lang/lingua-franca/blob/master/org.lflang/src/org/lflang/LinguaFranca.xtext#L197) and [`Mutation`](https://github.com/lf-lang/lingua-franca/blob/master/org.lflang/src/org/lflang/LinguaFranca.xtext#L219), we will be able to write code a lot cleaner without repeating the same code. :) For example, we can define common functions used by procedures generating codes for reactions and mutations.

### Comment by Wonseo-C, 2022-08-09T10:24:22Z

* I deleted the unnecessary code lines (https://github.com/lf-lang/lingua-franca/pull/1318/commits/fbec70a2776aa3fa7bbd7a4bef12533a689de94e, https://github.com/lf-lang/lingua-franca/pull/1318/commits/4d49227638e48405bb262cebf498baaf6081f0b8)
* Combined the function of generating Mutation and Reaction (https://github.com/lf-lang/lingua-franca/pull/1318/commits/e444eb44f94360cbf4b78e90570d2f0d0ce0ae84)
* Added comment for `generateMutationSignatureElementForPortEffect` (https://github.com/lf-lang/lingua-franca/pull/1318/commits/dbec99308314d3e9cb63d9f47ace6c83530d1bfc)

[Sieve.lf](https://github.com/lf-lang/benchmarks-lingua-franca/blob/main/TS/Savina/src/parallelism/Sieve.lf), the simple example file using the `mutation`, is built well. @lhstrh

### Comment by hokeun, 2022-09-28T06:21:51Z

Great work @Wonseo-C ! Thanks for the review @lhstrh !

# https://github.com/lf-lang/reactor-ts/issues/42

## Implement mutations

_MattEWeber, 2019-11-19T19:25:42Z, state: closed_



### Comment by lhstrh, 2020-01-17T23:50:03Z

Mutations have been added. They are only different from reactions in their access to utility functions (e.g., to add connections).

# https://github.com/lf-lang/reactor-ts/issues/76

## Implement Savina benchmarks that require mutations

_lhstrh, 2022-01-14T21:44:40Z, state: open_

From the [Savina paper](http://soft.vub.ac.be/AGERE14/papers/ageresplash2014_submission_19.pdf):
 - [x] Sieve of Eratosthenes (@lhstrh)
     - [ ] Make sure Sieve uses new API, and support two hierarchical topologies #193 
 - [ ] Unbalanced Cobwebbed Tree (@hokeun)
 - [x] Online Facility Location (@hokeun) (broken)
     - [ ] Verify `facloc` fix is correct (@axmmisaka)  #226
 - [ ] Successive Over-Relaxation (@axmmisaka) #225 
 - [ ] Quicksort (@axmmisaka ) #204
 - [ ] Fork Join (actor creation) (@axmmisaka) #205

See the [Savina GitHub](https://github.com/shamsimam/savina) for reference implementations.

### Comment by hokeun, 2022-01-19T07:31:06Z

Started working on Online Facility Location in branch [savina-facloc](https://github.com/lf-lang/reactor-ts/tree/savina-facloc).

### Comment by hokeun, 2022-01-19T07:32:58Z

I realized that the UCT (Unbalanced Cobwebbed Tree) benchmark would require banks as it creates a tree structure with an arbitrary number of children (actors).

### Comment by lhstrh, 2022-01-19T08:36:56Z

Maybe we should just bite the bullet and create support for banks?

### Comment by hokeun, 2022-01-20T03:25:01Z

> Maybe we should just bite the bullet and create support for banks?

Sounds good to me. Let me finish the implementation of the Online Facility Location first and add support for banks when I start working on UCT.

# https://github.com/lf-lang/reactor-ts/issues/137

## Support for mutations

_lhstrh, 2023-02-25T01:48:33Z, state: open_

 - [x] Refactor graph package to use "happens before" rather than "depends on" relationship (i.e., invert the arrows) (also see https://github.com/lf-lang/reactor-ts/issues/166)
 - [ ] Create online graph vizualizer (also see https://github.com/lf-lang/reactor-ts/issues/77)
 - [ ] Implement `addChild` or `addDescendent` (https://github.com/lf-lang/reactor-ts/pull/193)
 - [ ] Implement `addSibling` or `addNeighbor` (ibidem)
 - [ ] Fix Sieve (ibidem)
 - [ ] Implement other benchmarks (https://github.com/lf-lang/reactor-ts/issues/76)
 - [ ] Figure out how to make the checks scale

# https://github.com/lf-lang/reactor-ts/issues/223

## Port dependency/precedence logic when adding a mutation

_axmmisaka, 2023-08-28T23:47:27Z, state: open_

This is a problem which troubled me for a while and I discovered it might potentially be a rather major issue.

When adding a mutation, it is necessary to declare ports. We declare a port as an argument, as things are set up currently, either as an `IOPort` or as a `WritablePort`. They are, then, handled differently in `recordDeps`: either as dependency or precedence to the mutation.

https://github.com/lf-lang/reactor-ts/blob/f5c195f3b2c276f7f53389b733c3cf4578ca4a89/src/core/reactor.ts#L659-L665

https://github.com/lf-lang/reactor-ts/blob/f5c195f3b2c276f7f53389b733c3cf4578ca4a89/src/core/reactor.ts#L689-L695

The issue is, they are able to be converted to one another inside of the mutation (by using `this.getReactor().writable(port)`, or `(port as unknown as WritablePort<number>).getPort()`), and potentially create a causality loop. Unfortunately to do connection inside of a mutation, it appears that `IOPort` version is required, and if we want to connect AND write to a port then conversion is necessary (either pass in an `WritablePort` and convert to `IOPort` when connecting, or pass in an `IOPort` and convert to `WritablePort`). 



### Comment by axmmisaka, 2023-08-29T01:14:51Z

Here's an example, a fix which makes Prof. Dr. @hokeun 's Online Facility Location benchmark working:

https://github.com/lf-lang/reactor-ts/commit/4a230b6bd93c5d38ed611fcc699d7bc4175e5424

(See diff for more info)

The corresponding runtime graph are as follow:

Not working
```mermaid
graph
0["facilityLocation.0c4e7357[R0]"]
1["facilityLocation.0c4e7357[M0]"]
2["facilityLocation.0c4e7357[M1]"]
3["facilityLocation.0c4e7357.InPort"]
4["facilityLocation.0c4e7357.OutPort"]
5["facilityLocation.0c4e7357.OutPort"]
6["facilityLocation.0c4e7357.OutPort"]
7["facilityLocation.0c4e7357.OutPort"]
8["facilityLocation.0c4e7357.OutPort"]
9["facilityLocation.0c4e7357.OutPort"]
10["facilityLocation[M0]"]
11["facilityLocation.0c4e7357.866cd7ec.OutPort"]
1 --> 0
10 --> 1
0 --> 2
3 --> 2
2 --> 4
2 --> 5
2 --> 6
2 --> 7
2 --> 8
2 --> 9
11 -- "Problem here" --x 9
```
Error: 
```
Exception occurred in reaction: facilityLocation.dbdc9a01[M1]: Error: Destination port is already occupied.
/home/nkagamihara/reactor-ts/src/core/reactor.ts:1125
      throw Error("Destination port is already occupied.");
            ^
Error: Destination port is already occupied.
    at Quadrant.canConnect (/home/nkagamihara/reactor-ts/src/core/reactor.ts:1125:13)
    at _mutationSandbox.connect (/home/nkagamihara/reactor-ts/src/core/reactor.ts:446:26)
    at partition (/home/nkagamihara/reactor-ts/src/benchmark/FacilityLocation.ts:447:41)
    at _mutationSandbox.<anonymous> (/home/nkagamihara/reactor-ts/src/benchmark/FacilityLocation.ts:495:33)
    at Mutation.doReact (/home/nkagamihara/reactor-ts/src/core/reaction.ts:155:18)
    at FacilityLocation._react (/home/nkagamihara/reactor-ts/src/core/reactor.ts:2352:11)
    at FacilityLocation._next (/home/nkagamihara/reactor-ts/src/core/reactor.ts:2485:27)
    at FacilityLocation.<anonymous> (/home/nkagamihara/reactor-ts/src/core/reactor.ts:2581:16)
    at processImmediate (node:internal/timers:478:21)
```

Working, but there's big error because we are only **writing** to it:
```mermaid
graph
0["facilityLocation.78c27ce7[R0]"]
1["facilityLocation.78c27ce7[M0]"]
2["facilityLocation.78c27ce7[M1]"]
3["facilityLocation.78c27ce7.InPort"]
4["facilityLocation.78c27ce7.OutPort"]
5["facilityLocation.78c27ce7.OutPort"]
6["facilityLocation.78c27ce7.OutPort"]
7["facilityLocation.78c27ce7.OutPort"]
8["facilityLocation.78c27ce7.OutPort"]
9["facilityLocation.78c27ce7.OutPort"]
10["facilityLocation[M0]"]
11["facilityLocation.78c27ce7.bdba16f9.OutPort"]
1 --> 0
10 --> 1
0 --> 2
3 --> 2
9 --> 2
2 --> 4
2 --> 5
2 --> 6
2 --> 7
2 --> 8
11 --> 9
```

This appears to be a bad example, as the issue is that the programme should not be written this way (that is, both could affect the `outport` which is not good). Nevertheless this opens the possibility of writing potentially malformed code.

### Comment by hokeun, 2023-08-29T14:52:47Z

Thanks for bringing this up!
Please note that the Facility Location example was written a very long time ago on top of the older version of reactor-ts, which might be different from what we have now.

Trying to understand the issue better, could you elaborate on what you meant by "the program should not be written this way" and what you meant by "both" that could affect the port?

### Comment by axmmisaka, 2023-09-01T01:39:28Z

> Thanks for bringing this up! Please note that the Facility Location example was written a very long time ago on top of the older version of reactor-ts, which might be different from what we have now.
> 
> Trying to understand the issue better, could you elaborate on what you meant by "the program should not be written this way" and what you meant by "both" that could affect the port?

Sorry for my delayed reply.

In the original code, in `Quadrant`'s second mutation, `toAccumulator` (an `OutPort`) was the destination of two components:
`toNextAccumulator` of `Accumulator`:
https://github.com/lf-lang/reactor-ts/blob/b81e1ce9214835d8e3197af1f2d4b4c7b9cac927/src/benchmark/FacilityLocation.ts#L625-L629

and the mutation (`[M1]` itself:
https://github.com/lf-lang/reactor-ts/blob/b81e1ce9214835d8e3197af1f2d4b4c7b9cac927/src/benchmark/FacilityLocation.ts#L757-L763

I suppose, effectively, the first connection (which doesn't make much sense in the first place as it was connecting an `OutPort` to an `OutPort`), is to make a logic that "once `toNextAccumulator` is set, we also set `toAccumulator`"

My current ugly fix is simply replicate this logic without making any additional connection by accessing a parent port from children: in `Accumulator`:

https://github.com/lf-lang/reactor-ts/blob/82d6e34885f476befcdb9d30ab7ebb546ff4e8a8/src/benchmark/FacilityLocation.ts#L300-L313

Then set both ports when one needs to be updated:
https://github.com/lf-lang/reactor-ts/blob/82d6e34885f476befcdb9d30ab7ebb546ff4e8a8/src/benchmark/FacilityLocation.ts#L359-L374

I suppose this is not a good way to do it...... So I'm all ears

### Comment by axmmisaka, 2023-09-01T01:43:44Z

Nevertheless, outside of `facloc`, the issue is that a port could (if people are using `reactor-ts` with typescript, not lf+code generator) be converted to a writable port inside of a mutation, if the reactor where the mutation resides in has access to that port, without changing the causality interface and could potentially lead to causality loop, and I currently can't think of any good way to check this (unless we check the causality interface every time we do `Reactor::writable`?)

# https://github.com/lf-lang/reactor-ts/pull/230

## Create mutation APIs

_axmmisaka, 2023-09-06T04:36:50Z, state: open, merged: null_

Successor of https://github.com/lf-lang/reactor-ts/pull/193 as it was too messy.

This PR:
1. Added necessary capabilities for reactors to create other reactors, resolve ownership issues, and make connections
2. Added mutation sandbox API that could access these capabilities.

TODO:
- [ ] Add more checks


# https://github.com/lf-lang/reactor-ts/issues/261

## WIP on Mutations Dec 2023

_lhstrh, 2023-12-12T20:55:22Z, state: open_

 - [x] revisit key chain logic
 - [ ] static vs. dynamic scope
 - [ ] set as method in sandbox, not the port itself
 - [ ] set port for reactions (check that port is among effects)
 - [ ] set port for mutations (add dependency if not present)
 - [ ] unit tests for Sieve-like mutations discussed on whiteboard
 - [ ] split reactor.ts into smaller files


### Comment by axmmisaka, 2024-07-02T05:15:58Z

This has been paused forever, but just writing a memo for me here:
In one meeting Prof. Lee and others found that it might be a better idea to eliminate the ability for mutations to write to ports, i.e. the only effect a mutation can have is to carry out the 4 API calls outlined in the tech report.
This will not impact the ability of mutation to achieve its tasks because one can split an old mutation into a reaction and a mutation, one of which does the connection, and the other does the writing or nop.
In the code generator the syntax should therefore replicate what we have for reactions
`mutation [<name>] (triggers) [<uses>] [-> <effects>] [{= ... body ...=}]`
And unlike in reactions `effects` must be ports.

# https://github.com/lf-lang/reactor-ts/issues/321

## Savina benchmarks using mutations fail with connections

_erlingrj, 2025-03-07T08:32:45Z, state: open_

Both `ActorCreator` and `Sieve` fails to compile because some changes in the connection API for mutations. HEre is a CI failure (https://github.com/lf-lang/benchmarks-lingua-franca/actions/runs/12932483801/job/36068849097?pr=67) but it does not include the compiler output. I can reproduce it locally and get:

```
src/ActorCreation.ts(238,38): error TS2769: No overload matches this call.
  Overload 1 of 2, '(src: ConnectablePort<unknown>, dst: ConnectablePort<unknown>): void', gave the following error.
    Argument of type 'IOPort<boolean>' is not assignable to parameter of type 'ConnectablePort<unknown>'.
      Type 'IOPort<boolean>' is missing the following properties from type 'ConnectablePort<unknown>': getPort, port
  Overload 2 of 2, '(src: CallerPort<unknown, unknown>, dst: CalleePort<unknown, unknown>): void', gave the following error.
    Argument of type 'IOPort<boolean>' is not assignable to parameter of type 'CallerPort<unknown, unknown>'.
      Type 'IOPort<boolean>' is missing the following properties from type 'CallerPort<unknown, unknown>': remotePort, set, invoke
```

For now I am moving the failing benchmarks into a `failing` directory and do not test them in CI. See: https://github.com/lf-lang/benchmarks-lingua-franca/pull/67

