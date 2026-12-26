#!/usr/bin/env bash
# Runs Gradle for this checkout. Every agent and worktree uses this script, so
# only one build runs at a time and the PC doesn't run out of memory.
# Usage: tools/gw.sh :core:test
set -u
root="$(cd "$(dirname "$0")/.." && pwd)"
export GRADLE_USER_HOME="D:/AndroidDev/gradle-home"
export ANDROID_HOME="${LOCALAPPDATA//\\//}/Android/Sdk"
export ANDROID_AVD_HOME="D:/AndroidDev/avd"
lock="/d/AndroidDev/gradle.lock"

waited=0
until mkdir "$lock" 2>/dev/null; do
  owner="$(cat "$lock/pid" 2>/dev/null || true)"
  # A lock whose owner is gone was left by a stopped build.
  if [ -n "$owner" ] && ! kill -0 "$owner" 2>/dev/null; then
    rm -f "$lock/pid"; rmdir "$lock" 2>/dev/null
    continue
  fi
  [ "$waited" -eq 0 ] && echo "waiting for another build to finish" >&2
  waited=$((waited + 2)); sleep 2
done
echo $$ > "$lock/pid"
trap 'rm -f "$lock/pid"; rmdir "$lock" 2>/dev/null' EXIT

cd "$root" && ./gradlew --console=plain "$@"
