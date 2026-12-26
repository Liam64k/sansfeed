# Status

Coordinator: the main chat. Updated after every merge.
Updated: 26 December 2026, 09:13. The build is finished; what is open is under "Not proven".

| Task | State | Who | Branch |
|---|---|---|---|
| Base project and contracts | done, builds and tests pass | coordinator | main |
| 1 Decision engine | merged, 58 tests pass | done | main |
| 1b Independent decision tests | merged | done | main |
| 2 Rules: Instagram, YouTube, TikTok, Facebook | merged at 9d2ffbb, 52 tests pass, no section proven on a real app | done | main |
| 3 Rules, other five apps, and review fixes | merged at 453d627, 90 rule tests pass, nothing proven on a real app | done | main |
| 4 Watcher service | merged (fdacdf5): 188 core and 480 app tests pass. A withheld element or a page of up to 3,000 elements no longer stops all blocking; three more rounds of Codex findings are fixed (`docs/review-results.md`). Live on the virtual phone, normal pass: Instagram 16 of 16, YouTube 11 of 11, TikTok 9 of 9. From the feed Back came in every round where the feed had really opened and no build ran alongside (6 of 6). A cover was visible over a conversation for at most 1.0 s. Measured on real pages: 14 to 92 elements, nothing withheld, but only small pages; public dumps of Instagram and TikTok have at most 347. After the phone's restart, from the tap until a cover or pause was drawn, in a build shrunk like the release: 1.1 to 1.3 s the first time after Dimmer starts, 0.5 to 1.5 s later. Drawing one pause unseen after the start would save about 0.15 s once per start, so it was left out (branch `idea/warm-up`). Two pauses missing in one test round were the virtual phone's fault: its display had frozen and the app never appeared. The search found a gap in the code, never seen on the phone: if Android fills its window list late and reports nothing afterwards, Dimmer could miss an app opening. Fixed in 8c81053 (up to five looks over 7.75 s); merged. Codex found no new bug in it. Instagram passed 16 of 16 live, and a still app already in front was noticed 3 of 3 times (the extra looks weren't needed there, so only PC tests prove them). The final round is under 11 | done | main |
| 5 Overlays | done; review fixes 1 to 4 merged (aad6812), PC tests only. Real app end to end on 8821c4a: waits, greyscale, "Pause everything", daily limit and a killed process worked. On fdacdf5: "Only in short videos" turns grey in Shorts and back after leaving them; never grey while Shorts or TikTok's feed are blocked. After a 5-minute Shorts unlock the pause was back 0.6 to 1.4 s after the time was over, on a still screen, also when Dimmer was killed on the way. An interrupted wait starts over for another section. "Remove all data" was finished after a kill, with the service on and off | done | main |
| 6 Greyscale | e8c300d merged into t11-join. Works on the Android 16 virtual phone with modes access only | done | t11-join |
| 7 Storage and edits | merged at 9a99412, passes on the PC and 4 of 4 on the virtual phone | done | main |
| 8 Interface | done and merged (a28f800), with every accepted review point and all pictures. On the phone: ScreensTest 17 of 17, DamagedSettingsTest 4, AppPageTest 3, AccessRouteTest 3, AddAppsTest 3, all passed; Undo survived turning the phone. Not proven: a page restored after a real kill with a damaged file | done | main |
| 9 Lab apps | merged, run on the phone | done | main |
| 10 Screen inspector | merged, 12 tests pass, not tried on the phone yet | done | main |
| 11 Join together | the final round on ef3187b, all nine apps: live pass clean (110 checks), normal pass clean (240). Slowed-down pass (three endless loops on the phone): 81 passed, 6 failed. Three of those were Android on the virtual phone hanging again at 08:37 (Reddit unfinished, Pinterest and Threads not run). The other three are the first cover after Dimmer starts, on Instagram, Facebook and Reddit: with the debug build it was drawn 7.5 to 9.3 s after opening the app, and the check allows 10 s with half a second of rest. Measured again after restarting the phone (`D:\AndroidDev\slow-check`), from opening the app to the drawn first cover: a build shrunk like the release 1.2 to 1.5 s on the busy phone (5 of 5) and 0.7 to 1.0 s on an idle one, the debug build 2.4 s. So the delay came from the virtual phone, slow after two hours, and the debug build; Dimmer stays as it is. The slowed-down pass now allows 20 s for that one check and reports the time. Repeated on all nine apps at 09:10: 110 passed, 0 failed, first cover within 1.9 to 3.7 s (debug build) | done | main |
| 12 Adversarial review | first round done: `docs/review-results.md`. Codex on limits, unlocks, greyscale and storage: five findings, all accepted. All fixed and merged (0cf83a9, 1084048); the storage tests also pass on the phone (StorageMainThreadTest 1, StorageDeviceTest 3). **Last review**, everything except the reading: ten findings, eight accepted, fixed and merged. A check of what changed since then found seven small points, four accepted (`docs/review-results.md`). The reading has had its own reviews; what is merged last gets one more look | Codex, subagents | main |
| 13 Release version and README | merged (8a279d8). On the Android 16 virtual phone, by taps: install from Files, setup, and in the old real YouTube the wait before opening, greyscale and "Pause everything"; settings survive a killed process. A practice build shrunk like the release passed all 36 live checks on Instagram, YouTube and TikTok. The final APK installed as an update over an older one, and after a phone restart Dimmer ran again by itself; settings and access survived both. Not tried: the daily limit in the release | done | main |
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
- With comments open nothing is detected, so "Only in short videos" greyscale turns off meanwhile, and an unlock that ends meanwhile gets its pause only when the comments are closed.
- If another app opens a blocked section directly while its app is already in front, Back can close that app.

- On a page that never stops changing, with an app so slow that a full read takes over 2 s, and only if Android hands out an outdated copy, a newly opened section can stay open for about 20 s. Found by reading the code, never seen.
- In the first 5 s after an app opens, a section reached from a page that the rules don't know is covered instead of left with Back. On purpose: Back could close an app that is still loading.
- If Android reports window changes without a pause and leaves out the app's name, the app is only noticed 0.25 s after the reports stop.
- If Android can't say for longer than 7.75 s what is in front and then reports nothing, that opening is still missed.
- After a crash or a kill Android starts Dimmer again after 1 s, then 4 s, then 16 s. Nothing is blocked in that time.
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
- Android on the virtual phone restarted its own core three times, at 02:37, 04:42 and 07:39. Each time its window manager had hung for over a minute; the stacks read at 04:42 and 07:39 show it waiting for its own picture of the app being left. No Dimmer code in them, and Dimmer used 0.7% of the processor at 07:39. The likeliest cause is the virtual phone's simulated graphics, but that isn't proven. Records: `D:\AndroidDev\research\watchdog-0739.txt`.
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
