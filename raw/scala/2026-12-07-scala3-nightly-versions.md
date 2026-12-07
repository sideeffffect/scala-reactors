# Scala 3 nightly versions and how to use them

> Source: https://repo.scala-lang.org/artifactory/maven-nightlies/org/scala-lang/scala3-compiler_3/maven-metadata.xml
> Collected: 2026-12-07
> Published: 2026-12-07 (lastUpdated 20261207041133)

## maven-metadata.xml (excerpt)
```
    <latest>3.11.0-RC1-bin-20261207-def595b-NIGHTLY</latest>
    <release>3.11.0-RC1-bin-20261207-def595b-NIGHTLY</release>
    <lastUpdated>20261207041133</lastUpdated>
<version>3.11.0-RC1-bin-20261129-b103155-NIGHTLY</version>
<version>3.11.0-RC1-bin-20261201-a98892d-NIGHTLY</version>
<version>3.11.0-RC1-bin-20261202-f4a7917-NIGHTLY</version>
<version>3.11.0-RC1-bin-20261205-def595b-NIGHTLY</version>
<version>3.11.0-RC1-bin-20261207-def595b-NIGHTLY</version>
<version>3.11.0-RC1-bin-20261207-def595b-NIGHTLY</version>
```

## Maven Central check (2026-12-07)

- https://repo1.maven.org/maven2/org/scala-lang/scala3-compiler_3/3.11.0-RC1-bin-20261207-def595b-NIGHTLY/ returns HTTP 404: nightlies are NOT on Maven Central.
- Maven Central `<latest>` for scala3-compiler_3 is 3.10.2-RC2.

## Scala CLI usage (from scala3 docs/_docs/reference/experimental/capture-checking/how-to-use.md, main)

```bash
scala -S 3.nightly -language:experimental.captureChecking
```
```scala
//> using scala 3.nightly
import language.experimental.captureChecking
```

## Mill usage (Mill docs example example/scalalib/dependencies/5-repository-config/build.mill uses `def repositories = Seq("...")`)

```scala
def scalaVersion = "3.11.0-RC1-bin-20261207-def595b-NIGHTLY"
def repositories = Seq("https://repo.scala-lang.org/artifactory/maven-nightlies")
```
