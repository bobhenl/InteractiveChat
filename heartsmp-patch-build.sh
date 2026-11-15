#!/usr/bin/env bash
# HeartSMP patch build.
#
# A full `mvn package` of this repo needs CraftBukkit/Spigot server jars for ~20 NMS modules that are not on
# any public Maven repository (BuildTools-only), so instead this script:
#   1. takes the official upstream jar of the same version (2026.1.3.0) as the base,
#   2. copies the source files changed on this branch, rewriting imports to the shaded package names the
#      upstream maven-shade config uses (see <relocations> in common/pom.xml),
#   3. compiles them with javac --release 8 (same target as upstream) against the base jar,
#   4. replaces those classes in a copy of the base jar and bumps the version strings in the resources
#      (what Maven resource filtering of ${project.version} would have produced).
#
# Usage: heartsmp-patch-build.sh <upstream InteractiveChat-2026.1.3.0 jar> <output jar>
# Needs: JAVA_HOME (JDK 17+), unzip, zip-capable `jar` tool, and in ~/.m2: paper-api 26.2, bungeecord-chat,
# bungeecord-serializer, gson (bungee's ComponentSerializer, server classpath), guava, adventure-api/key 5.2.0, examination-api, ProtocolLib 5.3.0 (compile-only, for API signatures).
set -euo pipefail

BASE_JAR="$1"
OUT_JAR="$2"
BASE_VERSION="2026.1.3.0"
NEW_VERSION="2026.1.3.0-heartsmp7"
REPO="$(cd "$(dirname "$0")" && pwd)"
M2="${M2_REPO:-$HOME/.m2/repository}"
JAVA_BIN="${JAVA_HOME:?set JAVA_HOME}/bin"
WORK="$(mktemp -d)"
if command -v cygpath >/dev/null 2>&1; then
  # Git Bash / MSYS: use mixed (C:/...) paths everywhere and disable MSYS argument path mangling,
  # which otherwise rewrites the ";"-separated javac classpath.
  WORK="$(cygpath -am "$WORK")"
  export MSYS_NO_PATHCONV=1
fi
trap 'rm -rf "$WORK"' EXIT

CHANGED=(
  common/src/main/java/com/loohp/interactivechat/Commands.java
  common/src/main/java/com/loohp/interactivechat/config/ConfigManager.java
  common/src/main/java/com/loohp/interactivechat/objectholders/AsyncChatSendingExecutor.java
  common/src/main/java/com/loohp/interactivechat/listeners/packet/MessagePacketHandler.java
  common/src/main/java/com/loohp/interactivechat/listeners/packet/listeners/OutMessagePacket.java
  common/src/main/java/com/loohp/interactivechat/listeners/packet/listeners/UnchangedMessageFastPath.java
  common/src/main/java/com/loohp/interactivechat/modules/HoverableItemDisplay.java
  common/src/main/java/com/loohp/interactivechat/modules/PlayernameDisplay.java
  common/src/main/java/com/loohp/interactivechat/modules/ProcessExternalMessage.java
  common/src/main/java/com/loohp/interactivechat/objectholders/LazyHoverItemStore.java
  common/src/main/java/com/loohp/interactivechat/objectholders/ModernChatCompletionTask.java
  common/src/main/java/com/loohp/interactivechat/platform/protocollib/ProtocolLibOutMessagePacketHelper.java
  common/src/main/java/com/loohp/interactivechat/updater/Version.java
  common/src/main/java/com/loohp/interactivechat/utils/ChatColorUtils.java
  common/src/main/java/com/loohp/interactivechat/utils/ChatComponentType.java
  common/src/main/java/com/loohp/interactivechat/utils/ComponentConversionCache.java
  common/src/main/java/com/loohp/interactivechat/utils/ComponentReplacing.java
  common/src/main/java/com/loohp/interactivechat/utils/RegexCache.java
)

mkdir -p "$WORK/src" "$WORK/classes" "$WORK/res"
for f in "${CHANGED[@]}"; do
  mkdir -p "$WORK/src/$(dirname "$f")"
  sed -E \
    -e 's/\bnet\.kyori\./com.loohp.interactivechat.libs.net.kyori./g' \
    -e 's/\bcom\.loohp\.platformscheduler\./com.loohp.interactivechat.libs.com.loohp.platformscheduler./g' \
    -e 's/\bcom\.cryptomorin\.xseries\./com.loohp.interactivechat.libs.com.cryptomorin.xseries./g' \
    -e 's/\bcom\.google\.gson\./com.loohp.interactivechat.libs.com.google.gson./g' \
    -e 's/\borg\.apache\.commons\.(text|lang3|io|compress)\./com.loohp.interactivechat.libs.org.apache.commons.\1./g' \
    -e 's/\borg\.json\.simple\./com.loohp.interactivechat.libs.org.json.simple./g' \
    -e 's/\borg\.simpleyaml\./com.loohp.interactivechat.libs.org.simpleyaml./g' \
    -e 's/\borg\.yaml\.snakeyaml\./com.loohp.interactivechat.libs.org.yaml.snakeyaml./g' \
    -e 's/\bnet\.querz\./com.loohp.interactivechat.libs.net.querz./g' \
    "$REPO/$f" > "$WORK/src/$f"
done

SEP=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=";";; esac
to_native() { if command -v cygpath >/dev/null 2>&1; then cygpath -am "$1"; else echo "$1"; fi; }
CP="$(to_native "$BASE_JAR")"
for dep in \
  io/papermc/paper/paper-api/26.2.build.121-stable/paper-api-26.2.build.121-stable.jar \
  net/md-5/bungeecord-chat/1.21-R0.4-SNAPSHOT/bungeecord-chat-1.21-R0.4-SNAPSHOT.jar \
  net/md-5/bungeecord-serializer/1.21-R0.4-SNAPSHOT/bungeecord-serializer-1.21-R0.4-SNAPSHOT.jar \
  com/google/code/gson/gson/2.11.0/gson-2.11.0.jar \
  com/google/guava/guava/33.5.0-jre/guava-33.5.0-jre.jar \
  net/kyori/adventure-api/5.2.0/adventure-api-5.2.0.jar \
  net/kyori/adventure-key/5.2.0/adventure-key-5.2.0.jar \
  net/kyori/examination-api/1.3.0/examination-api-1.3.0.jar \
  com/comphenix/protocol/ProtocolLib/5.3.0/ProtocolLib-5.3.0.jar; do
  CP="$CP$SEP$(to_native "$M2/$dep")"
done

"$JAVA_BIN/javac" --release 8 -nowarn -encoding UTF-8 -proc:none -d "$WORK/classes" -cp "$CP" $(find "$WORK/src" -name '*.java')

# Safety check: no un-relocated references may leak into the compiled classes.
if "$JAVA_BIN/javap" -v $(find "$WORK/classes" -name '*.class') | grep -E 'net/kyori|com/google/gson|com/loohp/platformscheduler' | grep -v 'interactivechat/libs' ; then
  echo "Un-relocated reference found, aborting" >&2; exit 1
fi

cp "$BASE_JAR" "$OUT_JAR"
for r in plugin.yml bungee.yml velocity-plugin.json config_proxy.yml; do
  unzip -p "$BASE_JAR" "$r" | sed "s/$BASE_VERSION/$NEW_VERSION/" > "$WORK/res/$r"
done
# config.yml comes from this repo (it has the HeartSMP settings), filtered like Maven would.
tr -d '\r' < "$REPO/common/src/main/resources/config.yml" | sed 's/\${project\.version}/'"$NEW_VERSION"'/' > "$WORK/res/config.yml"
"$JAVA_BIN/jar" uf "$(to_native "$OUT_JAR")" -C "$(to_native "$WORK/classes")" . -C "$(to_native "$WORK/res")" .
echo "Built $OUT_JAR"
