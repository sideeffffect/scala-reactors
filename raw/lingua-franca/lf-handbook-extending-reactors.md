# Extending Reactors

> Source: https://www.lf-lang.org/docs/writing-reactors/extending-reactors (source file docs/writing-reactors/extending-reactors in github.com/lf-lang/lf-lang.github.io, commit of 2026-11-13; target-specific code shown for target "c")
> Collected: 2026-12-02
> Published: Unknown

## Extending a Base Reactor

Lingua Franca supports defining a reactor class as an extension (or subclass), as in the following example:

```lf
target C;
reactor A {
  input a:int;
  output out:int;
  reaction(a) -> out {=
    lf_set(out, a->value);
  =}
}
reactor B extends A {
  input b:int;
  reaction(a, b) -> out {=
    lf_set(out, a->value + b->value);
  =}
}
```

[diagram omitted]

Here, the base class `A` has a single output that it writes to in reaction to an input. The subclass inherits the input, the output, and the reaction of `A`, and adds its own input `b` and reaction. When an input event `a` arrives, both reactions will be invoked, but, once again, in a well-defined order. The reactions of the base class are invoked before those of the derived class. So in this case, `B` will overwrite the output produced by `A`.

One limitation is that a subclass cannot have ports, actions, or state variables with the same names as those in the base class. The names must be unique.

A subclass can extend more than one base class by just providing a comma-separated list of base classes. If reactions in multiple base classes are triggered at the same tag, they will be invoked in the same order that they appear in the comma-separated list.
