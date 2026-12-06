# Upstream: command-line parameters, parameter, import and inheritance checks (excerpts)

> Source: https://github.com/lf-lang/lingua-franca/tree/f98cfbed83cb1b994aaadc414884198110c1b34a (core/.../validation/LFValidator.java, core/.../generator/c/CMainFunctionGenerator.java, core/.../ast/ASTUtils.java, core/src/integrationTest/.../CCliTest.java, test/C/src/CommandLineParam.lf, CommandLineDeadline.lf, CommandLineAction.lf, ParameterizedState.lf, ParentParamsAccessToChildInit.lf, ArrayAsParameter.lf, PreambleInherited.lf, DeadlineInherited.lf, ImportRenamed.lf, ImportedType.lf, Import.lf, test/Rust/src/InheritedReaction.lf) and https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/reactor_common.c
> Collected: 2026-12-06
> Published: lingua-franca commit f98cfbe (2026-11-25); reactor-c commit cce628a (2026-12-05)

- Note: verbatim excerpts from local checkouts. Used by features 030-inheritance, 031-parameters, 032-imports.

## LFValidator.checkImport / checkImportedReactor (lines 595-638)

```java
  @Check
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
```

## LFValidator.checkParameter (lines 807-877)

```java
  @Check(CheckType.FAST)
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
```

## LFValidator.checkReactor, superclasses (lines 1202-1262)

```java
    Set<Reactor> superClasses = ASTUtils.superClasses(reactor);
    if (superClasses == null) {
      error(
          "Problem with superclasses: Either they form a cycle or are not defined",
          Literals.REACTOR_DECL__NAME);
      // Continue checks, but without any superclasses.
      superClasses = new LinkedHashSet<>();
    }

    if (reactor.getHost() != null) {
      if (!reactor.isFederated()) {
        error(
            "Cannot assign a host to reactor '"
                + reactor.getName()
                + "' because it is not federated.",
            Literals.REACTOR__HOST);
      }
    }

    List<Variable> variables = new ArrayList<>();
    variables.addAll(reactor.getInputs());
    variables.addAll(reactor.getOutputs());
    variables.addAll(reactor.getActions());
    variables.addAll(reactor.getTimers());

    if (!reactor.getSuperClasses().isEmpty() && !target.supportsInheritance()) {
      error(
          "The " + target.getDisplayName() + " target does not support reactor inheritance.",
          Literals.REACTOR__SUPER_CLASSES);
    }

    // Perform checks on super classes.
    for (Reactor superClass : superClasses) {
      HashSet<Variable> conflicts = new HashSet<>();

      // Detect input conflicts
      checkConflict(superClass.getInputs(), reactor.getInputs(), variables, conflicts);
      // Detect output conflicts
      checkConflict(superClass.getOutputs(), reactor.getOutputs(), variables, conflicts);
      // Detect output conflicts
      checkConflict(superClass.getActions(), reactor.getActions(), variables, conflicts);
      // Detect conflicts
      for (Timer timer : superClass.getTimers()) {
        List<Variable> filteredVariables = new ArrayList<>(variables);
        filteredVariables.removeIf(it -> reactor.getTimers().contains(it));
        if (hasNameConflict(timer, filteredVariables)) {
          conflicts.add(timer);
        } else {
          variables.add(timer);
        }
      }

      // Report conflicts.
      if (conflicts.size() > 0) {
        List<String> names = new ArrayList<>();
        for (Variable it : conflicts) {
          names.add(it.getName());
        }
        error(
            String.format(
                "Cannot extend %s due to the following conflicts: %s.",
```

## ASTUtils.superClasses (lines 1764-1791)

```java
  /**
   * Return all the superclasses of the specified reactor in deepest-first order. For example, if A
   * extends B and C, and B and C both extend D, this will return the list [D, B, C, A]. Duplicates
   * are removed. If the specified reactor does not extend any other reactor, then return an empty
   * list. If a cycle is found, where X extends Y and Y extends X, or if a superclass is declared
   * that is not found, then return null.
   *
   * @param reactor The specified reactor.
   * @param extensions A set of reactors extending the specified reactor (used to detect circular
   *     extensions).
   */
  private static LinkedHashSet<Reactor> superClasses(Reactor reactor, Set<Reactor> extensions) {
    LinkedHashSet<Reactor> result = new LinkedHashSet<>();
    for (ReactorDecl superDecl : convertToEmptyListIfNull(reactor.getSuperClasses())) {
      Reactor r = toDefinition(superDecl);
      if (r == reactor || r == null) return null;
      // If r is in the extensions, then we have a circular inheritance structure.
      if (extensions.contains(r)) return null;
      extensions.add(r);
      LinkedHashSet<Reactor> baseExtends = superClasses(r, extensions);
      extensions.remove(r);
      if (baseExtends == null) return null;
      result.addAll(baseExtends);
      result.add(r);
    }
    return result;
  }

```

## ASTUtils.collectElements (lines 557-589)

```java
  public static <T extends EObject> List<T> collectElements(
      Reactor definition,
      EStructuralFeature feature,
      boolean includeSuperClasses,
      boolean includeModes) {
    List<T> result = new ArrayList<>();

    if (includeSuperClasses) {
      // Add elements of elements defined in superclasses.
      LinkedHashSet<Reactor> s = superClasses(definition);
      if (s != null) {
        for (Reactor superClass : s) {
          result.addAll((EList<T>) superClass.eGet(feature));
        }
      }
    }

    // Add elements of the current reactor.
    result.addAll((EList<T>) definition.eGet(feature));

    if (includeModes && reactorModeFeatureMap.containsKey(feature)) {
      var modeFeature = reactorModeFeatureMap.get(feature);
      // Add elements of elements defined in modes.
      for (Mode mode : includeSuperClasses ? allModes(definition) : definition.getModes()) {
        insertModeElementsAtTextualPosition(result, (EList<T>) mode.eGet(modeFeature), mode);
      }
    }

    return result;
  }

  /**
   * If a main or federated reactor has been declared, create a ReactorInstance for this top level.
```

## CMainFunctionGenerator: CLI parameters (lines 198-272)

```java
  private String generateCliGlobals() {
    if (cliParams.isEmpty()) {
      return "";
    }
    var code = new CodeBuilder();

    // Declare storage variables for each parameter.
    for (Parameter param : cliParams) {
      var name = param.getName();
      code.pr(cTypeFor(param) + " _lf_cli_" + name + ";");
      code.pr("bool _lf_cli_" + name + "_given = false;");
    }

    // Generate the parameter descriptor table.
    code.pr("lf_cli_param_t _lf_cli_params_table[] = {");
    code.indent();
    for (Parameter param : cliParams) {
      var name = param.getName();
      var isWidth = widthParams.contains(name);
      String description = descriptionFor(param);
      code.pr(
          "{\""
              + name
              + "\", "
              + cliTypeEnumFor(param)
              + ", &_lf_cli_"
              + name
              + ", &_lf_cli_"
              + name
              + "_given, \""
              + description
              + "\", "
              + isWidth
              + "},");
    }
    code.unindent();
    code.pr("};");
    return code.toString();
  }

  /** Supported scalar types for command-line overrides. */
  private static final Set<String> SUPPORTED_CLI_TYPES =
      Set.of("int", "double", "float", "bool", "string");

  /**
   * Collect main reactor parameters that can be overridden from the command line.
   * Supports time and stringparameters and scalar parameters of type int, double, float, and bool.
   */
  private void collectCliParameters() {
    if (mainReactor == null) {
      return;
    }
    // Embedded platforms have no command-line interface.
    if (targetConfig.isSet(PlatformProperty.INSTANCE)) {
      var platform = targetConfig.get(PlatformProperty.INSTANCE).platform();
      if (platform == Platform.ARDUINO
          || platform == Platform.ZEPHYR
          || platform == Platform.RP2040
          || platform == Platform.FLEXPRET) {
        return;
      }
    }
    for (Parameter param : ASTUtils.allParameters(mainReactor)) {
      if (ASTUtils.isOfTimeType(param)) {
        cliParams.add(param);
      } else if (param.getType() != null
          && !param.getType().isTime()
          && param.getType().getCStyleArraySpec() == null) {
        var baseType = ASTUtils.baseType(param.getType());
        if (SUPPORTED_CLI_TYPES.contains(baseType)) {
          cliParams.add(param);
        }
      }
    }
  }
```

## reactor-c core/reactor_common.c process_user_args (lines 1138-1228)

```c
int process_user_args(int argc, const char* argv[], int* newargc, const char** newargv) {
  *newargc = 0;
  newargv[(*newargc)++] = argv[0];
  for (int i = 1; i < argc; i++) {
    if (strcmp(argv[i], "--help") == 0 || strcmp(argv[i], "-h") == 0) {
      usage(argc, argv);
      return 1;
    }
    bool matched = false;
    for (int j = 0; j < _lf_cli_params_count; j++) {
      lf_cli_param_t* p = &_lf_cli_params[j];
      char option[256];
      snprintf(option, sizeof(option), "--%s", p->name);
      if (strcmp(argv[i], option) == 0) {
        matched = true;
        if (p->is_width) {
          fprintf(stderr, "Error: Command-line changes to multiport and bank widths"
                          " are not supported.\n"
                          "Change the width in the source code and recompile instead.\n");
          return 2;
        }
        if (p->type == CLI_TIME) {
          if (i + 2 >= argc) {
            fprintf(stderr, "Error: --%s needs a time value and units (e.g., --%s 500 msec).\n", p->name, p->name);
            return 2;
          }
          const char* time_str = argv[++i];
          const char* unit_str = argv[++i];
          if (lf_time_parse(time_str, unit_str, (interval_t*)p->value) != 0) {
            fprintf(stderr, "Error: invalid time value '%s %s' for --%s.\n", time_str, unit_str, p->name);
            return 2;
          }
          *p->given = true;
        } else {
          if (i + 1 >= argc) {
            fprintf(stderr, "Error: --%s needs a value.\n", p->name);
            return 2;
          }
          const char* val_str = argv[++i];
          char* end;
          switch (p->type) {
          case CLI_INT:
            *((int*)p->value) = atoi(val_str);
            break;
          case CLI_DOUBLE:
            *((double*)p->value) = strtod(val_str, &end);
            if (*end != '\0') {
              fprintf(stderr, "Error: invalid double value '%s' for --%s.\n", val_str, p->name);
              return 2;
            }
            break;
          case CLI_FLOAT:
            *((float*)p->value) = strtof(val_str, &end);
            if (*end != '\0') {
              fprintf(stderr, "Error: invalid float value '%s' for --%s.\n", val_str, p->name);
              return 2;
            }
            break;
          case CLI_BOOL:
            if (strcmp(val_str, "true") == 0 || strcmp(val_str, "1") == 0) {
              *((bool*)p->value) = true;
            } else if (strcmp(val_str, "false") == 0 || strcmp(val_str, "0") == 0) {
              *((bool*)p->value) = false;
            } else {
              fprintf(stderr, "Error: invalid bool value '%s' for --%s (expected true or false).\n", val_str, p->name);
              return 2;
            }
            break;
          case CLI_STRING:
            *((const char**)p->value) = val_str;
            break;
          default:
            break;
          }
          *p->given = true;
        }
        break;
      }
    }
    if (!matched) {
      newargv[(*newargc)++] = argv[i];
    }
  }
  return 0;
}

// Some options given in the target directive are provided here as
// default command-line options.
int default_argc = 0;
const char** default_argv = NULL;

```

## CCliTest.java (overrides used by the integration test)

```java
58:    cliArgs.set(List.of("--period", "500", "msec", "--expected", "11", "--value", "2.71828"));
71:    cliArgs.set(List.of("--min_delay", "10", "us", "--min_spacing", "100", "us"));
85:    cliArgs.set(
86:        List.of(
87:            "--execution_time",
90:            "--deadline_time",
93:            "--expect_violation",
108:    cliArgs.set(List.of("--value", "Goodbye!", "--use_default", "false"));
122:    cliArgs.set(
123:        List.of(
124:            "--execution_time",
127:            "--deadline_time",
130:            "--expect_violation",
```

## test/C/src/CommandLineParam.lf

```lf
// Test that main reactor parameters propagate to child reactor timers.
// Also tests command-line override of parameters.
// With a timeout of 5 sec and a period of 1 sec, expect 6 firings (at t=0,1,2,3,4,5).
// A JUnit integration test verifies CLI override with --period 500 msec --expected 11.
target C {
  timeout: 5 sec,
  fast: true
}

reactor Source(period: time = 1 sec, value: double = 3.14159) {
  timer t(0, period)
  output out: double
  state count: int = 0

  reaction(t) -> out {=
    self->count++;
    lf_set(out, self->value);
  =}

  reaction(shutdown) {=
    printf("Total firings: %d\n", self->count);
  =}
}

reactor Print(expected: int = 6, value: double = 3.14159) {
  input in: double
  state count: int = 0

  reaction(in) {=
    self->count++;
    printf("Received: %f at time %lld\n", in->value,
           (long long)(lf_time_logical_elapsed() / 1000000));
    if (in->value != self->value) {
      lf_print_error_and_exit("Expected %f but got %f.", self->value, in->value);
    }
  =}

  reaction(shutdown) {=
    if (self->count != self->expected) {
      lf_print_error_and_exit("Expected %d firings but got %d.", self->expected, self->count);
    }
    printf("SUCCESS: %d firings.\n", self->count);
  =}
}

main reactor CommandLineParam(period: time = 1 sec, expected: int = 6, value: double = 3.14159) {
  s = new Source(period=period, value=value)
  p = new Print(expected=expected, value=value)
  s.out -> p.in
}
```

## test/C/src/CommandLineDeadline.lf

```lf
// Test that main reactor parameters propagate to child reactor deadlines.
// Also tests command-line override of parameters.
// Default: execution_time=100ms, deadline_time=50ms -> violation occurs -> expect_violation=1.
// CLI test: --execution_time 10 msec --deadline_time 200 msec --expect_violation 0
//   -> no violation -> expect_violation=0.
target C

reactor Source(execution_time: time = 100 ms) {
  output out: int

  reaction(startup) -> out {=
    lf_sleep(self->execution_time);
    lf_set(out, 42);
  =}
}

reactor Print(deadline_time: time = 50 ms, expect_violation: int = 1) {
  input in: int
  state violation_detected: int = 0

  reaction(in) {=
    lf_print("No deadline violation.");
  =} deadline(deadline_time) {=
    self->violation_detected = 1;
    lf_print("Deadline violation detected.");
  =}

  reaction(shutdown) {=
    if (self->violation_detected != self->expect_violation) {
      lf_print_error_and_exit("Expected expect_violation=%d but got %d.",
          self->expect_violation, self->violation_detected);
    }
    printf("SUCCESS: expect_violation=%d, violation_detected=%d.\n",
           self->expect_violation, self->violation_detected);
  =}
}

main reactor CommandLineDeadline(
    execution_time: time = 100 ms,
    deadline_time: time = 50 ms,
    expect_violation: int = 1) {
  s = new Source(execution_time=execution_time)
  p = new Print(deadline_time=deadline_time, expect_violation=expect_violation)
  s.out -> p.in
}
```

## test/C/src/CommandLineAction.lf

```lf
target C {
  fast: true
}

main reactor(min_delay: time = 1 ns, min_spacing: time = 10 ns) {
  logical action a(min_delay, min_spacing)
  timer t(0, 1 ns)
  state count: int = 0

  reaction(t) -> a {=
    lf_schedule(a, 0);
  =}

  reaction(a) {=
    interval_t elapsed = lf_time_logical_elapsed();
    lf_print("Elapsed: " PRINTF_TIME ".\n", elapsed);
    interval_t expected = self->count++ * self->min_spacing + self->min_delay;
    if (elapsed != expected) {
      lf_print_error_and_exit("Expected " PRINTF_TIME " but got " PRINTF_TIME, expected, elapsed);
    }
    if (self->count == 10) {
      lf_request_stop();
    }
  =}

  reaction(shutdown) {=
    if (self->count != 10) {
      lf_print_error_and_exit("Expected 10 events but got %d", self->count);
    }
    lf_print("Test passed.\n");
  =}
}
```

## test/C/src/ParameterizedState.lf

```lf
target C

reactor Foo(bar: int = 42) {
  state baz = bar

  reaction(startup) {=
    printf("Baz: %d\n", self->baz);
  =}
}

main reactor {
  a = new Foo()
}
```

## test/C/src/ParentParamsAccessToChildInit.lf

```lf
target C

preamble {=
  extern int child_ids[10];
=}

reactor Child(bank_index: int = 0, parent_index: int = 0, value: int = 0) {
  preamble {=
    int child_ids[10] = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
  =}

  reaction(startup) {=
    printf("Child bank_index:%d parent_index:%d value:%d\n", self->bank_index, self->parent_index, self->value);
  =}
}

reactor Parent(bank_index: int = 0, n_parents: int = 0, n_children: int = 1) {
  c = new[n_children] Child(
      parent_index=bank_index,
      value = {=
        child_ids[(self->bank_index * self->n_children + bank_index) % (sizeof(child_ids) / sizeof(*child_ids))]
      =})

  reaction(startup) {=
    printf("Parent[%d/%d] bank_index:%d\n", self->bank_index + 1, self->n_parents, self->bank_index);
  =}
}

main reactor ParentParamsAccessToChildInit(n_parents: int = 2, per_parent_n_children: int = 3) {
  p = new[n_parents] Parent(n_parents=n_parents, n_children=per_parent_n_children)
}
```

## test/C/src/ArrayAsParameter.lf

```lf
// Source has an array as a parameter, the elements of which it passes to Print. The length of the
// array has to also be a parameter because C arrays do not encode their own length.
target C

reactor Source(sequence: int[] = {0, 1, 2}, n_sequence: int = 3) {
  output out: int
  state count: int = 0
  logical action next

  reaction(startup, next) -> out, next {=
    lf_set(out, self->sequence[self->count]);
    self->count++;
    if (self->count < self->n_sequence) {
      lf_schedule(next, 0);
    }
  =}
}

reactor Print {
  input in: int
  state count: int = 1
  state received: int = 0

  reaction(in) {=
    self->received++;
    printf("Received: %d\n", in->value);
    if (in->value != self->count) {
      printf("ERROR: Expected %d.\n", self->count);
      exit(1);
    }
    self->count++;
  =}

  reaction(shutdown) {=
    if (self->received == 0) {
      printf("ERROR: Final reactor received no data.\n");
      exit(3);
    }
  =}
}

main reactor ArrayAsParameter {
  s = new Source(sequence = {1, 2, 3, 4}, n_sequence=4)
  p = new Print()
  s.out -> p.in
}
```

## test/C/src/PreambleInherited.lf

```lf
/** Check that preamble is inherited. Success is just compiling and running. */
target C

reactor A {
  preamble {=
    #define FOO 2
  =}

  reaction(startup) {=
    printf("FOO: %d\n", FOO);
  =}
}

reactor B extends A {
  reaction(startup) {=
    printf("FOO 2: %d\n", FOO);
  =}
}

main reactor {
  b = new B()
}
```

## test/C/src/DeadlineInherited.lf

```lf
// Test to verify that deadline priority are inherited
target C {
  timeout: 1 sec,
  single-threaded: true
}

preamble {=
  extern int global_cnt;
=}

reactor NoDeadline {
  preamble {=
    int global_cnt = 0;
  =}
  timer t(0 msec, 100 msec)

  reaction(t) {=
    global_cnt++;
  =}
}

reactor WithDeadline {
  timer t(0 msec, 100 msec)

  reaction(t) {=  =}

  reaction(t) {=
    if (global_cnt != 0) {
      lf_print_error_and_exit("Deadline reaction was not executed first. cnt=%i", global_cnt);
    }
    global_cnt--;
  =} deadline(100 sec) {=  =}
}

main reactor {
  a = new NoDeadline()
  b = new WithDeadline()
}
```

## test/Rust/src/InheritedReaction.lf

```lf
target Rust

reactor A {
  input a: u32
  output out: u32

  reaction(a) -> out {=
    ctx.set(out, ctx.get(a).unwrap());
  =}
}

reactor B extends A {
  input b: u32

  reaction(a, b) -> out {=
    match ctx.get(out) {
      Some(output) => {
        assert_eq!(output, 3, "FAILURE: Expected inherited reaction to set out to 3 before B runs");
        println!("The Expected output is 3: {}", output);
      }
      None => {
        panic!("FAILURE: Inherited action not ran");
      }
    }
    ctx.set(out, ctx.get(a).unwrap() + ctx.get(b).unwrap());

    match ctx.get(out) {
      Some(output) => {
        assert_eq!(output, 5, "FAILURE: Expected combined output to be 5 after B runs");
        println!("The output is: {}", output);
      }
      None => {
        panic!("FAILURE: No output set");
      }
    }
  =}
}

main reactor {
  b = new B()

  reaction(startup) -> b.b, b.a {=
    ctx.set(b__b, 2);
    ctx.set(b__a, 3);
  =}
}
```

## test/C/src/ImportRenamed.lf

```lf
// This tests the ability to import a reactor definition that itself imports a reactor definition.
target C

import Imported as X from "lib/Imported.lf"
import Imported as Y from "lib/Imported.lf"
import ImportedAgain as Z from "lib/ImportedAgain.lf"

main reactor {
  timer t
  a = new X()
  b = new Y()
  c = new Z()

  reaction(t) -> a.x {=
    lf_set(a.x, 42);
  =}
}
```

## test/C/src/ImportedType.lf

```lf
target C

import Imported from "lib/Imported.lf"

reactor Test {
  state s: foo_t

  reaction(startup) {=
    self->s.foo = 42;
    lf_print("s.foo is %f", self->s.foo);
  =}
}

main reactor {
  state s: foo_t

  a = new Imported()
  b = new Test()

  reaction(startup) {=
    self->s.foo = 42;
    lf_print("s.foo is %f", self->s.foo);
  =}
}
```

## test/C/src/Import.lf

```lf
// This tests the ability to import a reactor definition that itself imports a reactor definition.
target C

import Imported from "lib/Imported.lf"

main reactor Import {
  timer t
  a = new Imported()

  reaction(t) -> a.x {=
    lf_set(a.x, 42);
  =}
}
```
