#!/usr/bin/env bash
# Usage: run.sh <scala-version> <probe.scala> [extra scalac options]
# Compiles Prelude.scala, then the probe against it (separate runs, as the module and its users),
# with `-experimental`. Prints the compiler output of the probe. Needs coursier (`cs`).
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
v=$1; f=$2; shift 2
repo=https://repo.scala-lang.org/artifactory/maven-nightlies
out=${PROBE_OUT:-/tmp/capports-probes}/$v
mkdir -p "$out/prelude" "$out/probe"
lib=$(cs fetch -q -r "$repo" "org.scala-lang:scala3-library_3:$v" --classpath 2>/dev/null)
scalac() { cs launch -q -r "$repo" "org.scala-lang:scala3-compiler_3:$v" -M dotty.tools.dotc.Main -- "$@"; }
opts=(-experimental -color:never "$@")
if [[ ! -f "$out/prelude/.done" || "$dir/Prelude.scala" -nt "$out/prelude/.done" ]]; then
  scalac -classpath "$lib" -d "$out/prelude" "${opts[@]}" "$dir/Prelude.scala" 2>&1 | grep -v -E '^WARNING|Ignoring mirrors'  || true
  touch "$out/prelude/.done"
fi
scalac -classpath "$lib:$out/prelude" -d "$out/probe" "${opts[@]}" "$dir/$f" 2>&1 |
  grep -v -E '^WARNING|Ignoring mirrors' | sed "s|$dir/||" || true
