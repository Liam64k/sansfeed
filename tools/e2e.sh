#!/usr/bin/env bash
# Git Bash, unlocked portrait emulator-5554. See lab/README.md for the live service pass.
set -euo pipefail
cd "$(dirname "$0")/.."
apps=(instagram youtube tiktok facebook snapchat x reddit pinterest threads)
fail() { printf 'FAIL %s\n' "$*"; exit 1; }
(( $# <= 1 )) || fail 'usage: tools/e2e.sh [app]'
[[ ${DIMMER_LIVE:-0} =~ ^[01]$ ]] || fail 'DIMMER_LIVE must be 0 or 1'
if (( $# )); then
    case "$1" in
        instagram|youtube|tiktok|facebook|snapchat|x|reddit|pinterest|threads) apps=("$1") ;;
        *) fail 'unknown lab' ;;
    esac
fi

# Build before taking the phone. Never install a release APK or use a real social package.
# DIMMER_BUILT=1 skips this when the caller has just built everything.
if [[ ${DIMMER_BUILT:-0} != 1 ]]; then
    tasks=(:app:assembleDebug)
    for app in "${apps[@]}"; do tasks+=(":lab:assemble${app^}Debug"); done
    bash tools/gw.sh "${tasks[@]}" >&2 || fail 'debug build'
fi

export MSYS_NO_PATHCONV=1
adb="${LOCALAPPDATA//\\//}/Android/Sdk/platform-tools/adb.exe"
lock=/d/AndroidDev/phone.lock
trap '' INT TERM HUP
# Checks often, so other agents that also wait don't always win. Gives up after 20 minutes.
until mkdir "$lock" 2>/dev/null; do
    (( SECONDS < 1200 )) || fail 'shared phone busy for 20 minutes'
    sleep 0.2
done
trap 'rmdir "$lock"' EXIT
trap 'exit 130' INT TERM HUP
SECONDS=0
device() {
    local budget=$((550 - SECONDS)) limit=$1
    shift
    (( budget > 0 )) || return 1
    if (( budget < limit )); then limit=$budget; fi
    timeout -k 3 "$limit" "$adb" -s emulator-5554 "$@" | tr -d '\r'
}
[[ $(device 10 shell getprop ro.kernel.qemu) == 1 ]] || fail 'requires emulator-5554'
install_debug() {
    local result
    result=$(device 45 install -r -t "$2") && [[ $result == *Success* ]] || return 1
    printf 'PASS %s install\n' "$1"
}
install_debug dimmer app/build/outputs/apk/debug/app-debug.apk || fail 'dimmer install'

run_checks() {
    local app=$1 output status=0
    output=$(device 240 shell am instrument -w -r -e live "${DIMMER_LIVE:-0}" \
        "app.dimmer.lab.$app/app.dimmer.lab.LabChecks") || status=$?
    # Never print unrelated instrumentation or device output. A crash or timeout
    # can leave partial results, so require the explicit final success record.
    awk -v app="$app" '
        /^INSTRUMENTATION_STATUS: check=(PASS|FAIL) / {
            sub(/^INSTRUMENTATION_STATUS: check=/, ""); print $1, app, substr($0, 6)
        }
    ' <<< "$output"
    if (( status != 0 )) || [[ $output != *"INSTRUMENTATION_RESULT: lab="* ||
        $output != *"INSTRUMENTATION_STATUS: check="* ]]; then
        if [[ $output == *keyDispatchingTimedOut* || $output == *"not responding"* ]]; then
            printf 'FAIL %s practice app froze, later checks did not run\n' "$app"
        else
            printf 'FAIL %s instrumentation incomplete\n' "$app"
        fi
        return 1
    fi
    if [[ $output == *"check=FAIL "* ]]; then return 1; fi
    if [[ $output != *"INSTRUMENTATION_RESULT: lab=complete"* || $output != *"INSTRUMENTATION_CODE: -1"* ]]; then
        printf 'FAIL %s instrumentation exit\n' "$app"
        return 1
    fi
}

failed=0
for app in "${apps[@]}"; do
    if install_debug "$app" "lab/build/outputs/apk/$app/debug/lab-$app-debug.apk"; then
        run_checks "$app" || failed=1
    else
        printf 'FAIL %s install\n' "$app"
        failed=1
    fi
done
exit "$failed"
