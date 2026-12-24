#!/usr/bin/env bash
# Compile app.mapasenal.core and its unit tests with the JDK from setup-env.sh and run every *Test.
# Usage: tools/analysis/run-core-tests.sh <work-dir> [extra .java files to compile too]
set -euo pipefail
S=${1:?work dir}; shift
REPO=$(cd "$(dirname "$0")/../.." && pwd)
JB=$(ls -d "$S"/jdk/jdk-17*/bin | head -1)
CP=$S/lib/junit.jar:$S/lib/hamcrest.jar:$S/lib/json.jar
cd "$REPO"
rm -rf "$S/out" && mkdir -p "$S/out"
"$JB/javac" -nowarn -d "$S/out" -cp "$CP" app/src/main/java/app/mapasenal/core/*.java \
  app/src/test/java/app/mapasenal/core/*.java "$@" 2>&1 | grep -v '^Note' || true
classes=$(cd app/src/test/java && ls app/mapasenal/core/*Test.java | sed 's#/#.#g;s#\.java$##')
"$JB/java" -cp "$S/out:app/src/test/resources:$CP" org.junit.runner.JUnitCore $classes 2>&1 | grep -v '^\s*at ' | tail -25
