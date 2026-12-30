# Reflex game: physical actions bring the outside world into logical time

The program prompts at a random time. The player hits Enter. The program reports the response time. A key before the prompt is cheating.

## Source

- LF playground, `reflex-game/ReflexGame.lf` (Edward A. Lee, Marten Lohstroh):
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/reflex-game>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-reflex-game.md](../../../../../raw/lingua-franca/2026-12-19-playground-reflex-game.md)
- Lohstroh, Menard, Bateni, Lee, "Toward a Lingua Franca for Deterministic Concurrent Systems", ACM TECS 20(4), 2021, Sec. 3.6, Fig. 10 and 11: <https://dl.acm.org/doi/10.1145/3448128>.
  Local copy: [raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md](../../../../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md)
- Both follow the Esterel version of Berry and Gonthier (1992).
- Code: [ReflexGame.scala](ReflexGame.scala), test: [ReflexGameSuite.scala](../../../test/src/literature/reflex/ReflexGameSuite.scala)

## What it teaches

- A physical action gets its tag from the physical clock when it is scheduled. This is where the outside world enters logical time.
- A logical action gets its tag from the current tag plus a delay. `prompt` has a minimum delay `minTime` and a random extra delay.
- The response time is the difference of two logical times: the tag of the key minus the tag of the prompt.
- The reactors form a cycle (`g.another -> p.another`). It is not a causality loop: the `another` reaction only schedules an action, so the next prompt is at a later tag. See [../causality](../causality/README.md).
- A `shutdown` reaction reports the average when the program stops.

## Structure

```mermaid
flowchart LR
  subgraph ReflexGame
    subgraph p["p: RandomSource"]
      pS["startup: schedule prompt"]
      pA{{"logical action prompt, minDelay = minTime"}}
      pP["prompt: count, out"]
      pN["another: schedule prompt"]
      pS -.-> pA
      pN -.-> pA
      pA --> pP
    end
    subgraph u["u: User"]
      uK{{"physical action key"}}
      uR["key: out"]
      uK --> uR
    end
    subgraph g["g: GetUserInput"]
      gP["prompt: record tag"]
      gU["userResponse: measure or cheat"]
      gD["shutdown: average"]
    end
    pP -- "out to prompt" --> gP
    uR -- "out to userResponse" --> gU
    gU -- "another to another" --> pN
  end
  stdin(["stdin thread or test"]) -. "keyboard source or run.schedule" .-> uK
  gP --> glog(["g.log"])
  gU --> glog
  gD --> glog
```

## States of GetUserInput

```mermaid
stateDiagram-v2
  [*] --> Waiting
  Waiting --> Prompted: prompt, log "N. Hit Return or Enter!"
  Prompted --> Waiting: key, log response time, send another
  Waiting --> Stopped: key, log "YOU CHEATED!"
  Waiting --> Stopped: EOF
  Prompted --> Stopped: EOF
  Stopped --> [*]: shutdown, log average or "No attempts."
```

## Expected behaviour

The test reads `main.g.log` with `RunResult.valuesOf`.

| Test | Setup | Assertion |
| --- | --- | --- |
| cheating | prompt 2 to 3 s after startup, key at once | log is `YOU CHEATED!`, `No attempts.` |
| three rounds | prompts 100 to 200 ms after startup or response, a key every 400 ms, then EOF | 3 prompts and 3 responses |
| three rounds | each response | `Response time in milliseconds: d`, d = key tag - prompt tag, d > 0 |
| three rounds | last entry | `Average response time: (sum of d) / 3` |
| reproducible | seed 7, two runs | same tag of the first prompt |

## Why it is implemented this way

- The random generator is SplitMix64, a pure function; its seed is a field of the reactor state. The prompt tags are logical, so the same seed gives the same prompts. The test checks this.
- `ReflexGame(..., keys = Some(keyboard))`: the source of `key` is `keyboard`, a value that `ReflexGameMain.scala` gives. The reactor file is capture-checked and in safe mode, so it cannot touch threads or the console; the driver file can. The engine starts it with the reactor: a daemon thread reads the keyboard and calls `schedule` on its `PhysicalHandle`, which is safe to use from other threads.
- With `keys = None` (the default), the test schedules `g.u.key` from outside with `Running.schedule`.
- `Run.interactive` runs in real time with `keepalive`. An empty event queue does not end the program, because a key can still come.
- `GetUserInput` writes each message to a `log` output port; its bodies are pure. The test reads the trace. For a human player, `reflexMain` prints each `main.g.log` value when its tag commits, through the `watch` of `Run.interactive` (`reactors.zio.Runtime.Watch`): console output is the driver's job.
- The test timing margins are wide (a key every 400 ms, prompts at most 200 ms later). Under parallel test load, a key from the test thread arrived up to 100 ms late, and tighter margins were flaky.

## Deviations from the source

- The source seeds `rand()` with the current time. Here the seed is a parameter. `reflexMain` uses `System.nanoTime`.
- The source uses millisecond steps for the random delay. Here the delay has nanosecond steps.
- The source `User` reads the keyboard with `lf_async` inside a reaction. Here the thread of the `keyboard` source reads it, as the README of the playground and the TECS paper describe.
- The source prints the prompt in `RandomSource`. Here `GetUserInput` logs it, so all messages are on one port.
- The source checks `prompt_time == 0`. Here `promptTime` is an `Option`.

## How to run

```sh
./mill literature-zio.runMain literature.reflex.reflexMain
./mill literature-zio.test.testOnly literature.reflex.ReflexGameSuite
```
