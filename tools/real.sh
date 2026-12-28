#!/usr/bin/env bash
# The virtual phone with the real apps from the Play Store, apart from the one that the other scripts use. Git Bash.
# The owner signed in to its apps. Never wipe it, never sign out, and never write, like, follow or post from it.
#   tools/real.sh start | stop | status
#   tools/real.sh dimmer                 builds Dimmer, puts it on the phone and switches its access on
#   tools/real.sh block <blocked-settings.py arguments>    e.g. block only youtube youtube_shorts
#   tools/real.sh open <app>             opens a real app: instagram, youtube, ...
#   tools/real.sh see <name>             a picture in D:/AndroidDev/shots-real
#   tools/real.sh film <name> <seconds>  a video there; run it in the background and use tap or back meanwhile
#   tools/real.sh tap <x> <y> | swipe <x1> <y1> <x2> <y2> <ms> | back | home
#   tools/real.sh off | on               Dimmer's access, for a picture without it
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1 ANDROID_AVD_HOME=D:/AndroidDev/avd
sdk="${LOCALAPPDATA//\\//}/Android/Sdk"
serial=emulator-5556
out=/d/AndroidDev/shots-real
dimmer=app.dimmer.debug
service=$dimmer/app.dimmer.service.DimmerAccessibilityService
settings_file=files/datastore/settings.json
fail() { printf 'FAIL %s\n' "$*"; exit 1; }
adb="$sdk/platform-tools/adb.exe"
# A big transfer can drop the connection for a moment. It comes back by itself, and most commands can simply be sent again.
phone() {
    local try result
    for try in 1 2 3 4 5; do
        timeout 30 "$adb" -s "$serial" wait-for-device
        if result=$(timeout 60 "$adb" -s "$serial" "$@" 2>&1); then [[ -z $result ]] || printf '%s\n' "$result" | tr -d '\r'; return; fi
        [[ $result == *offline* || $result == *'not found'* || $result == *closed* ]] || { printf '%s\n' "$result" | tr -d '\r'; return 1; }
        sleep 0.7
    done
    return 1
}
# pull <file on the phone> <file here>, until all of it has arrived
pull() {
    local try size
    size=$(phone shell stat -c %s "$1")
    for try in 1 2 3 4 5; do
        phone pull "$1" "$2" > /dev/null || true
        [[ $(stat -c %s "$2" 2>/dev/null) == "$size" ]] && return
    done
    fail "$2 did not arrive"
}
package() {
    case $1 in
        instagram) echo com.instagram.android ;; youtube) echo com.google.android.youtube ;;
        tiktok) echo com.zhiliaoapp.musically ;; snapchat) echo com.snapchat.android ;;
        facebook) echo com.facebook.katana ;; x) echo com.twitter.android ;;
        reddit) echo com.reddit.frontpage ;; threads) echo com.instagram.barcelona ;;
        pinterest) echo com.pinterest ;; *) return 1 ;;
    esac
}
access() {
    phone shell settings put secure enabled_accessibility_services "$1"
    phone shell settings put secure accessibility_enabled "$2"
}
running() {
    local try
    for try in $(seq 20); do
        [[ $(phone shell dumpsys accessibility) == *'Service[label=Dimmer'* ]] && return
        sleep 1
    done
    fail "Dimmer's service isn't running"
}
case ${1:-} in
    start) # stays in front: run it in the background
        exec "$sdk/emulator/emulator.exe" -avd realapps -port 5556 -no-snapshot -no-boot-anim -no-audio -no-metrics ;;
    stop) phone emu kill ;;
    status)
        phone shell getprop sys.boot_completed
        for app in instagram youtube tiktok snapchat facebook x reddit threads pinterest; do
            version=$(phone shell dumpsys package "$(package $app)" | awk '/versionName/ && !v { v = $1 } END { print v }')
            printf '%s %s\n' "$app" "${version:-  not installed}"
        done ;;
    dimmer)
        [[ ${DIMMER_BUILT:-0} == 1 ]] || bash tools/gw.sh :app:assembleDebug || fail build
        phone install -r -t app/build/outputs/apk/debug/app-debug.apk
        phone shell appops set $dimmer ACCESS_RESTRICTED_SETTINGS allow
        access "$service" 1
        running && echo 'Dimmer is on' ;;
    block)
        shift
        python tools/blocked-settings.py "$@" > /d/AndroidDev/real-settings.json
        phone push D:/AndroidDev/real-settings.json /data/local/tmp/settings.json > /dev/null
        phone shell "run-as $dimmer sh -c 'mkdir -p files/datastore; cat > $settings_file' < /data/local/tmp/settings.json"
        phone shell "run-as $dimmer kill -9 \$(pidof $dimmer)" || true
        sleep 3; access null 0; sleep 1; access "$service" 1
        running && echo 'blocked' ;;
    open) phone shell monkey -p "$(package "$2")" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1 ;;
    see) # by way of a file: a picture straight through adb sometimes arrives cut off
        mkdir -p $out
        phone shell screencap -p /data/local/tmp/see.png
        pull /data/local/tmp/see.png "D:/AndroidDev/shots-real/$2.png"
        echo "$out/$2.png" ;;
    film)
        mkdir -p $out
        phone shell screenrecord --time-limit "$3" /data/local/tmp/film.mp4
        pull /data/local/tmp/film.mp4 "D:/AndroidDev/shots-real/$2.mp4" ;;
    tap) phone shell input tap "$2" "$3" ;;
    swipe) phone shell input swipe "$2" "$3" "$4" "$5" "${6:-300}" ;;
    back) phone shell input keyevent BACK ;;
    home) phone shell input keyevent HOME ;;
    off) access null 0 ;;
    on) access "$service" 1; running ;;
    *) sed -n 2,14p "$0"; exit 2 ;;
esac
