#!/usr/bin/env bash
# Generates one project with a kmpli binary, checks it for upstream leftovers, then builds it.
#
#   scripts/build-generated.sh BINARY KIND
#
# KIND is a template id, or "platforms" for a project from kmp.jetbrains.com.
set -euo pipefail

bin="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
kind=${2:?usage: build-generated.sh BINARY KIND}
scripts="$(cd "$(dirname "$0")" && pwd)"
work=$(mktemp -d)
cd "$work"

# A space in the name and an underscore in the package ID exercise every derived identifier.
name="Upstream Check"
pid="org.upstream.check_app"

if [ "$kind" = platforms ]; then
  "$bin" --name="$name" --pid="$pid" --platforms="android,ios(swiftui),desktop,web,server" --include-tests
else
  "$bin" --name="$name" --pid="$pid" --template="$kind"
fi
"$scripts/check-generated.sh" "$name"

cd "$name"
case "$kind" in
  library) ./gradlew --no-daemon --stacktrace help :library:compileKotlinJvm ;;
  shared-ui | native-ui) ./gradlew --no-daemon --stacktrace help :desktopApp:assemble ;;
  *-toolchain) ./kotlin build -m desktopApp ;;
  platforms)
    # The generator ships local.properties with an empty sdk.dir, which hides ANDROID_HOME.
    rm -f local.properties
    ./gradlew --no-daemon --stacktrace help compileKotlinJvm
    ;;
  *)
    echo "unknown kind: $kind" >&2
    exit 1
    ;;
esac

echo "built $kind"
