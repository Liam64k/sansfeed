#!/usr/bin/env bash
# Git Bash, unlocked emulator-5554, portrait. Install the debug Labs first.
# In Dimmer debug enable accessibility and greyscale access, select all six,
# turn off opening waits, clear prior unlocks and start with no usage today.
# Instagram Reels Block, TikTok Video feed Block, Facebook Reels Wait (5 sec),
# X whole-app greyscale, Reddit daily limit 15 min. Allow everything else.
# Run "bash tools/e2e.sh", then repeat with "prime" and "limit" the same day.
# Set OPEN_X and OPEN_Y to the pause Open button centre to also verify unlock.
set -euo pipefail
export MSYS_NO_PATHCONV=1
adb="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
lock=/d/AndroidDev/phone.lock
fail() { echo "$*" >&2; exit 1; }
mkdir "$lock" || fail "Shared phone busy"
trap 'rmdir "$lock"' EXIT
trap 'exit 130' INT TERM
SECONDS=0
device() {
    (( SECONDS < 550 )) || fail "Phone time budget exhausted"
    timeout 15 "$adb" -s emulator-5554 "$@" | tr -d '\r'
}
shell() { device shell "$@"; }
[[ $(shell getprop ro.kernel.qemu) == 1 ]] || fail "Requires emulator"
launch() {
    pkg=$1
    local component="$pkg/app.dimmer.lab.LabActivity"
    [[ $(shell cmd package resolve-activity --brief -n "$component") == *"$component"* ]] ||
        fail "Missing Lab for $pkg"
    shell am start -W -S -n "$component" >/dev/null
    sleep 1
}
# Only read the fixture's fixed route and hit targets. UIAutomator would
# suppress the very accessibility service being tested on some system images.
state() {
    local pid
    pid=$(shell pidof -s "$pkg")
    device logcat -d --pid="$pid" -v raw -s DimmerLab:I | tail -1
}
videos() {
    local pid
    pid=$(shell pidof -s "$pkg")
    device logcat -d --pid="$pid" -v raw -s DimmerLabRoute:I | awk '/^Video$/ { n++ } END { print n+0 }'
}
expect() {
    local line
    for _ in {1..10}; do
        line=$(state)
        [[ $line == "$1 "* ]] && return 0
        sleep .3
    done
    fail "$pkg expected $1"
}
tap() {
    local line
    line=$(state)
    [[ $line =~ " $1="([0-9]+),([0-9]+) ]] || fail "Missing $1"
    shell input tap "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}"
    sleep 1
}
# Inspect only visible Dimmer accessibility windows, excluding system overlays.
covered() {
    shell dumpsys window windows | awk '
        /^  Window #[0-9]+ Window\{/ { ours = /app[.]dimmer[.]debug/; overlay = 0 }
        /mOwnerUid=.*package=app[.]dimmer[.]debug/ { ours = 1 }
        ours && /ty=(ACCESSIBILITY_OVERLAY|2032)/ { overlay = 1 }
        ours && overlay && /isOnScreen=true/ { found = 1 }
        END { exit !found }'
}
clear_screen() { if covered; then fail "Unexpected overlay on $pkg"; fi; }
pause() { covered || fail "Expected pause on $pkg"; }
grey() {
    local enabled mode
    enabled=$(shell settings get secure accessibility_display_daltonizer_enabled)
    mode=$(shell settings get secure accessibility_display_daltonizer)
    [[ $enabled == 1 && $mode == 0 ]] ||
        shell dumpsys color_display | grep -Ei 'm?Saturation(Level)?:? *=? *0([.]0+)?$' >/dev/null
}
if [[ ${1:-} == prime || ${1:-} == limit ]]; then
    launch com.reddit.frontpage
    expect Feed
    clear_screen
    start=$SECONDS
    while (( SECONDS - start < 485 )); do
        if covered; then
            [[ $1 == limit ]] && (( SECONDS - start >= 390 )) || fail "Limit appeared too early"
            sleep 6
            pause
            shell input keyevent HOME
            echo "Daily limit pause observed"
            exit 0
        fi
        shell input tap 1 100
        sleep 4
    done
    shell input keyevent HOME
    [[ $1 == prime ]] || fail "Daily limit did not appear"
    echo "Usage accumulated. Run limit next."
    exit 0
fi

launch com.snapchat.android
expect Feed
tap stories
expect Stories
shell input keyevent BACK
expect Feed
tap explore
expect Explore
if grey; then fail "Greyscale already active"; fi
launch com.twitter.android
expect Feed
sleep 2
grey || fail "No system greyscale signal"
launch com.instagram.android
expect Feed
sleep 2
if grey; then fail "Greyscale remained active"; fi
tap messages
expect Messages
tap open
expect Shared
clear_screen
before=$(videos)
tap next
expect Messages
(( $(videos) == before + 1 )) || fail "Shared video never advanced"
sleep 3
tap video
expect Messages
(( $(videos) == before + 2 )) || fail "Video tab never opened"
sleep 3
clear_screen
echo "Greyscale and block passed"

launch com.zhiliaoapp.musically
expect Feed
sleep 3
pause
tap messages
expect Messages
clear_screen
echo "Cover left navigation usable"

launch com.facebook.katana
expect Feed
clear_screen
tap video
expect Video
pause
sleep 5
pause
if [[ -n ${OPEN_X:-} && -n ${OPEN_Y:-} ]]; then
    shell input tap "$OPEN_X" "$OPEN_Y"
    sleep 1
    clear_screen
    expect Video
    shell input keyevent BACK
    expect Feed
    tap video
    expect Video
    clear_screen
    echo "Wait unlock survived re-entry"
fi
shell input keyevent HOME
echo "Wait persisted through countdown"
