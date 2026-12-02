# Scala 3 Reference: Experimental definitions, -experimental flag (excerpt)

> Source: https://github.com/scala/scala3/blob/main/docs/_docs/reference/other-new-features/experimental-defs.md (lines 300-330 only)
> Collected: 2026-12-02
> Published: Unknown

  @experimental /*@Test*/ def test2 = x
}

@experimental
class MyExperimentalTests {
  /*@Test*/ def test1 = x
  /*@Test*/ def test2 = x
}
```

</details>

## `-experimental` compiler flag

This flag enables the use of any experimental language feature in the project.
It does this by adding an `@experimental` annotation to all top-level definitions.
Hence, dependent projects also have to be experimental.
