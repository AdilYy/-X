#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
case "${1:-}" in
  "") TASKS=(:app:assembleDebug :app:testDebugUnitTest) ;;
  --tests-only) TASKS=(:app:testDebugUnitTest) ;;
  *) printf 'Usage: %s [--tests-only]\n' "$0" >&2; exit 2 ;;
esac
if (( $# > 1 )); then
  printf 'Usage: %s [--tests-only]\n' "$0" >&2
  exit 2
fi
GRADLE_USER_HOME="${GRADLE_USER_HOME:-D:/Software/Work/Tools/gradle}" \
  "$ROOT/gradlew" -p "$ROOT" --offline "${TASKS[@]}" --console=plain
