#!/usr/bin/env bash
# Fails when a generated project kept something from the template repository it came from.
#
#   scripts/check-generated.sh PROJECT_DIR
set -euo pipefail

dir=${1:?usage: check-generated.sh PROJECT_DIR}
fail() { echo "::error::$dir: $*" >&2; exit 1; }

[ -d "$dir" ] || fail "no project directory"
[ -n "$(ls -A "$dir")" ] || fail "the project directory is empty"

for path in .github/workflows/template-cleanup.yml .github/CLEAN_README.md list.json; do
  [ ! -e "$dir/$path" ] || fail "template scaffolding survived: $path"
done
if [ -n "$(grep -rIl "repository_owner == 'Kotlin'" "$dir" || true)" ]; then
  fail "a workflow that only runs in Kotlin's own repository survived"
fi

# Upstream identifiers may only remain inside URLs, which point at the upstream repository.
# Matching an optional URL prefix first lets the URL occurrences be filtered out afterwards.
ids='com\.jetbrains\.kmpapp|kmp_app_template|KMP-App-Template|KMP App|io\.github\.kotlin\.fibonacci'
ids="$ids"'|multiplatform-library-template|org\.jetbrains\.kotlinx\.multiplatform\.library\.template'
ids="$ids"'|group = "io\.github\.kotlin"|KotlinProject|org\.example\.project'
leftovers=$(grep -rIhoE "(https?://[^[:space:]\"'<>()]*)?($ids)" "$dir" | grep -vE '^https?://' || true)
if [ -n "$leftovers" ]; then
  echo "$leftovers" | sort | uniq -c >&2
  fail "upstream identifiers survived outside URLs"
fi
if [ -n "$(find "$dir" -type d \( -path '*/com/jetbrains/kmpapp' -o -path '*/io/github/kotlin/fibonacci' \))" ]; then
  fail "an upstream package directory survived"
fi

while IFS= read -r config; do
  ids=$(grep -E '^(BUNDLE_ID|PRODUCT_BUNDLE_IDENTIFIER)=' "$config" | sed -E 's/^[^=]+=//; s/\$\(TEAM_ID\)$//' || true)
  if [ -n "$(printf '%s\n' "$ids" | grep -E '[^A-Za-z0-9.-]' || true)" ]; then
    fail "invalid bundle identifier in $config: $ids"
  fi
done < <(find "$dir" -name '*.xcconfig')

# A lossy decode writes U+FFFD back into the file, whatever its format.
if [ -n "$(grep -ral "$(printf '\357\277\275')" "$dir" 2>/dev/null || true)" ]; then
  fail "a file contains U+FFFD, so something was decoded lossily"
fi

wrapper=$(find "$dir" -name gradle-wrapper.jar | head -1)
if [ -n "$wrapper" ]; then
  if command -v unzip >/dev/null 2>&1; then
    unzip -tq "$wrapper" >/dev/null || fail "gradle-wrapper.jar is corrupt"
  elif [ -n "${JAVA_HOME:-}" ]; then
    "$JAVA_HOME/bin/jar" tf "$wrapper" >/dev/null || fail "gradle-wrapper.jar is corrupt"
  else
    python3 -m zipfile -t "$wrapper" >/dev/null || fail "gradle-wrapper.jar is corrupt"
  fi
fi

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) ;;
  *)
    for script in gradlew kotlin; do
      if [ -f "$dir/$script" ] && [ ! -x "$dir/$script" ]; then
        fail "$script lost its executable bit"
      fi
    done
    ;;
esac

echo "ok    $dir"
