#!/usr/bin/env bash
# Runs a command up to 4 times, waiting 30, 60, then 90 seconds between attempts.
# For CI steps that download from rate-limited registries (Maven Central answers busy runners with HTTP 429).
set -uo pipefail
attempts=4
for ((i = 1; i <= attempts; i++)); do
  "$@" && exit 0
  status=$?
  if ((i < attempts)); then
    echo "::warning::Attempt $i of $attempts failed (exit $status): $*. Retrying in $((i * 30))s."
    sleep $((i * 30))
  fi
done
echo "::error::$* failed after $attempts attempts."
exit "$status"
