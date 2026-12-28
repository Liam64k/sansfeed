# Status

Updated: 27 December 2026. This is 0.3.1, see its [release notes](releases/0.3.1.md). The owner used 0.2.0 on their own Samsung phone (Android 15 or newer) and asked for better blocking. They also tried a test build of 0.3.0, and much of what is below follows from that. The base is still [version-2-plan.md](version-2-plan.md). Its results are in this file at commit ac161ae.

## What changed in 0.3

- A blocked page is never covered. Its button does nothing, and if the page is reached another way Dimmer presses the app's own Home button, else Back, else, as a last resort, the phone's Home. The number of tries is limited.
- A reel or short video sent in a chat goes back to the chat, with Back and never the Home button. This covers Instagram Reels, TikTok videos, Snapchat Spotlight, Facebook Reels and Reddit videos. The chat, and photos and ordinary videos in it, are left alone.
- A blocked feed is empty, in the app's own background colour. The app's top bar and tab bar stay usable. On Instagram and Facebook the stories row stays too, unless Stories is blocked as well.
- YouTube's blocked Home is empty around the small player, which stays usable, as do the tabs at the top.
- Following only was rewritten. The suggested feed is empty before, during and after the switch. The switch happens once each time the app is opened, with one more try.
- Covers stay in place while an app's window is still settling, and two reads in a row are enough on phones that never stop reporting changes.
- A blocked Explore on Instagram keeps its grid, with every tile black. The page's colour goes on behind and beside a floating tab bar, on Pinterest too.
- A hidden button gets the colours of the bar beside it, row by row. Hiding one asks about pictures if the user hasn't agreed to them. Without them the button stays visible and only takes the touches.
- A blocked button answers a touch with a faint shade for 150 ms.
- No message on screen.
- To find the background colour Dimmer takes a picture: of the app's window from Android 14, of the whole screen on Android 11 to 13, none on Android 10. It is reduced to colours in memory at once, never kept, saved or sent.
- Someone who agreed under 0.2.0 is asked once on Dimmer's home page. Blocking doesn't wait for the answer. The choice can be changed in Settings under Accessibility.

## What is proven, and by what

**Tests on the PC.** They cover the rules, decisions, session, saved data and texts, on made-up screens and public screen dumps.

- `:core`: all 335 pass
- `:app`: 956 of 973 pass, 4 switched off, 13 fail (known rare cases), on 70321a6

**Practice apps on the virtual phone (Android 16).** They imitate the nine apps, so they show that Dimmer acts as intended, not that it recognises the real ones.

- Normal pass: not run on 0.3.1-test
- Live pass (pages left, buttons that do nothing, empty feeds): not run on 0.3.1-test
- Time until an empty feed has the app's own colour: not run on 0.3.1-test
- Interface tests: not run on 0.3.1-test
- Update from 0.2.0 with access on, blocking before the new question is answered: not run on 0.3.1-test

**Real apps on a virtual phone.** `tools/real.sh` runs a separate virtual phone (`realapps`, connection 5556) with the genuine Play Store. It runs apps made for normal phones too. The owner signs in once; after that the real apps can be installed, opened, photographed and filmed with and without Dimmer. Never wipe it, sign out, or write, like, follow or post from it. The other scripts use `dimmer36` and don't touch it.

**Rebuilt pages on the virtual phone.** `tools/replica.sh` opens pages rebuilt from public captures of Instagram, TikTok, YouTube, Snapchat, X, Facebook and Reddit. Names, places and sizes are those of the real app. Pictures, colours and timing are not, and Snapchat's chats are made up. There are none of Threads and Pinterest.

- Results: not run on 0.3.1-test

**Only a real phone can show:**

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

No rule is proven in the real apps: `proven` is false for each. They rest on public screen dumps and hand-made screens.

**In the apps**

- Threads: we never had a capture of a real page. Its rule rests on names that other projects published. Blocking its Home feed also empties a post opened from a link, because it opens as the feed with that post on top. A page with a back button is left alone.
- Pinterest: there are screenshots and captures from others, but no rebuilt page. A photo can show at the top of the search field on a blocked Explore.
- TikTok: the video still shows through behind the row of tabs at the top of a blocked Video feed. Following is empty too, because it is the same page. A video opened from a profile or from search still plays.
- X: a blocked Home feed is empty on the Following tab too, because it is the same page. A video opened in full screen leads on to more videos, and nothing blocks that. [The idea](ideas/x-video-feed.md) waits for the owner's decision.
- Facebook: the "write a post" box stays visible above the stories row. Home without its bars is recognised on the assumption that no other page looks like it.
- Snapchat: blocking Discover also covers the row of public stories under the second heading of the Stories page. Its place in two captures suggests that it belongs to Discover, no capture names it. Nothing is covered until the large tiles are there. Blocking Stories empties the whole page, but a friend's story opened elsewhere still plays. The rule for Map rests on one source from July 2024, and a Spotlight in a chat was never captured.
- YouTube: a Short is left with YouTube's Home button if it is on screen, else with Back. If another app opened it, one Back from Home then leads to that app, which was only tried in tests. A tap within half a second of Dimmer's own Home press isn't noticed, so that Back still comes. Home isn't recognised once scrolling has hidden both its top bar and the bar below.
- Reddit: any video opened full screen is closed with Back, also one from a post or a chat. This is the weakest rule.
- No rule, so no switch: Instagram Live and Shop, TikTok Explore and Shop, X Explore and video feed, Reddit Popular, Threads For You.

**Following only**

- It presses a tab or a menu in the app. No source shows that every app reacts to that.
- Following is found by its name on Instagram (about 17 languages, most of them from translations or assumed), TikTok (seven) and YouTube (English), and by its place or id on X and Reddit. In any other language the suggested feed stays empty.
- The switch happens once each time the app is opened, with one more try. Opened anew means that the app started again or was left for 30 seconds. If the user goes back to the suggested feed, it is empty.
- On Instagram accounts where Following opens on Home itself, it only shows once its title was seen to say Following.
- TikTok: the suggested feed isn't recognised while the tabs at the top are gone.
- Reddit: only while the top bar is in view, and only on accounts that have the Following tab.

**What can be seen for a moment**

- Leaving an app with an empty feed: the feed shows while the app shrinks. The cover can't shrink with it, and Android reports the home screen only once it can be seen, so a cover that stayed would stand over the home screen. [An idea for Android 14 and newer](ideas/attached-overlay.md).
- Coming back: the feed can show until the cover is drawn, 0.5 to 1.2 seconds on the virtual phone. Straight from the home screen Dimmer covers it before it has read the page. If a shortcut or widget opened something else, such as a chat, that is covered until the first read, at most 1.5 seconds.
- Only the buttons for Reels (Instagram, Facebook), Shorts, Spotlight and Snapchat's Map can do nothing. Other blocked pages open and are then left. A sideways swipe on Instagram's Home still opens Reels, which is then left.
- A hidden button takes the colours of the bar beside it. Without the permission for pictures, on Android 10, or while the bar isn't clear, it stays visible and only takes the touches.
- An empty feed starts in the app's usual shade and takes the measured one when the picture is there. Only a nearly white or nearly black background is accepted. An app with a strongly coloured background keeps the usual shade.
- A hidden button can have the wrong colour for up to 64 s if the app changes its bar while the same page stays open: a picture is taken less and less often there. Found by reading the code and simulated only.
- If an app starts on a black page and the second picture shows no clear colour, an empty feed can stay black. Found by reading the code and simulated only.
- On Android 11 to 13 a hidden button at the edge with another hidden button beside it has no visible bar next to it, so its colour can be missing. Found by reading the code and simulated only.
- An app whose window refuses every picture is still asked about 6 times a minute. Found by reading the code and simulated only.
- On a slow phone the window over a button can lag behind the bar by a few seconds, and a cover can stay up to 1.2 seconds too long.

**When something is missed**

- With comments open nothing is detected, so "Only in short videos" greyscale turns off meanwhile.
- With two controlled apps in split screen only the one in use is blocked and counted.
- In landscape, on an unfolded phone or in split screen some rules can miss their section. YouTube, X, Reddit and Pinterest allow for a small split screen and TikTok for a wide one, checked with made-up pages only.
- An app update can break a rule. Rules that expect the tabs directly in their bar are the most exposed, such as YouTube's lower bar and X's Following tab and Explore button.
- After a crash or a kill Android starts Dimmer again after 1, then 4, then 16 seconds. Nothing is blocked in that time. If that happens while a TikTok Live or a Facebook story is open, the page isn't recognised until the app opens another window.
- While the keyboard is open, Android sometimes reports a whole page as hidden. Seen on message pages of the practice apps, where nothing is blocked. A section could go unnoticed.
- On Android 10 to 12 one outdated element could hide a section until the screen changes, because Dimmer can't cheaply ask for a fresh copy. Untested.
- If an app never stops changing, takes over 2 seconds for a full read and Android hands out an outdated copy, a new section can stay open for about 20 seconds. Found by reading the code, never seen.
- If Android reports window changes without a pause and leaves out the app's name, the app is noticed 0.25 seconds after the reports stop. If it can't say for longer than 7.75 seconds what is in front and then reports nothing, that opening is missed.
- If a screen changes in the last moment before Back or a press, that can land on the new screen. If another app opened a blocked page directly and the Home button isn't on screen, Back can close the app.
- A hardware keyboard or screen reader can still reach what is under a cover. With TalkBack on 0.2.0, a covered button was read out and opened with a double tap.
- Sound can keep playing behind an empty feed. Blocked pages are left, so they go quiet.

**Greyscale**

- The owner reports that it works well on their Samsung with the 0.3.0 test build. Which of the ways was in use isn't recorded. They also saw Dimmer itself in grey, and no later change was made for that. Android 10 to 14 are untested.
- Android fades it over 3 seconds and apps can't change that. After a restart, grey can stay until the first unlock plus a few seconds.
- Android's mode: clearing Dimmer's storage while grey leaves it grey until Dimmer is opened or the mode is turned off.
- Android's shortcut: it is a toggle that Android carries out later. Dimmer reads the settings before and after each press and undoes grey of its own for a minute after an unanswered one. It tries again after 10 and 60 seconds, at most four times in a row, and then at the next visit. That was tested with a simulated slow phone only. After two ignored presses it asks for the computer setup for an hour. Until the first press nobody knows whether the phone answers, so an icon can be grey too early.
- Android's shortcut on the virtual phone (Android 16, with a build that took itself for a Samsung): grey 1 to 2 seconds after opening an app and off after leaving, ten times out of ten. Once, when it was busy, it took more than 4 seconds.
- If Dimmer can't run while the shortcut made the screen grey, or the shortcut is given to something else meanwhile, it stays grey until Dimmer runs again or both volume keys are held. After a force stop, access has to be turned on again too.
- Colour correction with the permission from a computer outlives Dimmer. If Dimmer is force-stopped or loses the permission while grey, opening it or a new grant undoes it. If it was uninstalled or its storage cleared, only Android's Accessibility settings help. A grant is noticed when Dimmer is opened or at the next visit to a grey app.

**Dimmer itself**

- Samsung stops apps that weren't opened for 16 days, and Dimmer's switch then stays on. Dimmer says so only when it is opened. Settings leads to Samsung's list of never sleeping apps, in a way that hasn't been tried on a Samsung. Dimmer can't read whether it is on that list.
- Used time is saved once a minute. Up to a minute is lost when an app is removed or Dimmer is killed, plus the time of the restart.
- A schedule for an app that was removed stays in the list and does nothing until the app is added again. Deleting a schedule has no undo.
- Schedules can hide buttons too, but don't ask about pictures or say that a button stays visible.
- Android 10 and 11 start on a white page in light mode, even with Dimmer set to Dark, until the settings are read.
- Ringing calls were tested with a made-up caller on the virtual phone. Answering one, a full-screen call and a real phone were not.
- The release APK is signed with this PC's debug key. The debug and release apps have different ids, so settings don't move between them.

## Notes on the virtual phone

- YouTube is 19.17.42 there and only shows "Update available", so feeds and Shorts can't be tested. Updating needs a Play sign-in.
- Android restarted its own core three times, at 02:37, 04:42 and 07:39. Each time its window manager had hung for over a minute, waiting for its own picture of the app being left. No Dimmer code was in the stacks read, and Dimmer used 0.7% of the processor at 07:39. The likeliest cause is the simulated graphics, but that isn't proven. Records: `D:\AndroidDev\research\watchdog-0739.txt`.
- It hung at 02:35 while a screenshot was taken, and the practice Instagram froze at 01:12, both with almost no memory left. Causes not proven. It now has 3 GB instead of 2, set in `D:\AndroidDev\phone.sh`.

## Decisions

- Never write on or decorate another app. A blocked page is left, a blocked feed is empty.
- Allow or Block only. No waits, limits, counts, streaks or modes.
- Schedules only add blocks and grey, they never allow anything.
- Grey stays on under the notification shade on purpose, so the screen does not flash.
- Dimmer's own screen is always in colour, also beside a grey app in split screen. It reports itself to the greyscale code instead of waiting for Android's list of windows. After it closes, grey comes back as soon as a grey app is seen in front, or after 3 seconds if the session never noticed Dimmer, such as when it was open for less than a second.
- Don't trim features to satisfy Play Store rules.
