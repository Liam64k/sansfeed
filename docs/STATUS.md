# Status

Updated: 26 December 2026. Version 2 (0.2.0) is finished and on `main`. What it does: [version-2-plan.md](version-2-plan.md). Version 1 is commit 1b54c77, with its own history in this file there.

## Checks of version 2

- PC: every test in `:core` and `:app` passes.
- Virtual phone, practice apps only, all nine: the normal pass gave 250 passed, 0 failed. The live passes on the final code gave 158 passed, 3 failed: Instagram's direct Reels, TikTok's direct Live and Instagram's Following only.
- Those three came while the virtual phone was failing. Its graphics process used a whole core, covers took 6 to 10 s, and half an hour later Android there broke down. After a restart the Instagram and TikTok live passes ran three times: 129 passed, 0 failed, covers in 1.4 to 2.4 s. The other seven apps weren't repeated after the restart, they had passed before it.
- So on a phone that is this overloaded, a section can stay open for 10 s or longer.
- A schedule began and ended on the second while the app was open. Use was counted per app and section.
- The release APK installs over 0.1.0 and opens in about 1.1 s. Old settings keep their blocks, Wait becomes Allow, limits are dropped.
- Interface: all seven test classes pass on the virtual phone, before the last fixes to the usage total.
- Reviewed by Codex twice and by one agent. What held up is fixed, the rest is listed below.

## How to resume

1. Read this file, `version-2-plan.md` and `git log --all --oneline`.
2. Worktrees of subagents and Codex are in `D:/AndroidDev/wt/`. Codex: `/d/AndroidDev/codex-run.sh <worktree> <prompt file>`, reports in `D:/AndroidDev/codex-out/`. It writes code only. The coordinator builds and commits.
3. Build only with `tools/gw.sh`, one build at a time. Checks on the virtual phone: `tools/e2e.sh`, see `lab/README.md`.
4. The virtual phone is `dimmer36`. `/d/AndroidDev/phone.sh` runs it and restarts it after a crash. Never force-stop Dimmer there, that turns its access off.

## Not proven or known gaps

- No section is proven on a real app. The rules rest on public screen dumps and hand-made screens, and `proven` is false for each. YouTube on the virtual phone only shows "Update available", and updating it needs a Play sign-in.
- No rule, so no switch: Instagram Live and Shop, TikTok Explore and Shop, X Explore and video feed, Reddit Popular, Threads For You.
- Following only presses a tab or menu in the app. No source shows that every app reacts to that. If nothing happens, the suggested feed is covered. Except on Instagram: when its menu takes the press and closes but the page looks the same, Dimmer believes it, because on some accounts Following is said to open in the same place.
- TikTok: if its tabs disappear while the feed stays, the suggested feed isn't recognised in that time.
- When an app answers so slowly that a read takes seconds, the cover over a hidden button can lag behind the bar by a few seconds.
- A schedule for an app that was removed stays in the list and does nothing until the app is added again. Deleting a schedule has no undo.
- Following is found by its name on TikTok (seven languages) and YouTube (English), by its place or id on Instagram, X and Reddit.
- Instagram: after Following has been opened once in a visit and the user goes back, the suggested feed is covered.
- Snapchat Map and Discover rest on one source from 2024.
- Threads Home also covers a post opened from a link, if the feed is behind it.
- Left alone after review: a change in the last 0.4 s before Back or a press can be missed; a cover can stay up to 1.2 s too long; up to a minute of use is lost when an app is removed or Dimmer is killed.
- With comments open nothing is detected, so "Only in short videos" greyscale turns off meanwhile.
- With two controlled apps in split screen only the active half is blocked and counted.
- YouTube on the virtual phone is 19.17.42 and only shows "Update available". Feeds don't load, so Shorts can't be tested there. Updating needs his Play sign-in.
- Reddit videos is the weakest rule. Newer versions may open any tapped video in the same feed, and Back would close it.
- YouTube home and Facebook home (tabs on top) are lost once scrolling hides the top bar.
- If another app opens a blocked section directly while its app is already in front, Back can close that app.
- On a page that never stops changing, with an app so slow that a full read takes over 2 s, and only if Android hands out an outdated copy, a newly opened section can stay open for about 20 s. Found by reading the code, never seen.
- In the first 5 s after an app opens, a section reached from a page that the rules don't know is covered instead of left with Back. On purpose: Back could close an app that is still loading.
- If Android reports window changes without a pause and leaves out the app's name, the app is only noticed 0.25 s after the reports stop.
- If Android can't say for longer than 7.75 s what is in front and then reports nothing, that opening is still missed.
- After a crash or a kill Android starts Dimmer again after 1 s, then 4 s, then 16 s. Nothing is blocked in that time.
- Used time is saved once a minute. If Android kills Dimmer, up to a minute of use plus the restart isn't counted (about 15 s in the test).
- Greyscale: Android fades it over 3 seconds and apps can't change that. After a restart, grey can stay until the first unlock plus a few seconds. Clearing Dimmer's storage while grey leaves it grey until Dimmer is opened or the mode is turned off. Checked through the display's colour matrix, not by eye. Android 15 untested.
- Greyscale on Samsung: on a real Samsung phone (Android 15 or newer) the screen stayed in colour although Android accepted the mode. Another app has the same report for One UI 7. Dimmer now uses colour correction there, after one command from a computer. That follows those reports and Android's documentation. It hasn't been seen working on that phone yet. The same goes for Android 10 to 14.
- Colour correction is a setting that outlives Dimmer. If Dimmer is force-stopped, loses the permission or is uninstalled while the screen is grey, it stays grey. Opening Dimmer undoes it after a force stop, a new grant after a lost permission. If Dimmer's storage was cleared while grey, or it was uninstalled, only turning off Color correction in Android's Accessibility settings helps.
- Android doesn't tell Dimmer about the grant. It is noticed when Dimmer is opened or at the next visit to a grey app.
- Ringing calls were tested with a made-up caller on the virtual phone. Answering one, a full-screen call and a real phone were not.
- A hardware keyboard or screen reader can still reach what is under a cover. With TalkBack, a covered button was read out and opened with a double tap.
- Android 10 and 11 start on a white page in light mode, even with Dimmer set to Dark, until the settings are read. Android draws it before Dimmer runs.
- Sound keeps playing behind a cover (seen on the virtual phone). Left alone on purpose, because stopping it would also stop music from other apps. Reels, Shorts and Stories are left with Back, so they go quiet.
- If a screen changes during the second of two reads, Back can still land on the new screen. Waiting for a completely still screen would leave playing videos unblocked.
- Android on the virtual phone restarted its own core three times, at 02:37, 04:42 and 07:39. Each time its window manager had hung for over a minute; the stacks read at 04:42 and 07:39 show it waiting for its own picture of the app being left. No Dimmer code in them, and Dimmer used 0.7% of the processor at 07:39. The likeliest cause is the virtual phone's simulated graphics, but that isn't proven. Records: `D:\AndroidDev\research\watchdog-0739.txt`.
- The virtual phone itself hung at 02:35 while a screenshot was taken, with this PC almost out of memory. Cause not proven. It now has 3 GB instead of 2, set in `D:\AndroidDev\phone.sh`.
- On Android 10 to 12 Dimmer can't cheaply ask for a fresh copy of a screen, so one outdated element could hide a section until the screen changes. Untested there.
- While the keyboard is open, Android sometimes reports a whole page as hidden for as long as it's open, even when asked afresh. Seen on message pages of the practice apps, where nothing is blocked. A section could go unnoticed in that state.
- In landscape, on an unfolded phone or in split screen, with bars above and below, some rules can miss their section, because they expect a part of the page to fill a share of the window: home feeds of YouTube, X, TikTok, Reddit and Pinterest, and Facebook Reels. Seen with made-up pages only.
- If an app wraps its tabs in one more container, the YouTube home and X home rules stop matching. The rules file then needs an update.
- The practice Instagram froze once (01:12) while the virtual phone was nearly out of memory. Cause unknown.
- The release APK is signed with this PC's debug key. The debug and release apps have different ids, so settings don't move between them.

## Decisions

- Allow or Block only. No waits, limits, counts, streaks or modes.
- Schedules only add blocks and grey, they never allow anything.
- Grey stays on under the notification shade on purpose, so the screen does not flash.
- Don't trim features to satisfy Play Store rules.
