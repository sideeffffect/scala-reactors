# Upstream LFValidator.java: more checks (part 2)

> Source: https://github.com/lf-lang/lingua-franca/blob/f98cfbe/core/src/main/java/org/lflang/validation/LFValidator.java
> Collected: 2026-12-06
> Published: commit f98cfbe, 2026-11-25
> Notes: verbatim excerpts from a local checkout of `lf-lang/lingua-franca` at f98cfbe. Part 1 is
> `2026-12-06-lfvalidator-java-checks.md`. Also `SupportedSerializers.java` and the
> `NamesAreUnique` cluster rule (`LFNamesAreUniqueValidationHelper.java`).


## checkAction (lines 146-163)

```java
  public void checkAction(Action action) {
    checkName(action.getName(), Literals.VARIABLE__NAME);
    if (action.getOrigin() == ActionOrigin.NONE) {
      error("Action must have modifier `logical` or `physical`.", Literals.ACTION__ORIGIN);
    }
    if (action.getPolicy() != null && !SPACING_VIOLATION_POLICIES.contains(action.getPolicy())) {
      error(
          "Unrecognized spacing violation policy: "
              + action.getPolicy()
              + ". Available policies are: "
              + String.join(", ", SPACING_VIOLATION_POLICIES)
              + ".",
          Literals.ACTION__POLICY);
    }
    checkExpressionIsTime(action.getMinDelay(), Literals.ACTION__MIN_DELAY);
    checkExpressionIsTime(action.getMinSpacing(), Literals.ACTION__MIN_SPACING);
  }

```

## checkImport, checkImportedReactor (lines 596-640)

```java
  public void checkImport(Import imp) {
    if (imp.getReactorClasses().isEmpty()) {
      return;
    }
    var imported = toDefinition(imp.getReactorClasses().get(0));
    if (imported == null || imported.eResource() == null) {
      error("Error loading resource.", Literals.IMPORT__IMPORT_URI); // FIXME: print specifics.
      return;
    }
    if (imported.eResource().getErrors().size() > 0) {
      error("Error loading resource.", Literals.IMPORT__IMPORT_URI); // FIXME: print specifics.
      return;
    }

    // FIXME: report error if resource cannot be resolved.
    for (ImportedReactor reactor : imp.getReactorClasses()) {
      if (!isUnused(reactor)) {
        return;
      }
    }
    warning("Unused import.", Literals.IMPORT__IMPORT_URI);
  }

  @Check
  public void checkImportedReactor(ImportedReactor reactor) {
    if (isUnused(reactor)) {
      warning("Unused reactor class.", Literals.IMPORTED_REACTOR__REACTOR_CLASS);
    }

    if (info.instantiationGraph.hasCycles()) {
      Set<Reactor> cycleSet = new HashSet<>();
      for (Set<Reactor> cycle : info.instantiationGraph.getCycles()) {
        cycleSet.addAll(cycle);
      }
      if (dependsOnCycle(toDefinition(reactor), cycleSet, new HashSet<>())) {
        error(
            "Imported reactor '"
                + toDefinition(reactor).getName()
                + "' has cyclic instantiation in it.",
            Literals.IMPORTED_REACTOR__REACTOR_CLASS);
      }
    }
  }

  @Check(CheckType.FAST)
```

## checkInstantiation, checkModel (lines 668-788)

```java
  public void checkInstantiation(Instantiation instantiation) {
    checkName(instantiation.getName(), Literals.INSTANTIATION__NAME);
    Reactor reactor = toDefinition(instantiation.getReactorClass());
    if (reactor.isMain() || reactor.isFederated()) {
      error(
          "Cannot instantiate a main (or federated) reactor: "
              + instantiation.getReactorClass().getName(),
          Literals.INSTANTIATION__REACTOR_CLASS);
    }
    if (AttributeUtils.getEnclaveAttribute(instantiation) != null && !target.supportsEnclaves()) {
      error(
          "This target does not support enclaves." + instantiation.getReactorClass().getName(),
          Literals.INSTANTIATION__REACTOR_CLASS);
    }

    // Report error if this instantiation is part of a cycle.
    // FIXME: improve error message.
    // FIXME: Also report if there exists a cycle within.
    if (this.info.instantiationGraph.getCycles().size() > 0) {
      for (Set<Reactor> cycle : this.info.instantiationGraph.getCycles()) {
        Reactor container = (Reactor) instantiation.eContainer();
        if (cycle.contains(container) && cycle.contains(reactor)) {
          List<String> names = new ArrayList<>();
          for (Reactor r : cycle) {
            names.add(r.getName());
          }

          error(
              "Instantiation is part of a cycle: " + String.join(", ", names) + ".",
              Literals.INSTANTIATION__REACTOR_CLASS);
        }
      }
    }
    // Variable width multiports are not supported (yet?).
    if (instantiation.getWidthSpec() != null && instantiation.getWidthSpec().isOfVariableLength()) {
      if (isCBasedTarget()) {
        warning(
            "Variable-width banks are for internal use only.", Literals.INSTANTIATION__WIDTH_SPEC);
      } else {
        error("Variable-width banks are not supported.", Literals.INSTANTIATION__WIDTH_SPEC);
      }
    }

    // Polyglot-specific instantiation checks.
    if (target == Target.Polyglot) {
      Reactor enclosing = (Reactor) instantiation.eContainer();
      var instantiatedLang = polyglotReactorLanguage(reactor);
      if (enclosing.isFederated()) {
        // Top-level federate: language must be known (either @language or imported from C/Python).
        if (instantiatedLang.isEmpty()) {
          error(
              "Reactor '"
                  + reactor.getName()
                  + "' must have a @language(C) or @language(Python) annotation in Polyglot"
                  + " mode, or be imported from a file with target C or Python.",
              Literals.INSTANTIATION__REACTOR_CLASS);
        }
      } else {
        // Nested instantiation: reactor language must match the enclosing reactor's language.
        var enclosingLang = polyglotReactorLanguage(enclosing);
        if (enclosingLang.isPresent()
            && instantiatedLang.isPresent()
            && enclosingLang.get() != instantiatedLang.get()) {
          error(
              "Cannot instantiate a "
                  + instantiatedLang.get().getDisplayName()
                  + " reactor inside a "
                  + enclosingLang.get().getDisplayName()
                  + " reactor in Polyglot mode.",
              Literals.INSTANTIATION__REACTOR_CLASS);
        }
      }
    }
  }

  /**
   * Return the effective compilation target of a reactor in a Polyglot program. Returns {@link
   * Target#C} for a reactor with {@code @language(C)} or imported from a {@code target C} file,
   * {@link Target#Python} for the Python equivalents, and an empty optional if the language cannot
   * be determined (e.g., the reactor is locally defined in the Polyglot file without an
   * annotation).
   */
  private Optional<Target> polyglotReactorLanguage(Reactor reactor) {
    String langAttr = AttributeUtils.getAttributeValue(reactor, "language");
    if (langAttr != null) {
      return Target.forName(langAttr);
    }
    // Infer from the source file's target declaration.
    var targetDecl = GeneratorUtils.findTargetDecl(reactor.eResource());
    if (targetDecl == null) return Optional.empty();
    return Target.forName(targetDecl.getName())
        .filter(t -> t == Target.C || t == Target.CCPP || t == Target.Python)
        .map(t -> t == Target.CCPP ? Target.C : t);
  }

  @Check(CheckType.FAST)
  public void checkModel(Model model) {
    if (model.getTarget() == null) {
      if (isUlfFile(model)) {
        this.target = Target.UC;
      } else {
        error("Target declaration is required in .lf files.", Literals.MODEL__TARGET);
        // Avoid NPEs in subsequent @Check methods that rely on `this.target`.
        this.target = Target.Python;
      }
    }
    // Since we're doing a fast check, we only want to update
    // if the model info hasn't been initialized yet. If it has,
    // we use the old information and update it during a normal
    // check (see below).
    if (!info.updated) {
      info.update(model, errorReporter);
    }
  }

  @Check(CheckType.NORMAL)
  public void updateModelInfo(Model model) {
    info.update(model, errorReporter);
  }

  @Check(CheckType.FAST)
```

## checkParameter (lines 808-882)

```java
  public void checkParameter(Parameter param) {
    checkName(param.getName(), Literals.PARAMETER__NAME);

    if (param.getInit() == null) {
      // todo make initialization non-mandatory
      //  https://github.com/lf-lang/lingua-franca/issues/623
      error("Parameter must have a default value.", Literals.PARAMETER__INIT);
      return;
    }

    if (this.target.requiresTypes) {
      // Report missing target type. param.inferredType.undefine
      if (ASTUtils.getInferredType(param).isUndefined()) {
        error("Type declaration missing.", Literals.PARAMETER__TYPE);
      }
    }

    if (param.getType() != null) {
      typeCheck(param.getInit(), ASTUtils.getInferredType(param), Literals.PARAMETER__INIT);
    }

    if (param.getInit() != null) {
      final var expr = param.getInit().getExpr();
      if (expr instanceof ParameterReference) {
        // Initialization using parameters is forbidden.
        error("Parameter cannot be initialized using parameter.", Literals.PARAMETER__INIT);
      }
    }

    if (this.target == Target.CPP) {
      EObject container = param.eContainer();
      if (container instanceof Reactor) {
        Reactor reactor = (Reactor) container;
        if (reactor.isMain()) {
          // we need to check for the cli parameters that are always taken
          List<String> cliParams = List.of("t", "threads", "o", "timeout", "f", "fast", "help");
          if (cliParams.contains(param.getName())) {
            error(
                "Parameter '"
                    + param.getName()
                    + "' is already in use as command line argument by Lingua Franca,",
                Literals.PARAMETER__NAME);
          }
        }
      }
    }

    if (isCBasedTarget()) {
      EObject container = param.eContainer();
      if (container instanceof Reactor) {
        Reactor reactor = (Reactor) container;
        if (reactor.isMain() || reactor.isFederated()) {
          List<String> reservedNames =
              List.of("fast", "timeout", "keepalive", "workers", "id", "rti", "help");
          if (reservedNames.contains(param.getName())) {
            error(
                "Parameter '"
                    + param.getName()
                    + "' name conflicts with a built-in command-line option.",
                Literals.PARAMETER__NAME);
          }
        }
      }
    }

    if (isCBasedTarget() && this.info.overflowingParameters.contains(param)) {
      error(
          "Time value used to specify a deadline exceeds the maximum of "
              + TimeValue.MAX_LONG_DEADLINE
              + " nanoseconds.",
          Literals.PARAMETER__INIT);
    }
  }

  @Check(CheckType.FAST)
```

## checkReaction: sources, effects (lines 990-1060)

```java
                "Source is already listed as a trigger: %s", source.getVariable().getName()),
            Literals.REACTION__SOURCES);
      }
      if (source.getVariable() instanceof Input) {
        if (source.getContainer() != null) {
          error(
              String.format(
                  "Cannot have an input of a contained reactor as a source: %s.%s",
                  source.getContainer().getName(), source.getVariable().getName()),
              Literals.REACTION__SOURCES);
        }
      } else if (source.getVariable() instanceof Output) {
        if (source.getContainer() == null) {
          error(
              String.format(
                  "Cannot have an output of this reactor as a source: %s",
                  source.getVariable().getName()),
              Literals.REACTION__SOURCES);
        }
      }
    }

    // Make sure output effects have no container and input effects do.
    for (VarRef effect : reaction.getEffects()) {
      if (effect.getVariable() instanceof Input) {
        if (effect.getContainer() == null) {
          error(
              String.format(
                  "Cannot have an input of this reactor as an effect: %s",
                  effect.getVariable().getName()),
              Literals.REACTION__EFFECTS);
        }
      } else if (effect.getVariable() instanceof Output) {
        if (effect.getContainer() != null) {
          error(
              String.format(
                  "Cannot have an output of a contained reactor as an effect: %s.%s",
                  effect.getContainer().getName(), effect.getVariable().getName()),
              Literals.REACTION__EFFECTS);
        }
      }
    }

    // // Report error if this reaction is part of a cycle.
    Set<NamedInstance<?>> cycles = this.info.topologyCycles();
    Reactor reactor = ASTUtils.getEnclosingReactor(reaction);
    boolean reactionInCycle = false;
    for (NamedInstance<?> it : cycles) {
      if (it.getDefinition().equals(reaction)) {
        reactionInCycle = true;
        break;
      }
    }
    if (reactionInCycle) {
      // Report involved triggers.
      List<CharSequence> trigs = new ArrayList<>();
      for (TriggerRef t : reaction.getTriggers()) {
        if (!(t instanceof VarRef)) {
          continue;
        }
        VarRef tVarRef = (VarRef) t;
        boolean triggerExistsInCycle = false;
        for (NamedInstance<?> c : cycles) {
          if (c.getDefinition().equals(tVarRef.getVariable())) {
            triggerExistsInCycle = true;
            break;
          }
        }
        if (triggerExistsInCycle) {
          trigs.add(toOriginalText(tVarRef));
        }
```

## checkSerializer, checkState, checkTargetDecl (lines 1305-1359)

```java
  public void checkSerializer(Serializer serializer) {
    boolean isValidSerializer = false;
    if (this.target == Target.Python) {
      // Allow any serializer package name in python
      isValidSerializer = true;
    }
    for (SupportedSerializers method : SupportedSerializers.values()) {
      if (method.name().equalsIgnoreCase(serializer.getType())) {
        isValidSerializer = true;
      }
    }

    if (!isValidSerializer) {
      error(
          "Serializer can be " + Arrays.asList(SupportedSerializers.values()),
          Literals.SERIALIZER__TYPE);
    }
  }

  @Check(CheckType.FAST)
  public void checkState(StateVar stateVar) {
    checkName(stateVar.getName(), Literals.STATE_VAR__NAME);
    if (stateVar.getInit() != null && stateVar.getInit().getExpr() != null) {
      typeCheck(stateVar.getInit(), ASTUtils.getInferredType(stateVar), Literals.STATE_VAR__INIT);
    }

    if (this.target.requiresTypes && ASTUtils.getInferredType(stateVar).isUndefined()) {
      // Report if a type is missing
      error("State must have a type.", Literals.STATE_VAR__TYPE);
    }
  }

  @Check(CheckType.FAST)
  public void checkTargetDecl(TargetDecl target) throws IOException {
    if (isUlfFile(target) && target.getConfig() != null) {
      error("Target properties are not allowed in .ulf files.", Literals.TARGET_DECL__CONFIG);
    }
    Optional<Target> targetOpt = Target.forName(target.getName());
    if (targetOpt.isEmpty()) {
      error("Unrecognized target: " + target.getName(), Literals.TARGET_DECL__NAME);
    } else {
      this.target = targetOpt.get();
    }
    String lfFileName = FileUtil.nameWithoutExtension(target.eResource());
    if (Character.isDigit(lfFileName.charAt(0))) {
      errorReporter.nowhere().error("LF file names must not start with a number");
    }
  }

  /**
   * Check for consistency of the target properties, which are defined as KeyValuePairs.
   *
   * @param targetProperties The target properties defined in the current Lingua Franca program.
   */
  @Check(CheckType.NORMAL)
```

## checkInitialMode, mode namespaces, missing state reset, unspecified transition (lines 1654-1930)

```java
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

  @Check(CheckType.FAST)
  public void checkModeStateNamespace(Reactor reactor) {
    if (!reactor.getModes().isEmpty()) {
      var names = new ArrayList<String>();
      reactor.getStateVars().stream().map(it -> it.getName()).forEach(it -> names.add(it));
      for (var mode : reactor.getModes()) {
        for (var stateVar : mode.getStateVars()) {
          if (names.contains(stateVar.getName())) {
            error(
                String.format(
                    "Duplicate state variable '%s'. (State variables are currently scoped on"
                        + " reactor level not modes)",
                    stateVar.getName()),
                stateVar,
                Literals.STATE_VAR__NAME);
          }
          names.add(stateVar.getName());
        }
      }
    }
  }

  @Check(CheckType.FAST)
  public void checkModeTimerNamespace(Reactor reactor) {
    if (!reactor.getModes().isEmpty()) {
      var names = new ArrayList<String>();
      reactor.getTimers().stream().map(it -> it.getName()).forEach(it -> names.add(it));
      for (var mode : reactor.getModes()) {
        for (var timer : mode.getTimers()) {
          if (names.contains(timer.getName())) {
            error(
                String.format(
                    "Duplicate Timer '%s'. (Timers are currently scoped on reactor level not"
                        + " modes)",
                    timer.getName()),
                timer,
                Literals.VARIABLE__NAME);
          }
          names.add(timer.getName());
        }
      }
    }
  }

  @Check(CheckType.FAST)
  public void checkModeActionNamespace(Reactor reactor) {
    if (!reactor.getModes().isEmpty()) {
      var names = new ArrayList<String>();
      reactor.getActions().stream().map(it -> it.getName()).forEach(it -> names.add(it));
      for (var mode : reactor.getModes()) {
        for (var action : mode.getActions()) {
          if (names.contains(action.getName())) {
            error(
                String.format(
                    "Duplicate Action '%s'. (Actions are currently scoped on reactor level not"
                        + " modes)",
                    action.getName()),
                action,
                Literals.VARIABLE__NAME);
          }
          names.add(action.getName());
        }
      }
    }
  }

  @Check(CheckType.FAST)
  public void checkModeInstanceNamespace(Reactor reactor) {
    if (!reactor.getModes().isEmpty()) {
      var names = new ArrayList<String>();
      reactor.getActions().stream().map(it -> it.getName()).forEach(it -> names.add(it));
      for (var mode : reactor.getModes()) {
        for (var instantiation : mode.getInstantiations()) {
          if (names.contains(instantiation.getName())) {
            error(
                String.format(
                    "Duplicate Instantiation '%s'. (Instantiations are currently scoped on reactor"
                        + " level not modes)",
                    instantiation.getName()),
                instantiation,
                Literals.INSTANTIATION__NAME);
          }
          names.add(instantiation.getName());
        }
      }
    }
  }

  @Check(CheckType.FAST)
  public void checkMissingStateResetInMode(Reactor reactor) {
    if (!reactor.getModes().isEmpty()) {
      var resetModes = new HashSet<Mode>();
      // Collect all modes that may be reset
      for (var m : reactor.getModes()) {
        for (var r : m.getReactions()) {
          for (var e : r.getEffects()) {
            if (e.getVariable() instanceof Mode && e.getTransition() != ModeTransition.HISTORY) {
              resetModes.add((Mode) e.getVariable());
            }
          }
        }
      }
      for (var m : resetModes) {
        // Check state variables in this mode
        if (!m.getStateVars().isEmpty()) {
          var hasResetReaction =
              m.getReactions().stream()
                  .anyMatch(
                      r ->
                          r.getTriggers().stream()
                              .anyMatch(
                                  t ->
                                      (t instanceof BuiltinTriggerRef
                                          && ((BuiltinTriggerRef) t).getType()
                                              == BuiltinTrigger.RESET)));
          if (!hasResetReaction) {
            for (var s : m.getStateVars()) {
              if (!s.isReset()) {
                error(
                    "State variable is not reset upon mode entry. It is neither marked for"
                        + " automatic reset nor is there a reset reaction.",
                    m,
                    Literals.MODE__STATE_VARS,
                    m.getStateVars().indexOf(s));
              }
            }
          }
        }
        // Check state variables in instantiated reactors
        if (!m.getInstantiations().isEmpty()) {
          for (var i : m.getInstantiations()) {
            var error = new LinkedHashSet<StateVar>();
            var checked = new HashSet<Reactor>();
            var toCheck = new LinkedList<Reactor>();
            toCheck.add((Reactor) i.getReactorClass());
            while (!toCheck.isEmpty()) {
              var check = toCheck.pop();
              checked.add(check);
              if (!check.getStateVars().isEmpty()) {
                var hasResetReaction =
                    check.getReactions().stream()
                        .anyMatch(
                            r ->
                                r.getTriggers().stream()
                                    .anyMatch(
                                        t ->
                                            (t instanceof BuiltinTriggerRef
                                                && ((BuiltinTriggerRef) t).getType()
                                                    == BuiltinTrigger.RESET)));
                if (!hasResetReaction) {
                  // Add state vars that are not self-resetting to the error
                  check.getStateVars().stream()
                      .filter(s -> !s.isReset())
                      .forEachOrdered(error::add);
                }
              }
              // continue with inner
              for (var innerInstance : allInstantiations(check)) {
                var next = (Reactor) innerInstance.getReactorClass();
                if (!checked.contains(next)) {
                  toCheck.push(next);
                }
              }
            }
            if (!error.isEmpty()) {
              error(
                  "This reactor contains state variables that are not reset upon mode entry: "
                      + error.stream()
                          .map(
                              e -> e.getName() + " in " + ASTUtils.getEnclosingReactor(e).getName())
                          .collect(Collectors.joining(", "))
                      + ".\n"
                      + "The state variables are neither marked for automatic reset nor have a"
                      + " dedicated reset reaction. It is unsafe to instantiate this reactor inside"
                      + " a mode entered with reset.",
                  m,
                  Literals.MODE__INSTANTIATIONS,
                  m.getInstantiations().indexOf(i));
            }
          }
        }
      }
    }
  }

  @Check(CheckType.FAST)
  public void checkStateResetWithoutInitialValue(StateVar state) {
    if (state.isReset() && (state.getInit() == null)) {
      error(
          "The state variable can not be automatically reset without an initial value.",
          state,
          Literals.STATE_VAR__RESET);
    }
  }

  @Check(CheckType.FAST)
  public void checkUnspecifiedTransitionType(Reaction reaction) {
    for (var effect : reaction.getEffects()) {
      var variable = effect.getVariable();
      if (variable instanceof Mode) {
        // The transition type is always set to default by Xtext.
        // Hence, check if there is an explicit node for the transition type in the AST.
        var transitionAssignment =
            NodeModelUtils.findNodesForFeature((EObject) effect, Literals.VAR_REF__TRANSITION);
        if (transitionAssignment.isEmpty()) { // Transition type not explicitly specified.
          var mode = (Mode) variable;
          // Check if reset or history transition would make a difference.
          var makesDifference =
              !mode.getStateVars().isEmpty()
                  || !mode.getTimers().isEmpty()
                  || !mode.getActions().isEmpty()
                  || mode.getConnections().stream().anyMatch(c -> c.getDelay() != null);
          if (!makesDifference && !mode.getInstantiations().isEmpty()) {
            // Also check instantiated reactors
            for (var i : mode.getInstantiations()) {
              var checked = new HashSet<Reactor>();
              var toCheck = new LinkedList<Reactor>();
              toCheck.add((Reactor) i.getReactorClass());
              while (!toCheck.isEmpty() && !makesDifference) {
                var check = toCheck.pop();
                checked.add(check);

                makesDifference |=
                    !check.getModes().isEmpty()
                        || !ASTUtils.allStateVars(check).isEmpty()
                        || !ASTUtils.allTimers(check).isEmpty()
                        || !ASTUtils.allActions(check).isEmpty()
                        || ASTUtils.allConnections(check).stream()
                            .anyMatch(c -> c.getDelay() != null);

                // continue with inner
                for (var innerInstance : ASTUtils.allInstantiations(check)) {
                  var next = (Reactor) innerInstance.getReactorClass();
                  if (!checked.contains(next)) {
                    toCheck.push(next);
                  }
                }
              }
            }
          }
          if (makesDifference) {
            warning(
                "You should specify a transition type! "
                    + "Reset and history transitions have different effects on this target mode. "
                    + "Currently, a reset type is implicitly assumed.",
                reaction,
                Literals.REACTION__EFFECTS,
                reaction.getEffects().indexOf(effect));
          }
        }
      }
    }
  }

  //////////////////////////////////////////////////////////////
  //// Public methods.

```

## checkName, checkExpressionIsTime (lines 1994-2080)

```java
  private void checkName(String name, EStructuralFeature feature) {

    // Raises an error if the string starts with two underscores.
    if (name.length() >= 2 && name.substring(0, 2).equals("__")) {
      error(UNDERSCORE_MESSAGE + name, feature);
    }

    if (this.target.isReservedIdent(name)) {
      error(RESERVED_MESSAGE + name, feature);
    }

    if (this.target == Target.TS) {
      // "actions" is a reserved word within a TS reaction
      if (name.equals("actions")) {
        error(ACTIONS_MESSAGE + name, feature);
      }
    }
  }

  /**
   * Check that the initializer is compatible with the type. Note that if the type is inferred it
   * will necessarily be compatible so this method is not harmful.
   */
  public void typeCheck(Initializer init, InferredType type, EStructuralFeature feature) {
    if (init == null) {
      return;
    }

    if (type.isTime) {
      checkExpressionIsTime(init.getExpr(), feature);
    }
  }

  private void checkExpressionIsTime(Expression value, EStructuralFeature feature) {
    if (value == null || value instanceof Time) {
      return;
    }

    if (value instanceof ParameterReference) {
      if (!ASTUtils.isOfTimeType(((ParameterReference) value).getParameter())
          && target.requiresTypes) {
        error("Referenced parameter is not of time type.", feature);
      }
      return;
    } else if (value instanceof Literal) {
      if (ASTUtils.isZero(((Literal) value).getLiteral())) {
        return;
      }
      if (ASTUtils.isInteger(((Literal) value).getLiteral())) {
        error("Missing time unit.", feature);
        return;
      }
    } else if (target == Target.CPP) {
      if (value instanceof ParenthesisListExpression) {
        final var exprs = ((ParenthesisListExpression) value).getItems();
        if (exprs.size() == 1) {
          checkExpressionIsTime(exprs.get(0), feature);
          return;
        }
      } else if (value instanceof BracedListExpression) {
        final var exprs = ((BracedListExpression) value).getItems();
        if (exprs.size() == 1) {
          checkExpressionIsTime(exprs.get(0), feature);
          return;
        }
      } else if (value instanceof CodeExpr) {
        // We leave checking of target code expressions to the target compiler
        return;
      }
    }

    // fallthrough
    error("Invalid time value.", feature);
  }

  /**
   * Return the number of main or federated reactors declared.
   *
   * @param iter An iterator over all objects in the resource.
   */
  private int countMainOrFederated(TreeIterator<EObject> iter) {
    int nMain = 0;
    while (iter.hasNext()) {
      EObject obj = iter.next();
      if (!(obj instanceof Reactor)) {
        continue;
      }
```

## messages (lines 2260-2300)

```java
          + "[0-9a-fA-F]{1,4}:((:[0-9a-fA-F]{1,4}){1,6})|"
          + ":((:[0-9a-fA-F]{1,4}){1,7}|:)|"
          + "fe80:(:[0-9a-fA-F]{0,4}){0,4}%[0-9a-zA-Z]{1,}|"
          + "::(ffff(:0{1,4}){0,1}:){0,1}"
          + IPV4_REGEX
          + "|"
          + "([0-9a-fA-F]{1,4}:){1,4}:"
          + IPV4_REGEX
          + "|"
          + "([0-9a-fA-F]{1,4}:){1,6}"
          + IPV4_REGEX
          + ")";

  private static String RESERVED_MESSAGE =
      "Reserved words in the target language are not allowed for objects (inputs, outputs, actions,"
          + " timers, parameters, state, reactor definitions, and reactor instantiation): ";

  private static final Set<String> GLOBAL_ATTRIBUTE_NAMES =
      Set.of("build_type", "logging", "timeout", "fast", "keepalive", "platform");

  private static List<String> SPACING_VIOLATION_POLICIES =
      List.of("defer", "drop", "replace", "update");

  private static String UNDERSCORE_MESSAGE =
      "Names of objects (inputs, outputs, actions, timers, parameters, "
          + "state, reactor definitions, and reactor instantiation) may not start with \"__\": ";

  private static String USERNAME_REGEX = "^[a-z_]([a-z0-9_-]{0,31}|[a-z0-9_-]{0,30}\\$)$";
}
```

## LFNamesAreUniqueValidationHelper.java

```java
package org.lflang.validation;


public class LFNamesAreUniqueValidationHelper extends NamesAreUniqueValidationHelper {

  /**
   * Lump all inputs, outputs, timers, actions, parameters, and instantiations in the same cluster
   * type. This ensures that names amongst them are checked for uniqueness.
   */
  @Override
  public EClass getAssociatedClusterType(EClass eClass) {
    if (LfPackage.Literals.INPUT == eClass
        || LfPackage.Literals.OUTPUT == eClass
        || LfPackage.Literals.TIMER == eClass
        || LfPackage.Literals.ACTION == eClass
        || LfPackage.Literals.PARAMETER == eClass
        || LfPackage.Literals.INSTANTIATION == eClass) {
      return LfPackage.Literals.VARIABLE;
    }
    return super.getAssociatedClusterType(eClass);
  }

  /** {@inheritDoc} */
  @Override
  @SuppressWarnings("deprecation")
  protected void checkDescriptionForDuplicatedName(
      IEObjectDescription description,
      Map<EClass, Map<QualifiedName, IEObjectDescription>> clusterTypeToName,
      ValidationMessageAcceptor acceptor) {
    // Special handling for value id in AttrParm
    if (description.getEClass() == LfPackage.eINSTANCE.getAttrParm()) {
      var param = (AttrParm) description.getEObjectOrProxy();
      var clusterType = getAssociatedClusterType(param.eClass());
      if (param.eContainer() instanceof Attribute attribute) {
        // Only check for duplicates in the same attribute
        for (int i = 0; i < attribute.getAttrParms().indexOf(param); i++) {
          var prev = attribute.getAttrParms().get(i);
          if (param.getName() == null
              ? param.getName() == prev.getName()
              : param.getName().equals(prev.getName())) {
            createDuplicateNameError(description, clusterType, acceptor);
            return;
          }
        }
      }
    } else {
      super.checkDescriptionForDuplicatedName(description, clusterTypeToName, acceptor);
    }
  }
}
```

## SupportedSerializers.java

```java
package org.lflang.federated.serialization;

/**
 * The supported serializers.
 *
 * @author Soroush Bateni
 * @ingroup Federated
 */
public enum SupportedSerializers {
  NATIVE("native"), // Dangerous: just copies the memory layout of the sender
  ROS2("ros2"),
  PROTO("proto"),
  CUSTOM("");

  private String serializer;

  SupportedSerializers(String serializer) {
    this.serializer = serializer;
  }

  public String getSerializer() {
    return serializer;
  }

  public void setSerializer(String serializer) {
    this.serializer = serializer;
  }

  public static SupportedSerializers fromCustomString(String serializer) {
    CUSTOM.setSerializer(serializer);
    return CUSTOM;
  }
}
```
