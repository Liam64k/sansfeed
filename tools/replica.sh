#!/usr/bin/env bash
# Opens captured pages of a real app on the virtual phone with Dimmer on, and joins what each looks like without and with
# Dimmer into one picture in D:/AndroidDev/shots-v4/<app>. Git Bash. See lab/README.md.
#   tools/replica.sh instagram explore                       one page
#   tools/replica.sh instagram feed tap:clips_tab back       a journey: each step gives a picture
#   tools/replica.sh instagram odisej/explore                any capture in D:/AndroidDev/captures
# Steps: tap:<name of an element>, tap:<x>,<y>, back, down or up (scroll), down:5,
# drag:<name> (scroll down with the finger starting on an element), left:<name> or right:<name> (move a row sideways), swipe (next video), slow:<name> (three slow drags down and back), fast:<name> (one quick drag), twice:<x>,<y> (two quick taps that may open nothing), type:<word>, aside (swipe to the left over the page),
# open:<page>, journey:<name>, light, dark, tabs:late (for the pages opened after it, see TABS), home, app (from the home screen back into it), wait:<seconds>, block:<pages, extras, none or sections with a + between them>,
# cold (the app starts anew), trace:<any step> (Android's trace of it, next to the picture), film:<any step> (a video of it, and when the page and its top bar changed).
# BLOCK="instagram_reels instagram_feed" chooses what is blocked, BLOCK=pages (default), extras or none. DARK=1. VIDEO=1.
# TABS=late: a pressed tab is told as not selected yet. Without it, it is selected when Dimmer hears of the press.
# JOURNEY=floating takes lab/src/main/assets/replica/<app>/floating.json: Instagram 459, whose tab bar floats.
set -euo pipefail
cd "$(dirname "$0")/.."
fail() { printf 'FAIL %s\n' "$*"; exit 1; }
(( $# >= 2 )) || fail 'usage: tools/replica.sh <app> <page or capture> [steps]'
app=$1 page=$2
shift 2
[[ -f lab/src/main/assets/replica/$app/journey.json ]] || fail "no replica of $app"
if [[ ${DIMMER_BUILT:-0} != 1 ]]; then
    bash tools/gw.sh :app:assembleDebug ":lab:assemble${app^}Debug" >&2 || fail 'debug build'
fi
DIMMER_LIVE=1
. tools/live.sh

lab=app.dimmer.lab.$app
work=$(cygpath -m "$(mktemp -d)")
out=/d/AndroidDev/shots-v4/$app/$(date +%H%M%S)${JOURNEY:+-$JOURNEY}${DARK:+-dark}
install_debug "$app" "lab/build/outputs/apk/$app/debug/lab-$app-debug.apk" || fail 'install'
set_blocks() {
    case ${BLOCK:-pages} in
        pages|extras) block "${BLOCK:-pages}" "$app" ;;
        none) block only "$app" ;;
        *) block only "$app" $BLOCK ;;
    esac
}
set_blocks
device 10 shell cmd uimode night "$([[ ${DARK:-0} == 1 ]] && echo yes || echo no)" >/dev/null

inside() { device 10 shell "run-as $lab $1"; }
picture() { timeout 20 "$adb" -s emulator-5554 exec-out "$1" > "$2"; }
at() { # where an element is, from the app's own list
    inside 'cat files/replica-state.json' | python -c '
import json, sys
found = json.load(sys.stdin)["targets"].get(sys.argv[1])
print(*found) if found else sys.exit(1)' "$1"
}
last_page() { { inside 'cat files/replica-log.txt' 2>/dev/null || true; } | awk '$2 == "page" { n = $3 } END { print n + 0 }'; }
open_page() {
    local name=$1
    if [[ $name == */* ]]; then
        python tools/replica.py convert "$name" "$work/one.json" || fail "no capture $name"
        device 10 shell "run-as $lab sh -c 'mkdir -p files/replica/$app; cat > files/replica/$app/${name//\//_}.json'" < "$work/one.json"
    fi
    device 20 shell am start -W -f 0x10008000 -n "$lab/app.dimmer.lab.replica.ReplicaActivity" --es page "$name" --es journey "${JOURNEY:-journey}" --es tabs "${TABS:-now}" >/dev/null
}
film() {
    device 15 shell screenrecord --time-limit 9 /data/local/tmp/film.mp4 &
    local recording=$!
    sleep 2
    step "$1"
    wait "$recording" || true
    timeout 60 "$adb" -s emulator-5554 pull /data/local/tmp/film.mp4 "$work/film.mp4" >/dev/null
    cp "$work/film.mp4" "$out-$(printf %02d "$number")-film.mp4"
    python tools/replica.py film "$work/film.mp4" || true
}
# What each process did during a step, by Android's own trace. Its clock marker gives the time of day, as in the page's log.
trace() {
    device 10 shell "atrace --async_start -b 16384 -a app.dimmer.debug,$lab view wm input" >/dev/null
    step "$1"
    sleep 1.5
    device 30 shell "atrace --async_stop -b 16384 view wm input" > "$out-$(printf %02d "$number")-trace.txt" || true
    inside 'cat files/replica-log.txt' > "$out-$(printf %02d "$number")-log.txt"
}
step() {
    local what=${1%%:*} with= count i x y
    [[ $1 == *:* ]] && with=${1#*:}
    case $what in
        open) open_page "$with" ;;
        journey) JOURNEY=$with; open_page feed ;;
        tabs) TABS=$with ;;
        cold) device 10 shell am force-stop "$lab"; open_page feed ;;
        film) film "$with" ;;
        trace) trace "$with" ;;
        block)
            BLOCK=${with//+/ }
            set_blocks
            # Killed for its new settings, it takes a while until it is as fast as in daily use.
            sleep 15 ;;
        aside) device 10 shell input swipe 1000 1300 100 1300 120 ;;
        light) device 10 shell cmd uimode night no >/dev/null ;;
        dark) device 10 shell cmd uimode night yes >/dev/null ;;
        tap)
            if [[ $with == *,* ]]; then read -r x y <<< "${with/,/ }"
            else read -r x y <<< "$(at "$with")" || true; [[ -n ${y:-} ]] || { fault="FAIL: no $with on this page"; printf '%s\n' "$fault"; failed=1; return; }; fi
            device 10 shell input tap "$x" "$y" ;;
        back) device 10 shell input keyevent BACK ;;
        home) device 10 shell input keyevent HOME ;;
        app) device 10 shell am start -f 0x10200000 -n "$lab/app.dimmer.lab.replica.ReplicaActivity" -a android.intent.action.MAIN >/dev/null ;;
        down) for (( i = 0; i < ${with:-1}; i++ )); do device 10 shell input swipe 540 1700 540 700 250; done ;;
        up) for (( i = 0; i < ${with:-1}; i++ )); do device 10 shell input swipe 540 700 540 1700 250; done ;;
        swipe) device 10 shell input swipe 540 1700 540 500 120 ;;
        drag|left|right)
            read -r x y <<< "$(at "$with")" || true
            [[ -n ${y:-} ]] || { fault="FAIL: no $with on this page"; printf '%s\n' "$fault"; failed=1; return; }
            case $what in
                drag) device 10 shell input swipe "$x" "$y" "$x" "$((y > 500 ? y - 400 : 100))" 400 ;;
                left) device 10 shell input swipe 900 "$y" 250 "$y" 300 ;;
                right) device 10 shell input swipe 250 "$y" 900 "$y" 300 ;;
            esac ;;
        slow) # three times down and back with a slow finger on an element, which stays under it
            read -r x y <<< "$(at "$with")" || true
            [[ -n ${y:-} ]] || { fault="FAIL: no $with on this page"; printf '%s\n' "$fault"; failed=1; return; }
            for (( i = 0; i < 3; i++ )); do
                device 10 shell "input swipe $x $y $x $((y - 250)) 900; input swipe $x $((y - 250)) $x $y 900"
            done ;;
        fast)
            read -r x y <<< "$(at "$with")" || true
            [[ -n ${y:-} ]] || { fault="FAIL: no $with on this page"; printf '%s\n' "$fault"; failed=1; return; }
            device 10 shell input swipe "$x" "$y" "$x" 60 100 ;;
        twice) device 10 shell "input tap ${with/,/ }; input tap ${with/,/ }" ;;
        type) device 10 shell input text "$with" ;;
        wait) sleep "$with" ;;
        *) fail "unknown step $1" ;;
    esac
}

device 10 shell input keyevent HOME
[[ ${VIDEO:-0} == 1 ]] && { device 175 shell screenrecord --time-limit 170 /data/local/tmp/replica.mp4 & }
failed=0 number=0 lines=0
for each in "open:$page" "$@"; do
    number=$((number + 1))
    before=$(last_page) fault=
    [[ $each =~ ^((film|trace):)?(open|journey|cold) ]] && before=-1
    step "$each"
    # At once, for what shows only for a moment, and when everything has come to rest.
    picture "screencap -p" "$work/soon.png"
    sleep 2.5
    picture "screencap -p" "$work/rest.png"
    after=$(last_page)
    # Drawn once the page has come to rest, unless Dimmer has left it by then.
    for (( i = 0; i < 10; i++ )); do
        [[ $(inside "ls files" 2>/dev/null) == *"replica-$after.png"* ]] && break
        sleep 0.5
    done
    if [[ -z $fault && $each =~ ^((film|trace):)?tap: && $(inside 'cat files/replica-log.txt' | tail -n +$((lines + 1))) != *'touch on'* ]]; then
        fault='The touch did not reach the app'
        printf '%s\n' "$fault"
    fi
    if [[ $each =~ ^((film|trace):)?twice: ]] && inside 'cat files/replica-log.txt' | tail -n +$((lines + 1)) | grep -q ', opens '; then
        fault='FAIL: a tap reached the page behind'; printf '%s\n' "$fault"; failed=1
    fi
    # The page that the touch leads to has to have been opened, also if Dimmer has left it since.
    wanted=$(inside 'cat files/replica-log.txt' | tail -n +$((lines + 1)) | sed -n 's/.* touch on .*, opens //p' | tail -1 || true)
    if [[ -z $fault && $each =~ ^((film|trace):)?tap: && -n $wanted && $wanted != back ]] &&
        ! inside 'cat files/replica-log.txt' | tail -n +$((lines + 1)) | grep -qE " page [0-9]+ $wanted\$"; then
        fault="FAIL: $wanted did not open"; printf '%s\n' "$fault"; failed=1
    fi
    parts=()
    [[ $each =~ ^((film|trace):)?(open|journey|cold) ]] && before=$((after - 1))
    # Every page that was open during the step. Without a new one, the page as it is now.
    first=$((before + 1)); (( first > after )) && first=$after
    for (( n = first; n <= after; n++ )); do
        picture "run-as $lab cat files/replica-$n.png" "$work/$n.png" 2>/dev/null || true
        # Dimmer can leave a page before it has come to rest.
        [[ $(head -c 4 "$work/$n.png" | tail -c 3) == PNG ]] || continue
        parts+=("$work/$n.png" "without Dimmer: $(inside 'cat files/replica-log.txt' | awk -v n="$n" '$2 == "page" && $3 == n { print $4 }' | tail -1)")
    done
    if [[ -z $fault ]]; then
        found=$(inside 'cat files/replica-log.txt' | grep "rules find on page $after:" | tail -1 || true)
        what=
        # Pages that are blanked. The others are left.
        for name in FEED EXPLORE HOME FOR_YOU; do
            [[ $found == *"_$name"[,\;]* || $found == *"_$name" ]] || continue
            [[ ${BLOCK:-pages} == pages || " $BLOCK " == *"_${name,,} "* ]] && what="$what $([[ $name == EXPLORE ]] && echo grid || echo page)"
        done
        [[ ${BLOCK:-pages} == extras || ${BLOCK:-} == *_button* ]] && what="$what button"
        if [[ -n $what ]] && picture "run-as $lab cat files/replica-mask-$after.png" "$work/mask.png" 2>/dev/null; then
            fault=$(python tools/replica.py check "$work/$after.png" "$work/mask.png" "$work/rest.png" $what) || fault="FAIL: the pictures could not be compared"
            [[ $fault == FAIL* ]] && { printf '%s\n' "$fault"; failed=1; }
        fi
    fi
    file=$out-$(printf %02d "$number")-$(tr -c 'A-Za-z0-9_\n' - <<< "$each").png
    python tools/replica.py join "$(cygpath -m "$file")" "$app  $number  $each   blocked: ${BLOCK:-pages}" "$fault" "${parts[@]}" \
        "$work/soon.png" 'with Dimmer, at once' "$work/rest.png" 'with Dimmer, 2.5 s later' || failed=1
    printf 'SHOT %s\n' "$(cygpath -m "$file")"
    log=$(inside 'cat files/replica-log.txt' 2>/dev/null || true)
    # The time in milliseconds since the line before it.
    [[ $each =~ ^((film|trace):)?(open|journey|cold) ]] && lines=0
    awk -v from="$lines" 'NR > 1 { gap = $1 - last } { last = $1; $1 = ""; if (NR > from) printf "  +%d ms%s\n", gap, $0 }' <<< "$log"
    lines=$(grep -c . <<< "$log" || true)
done
if [[ ${VIDEO:-0} == 1 ]]; then
    device 10 shell pkill -INT screenrecord || true
    wait %1 2>/dev/null || true
    timeout 60 "$adb" -s emulator-5554 pull /data/local/tmp/replica.mp4 "$(cygpath -m "$out.mp4")" >/dev/null && printf 'VIDEO %s.mp4\n' "$(cygpath -m "$out")"
fi
rm -rf "$work"
exit "$failed"
