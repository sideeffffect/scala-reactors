# Heartbeat Bully: leader election with modes, banks and multiports

Four nodes elect a primary. The primary sends heartbeats. When it fails, the highest live node
becomes the new primary.

## Source

- LF playground `leader-election/HeartbeatBully.lf` (Edward A. Lee, Marjan Sirjani),
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/leader-election>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-heartbeat-bully.md](../../../../../raw/lingua-franca/2026-12-19-playground-heartbeat-bully.md)
- Johansson, Rågberger, Papadopoulos, Nolte: "Heartbeat Bully: Failure Detection and Redundancy
  Role Selection for Network-Centric Controller", IECON 2020,
  <https://doi.org/10.1109/IECON43393.2020.9254494>. The LF program cites this protocol.
- Garcia-Molina: "Elections in a Distributed Computing System", IEEE Trans. Computers C-31(1), 1982.
  The bully algorithm: the live node with the highest id wins.
- Code: [HeartbeatBully.scala](HeartbeatBully.scala), test: [HeartbeatBullySuite.scala](../../../test/src/literature/bully/HeartbeatBullySuite.scala)

## What it teaches

- **Modes**: a node is `idle`, `backup`, `primary`, `failed` or `prospect`. Each mode has its own
  timers and reactions. A `reset` transition restarts the timers of the new mode.
- **Banks and multiports**: `bank(4)` makes 4 nodes. Each node has a multiport `in` and `out` of width 4.
- **Interleaved connection**: `out(i)` of node `j` goes to `in(j)` of node `i`. So every node can
  send to every node.
- **Logical delay**: each message arrives one period (`after = period`) later. This models the
  network and breaks the zero-delay cycle.
- **Determinism**: all backups miss the same heartbeats at the same tags. So all of them bid at the
  same tag. A node with a higher id answers "sorry" to a lower one. The node that gets no sorry wins.

## Structure

```mermaid
flowchart LR
  subgraph HeartbeatBully ["HeartbeatBully: bank of 4 Node, all-to-all, after = period (1 s)"]
    n0["nodes(0)"]
    n1["nodes(1)"]
    n2["nodes(2)"]
    n3["nodes(3)"]
    n0 <-->|Message| n1
    n0 <-->|Message| n2
    n0 <-->|Message| n3
    n1 <-->|Message| n2
    n1 <-->|Message| n3
    n2 <-->|Message| n3
  end
  n0 -- "log" --> lg(["nodes(i).log"])
```

Each arrow is two channels, one per direction. The self channels `out(i)` to `in(i)` also exist.
A node ignores its own messages.

## Modes of one node

```mermaid
stateDiagram-v2
  [*] --> idle
  idle --> primary: startup, highest index
  idle --> backup: startup, other index
  backup --> prospect: more than 2 heartbeats missed
  backup --> prospect: reveal from lower id (send sorry)
  prospect --> primary: no sorry after 2 periods
  prospect --> backup: sorry received
  primary --> failed: after 3 heartbeats
  failed --> [*]
```

`prospect` sends `Reveal` to every higher node and schedules `waitForSorry` 2 periods later.
The reveal takes one period to arrive, and a sorry one more.

## Expected behaviour

The test runs `HeartbeatBully()` (4 nodes, period 1 s) in fast mode for 30 s.

| Tag | Event |
|---|---|
| `(0 s, 0)` | `start node 0` … `start node 3` |
| `(0 s, 1)`, 1 s, 2 s | `primary 3 sends heartbeat` |
| 3 s | `primary 3 fails` |
| `(6 s, 1)` | nodes 0, 1, 2 are prospects |
| `(8 s, 1)`, 9 s, 10 s; 11 s | primary 2 sends 3 heartbeats; fails |
| `(14 s, 1)` | nodes 0, 1 are prospects |
| `(16 s, 1)`, 17 s, 18 s; 19 s | primary 1 sends 3 heartbeats; fails |
| `(22 s, 1)` | node 0 is a prospect |
| `(24 s, 1)`, 25 s, 26 s; 27 s | primary 0 sends 3 heartbeats; fails |

- The mode switch takes one microstep, so a new primary starts at microstep 1.
- A new primary comes 2 periods after the bid, and 5 periods after the old primary failed.
- Each heartbeat of primary `p` is heard by the `p` lower nodes, one period after it is sent.
  The higher nodes have failed.

## Why it is implemented this way

- `Run.fast`: no reaction uses physical time. Fast mode runs 30 s of logical time at once, and the
  trace is the same each run.
- `inMode(m) { ... }` holds the timers and reactions of a mode. `.effects(primary.reset)` is LF
  `-> reset(Primary)`.
- `in.presentChannels` gives the channels with a message at this tag.
- The helper `send(to, kind)(using Ctx[out.Key])` writes a channel of `out`, so only a reaction
  that declares `out` can call it. `Kind` `derives CanEqual`, for `==` under `strictEquality`.
- `reaction(waitForSorry).uses(in)` reads `in` without being triggered by it. A sorry always
  arrives at the same tag as `waitForSorry`, so the reaction sees it.
- Each node writes to a `log` output port, not to `println`. The test collects all `.log` writes
  from `RunResult.trace`.

## Deviations from the source

- The playground program is `federated`: each node is a federate. Here `link` (federation) does not
  support banks. So this is a plain bank in one program, run in fast mode. The logic is the same.
- The source's prospect `in` reaction reads each channel without a presence check. Here it reads
  only `presentChannels`.
- The source reports "Multiple primaries detected" in the backup. This code does not check it.
- The log strings are shorter than the source's `lf_print` messages.

## How to run

```sh
./mill literature-zio.runMain literature.bully.bullyMain
./mill literature-zio.test.testOnly literature.bully.HeartbeatBullySuite
```
