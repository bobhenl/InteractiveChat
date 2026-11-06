#!/usr/bin/env bash
# HeartSMP tests. Runs common/src/test/java against a jar built by heartsmp-patch-build.sh, so the tests see the
# classes that would be deployed. A plain `mvn test` is not possible for the reason given in that script.
#
# Usage: heartsmp-test.sh <built jar>
# Needs: JAVA_HOME (JDK 25, paper-api class files), and in ~/.m2: paper-api 26.2 and JUnit 5.14.4.
set -euo pipefail

JAR="$1"
REPO="$(cd "$(dirname "$0")" && pwd)"
M2="${M2_REPO:-$HOME/.m2/repository}"
JAVA_BIN="${JAVA_HOME:?set JAVA_HOME}/bin"
WORK="$(mktemp -d)"
if command -v cygpath >/dev/null 2>&1; then
  WORK="$(cygpath -am "$WORK")"
  export MSYS_NO_PATHCONV=1
fi
trap 'rm -rf "$WORK"' EXIT

SEP=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=";";; esac
to_native() { if command -v cygpath >/dev/null 2>&1; then cygpath -am "$1"; else echo "$1"; fi; }
CP="$(to_native "$JAR")"
for dep in \
  io/papermc/paper/paper-api/26.2.build.121-stable/paper-api-26.2.build.121-stable.jar \
  com/google/guava/guava/33.5.0-jre/guava-33.5.0-jre.jar \
  net/kyori/adventure-api/5.2.0/adventure-api-5.2.0.jar \
  net/kyori/adventure-key/5.2.0/adventure-key-5.2.0.jar \
  net/kyori/examination-api/1.3.0/examination-api-1.3.0.jar \
  org/junit/jupiter/junit-jupiter-api/5.14.4/junit-jupiter-api-5.14.4.jar \
  org/junit/jupiter/junit-jupiter-engine/5.14.4/junit-jupiter-engine-5.14.4.jar \
  org/junit/platform/junit-platform-commons/1.14.4/junit-platform-commons-1.14.4.jar \
  org/junit/platform/junit-platform-engine/1.14.4/junit-platform-engine-1.14.4.jar \
  org/junit/platform/junit-platform-launcher/1.14.4/junit-platform-launcher-1.14.4.jar \
  org/opentest4j/opentest4j/1.3.0/opentest4j-1.3.0.jar \
  org/apiguardian/apiguardian-api/1.1.2/apiguardian-api-1.1.2.jar; do
  CP="$CP$SEP$(to_native "$M2/$dep")"
done

cd "$REPO/common/src/test/java"
for f in $(find . -name '*.java'); do
  mkdir -p "$WORK/src/$(dirname "$f")"
  sed -E 's/\bnet\.kyori\./com.loohp.interactivechat.libs.net.kyori./g' "$f" > "$WORK/src/$f"
done
TESTS=$(find . -name '*Test.java' | sed -e 's#^\./##' -e 's#\.java$##' -e 's#/#.#g')

mkdir -p "$WORK/classes"
"$JAVA_BIN/javac" -nowarn -encoding UTF-8 -proc:none -d "$WORK/classes" -cp "$CP" $(find "$WORK/src" -name '*.java')
"$JAVA_BIN/java" -cp "$(to_native "$WORK/classes")$SEP$CP" com.loohp.interactivechat.HeartsmpTestRunner $TESTS
