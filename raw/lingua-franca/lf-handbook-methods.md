# Methods

> Source: https://www.lf-lang.org/docs/writing-reactors/methods (source file docs/writing-reactors/methods in github.com/lf-lang/lf-lang.github.io, commit of 2026-11-13; target-specific code shown for target "c")
> Collected: 2026-12-02
> Published: Unknown

## Method Declaration

Sometimes logic needs to be shared between reactions. In this case, methods can be used to implement the shared logic, and these methods can then be called from reaction bodies. A method declaration has one of the forms:

```lf
  method <name>() {= ... =}
  method <name>():<type> {= ... =}
  method <name>(<argument_name>:<type>, ...) {= ... =}
  method <name>(<argument_name>:<type>, ...):<type> {= ... =}
```

The first form defines a method with no arguments and no return value. The second form defines a method with the return type `<type>` but no arguments. The third form defines a method with a comma-separated list of arguments given by their name and type, but without a return value. Finally, the fourth form is similar to the third, but adds a return type.

Methods are particularly useful in reactors that need to perform certain operations on state variables and/or parameters that are shared between reactions or that are too complex to be implemented in a single reaction. Analogous to class methods, methods in LF can access all state variables and parameters, and can be invoked from all reaction bodies or from other methods. Methods may also recursively invoke themselves. Consider the following example:

```lf
target C

main reactor Methods {
  state foo: int = 2

  method getFoo(): int {=
    return self->foo;
  =}

  method add(x: int) {=
    self->foo += x;
  =}

  reaction(startup) {=
    lf_print("Foo is initialized to %d", getFoo());
    add(40);
    lf_print("2 + 40 = %d", getFoo());
  =}
}
```

This reactor defines two methods `getFoo` and `add`.

The `getFoo` method receives no arguments and returns an integer (`int`)
indicating the current value of the `foo` state variable. The `add` method
returns nothing <ShowOnly c cpp inline>(`void`)</ ShowOnly> and receives one integer argument, which it uses to increment `foo`. Both
methods are visible in all reactions of the reactor. In this example, the
reaction to startup calls both methods in order to read and modify its state.
