#!/usr/bin/env bash
# Retry a transient dependency-repository error while keeping genuine compile/test failures visible.
set -uo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  ./gradlew --no-daemon --console=plain "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  if [[ $status -eq 0 ]]; then exit 0; fi
  if [[ $attempt -eq 3 ]] || ! grep -Eiq 'could not resolve plugin artifact|could not get resource|could not (GET|HEAD)|read timed out|429 Too Many Requests|connection reset' "$log"; then
    exit "$status"
  fi
  sleep $((attempt * 4))
done
