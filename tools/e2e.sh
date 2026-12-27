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

export MSYS_NO_PATHCONV=1
adb="${LOCALAPPDATA//\\//}/Android/Sdk/platform-tools/adb.exe"
lock=/d/AndroidDev/phone.lock
has_phone=0
# A build slows the virtual phone down so much that checks fail, so tools/gw.sh waits until this is over.
builds=/d/AndroidDev/gradle.lock
release() {
    rm -f "${queue:-/nonexistent}/${ticket:-}"
    if [[ $(cat "$builds/pid" 2>/dev/null) == "$$" ]]; then rm -f "$builds/pid"; rmdir "$builds"; fi
    [[ ${DIMMER_SLOW:-0} == 1 ]] && timeout 10 "$adb" -s emulator-5554 shell "pkill -f dimmer_bus[y]" >/dev/null 2>&1
    [[ $has_phone == 1 ]] && rmdir "$lock"
}
trap release EXIT
trap 'exit 130' INT TERM HUP
SECONDS=0
# The same queue as in tools/gw.sh.
queue="$builds.queue"; mkdir -p "$queue"
ticket="$(date +%s%N)-$$"; : > "$queue/$ticket"
my_turn() {
    local path first
    for path in "$queue"/*; do
        first="${path##*/}"
        [[ $first == "$ticket" ]] && return 0
        kill -0 "${first##*-}" 2>/dev/null && return 1
        rm -f "$path"
    done
    return 1
}
# Both locks or neither, so that the phone is never held while a build goes first. Busy phone: the next build may pass.
until my_turn && mkdir "$builds" 2>/dev/null; do
    (( SECONDS < 1800 )) || fail 'no turn within 30 minutes'
    if my_turn; then sleep 0.5; else sleep 3; fi
    if [[ -d $lock ]] && my_turn; then
        next=$(ls "$queue" | sed -n 2p)
        if [[ -n $next ]]; then mv "$queue/$ticket" "$queue/$(( ${next%%-*} + 1 ))-$$"; ticket="$(( ${next%%-*} + 1 ))-$$"; fi
    fi
done
echo $$ > "$builds/pid"
until mkdir "$lock" 2>/dev/null; do
    (( SECONDS < 1800 )) || fail 'shared phone busy for 30 minutes'
    sleep 0.2
done
has_phone=1
echo $$ > "$builds/pid"
rm -f "$queue/$ticket"
SECONDS=0
device() {
    # Two live passes over nine apps take about half an hour.
    local budget=$((${DIMMER_LIVE:-0} == 1 ? 3600 - SECONDS : 900 - SECONDS)) limit=$1
    shift
    (( budget > 0 )) || return 1
    if (( budget < limit )); then limit=$budget; fi
    timeout -k 3 "$limit" "$adb" -s emulator-5554 "$@" | tr -d '\r'
}
[[ $(device 10 shell getprop ro.kernel.qemu) == 1 ]] || fail 'requires emulator-5554'
# Android's own error message in front of everything would fail every check.
[[ $(device 20 shell dumpsys window) != *"mCurrentFocus="*"Not Responding"* ]] || fail 'the virtual phone itself is stuck, restart it'
install_debug() {
    local result
    result=$(device 45 install -r -t "$2") && [[ $result == *Success* ]] || return 1
    printf 'PASS %s install\n' "$1"
}
install_debug dimmer app/build/outputs/apk/debug/app-debug.apk || fail 'dimmer install'

# The live pass needs Dimmer's service on and everything blocked in the checked apps. The phone's own settings come back
# at the end. Dimmer is killed, not force-stopped, because a force stop also switches its accessibility service off.
dimmer=app.dimmer.debug
service=$dimmer/app.dimmer.service.DimmerAccessibilityService
settings_file=files/datastore/settings.json
saved=
night=
# A process killed while Android is still starting it isn't started again for the service, so it gets time to settle.
restart_dimmer() {
    sleep 4
    device 10 shell "run-as $dimmer kill -9 \$(pidof $dimmer)" >/dev/null 2>&1 || true
}
service_runs() {
    for (( try = 0; try < $1; try++ )); do
        [[ $(device 10 shell dumpsys accessibility) == *'Service[label=Dimmer'* ]] && return
        sleep 1
    done
    return 1
}
write_settings() {
    device 10 shell "run-as $dimmer sh -c 'mkdir -p files/datastore; cat > $settings_file'"
    restart_dimmer
}
restore() {
    # A phone that stopped answering must not keep the lock from being given back.
    set +e
    if [[ -n $saved ]]; then
        if [[ -s $saved ]]; then
            write_settings < "$saved"
        else
            device 10 shell "run-as $dimmer rm -f $settings_file"
            restart_dimmer
        fi || printf 'FAIL settings were not put back\n'
        rm -f "$saved"
    fi
    [[ -n $night ]] && device 10 shell cmd uimode night "$night" >/dev/null
    release
}
block() { # pages or extras, then the apps
    local blocked on try
    blocked=$(python tools/blocked-settings.py "$@") || fail 'live settings'
    if [[ -z $saved ]]; then
        saved=$(mktemp)
        trap restore EXIT
        # The live pass switches between light and dark.
        night=$(device 10 shell cmd uimode night) || night=
        night=${night##*: }
        device 10 shell "run-as $dimmer cat $settings_file 2>/dev/null || true" > "$saved"
    fi
    write_settings <<< "$blocked" || fail 'writing live settings'
    on=$(device 10 shell settings get secure enabled_accessibility_services)
    [[ $on == null ]] && on=
    [[ $on == *"$service"* ]] || on=${on:+$on:}$service
    device 10 shell settings put secure enabled_accessibility_services "$on"
    device 10 shell settings put secure accessibility_enabled 1
    service_runs 30 && return
    # Android can lose track of a service whose process died. Switching it off and on starts it afresh.
    device 10 shell settings delete secure enabled_accessibility_services >/dev/null
    sleep 2
    device 10 shell settings put secure enabled_accessibility_services "$on"
    device 10 shell settings put secure accessibility_enabled 1
    service_runs 30 && return
    fail "Dimmer's service isn't running"
}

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
