#!/usr/bin/env bash
# Runs a built kmpli binary end to end: the command-line contract, template generation and the
# checks on its output, --output, --force, --git and the offline cache. With --platforms it also
# generates from kmp.jetbrains.com, which costs two requests to a third-party service.
#
#   scripts/smoke-test.sh BINARY [--platforms]
set -euo pipefail

bin="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
platforms=${2:-}
scripts="$(cd "$(dirname "$0")" && pwd)"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

export KMPLI_CACHE_DIR="$work/cache"
export GIT_AUTHOR_NAME=kmpli GIT_AUTHOR_EMAIL=kmpli@example.invalid
export GIT_COMMITTER_NAME=kmpli GIT_COMMITTER_EMAIL=kmpli@example.invalid

fail() {
  echo "::error::$*" >&2
  exit 1
}

# expect CODE COMMAND...: runs COMMAND, keeping its stdout and stderr, and checks its exit code.
expect() {
  local want=$1 got
  shift
  set +e
  "$@" >stdout.txt 2>stderr.txt
  got=$?
  set -e
  if [ "$got" != "$want" ]; then
    cat stdout.txt stderr.txt >&2
    fail "'$*' exited with $got, expected $want"
  fi
}

"$bin" --version
expect 0 "$bin" --help
grep -q -- "--output" stdout.txt || fail "--help does not document --output"

# Usage errors exit 2, explain themselves on stderr, and print nothing to stdout.
expect 2 "$bin" --bogus
grep -q "Unknown option: --bogus" stderr.txt || fail "an unknown option was not reported"
[ ! -s stdout.txt ] || fail "a usage error printed to stdout"
expect 2 "$bin" --template=library --platforms=android
expect 2 "$bin" --template=library --include-tests
expect 2 "$bin" --name=Smoke --pid=single
expect 2 "$bin" --name=Smoke --pid=org.class.app
expect 2 "$bin" --name="Trail " --pid=org.smoke.trail --template=library
grep -q "Did you mean 'Trail'?" stderr.txt || fail "a name ending in a space was not explained"
[ "$(ls -A | grep -cvE '^std(out|err)\.txt$')" = 0 ] || fail "a usage error created files: $(ls -A)"

expect 0 "$bin" --name="Smoke Test" --pid=org.smoke.test_app --template=library --output=out --git
"$scripts/check-generated.sh" "out/Smoke Test"
# Scripts take the project's absolute path from the last line, so --git must not print after it.
last=$(tail -n 1 stdout.txt | tr -d '\r')
case "$last" in
  "Created /"*"/out/Smoke Test" | "Created "[A-Za-z]":\\"*"\\out\\Smoke Test") ;;
  *) fail "the last line is not the project's absolute path: $last" ;;
esac
[ "$(git -C "out/Smoke Test" rev-list --count HEAD)" = 1 ] || fail "--git did not make exactly one commit"
[ -z "$(git -C "out/Smoke Test" status --porcelain)" ] || fail "--git left files uncommitted"

expect 1 "$bin" --name="Smoke Test" --pid=org.smoke.test_app --template=library --output=out
grep -q "already exists" stderr.txt || fail "an existing project was not refused"

# Served from the cache the first run filled, so this needs no network.
"$bin" --name="Smoke Test" --pid=org.smoke.test_app --template=library --output=out --force --offline
"$scripts/check-generated.sh" "out/Smoke Test"
[ "$(ls -A out)" = "Smoke Test" ] || fail "something besides the project was left in out: $(ls -A out)"

# --force replaces an empty directory or a project, never a directory that only shares its name.
mkdir -p Precious/sub Empty
echo notes >Precious/notes.txt
echo data >Precious/sub/data.txt
expect 2 "$bin" --name=Precious --pid=org.smoke.precious --template=library --force --offline
grep "will not replace" stderr.txt | grep -q "Precious" || fail "refusing --force did not name the directory"
[ "$(cat Precious/notes.txt Precious/sub/data.txt)" = "$(printf 'notes\ndata')" ] || fail "--force changed Precious"
"$bin" --name=Empty --pid=org.smoke.empty --template=library --force --offline
[ -f Empty/settings.gradle.kts ] || fail "--force did not replace an empty directory"

expect 1 "$bin" --name=Offline --pid=org.smoke.offline --template=shared-ui --offline
grep -q "kmpli --prefetch" stderr.txt || fail "an offline cache miss did not point at --prefetch"

# An interrupt while a project is staged must remove the staging directory, then end the run as
# the signal would have. A git that sleeps through `init` holds kmpli in staging long enough to
# signal it there. Git Bash cannot send a Windows console event, so Windows is left to unit tests.
case "$(uname -s)" in
  MINGW* | MSYS* | CYGWIN*) ;;
  *)
    mkdir slow-git
    printf '#!/bin/sh\nif [ "$1" = init ]; then : >"$GIT_STARTED"; sleep 3; fi\n' >slow-git/git
    chmod +x slow-git/git

    # interrupt SIGNAL STATUS [group]: group signals the whole job, as Ctrl-C in a terminal does.
    interrupt() {
      local out="interrupted-$1" pid status
      rm -f git-started
      # Job control gives the run its own process group, and leaves SIGINT as a terminal would.
      set -m
      GIT_STARTED="$work/git-started" PATH="$work/slow-git:$PATH" "$bin" --name=Interrupted \
        --pid=org.smoke.interrupted --template=library --offline --git --output="$out" >/dev/null 2>&1 &
      pid=$!
      set +m
      until [ -e git-started ]; do
        kill -0 "$pid" 2>/dev/null || fail "kmpli ended before it ran git"
        sleep 0.1
      done
      compgen -G "$out/.kmpli-*" >/dev/null || fail "git ran outside staging"
      if [ "${3:-}" = group ]; then kill -s "$1" -- "-$pid"; else kill -s "$1" "$pid"; fi
      set +e
      wait "$pid"
      status=$?
      set -e
      [ "$status" = "$2" ] || fail "kmpli exited with $status after SIG$1, expected $2"
      [ -z "$(ls -A "$out")" ] || fail "SIG$1 left $(ls -A "$out") behind"
    }

    interrupt INT 130 group
    interrupt TERM 143
    interrupt HUP 129
    ;;
esac

if [ "$platforms" = "--platforms" ]; then
  # ios(swiftui) and server take different paths through the generator spec.
  "$bin" --name="Smoke Platforms" --pid=org.smoke.platforms --platforms="android,ios(swiftui),server" --include-tests
  "$scripts/check-generated.sh" "Smoke Platforms"

  "$bin" --name=SmokeToolchain --pid=org.smoke.toolchain --platforms="android,ios" --build-system=kotlin
  [ -n "$(find SmokeToolchain -name module.yaml -o -name project.yaml)" ] \
    || fail "no declarative build files, so --build-system=kotlin fell back to Gradle"
fi

echo "smoke test passed"
