# Skill: Share a Scala Reproducer

> Sources: first-hand, filing zio/zio-blocks#2039, 2026-12-02; Scastie source (`scalacenter/scastie`, `api/.../Inputs.scala`, `ScalaTarget.scala`, `ApiModels.scala`), 2026-12-02
> Raw: none (first-hand procedure; Scastie source read on GitHub, not saved)

## Overview

How to give an upstream bug report a reproducer that maintainers can run at once: a scala-cli
file in the issue and the same program as a Scastie snippet. Used for
[ZIO Blocks](../scala/zio-blocks.md) issue #2039.

## Procedure

1. Write one file, `Repro.scala`, with `//> using scala` and `//> using dep` directives. It must
   end by itself: no `sys.exit` (Scastie's sbt traps it), and put any helper thread that can
   block forever on a daemon thread. Keep the run under about 25 s (Scastie stops at 30 s).
2. Run it: `scala-cli run Repro.scala`. Paste the real output into the issue.
3. Save the same program to Scastie with the REST API (no login; the snippet is anonymous):
   `POST https://scastie.scala-lang.org/api/save`, `Content-Type: application/json`. The answer
   is `{"base64UUID": "<id>", "user": null}`; the link is `https://scastie.scala-lang.org/<id>`.
   Saving also runs the program.
4. Check the run: `GET https://scastie.scala-lang.org/api/snippets/<id>` gives `inputs` and
   `progresses`. `progresses` is empty until the run ends (about 1 minute); then read
   `userOutput.line`, `compilationInfos`, `isTimeout`.

The body is circe-derived: a sealed trait is an object with one key, the case class name. sbt
input (works; remove the `//> using` lines from the code):

```json
{"SbtInputs": {"isWorksheetMode": false, "code": "...",
  "target": {"Scala3": {"scalaVersion": "3.3.7"}},
  "libraries": [{"groupId": "dev.zio", "artifact": "zio-blocks-async",
    "target": {"Scala3": {"scalaVersion": "3.3.7"}}, "version": "0.0.56", "isAutoResolve": false}],
  "librariesFromList": [], "sbtConfigExtra": "", "sbtConfigSaved": null,
  "sbtPluginsConfigExtra": "", "sbtPluginsConfigSaved": null,
  "isShowingInUserProfile": false, "forked": null}}
```

Scala-CLI input (code keeps its directives):
`{"ScalaCliInputs": {"isWorksheetMode": false, "code": "...", "target": {"scalaVersion": "3.10.1"},
"isShowingInUserProfile": false, "forked": null, "libraries": []}}`.

## Gotchas

- A flat body (without the `SbtInputs` key) fails with HTTP 400 "JSON decoding to CNil should
  never happen".
- The Scala-CLI target with Scala 3.10.1 ended with "Build Server Timeout Exception". The sbt
  target with Scala 3.3.7 worked. Prefer an artifact built for Scala 3.3 LTS when one exists.
- `curl` may be blocked by a local hook; Python `urllib` with a generic User-Agent works.

## See Also

- [ZIO Blocks](../scala/zio-blocks.md)
