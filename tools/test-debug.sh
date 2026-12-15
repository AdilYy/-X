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
if [[ -z "${GRADLE_USER_HOME:-}" && -d "D:/Software/Work/Tools/gradle" ]]; then
  export GRADLE_USER_HOME="D:/Software/Work/Tools/gradle"
fi
if [[ -n "${GRADLE_BIN:-}" ]]; then
  launcher=("$GRADLE_BIN")
else
  launcher=(sh "$ROOT/gradlew")
fi
exec "${launcher[@]}" -p "$ROOT" --offline "${TASKS[@]}" --console=plain
