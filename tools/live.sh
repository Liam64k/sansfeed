# Sourced by e2e.sh and replica.sh, which define fail. Takes the virtual phone, installs Dimmer and sets what it blocks.
# Everything is put back when the script ends.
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
# DIMMER_FIRST=<number> goes ahead of the line, for a run that others wait for.
ticket="${DIMMER_FIRST:-$(date +%s%N)}-$$"; : > "$queue/$ticket"
given=$ticket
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
    (( SECONDS < 28800 )) || fail 'no turn within eight hours'
    if my_turn; then sleep 0.5; else sleep 3; fi
    # Aside only while a build could run, and back to its own place after that.
    if [[ ! -d $lock && $ticket != "$given" ]]; then mv "$queue/$ticket" "$queue/$given"; ticket=$given; fi
    if [[ -d $lock && ! -d $builds ]] && my_turn; then
        next=$(ls "$queue" | sed -n 2p)
        if [[ -n $next ]]; then mv "$queue/$ticket" "$queue/$(( ${next%%-*} + 1 ))-$$"; ticket="$(( ${next%%-*} + 1 ))-$$"; fi
    fi
done
echo $$ > "$builds/pid"
# The time in the queue doesn't count.
SECONDS=0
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
