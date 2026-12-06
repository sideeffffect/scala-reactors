# lfc sources: one source per mode, broadcast repetition, enclave connections, enclave tests

> Source: https://github.com/lf-lang/lingua-franca/tree/f98cfbe (core/src/main/java/org/lflang/validation/LFValidator.java; core/src/main/java/org/lflang/generator/ReactorInstance.java; core/src/main/java/org/lflang/generator/c/CEnclavedReactorTransformation.java; core/src/main/java/org/lflang/generator/GeneratorUtils.java; core/src/main/resources/lib/c/EnclaveConnection.lf; test/C/src/enclave/*.lf)
> Collected: 2026-12-06
> Published: Unknown (main branch at commit f98cfbe, 2026-11-25)

_Note: Verbatim excerpts; license headers and unrelated code removed._

## LFValidator.checkConnection: the right port of a connection (lines 364-388)

```java

    // Check that the right port does not already have some other
    // upstream connection.
    for (Connection c : reactor.getConnections()) {
      if (c != connection) {
        for (VarRef thisRightPort : connection.getRightPorts()) {
          for (VarRef thatRightPort : c.getRightPorts()) {
            if (thisRightPort.getVariable().equals(thatRightPort.getVariable())
                && // Refers to the same variable
                thisRightPort.getContainer() == thatRightPort.getContainer()
                && // Refers to the same instance
                (connection.eContainer() instanceof Reactor
                    || // Or either of the connections in not part of a mode
                    c.eContainer() instanceof Reactor
                    || connection.eContainer() == c.eContainer() // Or they are in the same mode
                )) {
              error(
                  "Cannot connect: Port named '"
                      + thisRightPort.getVariable().getName()
                      + "' may only appear once on the right side of a connection.",
                  Literals.CONNECTION__RIGHT_PORTS);
            }
          }
        }
      }
```

## ReactorInstance.establishPortConnections (lines 943-1038)

```java
  /**
   * Populate connectivity information in the port instances. Note that this can only happen _after_
   * the children and port instances have been created. Unfortunately, we have to do some
   * complicated things here to support multiport-to-multiport, multiport-to-bank, and
   * bank-to-multiport communication. The principle being followed is: in each connection statement,
   * for each port instance on the left, connect to the next available port on the right.
   */
  private void establishPortConnections() {
    for (Connection connection : ASTUtils.allConnections(reactorDefinition)) {
      List<RuntimeRange<PortInstance>> leftPorts =
          listPortInstances(connection.getLeftPorts(), connection);
      Iterator<RuntimeRange<PortInstance>> srcRanges = leftPorts.iterator();
      List<RuntimeRange<PortInstance>> rightPorts =
          listPortInstances(connection.getRightPorts(), connection);
      Iterator<RuntimeRange<PortInstance>> dstRanges = rightPorts.iterator();

      // Check for empty lists.
      if (!srcRanges.hasNext()) {
        if (dstRanges.hasNext()) {
          reporter.at(connection).warning("No sources to provide inputs.");
        }
        return;
      } else if (!dstRanges.hasNext()) {
        reporter.at(connection).warning("No destination. Outputs will be lost.");
        return;
      }

      RuntimeRange<PortInstance> src = srcRanges.next();
      RuntimeRange<PortInstance> dst = dstRanges.next();

      while (true) {
        if (dst.width <= -1 || src.width <= -1) {
          // The width on one side or the other is not known.  Make all possible connections.
          connectPortInstances(src, dst, connection);
          if (dstRanges.hasNext()) {
            dst = dstRanges.next();
          } else if (srcRanges.hasNext()) {
            src = srcRanges.next();
          } else {
            break;
          }
        } else if (dst.width == src.width) {
          connectPortInstances(src, dst, connection);
          if (!dstRanges.hasNext()) {
            if (srcRanges.hasNext()) {
              // Should not happen (checked by the validator).
              reporter
                  .at(connection)
                  .warning("Source is wider than the destination. Outputs will be lost.");
            }
            break;
          }
          if (!srcRanges.hasNext()) {
            if (connection.isIterated()) {
              srcRanges = leftPorts.iterator();
            } else {
              if (dstRanges.hasNext()) {
                // Should not happen (checked by the validator).
                reporter
                    .at(connection)
                    .warning("Destination is wider than the source. Inputs will be missing.");
              }
              break;
            }
          }
          dst = dstRanges.next();
          src = srcRanges.next();
        } else if (dst.width < src.width) {
          // Split the left (src) range in two.
          connectPortInstances(src.head(dst.width), dst, connection);
          src = src.tail(dst.width);
          if (!dstRanges.hasNext()) {
            // Should not happen (checked by the validator).
            reporter
                .at(connection)
                .warning("Source is wider than the destination. Outputs will be lost.");
            break;
          }
          dst = dstRanges.next();
        } else if (src.width < dst.width) {
          // Split the right (dst) range in two.
          connectPortInstances(src, dst.head(src.width), connection);
          dst = dst.tail(src.width);
          if (!srcRanges.hasNext()) {
            if (connection.isIterated()) {
              srcRanges = leftPorts.iterator();
            } else {
              reporter
                  .at(connection)
                  .warning("Destination is wider than the source. Inputs will be missing.");
              break;
            }
          }
          src = srcRanges.next();
        }
      }
```

## CEnclavedReactorTransformation: physical connections are not in the enclave graph (lines 130-169)

```java
        if (isEnclavePort(lhs) || isEnclavePort(rhs)) {
          Type type = ((Port) lhs.getVariable()).getType();
          // Create an enclave connection instantiation and give it a unique name.
          Instantiation connInst =
              createEnclavedConnectionInstance(
                  type, EcoreUtil.copy(connection.getDelay()), connection.isPhysical());
          connInst.setName(ASTUtils.getUniqueIdentifier(container, "enclave_conn"));

          // Get delay info and whether it is physical
          TimeValue delay = TimeValue.NEVER;
          boolean hasAfterDelay = connection.getDelay() != null;
          boolean isPhysical = connection.isPhysical();

          if (hasAfterDelay) {
            delay = ASTUtils.getDelayAsTimeValue(connection.getDelay());
          }

          EnclaveConnection edge = new EnclaveConnection(delay, hasAfterDelay, isPhysical);

          // Store connection info for the code-generator to use later. If the enclave is connected
          // to its parent. We store a placeholder instantiation.
          Instantiation src = lhs.getContainer();
          if (src == null) {
            src = PARENT;
          }
          Instantiation dst = rhs.getContainer();
          if (dst == null) {
            dst = PARENT;
          }

          // If this is a normal logical connection. Store this info for later code-generation.
          // If it is a physical connection, the runtime does not need to know about it.
          if (!isPhysical) {
            connGraph.addEdge(src, dst, edge);
          }
          // Store a mapping from the connection reactor to its upstream/downstream. To be used
          // in code-gen later.
          enclavedConnections.put(connInst, new Pair<>(src, dst));
          toReroute.add(new Pair<>(connection, connInst));
        }
```

## GeneratorUtils.accommodatePhysicalActionsIfPresent (lines 45-70)

```java
  public static void accommodatePhysicalActionsIfPresent(
      Set<Resource> resources,
      boolean setsKeepAliveOptionAutomatically,
      TargetConfig targetConfig,
      MessageReporter messageReporter) {
    if (!setsKeepAliveOptionAutomatically) {
      return;
    }
    for (Resource resource : resources) {
      for (Action action : findAll(resource, Action.class)) {
        if (action.getOrigin() == ActionOrigin.PHYSICAL
            && !targetConfig.isSet(KeepaliveProperty.INSTANCE)
            && !targetConfig.get(KeepaliveProperty.INSTANCE)) {
          // Keepalive was explicitly set to false; set it to true.

          KeepaliveProperty.INSTANCE.override(targetConfig, true);
          String message =
              String.format(
                  "Setting %s to true because of the physical action %s.",
                  KeepaliveProperty.INSTANCE.name(), action.getName());
          messageReporter.at(action).warning(message);
          return;
        }
      }
    }
  }
```

## lib/c/EnclaveConnection.lf (header and declarations)

```lf
/**
 * Library reactor implementing an Enclaved connection. It is used by
 * the code-generator when it finds a connection between two enclaves. Any event
 * written to the input port of this reactor is first scheduled on to an action
 * and then later written to the output port. This reactor is situated between
 * two environments and expects to have pointers to both of them as parameters.
 *
 * It supports sending events carrying primitive types and token types. It does
 * not support array types.
 *
 * The reactions of this reactor are unordered. The reaction to the input port
 * is executed in the source environment, and the reactions that write to the
 * output ports are executed in the destination environment. Only one of the
 * output reactions will ever be executed, depending on whether the connection
 * is physical or logical.
 */
target C;

@_enclave_connection
reactor _EnclaveConnection<T>(
  source_env: environment_t* = 0,
  dest_env: environment_t* = 0,
  has_after_delay: bool = false, 
  delay: time = 0 msec, 
  is_physical: bool = false) {

  logical action logAction: T
  physical action phyAction: T

  input in: T
```

## test/C/src/enclave/PhysicalEnclavedConnection.lf

```lf
target C {
  timeout: 1 s
}

reactor Src {
  timer t(0)
  output out: int

  reaction(t) -> out {=
    lf_sleep(MSEC(100));
    lf_set(out, lf_time_logical_elapsed());
  =}
}

reactor Sink {
  input in: int
  state check: bool = false
  timer t(1 msec)

  reaction(t) {=
    self->check = true;
    lf_print("Timer triggered");
  =}

  reaction(in) {=
    if (!self->check) {
        lf_print_error_and_exit("Sink was stalled even with physical connection");
    }
    lf_print("Got %d", in->value);
  =}
}

main reactor {
  @enclave
  src = new Src()

  sink = new Sink()

  src.out ~> sink.in
}
```

## test/C/src/enclave/EnclaveBlockingReaction.lf

```lf
/** Test that a blocking reaction in one enclave does not block the main enclave. */
target C {
  keepalive: true,
  timeout: 1 sec
}

reactor BlockingReactor {
  output out: int
  timer t(0, 500 msec)

  reaction(t) -> out {=
    lf_print("Blocking reactor invoked");
    lf_sleep(MSEC(500));
    lf_print("Blocking reactor sending output");
    lf_set(out, 42);
  =}
}

reactor Print {
  input in: int

  reaction(in) {=
    lf_print("Print reactor received enclave output at tag " PRINTF_TAG, lf_time_logical_elapsed(), lf_tag().microstep);
  =}
}

main reactor {
  timer t(0, 100 ms)
  @enclave
  blocking = new BlockingReactor()
  print = new Print()
  blocking.out ~> print.in

  reaction(t) {=
    lf_print("Tick at tag " PRINTF_TAG, lf_time_logical_elapsed(), lf_tag().microstep);
  =} deadline(300 ms) {=
    lf_print_error_and_exit("Main reactor deadline was violated!");
  =}
}
```

## test/C/src/enclave/ShutdownStarvation1.lf

```lf
// This tests shutdown through trivial starvation with two enclaves
target C

reactor E(id: int = 0) {
  reaction(startup) {=
    lf_print("Enclave %u started", self->id);
  =}

  reaction(shutdown) {=
    lf_print("Enclave %u shut down", self->id);
  =}
}

main reactor {
  @enclave
  e1 = new E(id=0)

  @enclave
  e2 = new E(id=1)
}
```

## test/C/src/enclave/ShutdownStarvation2.lf

```lf
// This tests shutdown through starvation where one enclave is starved before the other
target C

reactor E(id: int = 0) {
  logical action a(1 sec): int

  state cnt: int = 0

  reaction(startup) -> a {=
    lf_print("Enclave %u started", self->id);
    if (self->id == 0) {
        lf_schedule(a, 0);
    }
  =}

  reaction(a) {=
    lf_print("Enclave %u triggered", self->id);
    self->cnt++;
  =}

  reaction(shutdown) {=
    lf_print("Enclave %u shut down", self->id);
    if (self->cnt == 0) {
        LF_TEST(self->cnt == 0, "Enclave shutdown prematurely");
    }
  =}
}

main reactor {
  @enclave
  e1 = new E(id=0)

  @enclave
  e2 = new E(id=1)
}
```

## test/C/src/enclave/ContainedEnclaveToParent.lf

```lf
// This test verifies that the "internal" connections from a contained enclave to another contained reactor
// works
target C {
  timeout: 1 s,
  fast: true
}

import EnclaveSink, EnclaveSource from "lib/SimpleEnclave.lf"

reactor Container {
  output out: instant_t

  @enclave
  e = new EnclaveSource()
  e.out -> out after 50 msec
}

main reactor {
  c = new Container()
  r = new EnclaveSink()

  c.out -> r.in
}
```

## test/C/src/enclave/lib/SimpleEnclave.lf

```lf
target C

preamble {=
  #include "platform.h"
=}

reactor EnclaveSink(
    afterDelay: time = 50 msec,
    timerPeriod: time = 100 msec,
    timerOffset: time = 75 msec,
    expectedInputs: int = 10,
    inputPeriod: time = 100 msec,
    duration: time = 1 sec) {
  input in: instant_t

  timer t(timerOffset, timerPeriod)
  state inCnt: int = 0
  state tCnt: int = 0

  reaction(in) {=
    lf_print("EnclaveSink received " PRINTF_TIME " at tag " PRINTF_TAG, in->value,
        lf_time_logical_elapsed(), lf_tag().microstep);
    instant_t expected_in = lf_time_logical_elapsed() - self->afterDelay;
    LF_TEST(in->value == (expected_in), "EnclaveSink failed. Got: " PRINTF_TIME " expected: " PRINTF_TIME, in->value, expected_in);
    LF_TEST(self->inCnt == self->tCnt, "Expected inCnt and tCnt equal got %u and %u", self->inCnt, self->tCnt);
    self->inCnt++;
  =}

  reaction(t) {=
    LF_TEST(self->inCnt == self->tCnt+1, "In didnt fire before timer");
    self->tCnt++;
  =}

  reaction(shutdown) {=
    int expected_tCnt = (self->duration - self->timerOffset)/self->timerPeriod + 1;
    LF_TEST(self->inCnt == self->expectedInputs, "Wrong inCnt. Got %u expected %u", self->inCnt, self->expectedInputs);
    LF_TEST(self->tCnt == expected_tCnt, "Wrong tCnt. Got %u expected %u", self->tCnt, expected_tCnt);
  =}
}

reactor EnclaveSource(timerPeriod: time = 100 msec, timerOffset: time = 0 msec) {
  output out: instant_t
  timer t(timerOffset, timerPeriod)

  reaction(t) -> out {=
    lf_set(out, lf_time_logical_elapsed());
  =}
}

reactor EnclavePassthru {
  input in: instant_t
  output out: instant_t

  reaction(in) -> out {=
    lf_set(out, in->value);
  =}
}
```
