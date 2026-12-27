# Status

Updated: 27 December 2026. This is 0.3.0. The owner used 0.2.0 on their own Samsung phone (Android 15 or newer) and asked for better blocking. They also tried a test build of 0.3.0, and much of what is below follows from that. The base is still [version-2-plan.md](version-2-plan.md). Its results are in this file at commit ac161ae.

## What changed in 0.3.0

- A blocked page is never covered. Its button does nothing, and if the page is reached another way Dimmer presses the app's own Home button, else Back, else, as a last resort, the phone's Home. The number of tries is limited.
- A reel or short video sent in a chat goes back to the chat, with Back and never the Home button. This covers Instagram Reels, TikTok videos, Snapchat Spotlight, Facebook Reels and Reddit videos. The chat, and photos and ordinary videos in it, are left alone.
- A blocked feed is empty, in the app's own background colour. The app's top bar and tab bar stay usable. On Instagram and Facebook the stories row stays too, unless Stories is blocked as well.
- YouTube's blocked Home is empty around the small player, which stays usable, as do the tabs at the top.
- Following only was rewritten. The suggested feed is empty before, during and after the switch. The switch happens once each time the app is opened, with one more try.
- Covers stay in place while an app's window is still settling, and two reads in a row are enough on phones that never stop reporting changes.
- No message on screen.
- To find the background colour Dimmer takes a picture: of the app's window from Android 14, of the whole screen on Android 11 to 13, none on Android 10. It is reduced to colours in memory at once, never kept, saved or sent.
- Someone who agreed under 0.2.0 is asked once on Dimmer's home page. Blocking doesn't wait for the answer. The choice can be changed in Settings under Accessibility.

## Open: being worked on, not in this version

- Instagram Explore blank down to the tabs, with its tiles in black. The rules already describe the tiles, but nothing draws them yet.
- The area around a floating tab bar, on newer versions of Instagram and on Pinterest. Pictures can still show there.
- TikTok's top row.
- A new way to measure the colour behind a hidden button. Until then it can stand out from the bar.

## What is proven, and by what

**Tests on the PC.** They cover the rules, decisions, session, saved data and texts, on made-up screens and public screen dumps.

- `:core`: TODO-RESULTS
- `:app`: TODO-RESULTS

**Practice apps on the virtual phone (Android 16).** They imitate the nine apps, so they show that Dimmer acts as intended, not that it recognises the real ones.

- Normal pass: TODO-RESULTS
- Live pass (pages left, buttons that do nothing, empty feeds): TODO-RESULTS
- Time until an empty feed has the app's own colour: TODO-RESULTS
- Interface tests: TODO-RESULTS
- Update from 0.2.0 with access on, blocking before the new question is answered: TODO-RESULTS

**Rebuilt pages on the virtual phone.** `tools/replica.sh` opens pages rebuilt from public captures of Instagram, TikTok, YouTube, Snapchat, X, Facebook and Reddit. Names, places and sizes are those of the real app. Pictures, colours and timing are not, and Snapchat's chats are made up. There are none of Threads and Pinterest.

- Results: TODO-RESULTS

**Only the owner's phone can show:**

- Whether each page, feed and button is recognised in the real apps, and whether their Home button and Following tab react to Dimmer.
- Whether a blocked page is visible for a moment before Dimmer leaves it.
- Whether the empty feed has exactly the app's colour, in light and dark.
- Whether access stays on after the update, now that the service can also take screenshots. If it doesn't, Dimmer says "Access is off".
- How all of this behaves on One UI, with its battery limits.

## How to resume

1. Read this file, `D:/AndroidDev/v3-brief.md`, `version-2-plan.md` and `git log --all --oneline`.
2. Worktrees of subagents and Codex are in `D:/AndroidDev/wt/`. Codex: `/d/AndroidDev/codex-run.sh <worktree> <prompt file>`, reports in `D:/AndroidDev/codex-out/`. It writes code only. The coordinator builds and commits.
3. Build only with `tools/gw.sh`, one build at a time. Checks on the virtual phone: `tools/e2e.sh`, and `tools/replica.sh` for rebuilt pages. See `lab/README.md`.
4. The virtual phone is `dimmer36`. `/d/AndroidDev/phone.sh` runs it and restarts it after a crash. Never force-stop Dimmer there, that turns its access off.

## Known gaps

- Threads: we never had a capture of a real page. Its rule rests on names that other projects published.
- Instagram, Snapchat, TikTok, Facebook and X were only checked live on rebuilt pages. This version hasn't run in the real apps.
- YouTube: a Short opened from a link can't be told from one sent in a chat. Both are left the same way: with YouTube's Home button if it is on screen, else with Back.
- Reddit: Following only works only while the top bar is in view, and only on accounts that have the Following tab.
- Leaving an app with an empty feed: the feed shows for a moment while the app shrinks. The cover can't shrink with it, and Android reports the home screen only once it can be seen, so a cover that stayed would stand over the home screen. [An idea for Android 14 and newer](ideas/attached-overlay.md).
- Coming back from the home screen to a page with an empty feed: Dimmer covers the feed before it has read the page. If a home screen shortcut or widget opened something else, such as a chat, that is covered until the first read, at most 1.5 seconds.
- Pinterest: a photo can show at the top of the search field on a blocked Explore.
- Facebook: the "write a post" box stays visible above the stories row.
- Snapchat: blocking Discover also covers the row of public stories under the second heading of the Stories page. Its place in two captures suggests that it belongs to Discover, no capture names it. Blocking Stories empties the whole page, tiles included, but a friend's story opened elsewhere still plays.
- X and TikTok: a blocked Home feed or Video feed is empty on the Following tab too, because it is the same page.
- TikTok: a video opened from a profile or from search still plays when Video feed is blocked. Only Home and videos sent in a chat are covered.

## Not proven, and smaller limits

- No section is recorded as proven on a real app. The rules rest on public screen dumps and hand-made screens, and `proven` is false for each. YouTube on the virtual phone only shows "Update available", and updating it needs a Play sign-in.
- No rule, so no switch: Instagram Live and Shop, TikTok Explore and Shop, X Explore and video feed, Reddit Popular, Threads For You.
- Following only presses a tab or menu in the app. No source shows that every app reacts to that. On Instagram accounts where Following is said to open in the same place, it is only shown once its title was seen to say Following. In a language whose name for it isn't listed it stays empty.
- TikTok: if its tabs disappear while the feed stays, the suggested feed isn't recognised in that time.
- Only the buttons for Reels (Instagram, Facebook), Shorts, Spotlight and Snapchat's Map can be made to do nothing. Other blocked pages open and are then left.
- When an app answers so slowly that a read takes seconds, the window over a button can lag behind the bar by a few seconds.
- A schedule for an app that was removed stays in the list and does nothing until the app is added again. Deleting a schedule has no undo.
- Following is found by its name on Instagram (about 17 languages, most of them from translations or assumed), TikTok (seven languages) and YouTube (English), by its place or id on X and Reddit.
- Dimmer switches to Following once each time an app is opened, with one more try. If the user goes back, the suggested feed is empty. Opened anew means that the app started again or was left for 30 seconds.
- Snapchat Map rests on one source from July 2024. A Spotlight opened in a chat was never captured, so that rule is an assumption.
- Blocking Threads Home also empties a post opened from a link, because it opens as the feed with that post on top. A page with a back button is left alone.
- Left alone after review: a change in the last 0.4 s before Back or a press can be missed; a cover can stay up to 1.2 s too long; up to a minute of use is lost when an app is removed or Dimmer is killed.
- With comments open nothing is detected, so "Only in short videos" greyscale turns off meanwhile.
- With two controlled apps in split screen only the active half is blocked and counted.
- YouTube on the virtual phone is 19.17.42 and only shows "Update available". Feeds don't load, so Shorts can't be tested there. Updating needs a Play sign-in.
- Reddit videos is the weakest rule. Any video opened full screen is closed with Back, also one from a post or a chat.
- YouTube Home isn't recognised once scrolling has hidden both its top bar and the bar below. Facebook Home without its bars is recognised, on the assumption that no other page looks like it.
- If another app opens a blocked page directly and the Home button isn't on screen, Back can close that app.
- On a page that never stops changing, with an app so slow that a full read takes over 2 s, and only if Android hands out an outdated copy, a newly opened section can stay open for about 20 s. Found by reading the code, never seen.
- If Android reports window changes without a pause and leaves out the app's name, the app is only noticed 0.25 s after the reports stop.
- If Android can't say for longer than 7.75 s what is in front and then reports nothing, that opening is still missed.
- After a crash or a kill Android starts Dimmer again after 1 s, then 4 s, then 16 s. Nothing is blocked in that time.
- If Dimmer's service restarts while a TikTok Live or a Facebook story is open, that page isn't recognised until the app opens another window.
- Samsung stops apps that weren't opened for 16 days, and Dimmer's switch then stays on. Dimmer says so when it is opened, not before. Settings leads to Samsung's list of never sleeping apps, through an intent from Samsung's documentation that hasn't been tried on a Samsung. Dimmer can't read whether it is on that list.
- Used time is saved once a minute. If Android kills Dimmer, up to a minute of use plus the restart isn't counted (about 15 s in the test).
- Greyscale: Android fades it over 3 seconds and apps can't change that. After a restart, grey can stay until the first unlock plus a few seconds. Clearing Dimmer's storage while grey leaves it grey until Dimmer is opened or the mode is turned off. Checked through the display's colour matrix, not by eye. Android 15 untested.
- Greyscale on Samsung: on a real Samsung phone (Android 15 or newer) the screen stayed in colour although Android accepted the mode. Another app has the same report for One UI 7. Dimmer now uses colour correction there, after one command from a computer, or else the volume keys' accessibility shortcut, which the user gives to Color correction once. Both follow from source code and reports. Neither has been seen working on that phone yet. The same goes for Android 10 to 14.
- The shortcut was tested on the virtual phone (standard Android 16, with a build that took itself for a Samsung): setup noticed, grey on 1 to 2 s after opening a practice app and off after leaving, ten times out of ten, off again after the process was killed, off when Dimmer's access was turned off, and no press while the shortcut had another or a second target. The display's colour matrix was grey. Once, on a busy virtual phone, it took more than 4 s.
- The shortcut is a toggle that Android carries out later. Dimmer reads the settings before and after each press. After an unanswered press it keeps looking for a minute and undoes grey of its own whenever that shows up. It retries after 10 s and 60 s, at most four times in a row, and then again at the next visit. Tested with a simulated slow phone only. If its service can't run while the screen is grey (repeated crashes), the screen stays grey until it runs again or the user holds both volume keys. After a force stop, opening Dimmer alone isn't enough: its access has to be turned on again, or both volume keys held. If the shortcut is given to something else while the screen is grey, Dimmer doesn't press it, so grey stays.
- READY for the shortcut means that its settings are right. Whether a phone really answers is only known after the first press, so before that an icon can be grey too early. If the first two presses are ignored, Dimmer asks for the computer setup for an hour and then tries again.
- Colour correction is a setting that outlives Dimmer. With the permission from a computer: if Dimmer is force-stopped, loses the permission or is uninstalled while the screen is grey, it stays grey. Opening Dimmer undoes it after a force stop, a new grant after a lost permission. If Dimmer's storage was cleared while grey, or it was uninstalled, only turning off Color correction in Android's Accessibility settings helps.
- Android doesn't tell Dimmer about the grant from a computer. It is noticed when Dimmer is opened or at the next visit to a grey app.
- Ringing calls were tested with a made-up caller on the virtual phone. Answering one, a full-screen call and a real phone were not.
- A hardware keyboard or screen reader can still reach what is under a cover. With TalkBack on 0.2.0, a covered button was read out and opened with a double tap.
- Android 10 and 11 start on a white page in light mode, even with Dimmer set to Dark, until the settings are read. Android draws it before Dimmer runs.
- An empty feed starts in a colour that Dimmer remembers or expects for that app. It can be slightly off for a moment, until the picture is there.
- A hidden button can have the wrong colour for up to 64 s if the app changes its bar while the same page stays open: a picture is taken less and less often there. Found by reading the code and simulated only.
- If an app starts on a black page and the second picture shows no clear colour, an empty feed can stay black. Found by reading the code and simulated only.
- On Android 11 to 13 a hidden button at the edge with another hidden button beside it has no visible bar next to it, so its colour can be missing. Found by reading the code and simulated only.
- An app whose window refuses every picture is still asked about 6 times a minute. Found by reading the code and simulated only.
- Only a nearly white or nearly black background is taken from the picture (every channel at least 225, or at most 64), and only if it fills at least 60% of the strips at the top and bottom of the app. Otherwise the expected colour stays.
- Sound can keep playing behind an empty feed. Blocked pages are left, so they go quiet.
- If a screen changes during the second of two reads, Back can still land on the new screen. Waiting for a completely still screen would leave playing videos unblocked.
- Android on the virtual phone restarted its own core three times, at 02:37, 04:42 and 07:39. Each time its window manager had hung for over a minute; the stacks read at 04:42 and 07:39 show it waiting for its own picture of the app being left. No Dimmer code in them, and Dimmer used 0.7% of the processor at 07:39. The likeliest cause is the virtual phone's simulated graphics, but that isn't proven. Records: `D:\AndroidDev\research\watchdog-0739.txt`.
- The virtual phone itself hung at 02:35 while a screenshot was taken, with this PC almost out of memory. Cause not proven. It now has 3 GB instead of 2, set in `D:\AndroidDev\phone.sh`.
- On Android 10 to 12 Dimmer can't cheaply ask for a fresh copy of a screen, so one outdated element could hide a section until the screen changes. Untested there.
- While the keyboard is open, Android sometimes reports a whole page as hidden for as long as it's open, even when asked afresh. Seen on message pages of the practice apps, where nothing is blocked. A section could go unnoticed in that state.
- In landscape, on an unfolded phone or in split screen some rules can still miss their section, because they expect a part of the page to fill a share of the window. YouTube, X, Reddit and Pinterest now allow for a small split screen and TikTok for a wide one. Checked with made-up pages only.
- Some rules expect an app's tabs directly in their bar, such as YouTube's lower bar and X's Following tab and Explore button. If an update wraps them in one more container, the rules file needs an update.
- The practice Instagram froze once (01:12) while the virtual phone was nearly out of memory. Cause unknown.
- The release APK is signed with this PC's debug key. The debug and release apps have different ids, so settings don't move between them.

## Decisions

- Never write on or decorate another app. A blocked page is left, a blocked feed is empty.
- Allow or Block only. No waits, limits, counts, streaks or modes.
- Schedules only add blocks and grey, they never allow anything.
- Grey stays on under the notification shade on purpose, so the screen does not flash.
- Don't trim features to satisfy Play Store rules.
