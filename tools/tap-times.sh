#!/usr/bin/env bash
# Six taps on Explore from the blocked feed of the Instagram replica, and how long its pictures can be seen. Git Bash.
#   tools/tap-times.sh film     how long pictures stand in the place of the stories row
#   tools/tap-times.sh trace    from the touch to Dimmer's order, and from there to its finished frame
# Three taps with the tab selected already when Dimmer asks, then three with it not selected yet. The same settings as
# in tools/replica.sh: DIMMER_BUILT=1, DIMMER_FIRST. Compare only runs of the same kind, a film slows the phone as well.
set -uo pipefail
cd "$(dirname "$0")/.."
how=${1:-film}
[[ $how == film || $how == trace ]] || { echo 'usage: tools/tap-times.sh film|trace'; exit 1; }
tap=$how:tap:search_tab
log=$(mktemp)
BLOCK="instagram_feed instagram_reels instagram_explore instagram_reels_button" bash tools/replica.sh instagram feed wait:3 "$tap" \
    open:feed wait:3 "$tap" open:feed wait:3 "$tap" tabs:late open:feed wait:3 "$tap" open:feed wait:3 "$tap" open:feed wait:3 "$tap" | tee "$log"
result=${PIPESTATUS[0]}
echo 'The first three: tab selected already. The last three: not yet.'
sed -n "s/^SHOT \(.*\)-$how-tap-search_tab\.png/\1-$([[ $how == film ]] && echo film.mp4 || echo trace.txt)/p" "$log" | xargs python tools/tap-times.py
rm -f "$log"
exit "$result"
