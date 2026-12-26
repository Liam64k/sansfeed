# What became of the final reviews

Four reviewers and Codex attacked the finished app on 26 December 2026, and Codex then attacked the fixes. The reviews wrote 38 failing or checking tests, plus 13 for the fixes. This lists how they stand on `main`. The tests themselves are on the branches `final-a` to `final-e`.

26 of the first 38 pass. 11 of the 13 later ones pass and are part of the normal tests. The rest:

| Test | Why it still fails |
|---|---|
| Not now never calls a section blocked | Fixed. The test looks for the old words, the cover now says "paused" and has an Open button |
| Nothing is left after removing all data, even if Undo is tapped | Fixed on screen: the Undo message goes away. The test skips the screen |
| Grey that failed to start once is tried again | Fixed in the watcher, which asks again after 5 seconds. The test only looks at the greyscale part |
| Opening For You after its wait; For You allowed while Home feed is blocked | Decided: For You is part of X's home feed, and the app says so |
| Grey only in short videos with the starting settings | Decided: the app says there is nothing to turn grey while they are blocked |
| For You in every language | Known gap, and the app says so |
| A shorter "Open for" applies at once | Rejected: what is already open stays open for as long as promised |
| A blocked section however the app was opened | Known gap: a Facebook story opened directly has no area to cover |
| Two controlled apps in split screen (2 tests) | Known gap: only the half in use is blocked and counted |
| Greyscale asks the phone nothing while starting | Rejected: a small cost once at start |
| Back on a read that changed meanwhile (fixes) | Accepted risk, or playing videos would never be left |
| An unlock returning after the service stops, removal and Undo (fixes) | Rejected: needs three rare things at once |

## The two changes merged after that

Codex read 110ed36 (small windows of other apps) and 3bce597 (change of theme) afterwards and found three things.

| Finding | Verdict |
|---|---|
| A cover can take taps meant for a small window that overlaps it a little | Fixed: a fixed tolerance instead of 2% of the cover |
| A pause doesn't make way for a small window that opens without focus | Rejected: the pause would come straight back and flicker. "Not now" works |
| White start on Android 10 and 11 with Dark chosen | Known gap: Android draws it before Dimmer runs |

## How the screen is read, reviewed again

After a bug with slow phones and its fix (4f8bf36), Codex reviewed all changes to the reading since 1842e9f. Shortened report: `D:/AndroidDev/research/reading-review.md`. All four findings are accepted.

| Finding | State |
|---|---|
| One slow read turns fresh reads off for the rest of the visit | fixed in 459e3c0, not merged yet |
| Window checks throw away the progress of a slow read | fixed in 459e3c0, not merged yet |
| A page read only in part counts as proof that a section wasn't there | partly fixed in 459e3c0, rest see below |
| One missing page after hidden ones ends the checking | fixed in 459e3c0, not merged yet |

## Limits, unlocks, greyscale and storage, reviewed again

Codex, on 928d836: `D:/AndroidDev/research/limits-late-review.md`. All five findings were checked in the code and accepted. 23 other situations were followed by hand and found right.

| Finding | State |
|---|---|
| Android 10 to 14: greyscale the user turns on within 10 s of leaving an app is turned off again later | fixed in d2cddc5. After a killed process Dimmer still undoes it, so that a phone is never left grey |
| A ringing call over a grey app leaves the call screen grey | fixed in 2f45461 |
| A time zone change can move up to a minute of use to another day | fixed in 15448eb |
| While the phone rings, used time isn't saved every minute | fixed in 0cf83a9 |
| Add apps shows old starting settings after an Undo | fixed in 1084048 |

### Third review of the reading, on 459e3c0

`D:/AndroidDev/research/reading-final-review.md`. Finding 1 was checked in the code by the coordinator; it is in every version so far.

| Finding | Decision |
|---|---|
| 1. No shipped rule works on a page with one withheld element or more than 600 | accepted, first |
| 2. Back can land on a page opened during a slow read | accepted |
| 3. A slow first read can make an app opened on Reels look like a visit from inside | accepted |
| 4. A window without a known owner is given up after three tries | accepted |
| 5. The 5 s limit doesn't cover the whole read | accepted |
| 6. Fresh reads can be 24 to 30 s apart on a slow page | accepted |
| 7. Visible outdated elements on Android 10 to 12 | known gap |
| 8. The last look after opening comes after 1 s | accepted |
| 9. A busy main thread makes old evidence look new | accepted |
| 10. Loading settings, unlocks and used time delays a block | only the used time |
| 11. A slow page with a playing video is read without a rest | accepted |
| 12. An incomplete read can end a visit | accepted |

### Fourth review of the reading, on bbaca1e

Codex: `D:/AndroidDev/research/reading-final-2-review.md`. Findings 1 to 4 block the merge and were checked in the code by the coordinator. Nothing found that makes blocking slower on a normal fast phone.

| Finding | Decision |
|---|---|
| 1. Back can still close an app that opens straight on Reels after a loading page of 30 or more elements | accepted; when in doubt, cover |
| 2. A withheld tab makes the next one count as the first, so the wrong tab is blocked | accepted |
| 3. While the used time is still loading, a cover stays over a page that no longer has the section | accepted |
| 4. On a slow, changing page the rests keep an old cover up | accepted |
| 5. A read from before a page opening can still confirm a cover or Back | accepted |
| 6. The second try for a withheld element ignores the time limit | accepted |
| 7. An app that answers nothing is asked again without a rest | accepted |
| 8. On a page that never stops changing, a new section can wait about 20 s for a fresh read | known gap |

Codex then checked the seven fixes (201992f): `D:/AndroidDev/research/seven-fixes-review.md`. All seven examples are fixed and nothing blocks the merge. Three rare leftovers were found and accepted: a cover whose area expired while the used time is still loading, a pause started on a read from before a page opening, and a second request for the page after the user has left.

## Last review: everything except the reading

Codex, on 201992f: `D:/AndroidDev/research/last-review-app.md`. It played through the first days with the app, compared every text with the code, and checked the privacy claims. Those hold, apart from finding 1. Found nothing that should stop a normal fresh install.

| Finding | Decision |
|---|---|
| 1. If Android kills Dimmer during "Remove all data", used time and unlocks stay behind | accepted |
| 2. A damaged settings file turns everything off without a word | accepted |
| 3. A wait that was interrupted on Reels carries on for Stories | accepted |
| 4. TikTok turns grey although Dimmer says there is nothing to turn grey | accepted |
| 5. After changing the daily limit, time already opened past the old limit still runs | rejected: what was opened stays open for as long as promised |
| 6. Undo is gone after turning the phone | accepted |
| 7. Today's use still counts after removing an app and adding it again | rejected: it is real use |
| 8. The line for all apps leaves out sections that all of them block | accepted |
| 9. "Used 0 min today" while the number is still loading | accepted |
| 10. An app whose icon can't be loaded counts as not installed | accepted |

### Check of what changed after that

Codex, on 6d7db02: `D:/AndroidDev/research/newest-changes-review.md`. The setup route, the countdown, TikTok's greyscale, the icons, the shortened line and the three reading fixes were found right.

| Finding | Decision |
|---|---|
| 1. Killed during "Remove all data", and the settings file is damaged before the next start: used time stays | rejected: two rare things at once |
| 2. Undo tapped during "Remove all data" puts the app back | accepted |
| 3. A save that began just before the removal can land after it | rejected: it would have to hang through two storage steps, and leaves at most a minute of use, deleted after 7 days |
| 4. If clearing fails again at the next start, only "Couldn't save" is shown | rejected: needs storage that keeps failing; nothing new is saved until the old data is gone |
| 5. After a killed process, Home can hide the line about damaged settings | accepted |
| 6. The line for all apps promises greyscale in short videos that some apps block | accepted |
| 7. Yesterday's minutes show as today's for a moment after midnight | accepted |
