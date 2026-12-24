#!/usr/bin/env bash
# Desktop JDK 17 + JUnit jars, enough to compile and run the pure-Java core and its unit tests
# without the Android SDK. Usage: tools/analysis/setup-env.sh <work-dir>
set -euo pipefail
S=${1:?work dir}
mkdir -p "$S/jdk" "$S/lib"
if ! ls "$S"/jdk/jdk-17*/bin/javac >/dev/null 2>&1; then
  curl -sL -o "$S/jdk/jdk.tgz" "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
  tar xzf "$S/jdk/jdk.tgz" -C "$S/jdk" && rm "$S/jdk/jdk.tgz"
fi
[ -s "$S/lib/junit.jar" ]    || curl -sL -o "$S/lib/junit.jar"    https://repo1.maven.org/maven2/junit/junit/4.13.2/junit-4.13.2.jar
[ -s "$S/lib/hamcrest.jar" ] || curl -sL -o "$S/lib/hamcrest.jar" https://repo1.maven.org/maven2/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar
[ -s "$S/lib/json.jar" ]     || curl -sL -o "$S/lib/json.jar"     https://repo1.maven.org/maven2/org/json/json/20250517/json-20250517.jar
echo "JDK: $(ls -d "$S"/jdk/jdk-17*/bin | head -1)"
