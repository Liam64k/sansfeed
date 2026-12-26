# Status

Coordinator: the main chat. Updated after every merge.
Updated: 26 December 2026, 05:56

| Task | State | Who | Branch |
|---|---|---|---|
| Base project and contracts | done, builds and tests pass | coordinator | main |
| 1 Decision engine | merged, 58 tests pass | done | main |
| 1b Independent decision tests | merged | done | main |
| 2 Rules: Instagram, YouTube, TikTok, Facebook | merged at 9d2ffbb, 52 tests pass, no section proven on a real app | done | main |
| 3 Rules, other five apps, and review fixes | merged at 453d627, 90 rule tests pass, nothing proven on a real app | done | main |
| 4 Watcher service | 201992f on t4-service, not merged. One element that Android withholds, or a page of over 600 elements, used to stop all blocking on that page (still so on `main`). Now pages may have 3,000 elements and gaps. Measured on the virtual phone in the launcher, Settings, YouTube, Chrome and Play Store: 14 to 92 elements, nothing withheld, but only small pages. Public dumps of Instagram and TikTok: at most 347 elements; dumps leave out withheld ones. Also fixed: ten of twelve findings of the last reading review. Codex then found four problems that would block the merge and four smaller ones; seven are fixed in 5ff5895, one is a known gap (`docs/review-results.md`). fc085a2: 187 core and 461 app tests pass. Phone results so far: opened directly, Reels is covered, also on a slowed-down phone. 2 s after the feed it was covered and not left with Back; being explained. Left: the rest of the live runs, three small leftovers Codex found in the seven fixes (nothing blocks the merge), and why the first cover or pause is slow | subagent, Codex | t4-service |
| 5 Overlays | done, merged up to fd6d822. Real app end to end on 8821c4a, debug build, virtual phone, with a practice app: one pause when opening on Shorts, two when opening on Home first; whole-app greyscale on and off again; "Pause everything" stops both and they come back; the daily limit pause came about 20.6 s after the page was drawn with 20 s left, and still worked after Dimmer was killed on the way. Release build, five cold starts: 0.6 to 1.1 s. Left: 5-minute Shorts unlock and "Only in short videos" (both wait for the reading fixes) | waiting | t5-overlays |
| 6 Greyscale | e8c300d merged into t11-join. Works on the Android 16 virtual phone with modes access only | done | t11-join |
| 7 Storage and edits | merged at 9a99412, passes on the PC and 4 of 4 on the virtual phone | done | main |
| 8 Interface | merged up to d58cab7, all 34 screens have pictures in `docs/screens/`. On the phone: ScreensTest 16 of 16, AddAppsTest 3 of 3 (fails on the old page), Settings and Licences in the real app. In work: after Agree, show the page with the steps before Android's list; then new pictures for the changed texts | subagent | t8-interface |
| 9 Lab apps | merged, run on the phone | done | main |
| 10 Screen inspector | merged, 12 tests pass, not tried on the phone yet | done | main |
| 11 Join together | Normal pass on e61fb25: everything passes on all nine, except the Facebook message page while the keyboard is open, where the check was too strict (corrected). Slowed-down pass on that version, three apps: **a section stays open for at least 10 s when the app opens straight on it** (Instagram Reels, YouTube Shorts, TikTok feed); every later section was blocked. Kept in `D:\AndroidDev\research\slow-before.txt` to compare with. **To do once the four findings are fixed and merged:** all three passes on all nine, with `/d/AndroidDev/final-round-2.sh` | coordinator | main |
| 12 Adversarial review | first round done: `docs/review-results.md`. Codex on limits, unlocks, greyscale and storage: five findings, all accepted. All fixed and merged (0cf83a9, 1084048), so far with PC tests only. **Last review**, everything except the reading: ten findings, eight accepted and being fixed on t5-overlays (1 to 4) and t8-interface (6, 8, 9, 10). The reading has had its own reviews; what is merged last gets one more look | Codex, subagents | main |
| 13 Release version and README | merged (8a279d8). On the Android 16 virtual phone, by taps: install from Files, setup, and in the old real YouTube the wait before opening, greyscale and "Pause everything"; settings survive a killed process. A practice build shrunk like the release passed all 36 live checks on Instagram, YouTube and TikTok. Not tried: update over an installed version, a phone restart, the daily limit in the release | done | main |
| 14 Untidy pages | merged, tests only. On upright phones of three sizes, with gestures or buttons, with up to 2,500 extra elements and other odd layouts, every rule still finds its section and nothing else | done | main |

Contracts v2 (branch `contracts-v2`) came from the design review in `D:/AndroidDev/codex-out/codex-design-review.md`. It is on `main`.

## How to resume

1. Read this file, the plan in `docs/superpowers/plans/`, and `git log --all --oneline`.
2. Subagent and Codex worktrees are in `D:/AndroidDev/wt/`. The four chats started at 23:34 failed before doing anything, so subagents took over their tasks. New chats can only be started in direct reply to Liam.
3. Codex: `/d/AndroidDev/codex-run.sh <worktree> <prompt file>`. It writes code only. The coordinator builds and commits. Reports land in `D:/AndroidDev/codex-out/`.
4. Build only with `tools/gw.sh`. The virtual phone is `dimmer36`, with its files in `D:/AndroidDev/avd`.
5. Merge order: 1, 7, 2, 6, 5, 4, 8, 10, 9. Read each diff and run the tests before merging. Push `main` after each merge.

## Virtual phone

It crashed at 00:24 after a graphics error. `/d/AndroidDev/phone.sh` runs it and restarts it after a crash, up to five times. Runs are listed in `D:/AndroidDev/phone-runs.log`. Crash reports are kept in `D:/AndroidDev/crashes` and never sent.

## Who does what between parts

Full list: `D:/AndroidDev/research/join-findings.md`. Check each point again when joining.

- The interface alone revokes unlocks when an app is removed, before it edits the settings.
- The watcher throws away unsaved usage for an app that was removed.
- Greyscale is on only while the controlled app has focus, also in split screen.
- The manifest needs `.DimmerApp`, `<queries>` for each app and the home launcher, and the greyscale permissions.
- "Wait before opening" and "Wait" for a section are two choices: opening on Home and then going to Shorts gives two pauses, opening straight on Shorts gives one.

## Not proven, tell Liam

- YouTube on the virtual phone is 19.17.42 and only shows "Update available". Feeds don't load, so Shorts can't be tested there. Updating needs his Play sign-in.
- All 17 sections with a rule rest on public screen dumps and hand-made screens. `isProven` is false for each.
- No rule, so the switch is hidden: X Explore, X videos, Reddit Popular, Threads home. Threads has no section to block, only wait, limit and greyscale.
- Reddit videos is the weakest rule. Newer versions may open any tapped video in the same feed, and Back would close it.
- Opened Snapchat stories are not detected, only the Stories page.
- YouTube home and Facebook home (tabs on top) are lost once scrolling hides the top bar.
- A Story opened from an Instagram message counts as Stories, and a Facebook reel from Messenger counts as Reels.
- With comments open nothing is detected, so "Only in short videos" greyscale turns off meanwhile.

- On a page that never stops changing, with an app so slow that a full read takes over 2 s, and only if Android hands out an outdated copy, a newly opened section can stay open for about 20 s. Found by reading the code, never seen.
- In the first 5 s after an app opens, a section reached from a page that the rules don't know is covered instead of left with Back. On purpose: Back could close an app that is still loading.
- Speed on the busy virtual phone, debug build: a pause showed 0.9 to 5.9 s after the app came to the front, and the app can be used until then. When a limit ran out during use, the pause took 1.5 s to be drawn. After leaving an app the screen took 6 to 13 s to lose its grey. Real phones not measured.
- Used time is saved once a minute. If Android kills Dimmer, up to a minute of use plus the restart isn't counted (about 15 s in the test).
- Greyscale: Android fades it over 3 seconds and apps can't change that. After a restart, grey can stay until the first unlock plus a few seconds. Clearing Dimmer's storage while grey leaves it grey until Dimmer is opened or the mode is turned off. Checked through the display's colour matrix, not by eye. Android 15 and real phones untested; Android 10 to 14 needs a computer once and is untested.

- Final review, rejected and left as known gaps: with two controlled apps in split screen only the active half is blocked and counted; the "Reels blocked" notice ends when Back returns to another app; a shorter "Open for" doesn't change an unlock already running; no explanation of Android's Advanced Protection, which can refuse accessibility access.
- Ringing calls were tested with a made-up caller on the virtual phone. Answering one, a full-screen call and a real phone were not.
- A hardware keyboard or screen reader can still reach what is under a cover. With TalkBack, a covered button was read out and opened with a double tap.
- While another app's small floating window is in use over the controlled app, nothing is pressed and no pause appears, and a cover that would lie over it is left out. Under a window over more than half of it, the app counts as behind.
- A small window of another app that opens under a pause without taking the focus can't be used until "Not now" or the end of the wait. Making way would bring the pause straight back.
- Android 10 and 11 start on a white page in light mode, even with Dimmer set to Dark, until the settings are read. Android draws it before Dimmer runs.
- Sound keeps playing behind a cover (seen on the virtual phone). Left alone on purpose, because stopping it would also stop music from other apps. Reels, Shorts and Stories are left with Back, so they go quiet.
- If a screen changes during the second of two reads, Back can still land on the new screen. Waiting for a completely still screen would leave playing videos unblocked.
- Three early test runs had every pause and cover window refused by Android. Cause unknown, not seen since. A refused window is now tried once more.
- Android on the virtual phone killed and restarted itself at 04:42: its window manager had hung for 61 s in its own screen capture, with all processors kept busy by the slowed-down test. No Dimmer code in the stacks that were read. The phone was restarted at 04:54.
- The virtual phone itself hung at 02:35 while a screenshot was taken, with this PC almost out of memory. Cause not proven. It now has 3 GB instead of 2, set in `D:\AndroidDev\phone.sh`.
- On Android 10 to 12 Dimmer can't cheaply ask for a fresh copy of a screen, so one outdated element could hide a section until the screen changes. Untested there.
- While the keyboard is open, Android sometimes reports a whole page as hidden for as long as it's open, even when asked afresh. Seen on message pages of the practice apps, where nothing is blocked. A section could go unnoticed in that state.
- In landscape, on an unfolded phone or in split screen, with bars above and below, some rules can miss their section, because they expect a part of the page to fill a share of the window: home feeds of YouTube, X, TikTok, Reddit and Pinterest, and Facebook Reels. Seen with made-up pages only.
- If an app wraps its tabs in one more container, the YouTube home and X home rules stop matching. The rules file then needs an update.
- The practice Instagram froze once (01:12) while the virtual phone was nearly out of memory. Cause unknown.
- The release APK is signed with this PC's debug key. The debug and release apps have different ids, so settings don't move between them.

## Open decisions

- Interface review by Codex: `D:/AndroidDev/research/interface-review.md`, rulings sent to task 8 and 5.
- Grey stays on under the notification shade on purpose, so the screen does not flash.
- Whole-app review by Codex: `D:/AndroidDev/research/whole-app-review.md`. Rejected: H3 (a visit is one app in front, so a new window keeps the countdown), M2 (debug only), L3 (rare).
- Storage review by Codex (`D:/AndroidDev/research/storage-review.md`): one of seven findings fixed. The rest need a restart plus a clock change, a full disk, or going back to an older version of the app, and this app isn't meant to be cheat-proof. A restart can cost up to a minute of an unlock.

- Decided: finishing the opening wait seconds before the daily limit still gives the limit pause too. It is rare, and hiding it would make the limit unclear.

## Liam's instructions

- Core first: blocking, greyscale, wait, limits. Every app customizable, and all at once.
- Clean, plain, high-end interface. No slop. Take the time needed.
- Don't trim features to satisfy Play Store rules.
- Keep many agents working, check every 30 minutes, continue at 4AM by itself.
- Finish with an adversarial review of everything.
