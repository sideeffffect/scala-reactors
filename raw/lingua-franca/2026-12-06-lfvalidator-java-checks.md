# Upstream LFValidator.java and FedValidator.java: checks used by the Scala LF validator

> Source: https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/validation/LFValidator.java and https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/federated/validation/FedValidator.java
> Collected: 2026-12-06
> Published: commit f98cfbe, 2026-11-25

Verbatim excerpts from a local checkout at commit f98cfbe. Line numbers refer to LFValidator.java.

## checkConnection (lines 230-405)

```java
  @Check(CheckType.FAST)
  public void checkConnection(Connection connection) {
    // Report if connection is part of a cycle.
    Set<NamedInstance<?>> cycles = this.info.topologyCycles();
    for (VarRef lp : connection.getLeftPorts()) {
      for (VarRef rp : connection.getRightPorts()) {
        boolean leftInCycle = false;

        for (NamedInstance<?> it : cycles) {
          if ((lp.getContainer() == null && it.getDefinition().equals(lp.getVariable()))
              || (it.getDefinition().equals(lp.getVariable())
                  && it.getParent().equals(lp.getContainer()))) {
            leftInCycle = true;
            break;
          }
        }

        for (NamedInstance<?> it : cycles) {
          if ((rp.getContainer() == null && it.getDefinition().equals(rp.getVariable()))
              || (it.getDefinition().equals(rp.getVariable())
                  && it.getParent().equals(rp.getContainer()))) {
            if (leftInCycle) {
              Reactor reactor = ASTUtils.getEnclosingReactor(connection);
              String reactorName = reactor.getName();
              error(
                  String.format("Connection in reactor %s creates", reactorName)
                      + String.format(
                          "a cyclic dependency between %s and %s.",
                          toOriginalText(lp), toOriginalText(rp)),
                  Literals.CONNECTION__DELAY);
            }
          }
        }
      }
    }

    // FIXME: look up all ReactorInstance objects that have a definition equal to the
    // container of this connection. For each of those occurrences, the widths have to match.
    // For the C target, since C has such a weak type system, check that
    // the types on both sides of every connection match. For other languages,
    // we leave type compatibility that language's compiler or interpreter.
    if (isCBasedTarget()) {
      Type type = (Type) null;
      for (VarRef port :
          (Iterable<? extends VarRef>)
              () ->
                  Stream.concat(
                          connection.getLeftPorts().stream(), connection.getRightPorts().stream())
                      .iterator()) {
        // If the variable is not a port, then there is some other
        // error. Avoid a class cast exception.
        if (port.getVariable() instanceof Port) {
          if (type == null) {
            type = portTypeIfResolvable(port);
          } else {
            var portType = portTypeIfResolvable(port);
            if (!sameType(type, portType)) {
              warning("Multiple types in connection statement.", Literals.CONNECTION__ITERATED);
            }
          }
        }
      }
    }

    // Check whether the total width of the left side of the connection
    // matches the total width of the right side. This cannot be determined
    // here if the width is not given as a constant. In that case, it is up
    // to the code generator to check it.
    int leftWidth = 0;
    for (VarRef port : connection.getLeftPorts()) {
      int width = inferPortWidth(port, null, null); // null args imply incomplete check.
      if (width < 0 || leftWidth < 0) {
        // Cannot determine the width of the left ports.
        leftWidth = -1;
      } else {
        leftWidth += width;
      }
    }
    int rightWidth = 0;
    for (VarRef port : connection.getRightPorts()) {
      int width = inferPortWidth(port, null, null); // null args imply incomplete check.
      if (width < 0 || rightWidth < 0) {
        // Cannot determine the width of the right ports.
        rightWidth = -1;
      } else {
        rightWidth += width;
      }
    }

    if (leftWidth != -1 && rightWidth != -1 && leftWidth != rightWidth) {
      if (connection.isIterated()) {
        if (leftWidth == 0 || rightWidth % leftWidth != 0) {
          // FIXME: The second argument should be Literals.CONNECTION, but
          // stupidly, xtext will not accept that. There seems to be no way to
          // report an error for the whole connection statement.
          warning(
              String.format("Left width %s does not divide right width %s", leftWidth, rightWidth),
              Literals.CONNECTION__LEFT_PORTS);
        }
      } else {
        // FIXME: The second argument should be Literals.CONNECTION, but
        // stupidly, xtext will not accept that. There seems to be no way to
        // report an error for the whole connection statement.
        warning(
            String.format("Left width %s does not match right width %s", leftWidth, rightWidth),
            Literals.CONNECTION__LEFT_PORTS);
      }
    }

    Reactor reactor = ASTUtils.getEnclosingReactor(connection);

    // Make sure the right port is not already an effect of a reaction.
    for (Reaction reaction : ASTUtils.allReactions(reactor)) {
      for (VarRef effect : reaction.getEffects()) {
        for (VarRef rightPort : connection.getRightPorts()) {
          if (rightPort.getVariable().equals(effect.getVariable())
              && // Refers to the same variable
              rightPort.getContainer() == effect.getContainer()
              && // Refers to the same instance
              (reaction.eContainer() instanceof Reactor
                  || // Either is not part of a mode
                  connection.eContainer() instanceof Reactor
                  || connection.eContainer()
                      == reaction.eContainer() // Or they are in the same mode
              )) {
            error(
                "Cannot connect: Port named '"
                    + effect.getVariable().getName()
                    + "' is already effect of a reaction.",
                Literals.CONNECTION__RIGHT_PORTS);
          }
        }
      }
    }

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
    }

    // Check the after delay
    if (connection.getDelay() != null) {
      final var delay = connection.getDelay();
      if (delay instanceof ParameterReference
          || delay instanceof Time
          || delay instanceof Literal) {
        checkExpressionIsTime(delay, Literals.CONNECTION__DELAY);
      } else {
        error(
            "After delays can only be given by time literals or parameters.",
            Literals.CONNECTION__DELAY);
      }
    }
  }

```

## checkReactor: main and federated reactors (lines 1149-1190)

```java
  @Check(CheckType.FAST)
  public void checkReactor(Reactor reactor) throws IOException {
    String fileName = FileUtil.nameWithoutExtension(reactor.eResource());

    if (reactor.isFederated() || reactor.isMain()) {
      // Do not allow multiple main/federated reactors.
      TreeIterator<EObject> iter = reactor.eResource().getAllContents();
      int nMain = countMainOrFederated(iter);
      if (nMain > 1) {
        EAttribute attribute = Literals.REACTOR__MAIN;
        if (reactor.isFederated()) {
          attribute = Literals.REACTOR__FEDERATED;
        }
        error("Multiple definitions of main or federated reactor.", attribute);
      }

      if (reactor.getName() != null && !reactor.getName().equals(fileName)) {
        // Make sure that if the name is given, it matches the expected name.
        error(
            "Name of main reactor must match the file name (or be omitted).",
            Literals.REACTOR_DECL__NAME);
      }

      // check the reactor name indicated by the file name
      // Skip this check if the file is named __synthetic0. This Name is used during testing,
      // and we would get an unexpected error due to the '__' prefix otherwise.
      if (!fileName.equals("__synthetic0")) {
        checkReactorName(fileName);
      }

      // We dont allow federates with enclaves inside
      if (reactor.isFederated() && isCBasedTarget()) {
        Set<Instantiation> enclaves = ASTUtils.getEnclaves(reactor);
        if (!enclaves.isEmpty()) {
          error("Enclaves not supported in federated programs", Literals.REACTOR__FEDERATED);
        }
      }

    } else {
      // Not federated or main.
      if (reactor.getName() == null) {
        error("Reactor must be named.", Literals.REACTOR_DECL__NAME);
```

## checkTimer (lines 1368-1373)

```java
  @Check(CheckType.FAST)
  public void checkTimer(Timer timer) {
    checkName(timer.getName(), Literals.VARIABLE__NAME);
    checkExpressionIsTime(timer.getOffset(), Literals.TIMER__OFFSET);
    checkExpressionIsTime(timer.getPeriod(), Literals.TIMER__PERIOD);
  }
```

## checkInitialMode (lines 1653-1673)

```java
  @Check(CheckType.FAST)
  public void checkInitialMode(Reactor reactor) {
    if (!reactor.getModes().isEmpty()) {
      long initialModesCount = reactor.getModes().stream().filter(m -> m.isInitial()).count();
      if (initialModesCount == 0) {
        error("Every modal reactor requires one initial mode.", Literals.REACTOR__MODES, 0);
      } else if (initialModesCount > 1) {
        reactor.getModes().stream()
            .filter(m -> m.isInitial())
            .skip(1)
            .forEach(
                m -> {
                  error(
                      "A modal reactor can only have one initial mode.",
                      Literals.REACTOR__MODES,
                      reactor.getModes().indexOf(m));
                });
      }
    }
  }

```

## checkReaction: triggers (lines 912-990)

```java
  @Check(CheckType.FAST)
  public void checkReaction(Reaction reaction) {

    if (reaction.getTriggers() == null || reaction.getTriggers().size() == 0) {
      warning("Reaction has no trigger.", Literals.REACTION__TRIGGERS);
    }

    if (reaction.getCode() == null) {
      if (!this.target.supportsReactionDeclarations()) {
        error(
            "The "
                + this.target
                + " target does not support reaction declarations. Please specify a reaction body.",
            Literals.REACTION__CODE);
        return;
      }
      if (reaction.getDeadline() == null
          && reaction.getStp() == null
          && reaction.getTardy() == null) {
        var text = NodeModelUtils.findActualNodeFor(reaction).getText();
        var matcher = Pattern.compile("\\)\\s*[\\n\\r]+(.*[\\n\\r])*.*->").matcher(text);
        if (matcher.find()) {
          error(
              "A connection statement may have been unintentionally parsed as the sources and"
                  + " effects of a reaction declaration. To correct this, add a semicolon at the"
                  + " end of the reaction declaration. To instead silence this message, remove any"
                  + " newlines between the reaction triggers and sources.",
              Literals.REACTION__CODE);
        }
      }
    }
    HashSet<VarRef> triggers = new HashSet<>();
    // Make sure input triggers have no container and output sources do.
    for (TriggerRef trigger : reaction.getTriggers()) {
      if (trigger instanceof VarRef) {
        VarRef triggerVarRef = (VarRef) trigger;
        triggers.add(triggerVarRef);
        if (triggerVarRef instanceof Input) {
          if (triggerVarRef.getContainer() != null) {
            error(
                String.format(
                    "Cannot have an input of a contained reactor as a trigger: %s.%s",
                    triggerVarRef.getContainer().getName(), triggerVarRef.getVariable().getName()),
                Literals.REACTION__TRIGGERS);
          }
        } else if (triggerVarRef.getVariable() instanceof Output) {
          if (triggerVarRef.getContainer() == null) {
            error(
                String.format(
                    "Cannot have an output of this reactor as a trigger: %s",
                    triggerVarRef.getVariable().getName()),
                Literals.REACTION__TRIGGERS);
          } else if (AttributeUtils.getEnclaveAttribute(triggerVarRef.getContainer()) != null) {
            // Enclaves in Cpp, C, and Python
            error(
                String.format(
                    "Triggering a reaction with the output of a contained enclave is not supported:"
                        + " %s",
                    triggerVarRef.getVariable().getName()),
                Literals.REACTION__TRIGGERS);
          }
        }
      }
    }

    // Make sure input sources have no container and output sources do.
    // Also check that a source is not already listed as a trigger.
    for (VarRef source : reaction.getSources()) {
      var duplicate =
          triggers.stream()
              .anyMatch(
                  t -> {
                    return t.getVariable().equals(source.getVariable())
                        && t.getContainer().equals(source.getContainer());
                  });
      if (duplicate) {
        error(
            String.format(
                "Source is already listed as a trigger: %s", source.getVariable().getName()),
```

## FedValidator.validateFederatedReactor

```java
public class FedValidator {

  public static void validateFederatedReactor(Reactor reactor, MessageReporter messageReporter) {
    if (!reactor.isFederated()) return;

    if (reactor.getInstantiations().size() == 0) {
      messageReporter.at(reactor).error("The top-level reactor does not contain any federates");
    }

    // Construct the set of excluded reactions for this federate.
    // If a reaction is a network reaction that belongs to this federate, we
    // don't need to perform this analysis.
    Iterable<Reaction> reactions = ASTUtils.allReactions(reactor);
    for (Reaction react : reactions) {
      // Create a collection of all the VarRefs (i.e., triggers, sources, and effects) in the react
      // signature that are ports that reference federates.
      // We then later check that all these VarRefs reference this federate. If not, we will add
      // this
      // react to the list of reactions that have to be excluded (note that mixing VarRefs from
      // different federates is not allowed).
      List<VarRef> allVarRefsReferencingFederates = new ArrayList<>();
      // Add all the triggers that are outputs
      Stream<VarRef> triggersAsVarRef =
          react.getTriggers().stream().filter(it -> it instanceof VarRef).map(it -> (VarRef) it);
      allVarRefsReferencingFederates.addAll(
          triggersAsVarRef.filter(it -> it.getVariable() instanceof Output).toList());
      // Add all the sources that are outputs
      allVarRefsReferencingFederates.addAll(
          react.getSources().stream().filter(it -> it.getVariable() instanceof Output).toList());
      // Add all the effects that are inputs
      allVarRefsReferencingFederates.addAll(
          react.getEffects().stream().filter(it -> it.getVariable() instanceof Input).toList());
      containsAllVarRefs(allVarRefsReferencingFederates, messageReporter);
    }
```
