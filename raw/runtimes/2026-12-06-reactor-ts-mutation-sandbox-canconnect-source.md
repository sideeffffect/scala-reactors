# reactor-ts runtime: mutation sandbox and canConnect source excerpts

> Source: https://github.com/lf-lang/reactor-ts/blob/main/src/core/reactor.ts (last commit touching the file: d140fdca21e3ccbdb5a9b657046f4e2c5c4eb96b)
> Collected: 2026-12-06
> Published: 2024-10-12 (last commit touching the file)

_Note: Verbatim code excerpts from the main branch fetched 2026-12-06; line ranges given per section._

---

## src/core/reactor.ts: CanConnectResult (lines 65-75)

```ts
export enum CanConnectResult {
  SUCCESS = 0,
  SELF_LOOP = "Source port and destination port are the same.",
  DESTINATION_OCCUPIED = "Destination port is already occupied.",
  DOWNSTREAM_WRITE_CONFLICT = "Write conflict: port is already occupied.",
  NOT_IN_SCOPE = "Source and destination ports are not in scope.",
  RT_CONNECTION_OUTSIDE_CONTAINER = "New connection is outside of container.",
  RT_DIRECT_FEED_THROUGH = "New connection introduces direct feed through.",
  RT_CYCLE = "New connection introduces cycle.",
  MUTATION_CAUSALITY_LOOP = "New connection will change the causal effect of the mutation that triggered this connection."
}
```

## src/core/reactor.ts: _delete and _mutationSandbox (lines 405-498)

```ts
  /**
   * Collection of utility functions for this reactor and its subclasses.
   */
  protected util!: UtilityFunctions;

  /**
   * Mark this reactor for deletion, trigger all of its shutdown reactions
   * and mutations, and also delete all of the reactors that this reactor
   * contains.
   */
  private _delete(): void {
    // console.log("Marking for deletion: " + this._getFullyQualifiedName())
    this._runtime.delete(this);
    this.shutdown.update(
      new TaggedEvent(this.shutdown, this.util.getCurrentTag(), null)
    );
    // this._findOwnReactors().forEach(r => r._delete())
  }

  /**
   * Inner class intended to provide access to methods that should be
   * accessible to mutations, not to reactions.
   */
  private readonly _mutationSandbox = class implements MutationSandbox {
    public util: UtilityFunctions;

    constructor(private readonly reactor: Reactor) {
      this.reactor = reactor;
      this.util = reactor.util;
      this.getBankIndex = () => reactor.getBankIndex();
    }

    getBankIndex: () => number;

    /**
     *
     * @param src
     * @param dst
     */

    public connect<R, S extends R>(
      src: ConnectablePort<S>,
      dst: ConnectablePort<R>
    ): void;
    public connect<A extends T, R, T, S extends R>(
      src: CallerPort<A, R>,
      dst: CalleePort<T, S>
    ): void;
    public connect<A extends T, R, T, S extends R>(
      ...[src, dst]:
        | [ConnectablePort<S>, ConnectablePort<R>]
        | [CallerPort<A, R>, CalleePort<T, S>]
    ): void {
      if (src instanceof CallerPort && dst instanceof CalleePort) {
        this.reactor._connectCall(src, dst);
      } else if (
        src instanceof ConnectablePort &&
        dst instanceof ConnectablePort
      ) {
        this.reactor._connect(src.getPort(), dst.getPort());
      } else {
        throw Error(
          "Logically unreachable code: src and dst type mismatch, Caller(ee) port cannot be connected to IOPort."
        );
      }
    }

    public disconnect<R, S extends R>(src: IOPort<S>, dst?: IOPort<R>): void {
      if (
        src instanceof IOPort &&
        (dst === undefined || dst instanceof IOPort)
      ) {
        this.reactor._disconnect(src, dst);
      } else {
        // FIXME: Add an error reporting mechanism such as an exception.
      }
    }

    /**
     * Return the reactor containing the mutation using this sandbox.
     */
    public getReactor(): Reactor {
      return this.reactor;
    }

    /**
     * Mark the given reactor for deletion.
     *
     * @param reactor
     */
    public delete(reactor: Reactor): void {
      reactor._delete();
    }
  };
```

## src/core/reactor.ts: canConnect (lines 1107-1191)

```ts
  /**
   * Returns true if a given source port can be connected to the
   * given destination port, false otherwise. Valid connections
   * must:
   * (1) adhere to the scoping rules and connectivity constraints
   *     of reactors; and
   * (2) not introduce cycles.
   *
   * The scoping rules of reactors can be summarized as follows:
   *  - A port cannot connect to itself;
   *  - Unless the connection is between a caller and callee, the
   *    destination can only be connected to one source;
   *  - ...
   * @param src The start point of a new connection.
   * @param dst The end point of a new connection.
   */
  public canConnect<R, S extends R>(
    src: IOPort<S>,
    dst: IOPort<R>
  ): CanConnectResult {
    // Immediate rule out trivial self loops.
    if (src === dst) {
      return CanConnectResult.SELF_LOOP;
    }

    // Check the race condition
    //   - between reactors and reactions (NOTE: check also needs to happen
    //     in addReaction)
    const deps = this._dependencyGraph.getUpstreamNeighbors(dst); // FIXME this will change with multiplex ports
    if (deps !== undefined && deps.size > 0) {
      return CanConnectResult.DESTINATION_OCCUPIED;
    }

    if (!this._runtime.isRunning()) {
      // console.log("Connecting before running")
      // Validate connections between callers and callees.
      // Additional checks for regular ports.

      // console.log("IOPort")
      // Rule out write conflicts.
      //   - (between reactors)
      if (this._dependencyGraph.getDownstreamNeighbors(dst).size > 0) {
        return CanConnectResult.DOWNSTREAM_WRITE_CONFLICT;
      }

      if (!this._isInScope(src, dst)) {
        return CanConnectResult.NOT_IN_SCOPE;
      }
      return CanConnectResult.SUCCESS;
    } else {
      // Attempt to make a connection while executing.
      // Check the local dependency graph to figure out whether this change
      // introduces zero-delay feedback.
      // console.log("Runtime connect.")

      // check if the connection is outside of container
      if (
        src instanceof OutPort &&
        dst instanceof InPort &&
        src._isContainedBy(this) &&
        dst._isContainedBy(this)
      ) {
        return CanConnectResult.RT_CONNECTION_OUTSIDE_CONTAINER;
      }

      /**
       * TODO (axmmisaka): The following code is commented for multiple reasons:
       * The causality interface check is not fully implemented so new checks are failing
       * Second, direct feedthrough itself would not cause any problem *per se*.
       * To ensure there is no cycle, the safest way is to check against the global dependency graph.
       */

      let app = this as Reactor;
      while (app._getContainer() !== app) {
        app = app._getContainer();
      }
      const graph = app._getPrecedenceGraph();
      graph.addEdge(src, dst);
      if (graph.hasCycle()) {
        return CanConnectResult.RT_CYCLE;
      }

      return CanConnectResult.SUCCESS;
    }
  }
```

## src/core/reactor.ts: MutationSandbox interface (lines 1812-1828)

```ts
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
```

## src/core/reactor.ts: Startup: precedence graph and priorities (lines 2651-2669)

```ts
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
```

