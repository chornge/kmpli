#!/usr/bin/env bash
# Generates one project with a kmpli binary, checks it for upstream leftovers, then builds it.
#
#   scripts/build-generated.sh BINARY KIND TARGET...
#
# KIND is a template id, or "platforms" for a project from kmp.jetbrains.com. Each TARGET is jvm,
# android or ios. ios builds for the Apple Silicon iOS simulator, so it needs macOS with Xcode.
set -euo pipefail

bin="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
kind=${2:?usage: build-generated.sh BINARY KIND TARGET...}
shift 2
[ $# -gt 0 ] || { echo "usage: build-generated.sh BINARY KIND TARGET..." >&2; exit 1; }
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
# The generator ships local.properties with an empty sdk.dir, which hides ANDROID_HOME.
if [ "$kind" = platforms ]; then
  rm -f local.properties
fi

gradle() {
  ./gradlew --no-daemon --stacktrace help "$@"
}

# Only the Apple Silicon simulator has a Kotlin target, and a generic destination would also
# build for the Intel one.
xcode() {
  xcodebuild -project "$1" -scheme iosApp -configuration Debug \
    -destination "generic/platform=iOS Simulator" ARCHS=arm64 build
}

build() {
  case "$kind:$1" in
    library:jvm) gradle :library:compileKotlinJvm ;;
    library:android) gradle :library:assembleAndroidMain ;;
    library:ios) gradle :library:compileKotlinIosSimulatorArm64 ;;
    shared-ui:jvm | native-ui:jvm) gradle :desktopApp:assemble ;;
    shared-ui:android | native-ui:android) gradle :androidApp:assembleDebug ;;
    shared-ui:ios | native-ui:ios)
      gradle :shared:linkDebugFrameworkIosSimulatorArm64
      xcode iosApp/iosApp.xcodeproj
      ;;
    *-toolchain:jvm) ./kotlin build -m desktopApp ;;
    *-toolchain:android) ./kotlin build -m androidApp ;;
    *-toolchain:ios) ./kotlin build -m iosApp -p iosSimulatorArm64 ;;
    platforms:jvm) gradle compileKotlinJvm ;;
    platforms:android) gradle :app:androidApp:assembleDebug ;;
    platforms:ios)
      gradle :app:sharedLogic:linkDebugFrameworkIosSimulatorArm64
      xcode app/iosApp/iosApp.xcodeproj
      ;;
    *)
      echo "unknown kind or target: $kind $1" >&2
      exit 1
      ;;
  esac
}

for target in "$@"; do
  build "$target"
  echo "built $kind for $target"
done
