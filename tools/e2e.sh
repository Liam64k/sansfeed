#!/usr/bin/env bash
# Git Bash, unlocked portrait emulator-5554. See lab/README.md for the live service pass.
set -euo pipefail
cd "$(dirname "$0")/.."
apps=(instagram youtube tiktok facebook snapchat x reddit pinterest threads)
fail() { printf 'FAIL %s\n' "$*"; exit 1; }
[[ ${DIMMER_LIVE:-0} =~ ^[01]$ ]] || fail 'DIMMER_LIVE must be 0 or 1'
if (( $# )); then
    for app in "$@"; do
        [[ " ${apps[*]} " == *" $app "* ]] || fail "unknown lab $app"
    done
    apps=("$@")
fi

# DIMMER_ONLY=conversation limits the live pass to one page.
# Build before taking the phone. Never install a release APK or use a real social package.
# DIMMER_BUILT=1 skips this when the caller has just built everything.
if [[ ${DIMMER_BUILT:-0} != 1 ]]; then
    tasks=(:app:assembleDebug)
    for app in "${apps[@]}"; do tasks+=(":lab:assemble${app^}Debug"); done
    bash tools/gw.sh "${tasks[@]}" >&2 || fail 'debug build'
fi

. tools/live.sh

run_checks() {
    local app=$1 output status=0
    # A check that waits in vain takes 8 seconds or more, and the ones after it still have to run.
    output=$(device 480 shell am instrument -w -r -e live "$pass" -e slow "${DIMMER_SLOW:-0}" ${DIMMER_ONLY:+-e only "$DIMMER_ONLY"} \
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

# DIMMER_SLOW=1 keeps every processor of the virtual phone busy, like an old phone with a lot going on.
if [[ ${DIMMER_SLOW:-0} == 1 ]]; then
    for _ in 1 2 3; do
        device 5 shell "timeout 880 sh -c 'while :; do :; done # dimmer_busy' >/dev/null 2>&1 &" || true
    done
fi
failed=0
for app in "${apps[@]}"; do
    install_debug "$app" "lab/build/outputs/apk/$app/debug/lab-$app-debug.apk" || { printf 'FAIL %s install\n' "$app"; failed=1; }
done
# Live, each app is checked twice: with its pages blocked, and with following only on and its buttons hidden.
passes=(0)
if [[ ${DIMMER_LIVE:-0} == 1 ]]; then passes=(1); [[ -n ${DIMMER_ONLY:-} ]] || passes+=(extras); fi
for pass in "${passes[@]}"; do
    case $pass in 1) block pages "${apps[@]}" ;; extras) block extras "${apps[@]}" ;; esac
    for app in "${apps[@]}"; do
        began=$SECONDS
        run_checks "$app" || failed=1
        printf 'TIME %s pass %s: %s s\n' "$app" "$pass" "$((SECONDS - began))"
    done
done
exit "$failed"
