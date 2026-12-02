# reactor-ts runtime: source excerpts (API style, event loop, priorities, mutations)

> Source: https://github.com/lf-lang/reactor-ts (commit 93af51134040210a2336e4d6f3ace004576dcd55; npm package @lf-lang/reactor-ts)
> Collected: 2026-12-02
> Published: Unknown (repository HEAD as of 2026-10-15)

Verbatim excerpts. Blank lines are removed; code and comments are otherwise unchanged. README states: "This runtime implementation can also be used standalone. Documentation and examples of such usage will be included in future releases of this module." License: BSD-2-Clause.

## src/benchmark/PingPong.ts (standalone use)

```ts
import {type TimeValue} from "../core/internal";
import {
  Log,
  Parameter,
  CalleePort,
  CallerPort,
  Timer,
  Reactor,
  App
} from "../core/internal";
Log.setLevel(Log.LogLevel.DEBUG);
export class Ping extends Reactor {
  count: Parameter<number>;
  client: CallerPort<number, number>;
  constructor(parent: Reactor, count = 100000) {
    super(parent);
    this.count = new Parameter(count); // Parameter
    this.client = new CallerPort(this);
    this.addReaction(
      [this.startup],
      [this.client, this.count],
      function (
        this,
        __client: CallerPort<number, number>,
        count: Parameter<number>
      ) {
        const startTime = this.util.getCurrentPhysicalTime();
        let pingsLeft = count.get();
        while (pingsLeft > 0) {
          // console.log("Ping!")
          const ret = __client.invoke(pingsLeft);
          if (ret !== 0) pingsLeft -= 1;
        }
        const elapsedTime = this.util
          .getCurrentPhysicalTime()
          .subtract(startTime);
        console.log(`Elapsed time: ${elapsedTime}`);
        // this.util.requestShutdown();
      }
    );
    this.addReaction(
      [this.startup],
      [this.client, this.count],
      function (
        this,
        __client: CallerPort<number, number>,
        count: Parameter<number>
      ) {
        // Dummy
      }
    );
  }
}
export class Pong extends Reactor {
  server: CalleePort<number, number>;
  dummy: Timer = new Timer(this, 0, 0);
  constructor(parent: Reactor) {
    super(parent);
    this.server = new CalleePort(this);
    this.addReaction([this.dummy], [this.dummy], function (this) {
      return undefined;
    });
    this.addReaction(
      [this.server],
      [this.server],
      function (this, __server: CalleePort<number, number>) {
        // console.log("Pong!")
        const msg = __server.get();
        // TODO (axmmisaka): the old behaviour is if msg is falsy; i.e. undefined or 0.
        if (msg !== undefined) __server.return(msg);
      }
    );
    this.addReaction(
      [this.dummy], // replace this with `server` and an error is thrown.
      [this.dummy],
      function (this) {
        return undefined;
      }
    );
  }
}
export class PingPong extends App {
  ping: Ping;
  pong: Pong;
  constructor(
    name: string,
    timeout: TimeValue | undefined = undefined,
    keepAlive = false,
    fast = false,
    success?: () => void,
    fail?: () => void
  ) {
    super(timeout, keepAlive, fast, success, fail);
    this.ping = new Ping(this, 1000000); // 1000000
    this.pong = new Pong(this);
    this._connectCall(this.ping.client, this.pong.server);
  }
}
// =============== END reactor class PingPong
// ************* Instance PingPong of class PingPong
const _app = new PingPong("PingPong", undefined, false, true);
// ************* Starting Runtime for PingPong of class PingPong
_app._start();
```

## src/benchmark/Sieve.ts (standalone use with a mutation)

```ts
import {
  Parameter,
  InPort,
  OutPort,
  State,
  Action,
  Reactor,
  App,
  TimeValue,
  Origin,
  Log
} from "../core/internal";
Log.setLevel(Log.LogLevel.INFO);
class Ramp extends Reactor {
  next: Action<number>;
  until: Parameter<number>;
  value = new OutPort<number>(this);
  constructor(parent: Reactor, until = 100000, period: TimeValue) {
    super(parent);
    this.until = new Parameter(until);
    this.next = new Action<number>(this, Origin.logical, period);
    this.addReaction(
      [this.startup, this.next],
      [this.schedulable(this.next), this.until, this.writable(this.value)],
      function (this, next, until, value) {
        const n = next.get();
        if (n === undefined) {
          next.schedule(0, 2);
        } else {
          if (n >= until.get()) {
            this.util.requestStop();
          } else {
            next.schedule(0, n + 1);
            value.set(n);
          }
        }
      }
    );
  }
}
class Filter extends Reactor {
  inp = new InPort<number>(this);
  out = new OutPort<number>(this);
  startPrime: Parameter<number>;
  localPrimes: State<number[]>;
  hasChild: State<boolean>;
  constructor(parent: Reactor, startPrime: number, numberOfPrimes: number) {
    super(parent);
    // console.log("Created filter with prime: " + prime)
    this.startPrime = new Parameter(startPrime);
    this.localPrimes = new State(new Array<number>());
    this.hasChild = new State(false);
    this.addMutation(
      [this.inp],
      [
        this.inp,
        this.writable(this.out),
        this.out.asConnectable(),
        this.startPrime,
        this.hasChild,
        this.localPrimes
      ],
      function (this, inp, outW, outC, prime, hasChild, localPrimes) {
        const p = inp.get();
        if (p !== undefined) {
          const seen = localPrimes.get();
          const size = seen.length;
          let div = false;
          for (const q of seen) {
            if (Number.isInteger(p / q)) {
              div = true;
              break;
            }
          }
          if (!div) {
            if (size < numberOfPrimes) {
              seen.push(p);
              console.log(`Found new prime number ${p}`);
            } else {
              // Potential prime found.
              if (!hasChild.get()) {
                const n = new Filter(this.getReactor(), p, numberOfPrimes);
                // this.start(n)
                // console.log("CREATING...")
                // let x = this.create(Filter, [this.getReactor(), p])
                // console.log("CREATED: " + x._getFullyQualifiedName())
                // FIXME: weird hack. Maybe just accept writable ports as well?
                this.connect(outC, n.inp.asConnectable());
                // FIXME: this updates the dependency graph, but it doesn't redo the topological sort
                // For a pipeline like this one, it is not necessary, but in general it is.
                // Can we avoid redoing the entire sort?
                hasChild.set(true);
              } else {
                outW.set(p);
              }
            }
          }
        }
      }
    );
  }
}
class Sieve extends App {
  source: Ramp;
  filter: Filter;
  constructor(
    name: string,
    timeout: TimeValue | undefined = undefined,
    keepAlive = false,
    fast = false,
    success?: () => void,
    fail?: () => void
  ) {
    super(timeout, keepAlive, fast, success, fail);
    this.source = new Ramp(this, 100000, TimeValue.nsec(1));
    this.filter = new Filter(this, 2, 1000);
    this._connect(this.source.value, this.filter.inp);
  }
}
const sieve = new Sieve("Sieve");
sieve._start();
```

## src/core/types.ts

```ts
import type {Tag, TimeValue} from "./internal";
/**
 * A variable can be read, written to, or scheduled. Variables may be passed to
 * reactions in an argument list.
 * @see Read
 * @see Write
 * @see Sched
 */
export type Variable =
  | Read<unknown>
  | MultiRead<unknown>
  | Array<Read<unknown> | MultiRead<unknown>>;
/**
 * Interface for writable ports.
 */
export interface Write<T> {
  set: (value: T) => void;
}
/**
 * Type for simple variables that are both readable and writable.
 */
export type ReadWrite<T> = Read<T> & Write<T>;
export type MultiReadWrite<T> = MultiRead<T> & MultiWrite<T>;
/**
 * Interface for readable variables.
 */
export interface Read<T> {
  get: () => T | Absent;
}
export interface MultiRead<T> {
  /**
   * Return the number of channels.
   */
  width: () => number;
  /**
   * Given an index that identifies a particular channel, return the current
   * value of the identified channel.
   * @param index the index that identifies the channel to return the value of
   * @returns the value that corresponds to the identified channel
   */
  get: (index: number) => T | Absent;
}
export interface MultiWrite<T> {
  /**
   * Return the number of channels.
   */
  width: () => number;
  set: (index: number, value: T) => void;
  values: () => Array<T | Absent>;
}
// --------------------------------------------------------------------------//
// Types                                                                    //
// --------------------------------------------------------------------------//
/**
 * Type that denotes the absence of a value.
 * @see Variable
 */
export type Absent = undefined;
/**
 * Conditional type for argument lists of reactions. If the type variable
 * `T` is inferred to be a subtype of `Variable[]` it will yield `T`; it
 * will yield `never` if `T` is not a subtype of `Variable[]`.
 * @see Reaction
 */
export type ArgList<T> = T extends Variable[] ? T : never;
/**
 * Type that describes a tuple of parameters passed into the constructor
 * of a reactor class.
 */
export type ParmList<T> = T extends unknown[] ? T : never;
export interface Sortable<P> {
  setPriority: (priority: P) => void;
  // getSTPUntil(): TimeInstant
  // setSTPUntil(): TimeInstant
}
/**
 * Interface for schedulable actions.
 */
export interface Sched<T> extends Read<T> {
  schedule: (extraDelay: TimeValue | 0, value: T, intendedTag?: Tag) => void;
  // FIXME: it makes sense to be able to check the presence of a (re)schedulable action.
}
/** Interface for passing in configuration options to a federate */
export interface FederateConfig {
  dependsOn: number[];
  executionTimeout?: TimeValue;
  fast: boolean;
  federateID: number;
  federationID: string;
  keepAlive?: boolean;
  minOutputDelay?: TimeValue;
  networkMessageActions: string[];
  rtiHost: string;
  rtiPort: number;
  sendsTo: number[];
  upstreamConnectionDelays: TimeValue[][];
}
```

## src/core/reactor.ts writable/schedulable/_recordDeps (lines 575-640)

```ts
  // }
  //
  public allWritable<T>(port: MultiPort<T>): WritableMultiPort<T> {
    return port.asWritable(this._getKey(port));
  }
  public writable<T>(port: IOPort<T>): WritablePort<T> {
    return port.asWritable(this._getKey(port));
  }
  /**
   * Return the index of the reaction given as an argument.
   * @param reaction The reaction to return the index of.
   */
  public _getReactionIndex(reaction: Reaction<Variable[]>): number {
    let index: number | undefined;
    if (reaction instanceof Mutation) {
      index = this._mutations.indexOf(reaction as Mutation<Variable[]>);
    } else {
      index = this._reactions.indexOf(reaction);
    }
    if (index !== undefined) return index;
    throw new Error("Reaction is not listed.");
  }
  protected schedulable<T>(action: Action<T>): Sched<T> {
    return action.asSchedulable(this._getKey(action));
  }
  private _recordDeps<T extends Variable[]>(reaction: Reaction<T>): void {
    // Add a dependency on the previous reaction or mutation, if it exists.
    const prev = this._getLastReactionOrMutation();
    if (prev != null) {
      this._dependencyGraph.addEdge(
        prev,
        reaction as unknown as Reaction<Variable[]>
      );
    }
    // FIXME: Add a dependency on the last mutation that the owner of this reactor
    // has. How do we know that it is the last? We have a "lastCaller" problem here.
    // Probably better to solve this at the level of the dependency graph with a function
    // that allows for a link to be updated.
    // Set up the triggers.
    for (const t of reaction.trigs) {
      // Link the trigger to the reaction.
      if (t instanceof Trigger) {
        t.getManager(this._getKey(t)).addReaction(
          reaction as unknown as Reaction<Variable[]>
        );
      } else if (t instanceof Array) {
        t.forEach((trigger) => {
          if (trigger instanceof Trigger) {
            trigger
              .getManager(this._getKey(trigger))
              .addReaction(reaction as unknown as Reaction<Variable[]>);
          } else {
            throw new Error("Non-Trigger included in Triggers list.");
          }
        });
```

## src/core/reactor.ts addReaction/addMutation (lines 790-895)

```ts
      }
    }
  }
  /**
   * Add a reaction to this reactor. Each newly added reaction will acquire a
   * dependency either on the previously added reaction, or on the last added
   * mutation (in case no reactions had been added prior to this one). A
   * reaction is specified by a list of triggers, a list of arguments, a react
   * function, an optional deadline, and an optional late function (which
   * represents the reaction body of the deadline). All triggers a reaction
   * needs access must be included in the arguments.
   *
   * @param trigs
   * @param args
   * @param react
   * @param deadline
   * @param late
   */
  protected addReaction<T extends Variable[]>(
    trigs: Variable[],
    args: [...ArgList<T>],
    react: (this: ReactionSandbox, ...args: ArgList<T>) => void,
    deadline?: TimeValue,
    late: (this: ReactionSandbox, ...args: ArgList<T>) => void = () => {
      Log.globalLogger.warn("Deadline violation occurred!");
    }
  ): void {
    const calleePorts = trigs.filter((trig) => trig instanceof CalleePort);
    if (calleePorts.length > 0) {
      // This is a procedure.
      const port = calleePorts[0] as CalleePort<unknown, unknown>;
      const procedure = new Procedure(
        this,
        this._reactionScope,
        trigs,
        args,
        react,
        deadline,
        late
      );
      if (trigs.length > 1) {
        // A procedure can only have a single trigger.
        throw new Error(`Procedure "${procedure}" has multiple triggers.`);
      }
      procedure.active = true;
      this._recordDeps(procedure);
      // Let the last caller point to the reaction that precedes this one.
      // This lets the first caller depend on it.
      port
        .getManager(this._getKey(port))
        .setLastCaller(this._getLastReactionOrMutation());
      this._reactions.push(procedure as unknown as Procedure<Variable[]>);
      // FIXME: set priority manually if this happens at runtime.
    } else {
      // This is an ordinary reaction.
      const reaction = new Reaction(
        this,
        this._reactionScope,
        trigs,
        args,
        react,
        deadline,
        late
      );
      // Stage it directly if it to be triggered immediately.
      if (reaction.isTriggeredImmediately()) {
        this._runtime.stage(reaction as unknown as Reaction<Variable[]>);
        // FIXME: if we're already running, then we need to set the priority as well.
      }
      reaction.active = true;
      this._recordDeps(reaction);
      this._reactions.push(reaction as unknown as Reaction<Variable[]>);
      // FIXME: set priority manually if this happens at runtime.
    }
  }
  protected addMutation<T extends Variable[]>(
    trigs: Variable[],
    args: [...ArgList<T>],
    react: (this: MutationSandbox, ...args: ArgList<T>) => void,
    deadline?: TimeValue,
    late: (this: MutationSandbox, ...args: ArgList<T>) => void = () => {
      Log.globalLogger.warn("Deadline violation occurred!");
    }
  ): void {
    const mutation = new Mutation(
      this,
      this._mutationScope,
      trigs,
      args,
      react,
      deadline,
      late
    );
    // Stage it directly if it to be triggered immediately.
    if (mutation.isTriggeredImmediately()) {
      this._runtime.stage(mutation as unknown as Mutation<Variable[]>);
    }
    mutation.active = true;
    this._recordDeps(mutation);
    this._mutations.push(mutation as unknown as Mutation<Variable[]>);
  }
  private _addHierarchicalDependencies(): void {
```

## src/core/reactor.ts queues and sandbox interfaces (lines 1740-1840)

```ts
  toString(): string {
    return "CalleePort";
  }
}
class EventQueue extends PrioritySet<Tag> {
  public push(event: TaggedEvent<unknown>): void {
    super.push(event);
  }
  public pop(): TaggedEvent<unknown> | undefined {
    return super.pop() as TaggedEvent<unknown>;
  }
  public peek(): TaggedEvent<unknown> | undefined {
    return super.peek() as TaggedEvent<unknown>;
  }
}
class ReactionQueue extends PrioritySet<Priority> {
  public push(reaction: Reaction<Variable[]>): void {
    super.push(reaction);
  }
  public pop(): Reaction<Variable[]> {
    return super.pop() as Reaction<Variable[]>;
  }
  public peek(): Reaction<Variable[]> {
    return super.peek() as Reaction<Variable[]>;
  }
}
export interface Runtime {
  util: UtilityFunctions;
  stage: (reaction: Reaction<Variable[]>) => void;
  initialize: (timer: Timer) => void;
  schedule: (e: TaggedEvent<unknown>) => void;
  delete: (r: Reactor) => void;
  isRunning: () => boolean;
}
interface UtilityFunctions {
  requestStop: () => void;
  reportError: (message?: string) => void;
  requestErrorStop: (message?: string) => void;
  isLastTAGProvisional: () => boolean;
  getCurrentTag: () => Tag;
  getCurrentLogicalTime: () => TimeValue;
  getCurrentPhysicalTime: () => TimeValue;
  getStartTag: () => Tag;
  getStartTime: () => TimeValue;
  getElapsedLogicalTime: () => TimeValue;
  getElapsedPhysicalTime: () => TimeValue;
  sendRTIMessage: <T>(
    data: T,
    destFederateID: number,
    destPortID: number
  ) => void;
  sendRTITimedMessage: <T>(
    data: T,
    destFederateID: number,
    destPortID: number,
    time: TimeValue | undefined
  ) => void;
  sendRTIPortAbsent: (
    destFederateID: number,
    destPortID: number,
    additionalDelay: TimeValue | undefined
  ) => void;
}
export interface MutationSandbox extends ReactionSandbox {
  connect: {
    <R, S extends R>(src: ConnectablePort<S>, dst: ConnectablePort<R>): void;
    <A extends T, R, T, S extends R>(
      src: CallerPort<A, R>,
      dst: CalleePort<T, S>
    ): void;
  };
  disconnect: <R, S extends R>(src: IOPort<S>, dst?: IOPort<R>) => void;
  delete: (reactor: Reactor) => void;
  getReactor: () => Reactor; // Container
  // FIXME:
  // forkJoin(constructor: new () => Reactor, ): void;
}
export interface ReactionSandbox {
  /**
   * Collection of utility functions accessible from within a `react` function.
   */
  util: UtilityFunctions;
  getBankIndex: () => number;
}
export class App extends Reactor {
  readonly _alarm = new Alarm();
```

## src/core/reactor.ts App._react/_popEvents/_next/_setAlarmOrYield (lines 2290-2560)

```ts
   * @param event The tag of the next event to be handled.
   */
  protected _advanceTime(nextTag: Tag): void {
    this._currentTag = nextTag;
  }
  protected _iterationComplete(): void {
    return undefined;
  }
  /**
   * Add a dummy event to the event queue.
   * Currently, the sole usage of this is to ensure LET to be sent to the RTI
   * when there is any physical action triggering output port(s) in federated execution.
   *
   * @param tag The tag at which this dummy event occurs.
   */
  protected _addDummyEvent(tag: Tag): void {
    this._eventQ.push(new TaggedEvent(this.__dummy, tag, 0));
  }
  /**
   * Iterate over all reactions in the reaction queue and execute them.
   * @returns Whether every reactions at this tag are executed. This can
   * be false in the federated exection.
   */
  protected _react(): boolean {
    let r: Reaction<Variable[]>;
    while (this._reactionQ.size() > 0) {
      try {
        r = this._reactionQ.pop();
        r.doReact();
      } catch (e) {
        Log.error(this, () => `Exception occurred in reaction: ${r}: ${e}`);
        // Allow errors in reactions to kill execution.
        throw e;
      }
    }
    Log.globalLogger.debug("Finished handling all events at current time.");
    return true;
  }
  /**
   * Do the steps needed for the new logical tag.
   * This function is overriden by federation.ts.
   */
  protected _startTimeStep(): void {
    return undefined;
  }
  /**
   * Pop all events from event_q with timestamp equal to current tag,
   * extract all the reactions triggered by these events, and stick them
   * into the reaction queue.
   */
  private _popEvents(): void {
    // Execute all reactions that are triggered at the current tag
    // in topological order. After that, if the next event on the event queue
    // has the same time (but a greater microstep), repeat. This prevents
    // JS event loop from gaining control and imposing overhead. Asynchronous
    // activity therefore might get blocked, but since the results of such
    // activities are typically reported via physical actions, the tags of
    // the resulting events would be in the future, anyway.
    let nextEvent = this._eventQ.peek();
    do {
      // Keep popping the event queue until the next event has a different tag.
      while (nextEvent?.tag.isSimultaneousWith(this._currentTag) ?? false) {
        const trigger = nextEvent?.trigger;
        this._eventQ.pop();
        Log.debug(this, () => `Popped off the event queue: ${trigger}`);
        // Handle timers.
        if (trigger instanceof Timer) {
          if (!trigger.period.isZero()) {
            Log.debug(this, () => `Rescheduling timer ${trigger}`);
            this.__runtime.schedule(
              new TaggedEvent(
                trigger,
                this._currentTag.getLaterTag(trigger.period),
                null
              )
            );
          }
        }
        // Load reactions onto the reaction queue.
        if (nextEvent != null) {
          trigger?.update(nextEvent);
        }
        // Look at the next event on the queue.
        nextEvent = this._eventQ.peek();
      }
      // // End of this execution step. Perform cleanup.
      // while (this._reactorsToRemove.length > 0) {
      //   // const r = this._reactorsToRemove.pop();
      //   // FIXME: doing this for the entire model at the end of execution
      //   // could be a pretty significant performance hit, so we probably
      //   // don't want to do this
      //   // r?._unplug() FIXME: visibility
      // }
      // Peek at the event queue to see whether we can process the next event
      // or should give control back to the JS event loop.
      nextEvent = this._eventQ.peek();
    } while (
      nextEvent != null &&
      this._currentTag.isSimultaneousWith(nextEvent.tag)
    );
  }
  /**
   * Handle the next events on the event queue.
   * ----
   * Wait until physical time matches or exceeds the time of the least tag on
   * the event queue. After this wait, load the reactions triggered by all
   * events with the least tag onto the reaction queue and start executing
   * reactions in topological order. Each reaction may produce outputs, which,
   * in turn, may load additional reactions onto the reaction queue. Once done
   * executing reactions for the current tag, see if the next tag has the same
   * time (but a different microstep) and repeat the steps above until the
   * next tag has both a different time and microstep. In this case, set an
   * alarm to be woken up at the next time. Note that our timer implementation
   * uses `process.nextTick()` to unravel the stack but prevent I/O from
   * taking place if computation is lagging behind physical time. Only once
   * computation has caught up, full control is given back to the JS event
   * loop. This prevents the system from being overwhelmed with external
   * stimuli.
   */
  private _next(): void {
    let nextEvent = this._eventQ.peek();
    if (nextEvent != null || !this._isDone) {
      if (nextEvent != null && this._isDone) {
        // We're trying to advance a tag to the next event.
        // Check whether the next event can be handled, or not quite yet.
        // A holdup can occur in a federated execution.
        if (!this._canProceed(nextEvent)) {
          // If this happens, then a TAG from the RTI will trigger the
          // next invocation of _next.
          return;
        }
        // If it is too early to handle the next event, set a timer for it
        // (unless the "fast" option is enabled), and give back control to
        // the JS event loop.
        if (
          getCurrentPhysicalTime().isEarlierThan(nextEvent.tag.time) &&
          !this._fast
        ) {
          this._setAlarmOrYield(nextEvent.tag);
          return;
        }
        // Advance logical time.
        this._advanceTime(nextEvent.tag);
        // Start time step.
        this._startTimeStep();
      }
      // Start processing events.
      this._popEvents();
      // React to all the events loaded onto the reaction queue.
      this._isDone = this._react();
      if (!this._isDone) {
        return;
      }
      nextEvent = this._eventQ.peek();
      // Done handling events.
      // _iterationComplete() sends a LTC (Logical Tag Complete) message when federated.
      // Make sure that a federate sends LTC only after actually handling an event.
      this._iterationComplete();
    }
    // Once we've reached here, either we're done processing events and the
    // next event is at a future time, or there are no more events in the
    // queue.
    if (
      this._endOfExecution != null &&
      this._currentTag.isSimultaneousWith(this._endOfExecution)
    ) {
      // An end of execution has been specified; a shutdown event must
      // have been scheduled, and all shutdown events must have been
      // consumed because the next tag is
      this._finish();
    } else {
      if (nextEvent != null) {
        Log.globalLogger.debug("Event queue not empty.");
        this._setAlarmOrYield(nextEvent.tag);
      } else {
        // The queue is empty, and no end of execution has been specified.
        if (this._keepAlive) {
          // Keep alive: snooze and wake up later.
          Log.globalLogger.debug("Going to sleep.");
          this.snooze
            .asSchedulable(this._getKey(this.snooze))
            .schedule(this._advanceMessageInterval, this._currentTag);
        } else {
          // Don't keep alive: initiate shutdown.
          Log.globalLogger.debug("Initiating shutdown.");
          this._shutdown();
        }
      }
    }
  }
  /**
   * Disable the alarm and clear possible immediate next.
   */
  protected _cancelNext(): void {
    this._alarm.unset();
    if (this._immediateRef != null) {
      clearImmediate(this._immediateRef);
      this._immediateRef = undefined;
    }
    this._eventQ.empty();
  }
  /**
   *
   * @param tag
   */
  protected _setAlarmOrYield(tag: Tag): void {
    Log.debug(this, () => {
      return `In setAlarmOrYield for tag: ${tag}`;
    });
    if (this._endOfExecution?.isSmallerThan(tag) ?? false) {
      // Ignore this request if the tag is later than the end of execution.
      return;
    }
    const physicalTime = getCurrentPhysicalTime();
    const timeout = physicalTime.difference(tag.time);
    if (physicalTime.isEarlierThan(tag.time) && !this._fast) {
      // Set an alarm to be woken up when the event's tag matches physical
      // time.
      this._alarm.set(
        function (this: App) {
          this._next();
        }.bind(this),
        timeout
      );
    } else {
      // Either we're in "fast" mode, or we're lagging behind.
      this._requestImmediateInvocationOfNext();
    }
  }
  /**
   * Request an immediate invocation of `this._next()`.
   */
  protected _requestImmediateInvocationOfNext(): void {
    // Only schedule an immediate if none is already pending.
    if (this._immediateRef == null) {
      this._immediateRef = setImmediate(
        function (this: App) {
          this._immediateRef = undefined;
          this._next();
        }.bind(this)
      );
    }
  }
  /**
   * Schedule a shutdown event at the current time if no such action has been taken yet.
   * Clear the alarm, and set the end of execution to be the current tag.
   */
  protected _shutdown(): void {
```

## src/core/reactor.ts _analyzeDependencies/_startExecuting (lines 2640-2761)

```ts
   * reactions. If there exist circular dependencies, throw an exception.
   * This method should only be invoked prior to the start of execution,
   * never during execution.
   */
  protected _analyzeDependencies(): void {
    Log.info(this, () => Log.hr);
    const initStart = getCurrentPhysicalTime();
    Log.globalLogger.info(">>> Initializing");
    Log.globalLogger.debug("Initiating startup sequence.");
    // Obtain the precedence graph, ensure it has no cycles,
    // and assign a priority to each reaction in the graph.
    const apg = this._getPrecedenceGraph();
    console.log(apg.toString());
    Log.debug(this, () => "Before collapse: " + apg.toString());
    // 1. Collapse dependencies and weed out the ports.
    const collapsed = new ReactionGraph(apg);
    // 2. Update priorities.
    Log.debug(this, () => "After collapse: " + collapsed.toString());
    if (collapsed.updatePriorities(true)) {
      Log.globalLogger.debug("No cycles.");
    } else {
      throw new Error("Cycle in reaction graph.");
    }
    Log.info(
      this,
      () =>
        `>>> Spent ${String(
          getCurrentPhysicalTime().subtract(initStart)
        )} checking the precedence graph.`
    );
  }
  /**
   * Set the logical start time of the execution according to the given time
   * value. If an execution timeout is defined, also determine the end of
   * execution is as the start time plus the execution timeout. This method
   * also marks the app as "active" and initializes any timers that may have
   * been created during the course of this app's instantiation.
   * @param startTime The beginning of this app's execution. The end of
   * execution is determined relative to this TimeValue is a timeout has
   * been set.
   */
  protected _determineStartAndEndOfExecution(startTime: TimeValue): void {
    // Let the start of the execution be the current physical time.
    this._startOfExecution = startTime;
    this._currentTag = new Tag(this._startOfExecution, 0);
    // Mark the app as active, now that the start time is known.
    this._active = true;
    // Schedule all timers created during the instantiation of this app.
    this._timersToSchedule.forEach((timer) => {
      this.__runtime.initialize(timer);
    });
    if (this._executionTimeout != null) {
      this._endOfExecution = new Tag(
        this._startOfExecution.add(this._executionTimeout),
        0
      );
      Log.debug(this, () => `Execution timeout: ${this._executionTimeout}`);
      // If there is a known end of execution, schedule a shutdown reaction to that effect.
      this.__runtime.schedule(
        new TaggedEvent(this.shutdown, this._endOfExecution, null)
      );
    }
  }
  /**
   * Load all reactions that were staged for immediate execution during this
   * app's instantiation onto the reaction queue.
   */
  protected _loadStartupReactions(): void {
    this._reactionsAtStartup.forEach((r) => {
      this._reactionQ.push(r);
    });
  }
  /**
   * Start executing reactions.
   */
  protected _startExecuting(): void {
    Log.info(this, () => Log.hr);
    Log.info(this, () => Log.hr);
    Log.info(this, () => `>>> Start of execution: ${this._currentTag}`);
    Log.info(this, () => Log.hr);
    // Handle the reactions that were loaded onto the reaction queue.
    this._isDone = this._react();
    // Continue execution by processing the next event.
    this._next();
  }
  /**
   * Start the app.
   */
  public _start(): void {
    // First analyze the dependency graph to determine whether it is valid.
    this._analyzeDependencies();
    // Then load any reactions that were staged during the instantiation of
    // any of the reactors.
    this._loadStartupReactions();
    // Use the current physical time to set the app's start of execution.
    this._determineStartAndEndOfExecution(getCurrentPhysicalTime());
    // Start the main event loop.
    this._startExecuting();
  }
}
```

## src/core/graph.ts updatePriorities (lines 400-474)

```ts
          if (!visited.has(newStartNode)) {
            startNodes.add(newStartNode);
          }
        }
      }
    }
  }
  /**
   * Assign priorities to the nodes of the graph such that any two nodes of
   * which one has precedence over the other, the priority of the one node is
   * lower than the other.
   *
   * @param destructive Destroy the graph structure if true, leave it in tact by
   * working on a copy if false (the default).
   * @param spacing The minimum spacing between the priorities of two nodes that
   * are in a precedence relationship. The default is 100.
   * @returns True if priorities were assigned successfully, false if the graph
   * has one or more cycles.
   */
  updatePriorities(destructive = false, spacing = 100): boolean {
    // This implements Kahn's algorithm
    const start = new Array<T>();
    let graph: Map<T, Set<T>>;
    let count = 0;
    if (!destructive) {
      graph = new Map();
      /* Duplicate the map */
      for (const [v, e] of this.adjacencyMap) {
        graph.set(v, new Set(e));
      }
    } else {
      graph = this.adjacencyMap;
    }
    /* Populate start set */
    for (const [v, e] of this.adjacencyMap) {
      if (e == null || e.size === 0) {
        start.push(v); // start nodes have no dependencies
        graph.delete(v);
      }
    }
    /* Sort reactions */
    for (let n: T | undefined; (n = start.shift()) != null; count += spacing) {
      n.setPriority(count);
      // for each node v with an edge e from n to v do
      for (const [v, e] of graph) {
        if (e.has(n)) {
          // v depends on n
          e.delete(n);
        }
        if (e.size === 0) {
          start.push(v);
          graph.delete(v);
        }
      }
    }
    if (graph.size !== 0) {
      return false; // cycle detected
    } else {
      return true;
    }
  }
}
/**
 * A sortable precedence graph for reactions.
 */
export class ReactionGraph extends SortablePrecedenceGraph<
  Reaction<Variable[]>
> {
  constructor(pg?: PrecedenceGraph<unknown>) {
    super(Reaction<Variable[]>, pg);
  }
}
```

## src/core/queue.ts

```ts
/**
 * @file A collection of classes for handling queues.
 * @author Marten Lohstroh <marten@berkeley.edu>
 */
/**
 * Interface for prioritized elements than be hooked into a linked list.
 */
export interface PrioritySetElement<P> {
  /**
   * Pointer to the next node in the priority set.
   */
  next: PrioritySetElement<P> | undefined;
  /**
   * Return the priority of this node.
   */
  getPriority: () => P;
  /**
   * Return true if this node has priority over the given node, false otherwise.
   * @param node A node to compare the priority of this node to.
   */
  hasPriorityOver: (node: PrioritySetElement<P>) => boolean;
  /**
   * If the given node is considered a duplicate of this node, then
   * update this node if needed, and return true. Return false otherwise.
   * @param node A node that may or may not be a duplicate of this node.
   */
  updateIfDuplicateOf: (node: PrioritySetElement<P> | undefined) => boolean;
}
/**
 * A deduplicating priority queue that overwrites duplicate entries,
 * based on a singly-linked list.
 */
export class PrioritySet<P> {
  /**
   * The number of elements in the queue.
   */
  private count = 0;
  /**
   * The first-in-line element in the queue.
   */
  private head: PrioritySetElement<P> | undefined;
  /**
   * Empty the queue.
   */
  empty(): void {
    this.head = undefined;
    this.count = 0;
  }
  /**
   * Return the first-in-line element of the queue, but do not remove it.
   */
  peek(): PrioritySetElement<P> | undefined {
    if (this.head != null) {
      return this.head;
    }
  }
  /**
   * Return the first-in-line element of the queue and remove it.
   */
  pop(): PrioritySetElement<P> | undefined {
    if (this.head != null) {
      const node = this.head;
      this.head = this.head.next;
      node.next = undefined; // unhook from linked list
      this.count--;
      return node;
    }
  }
  /**
   * Insert a new element into the queue based on its priority.
   * If a duplicate entry already exists, abort the insertion.
   * @param element The element to push onto the queue.
   */
  push(element: PrioritySetElement<P>): void {
    // update linked list
    if (this.head === undefined) {
      // create head
      element.next = undefined;
      this.head = element;
      this.count++;
    } else if (element.updateIfDuplicateOf(this.head)) {
      // updateIfDuplicateOf returned true, i.e.,
      // it has updated the value of this.head to
      // equal that of element.
    } else {
      // prepend
      if (element.hasPriorityOver(this.head)) {
        element.next = this.head;
        this.head = element;
        this.count++;
        return;
      }
      // seek
      let curr: PrioritySetElement<P> | undefined = this.head;
      while (curr != null) {
        const next: PrioritySetElement<P> | undefined = curr.next;
        if (next != null) {
          if (element.updateIfDuplicateOf(next)) {
            // updateIfDuplicateOf returned true, i.e.,
            // it has updated the value of this.head to
            // equal that of element.
            return;
          } else if (element.hasPriorityOver(next)) {
            break;
          } else {
            curr = next;
          }
        } else {
          break;
        }
      }
      if (curr != null) {
        // insert
        element.next = curr.next; // undefined if last
        curr.next = element;
        this.count++;
      }
    }
  }
  /**
   * Return the number of elements in the queue.
   */
  size(): number {
    return this.count;
  }
}
```

## src/core/reaction.ts

```ts
import type {
  Sortable,
  PrioritySetElement,
  ReactionSandbox,
  MutationSandbox,
  Reactor,
  TimeValue,
  ArgList,
  Variable
} from "./internal";
import {Log, Timer, Tag, Startup} from "./internal";
/**
 * A number that indicates a reaction's position with respect to other
 * reactions in an acyclic precedence graph.
 * @see ReactionQueue
 */
export type Priority = number;
/**
 * Generic base class for reactions. The type parameter `T` denotes the type of
 * the argument list of the `react` function that that is applied to when this
 * reaction gets triggered.
 *
 * @author Marten Lohstroh <marten@berkeley.edu>
 */
export class Reaction<T extends Variable[]>
  implements Sortable<Priority>, PrioritySetElement<Priority>
{
  /**
   * Priority derived from this reaction's location in the dependency graph
   * that spans the entire hierarchy of components inside the top-level reactor
   * that this reaction is also embedded in.
   */
  private priority: Priority = 0; // Number.MAX_SAFE_INTEGER;
  /**
   * Pointer to the next reaction, used by the runtime when this reaction is staged
   * for execution at the current logical time.
   */
  public next: PrioritySetElement<Priority> | undefined;
  /**
   * Construct a new reaction by passing in a reference to the reactor that
   * will own it, an object to execute the its `react` and `late` functions
   * on, a list of triggers, the arguments to pass into `react` and `late`,
   * an implementation of this reaction's `react` function, an optional
   * deadline to be observed, and an optional custom implementation of the
   * `late` function that is invoked when logical time lags behind physical time
   * with a margin that exceeds the time interval denoted by the deadline.
   * @param reactor The owner of this reaction.
   * @param sandbox The `this` object for `react` and `late`.
   * @param trigs The ports, actions, or timers, which, when they receive
   * values, will trigger this reaction.
   * @param args The arguments to be passed to `react` and `late`.
   * @param react Function that gets execute when triggered and "on time."
   * @param deadline The maximum amount by which logical time may lag behind
   * physical time when `react` has been triggered and is ready to execute.
   * @param late Function that gets execute when triggered and "late."
   */
  constructor(
    private readonly reactor: Reactor,
    private readonly sandbox: ReactionSandbox,
    readonly trigs: Variable[],
    readonly args: [...ArgList<T>],
    private readonly react: (...args: ArgList<T>) => void,
    private deadline?: TimeValue,
    private readonly late: (...args: ArgList<T>) => void = () => {
      Log.globalLogger.warn("Deadline violation occurred!");
    }
  ) {}
  /**
   * Indicates whether or not this reaction is active. A reaction become
   * active when its container starts up, inactive when its container
   * shuts down.
   */
  public active = false;
  /**
   * Return true if this reaction is triggered immediately (by startup or a
   * timer with zero offset).
   */
  isTriggeredImmediately(): boolean {
    return (
      this.trigs.filter(
        (trig) =>
          trig instanceof Startup ||
          (trig instanceof Timer && trig.offset.isZero())
      ).length > 0
    );
  }
  /**
   * Return the priority of this reaction. It determines the execution order among
   * reactions staged for execution at the same logical time.
   */
  getPriority(): Priority {
    return this.priority;
  }
  /**
   * Return whether or not this reaction has priority over another.
   * @param another Reaction to compare this reaction's priority against.
   */
  hasPriorityOver(another: PrioritySetElement<Priority> | undefined): boolean {
    if (another != null && this.getPriority() < another.getPriority()) {
      return true;
    } else {
      return false;
    }
  }
  /**
   * Return whether another, newly staged reaction is equal to this one.
   * Because reactions are just object references, no updating is necessary.
   * Returning true just signals that the scheduler shouldn't stage it twice.
   * @param node
   */
  updateIfDuplicateOf(node: PrioritySetElement<Priority> | undefined): boolean {
    return Object.is(this, node);
  }
  /**
   * Invoke the react function in the appropriate sandbox and with the argument
   * list that was specified upon the construction of this reaction object.
   */
  public doReact(): void {
    Log.debug(
      this,
      () =>
        ">>> Reacting >>> " + this.constructor.name + " >>> " + this.toString()
    );
    Log.debug(this, () => `Reaction deadline: ${this.deadline}`);
    // If this reaction was loaded onto the reaction queue but the trigger(s)
    // absorbed by a mutation that routed the value(s) elsewhere, then return
    // without invoking the reaction.
    if (!this.active) {
      return;
    }
    // Test if this reaction has a deadline which has been violated.
    // This is the case if the reaction has a defined timeout and
    // logical time + timeout < physical time
    if (
      this.deadline != null &&
      this.sandbox.util
        .getCurrentTag()
        .getLaterTag(this.deadline)
        .isSmallerThan(new Tag(this.sandbox.util.getCurrentPhysicalTime(), 0))
    ) {
      this.late.apply(this.sandbox, this.args); // late
    } else {
      this.react.apply(this.sandbox, this.args); // on time
    }
  }
  /**
   * Set a deadline for this reaction. The given time value denotes the maximum
   * allowable amount by which logical time may lag behind physical time at the
   * point that this reaction is ready to execute. If this maximum lag is
   * exceeded, the `late` function is executed instead of the `react` function.
   * @param deadline The deadline to set to this reaction.
   */
  public setDeadline(deadline: TimeValue): this {
    this.deadline = deadline;
    return this;
  }
  /**
   * Set for reaction priority, to be used only by the runtime environment.
   * The priority of each reaction is determined on the basis of its
   * dependencies on other reactions.
   * @param priority The priority for this reaction.
   */
  public setPriority(priority: number): void {
    this.priority = priority;
  }
  /**
   * Return string representation of the reaction.
   */
  public toString(): string {
    return `${this.reactor._getFullyQualifiedName()}[R${this.reactor._getReactionIndex(
      this as unknown as Reaction<Variable[]>
    )}]`;
  }
}
export class Procedure<T extends Variable[]> extends Reaction<T> {}
export class Mutation<T extends Variable[]> extends Reaction<T> {
  readonly parent: Reactor;
  constructor(
    __parent__: Reactor,
    sandbox: MutationSandbox,
    trigs: Variable[],
    args: [...ArgList<T>],
    react: (...args: ArgList<T>) => void,
    deadline?: TimeValue,
    late?: (...args: ArgList<T>) => void
  ) {
    super(__parent__, sandbox, trigs, args, react, deadline, late);
    this.parent = __parent__;
  }
  /**
   * @override
   */
  public toString(): string {
    return `${this.parent._getFullyQualifiedName()}[M${this.parent._getReactionIndex(
      this as unknown as Reaction<Variable[]>
    )}]`;
  }
}
```
