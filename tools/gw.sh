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
small=()
# Tests of the rules alone need little memory, so they have a lane of their own beside the other builds.
if [[ " $* " == *" :core:"* && " $* " != *" :app:"* && " $* " != *" :lab:"* ]]; then
  main="$lock"; lock="/d/AndroidDev/core.lock"
  small=(-Dorg.gradle.jvmargs="-Xmx800m -Dfile.encoding=UTF-8" --max-workers=2)
fi

# First come, first served: the oldest ticket whose owner still runs goes next.
queue="$lock.queue"; mkdir -p "$queue"
# GW_SINCE keeps the place of a waiting build that this one replaces.
ticket="${GW_SINCE:-$(date +%s%N)}-$$"; : > "$queue/$ticket"
trap 'rm -f "$queue/$ticket"' EXIT
my_turn() {
  # Starts no processes: many builds wait at the same time, and each asks again and again.
  local path first
  for path in "$queue"/*; do
    first="${path##*/}"
    [ "$first" = "$ticket" ] && return 0
    kill -0 "${first##*-}" 2>/dev/null && return 1
    rm -f "$path"
  done
  return 1
}

waited=0
while :; do
  my_turn || { [ "$waited" -eq 0 ] && echo "waiting for another build to finish" >&2; waited=1; sleep 3; continue; }
  mkdir "$lock" 2>/dev/null && break
  owner="$(cat "$lock/pid" 2>/dev/null || true)"
  # A lock that never got an owner was left by a build stopped in that very moment. Only the first in line gets here.
  if [ -z "$owner" ] && [ -n "$(find "$lock" -maxdepth 0 -mmin +1 -empty 2>/dev/null)" ]; then
    rmdir "$lock" 2>/dev/null; continue
  fi
  # A lock whose owner is gone was left by a stopped build.
  if [ -n "$owner" ] && ! kill -0 "$owner" 2>/dev/null; then
    # Left behind when a waiting build was stopped in the middle of clearing.
    [ -n "$(find "$lock.clearing" -maxdepth 0 -mmin +1 2>/dev/null)" ] && rmdir "$lock.clearing" 2>/dev/null
    # Only one waiting build may clear it, and only if it's still the same one. Otherwise a second one
    # could remove the lock that the first has just taken.
    if mkdir "$lock.clearing" 2>/dev/null; then
      [ "$(cat "$lock/pid" 2>/dev/null)" = "$owner" ] && { rm -f "$lock/pid"; rmdir "$lock" 2>/dev/null; }
      rmdir "$lock.clearing"
    else
      sleep 1
    fi
    continue
  fi
  [ "$waited" -eq 0 ] && echo "waiting for another build to finish" >&2
  waited=1; sleep 0.5
done
echo $$ > "$lock/pid"
rm -f "$queue/$ticket"
trap 'rm -f "$lock/pid"; rmdir "$lock" 2>/dev/null' EXIT

# Times measured on the virtual phone only count while nothing builds.
if [ ${#small[@]} -gt 0 ]; then
  for _ in $(seq 600); do
    grep -qaE 'e2e|phonerestart|replica|real.sh|soak' "/proc/$(cat "$main/pid" 2>/dev/null)/cmdline" 2>/dev/null || break
    sleep 1
  done
fi

# A frozen test would otherwise hold up every other agent.
cd "$root" && timeout "${GW_TIMEOUT:-480}" ./gradlew --console=plain ${small[@]+"${small[@]}"} "$@"
status=$?
[ "$status" -eq 124 ] && echo "gw.sh: stopped after ${GW_TIMEOUT:-480} seconds" >&2
exit "$status"
