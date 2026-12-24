#!/usr/bin/env bash
# Rebuild the floor plan of recorded sessions with the current core and print walls, objects,
# floor/ceiling and free-floor fraction; writes <work-dir>/diag_<name>.png (cell types + walls + path).
# Usage: tools/analysis/diag/run-diag.sh <work-dir> <fixtures-root> <name>...
#   <fixtures-root> holds sessions/<name>/{session.json,voxels.bin.gz}; the repo's own fixtures are
#   in app/src/test/resources.
set -euo pipefail
S=${1:?work dir}; FX=${2:?fixtures root}; shift 2
HERE=$(cd "$(dirname "$0")" && pwd); REPO=$(cd "$HERE/../../.." && pwd)
JB=$(ls -d "$S"/jdk/jdk-17*/bin | head -1); CP=$S/lib/junit.jar:$S/lib/hamcrest.jar:$S/lib/json.jar
rm -rf "$S/out" && mkdir -p "$S/out"
"$JB/javac" -nowarn -d "$S/out" -cp "$CP" "$REPO"/app/src/main/java/app/mapasenal/core/*.java \
  "$REPO"/app/src/test/java/app/mapasenal/core/*.java "$HERE/Diag.java" "$HERE/Frac.java" "$HERE/LF.java" 2>&1 | grep -v '^Note' || true
for n in "$@"; do
  echo "== $n"
  "$JB/java" -cp "$S/out:$FX:$CP" Diag "$n" "$S/diag_$n.png" | grep -v '^wall'
  "$JB/java" -cp "$S/out:$FX:$CP" Frac "$n"
done
