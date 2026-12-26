# Design and backend plan

Draft for approval, 25 December 2026. Nothing is built yet.
The product itself is described in `app-overview.txt`.

Labels: **[Liam]** = decided by Liam. **[Call]** = my choice, open to change.
**[Test]** = not proven yet, must be checked on a device.

## 1. What we're building and why

An Android app that controls distracting social media apps from one place.
You keep the useful parts (messages, search, posting) and turn off, slow
down or dull the parts that pull you in.

**Goals**
- Deep per-app settings that are still easy to use [Liam]
- Change one app, or all apps at once [Liam]
- Simple, plain, high-end look [Liam]
- Can be tested and debugged from the PC [Liam]

**Not in version one**
- iPhone, non-social apps, everything under "Later" in the overview [Liam]
- Hiding single posts inside a feed [Call]

**It has failed if**
- It feels childish or game-like: counts, streaks, badges, mascots [Liam]
- It locks people out or refuses to let them change a setting [Liam]
- It blocks something it shouldn't, like a DM [Call]

## 2. Approaches considered

| Approach | Good | Bad |
|---|---|---|
| **Native Android: Kotlin + Jetpack Compose (picked) [Call]** | Direct access to the Android features this app depends on. Google's own UI toolkit | Android only. iPhone would be a separate app |
| Flutter or React Native | UI could be shared with a later iPhone app | The hard part still has to be written natively, plus a bridge between the two |
| A modified Instagram/YouTube, or a browser wrapper | Could remove things completely | Breaks those apps' terms, risks users' accounts, unsuitable for the Play Store |

The iPhone version can't block sections inside other apps, so there is
little to share. That removes the main reason to pick Flutter.

## 3. Look and feel

**Rule:** the app has no colour of its own. The social app icons are the
only colour on screen. When greyscale is on for an app, its icon is grey in
our list too, so the list shows the setting without a label. [Call]

**Never:** emojis, gradients, shadows, illustrations, mascots, all-caps
labels, a card around every row, decorative animation.

| Colour | Light | Dark |
|---|---|---|
| Background | #FFFFFF | #000000 |
| Grouped surface | #F1F1F1 | #1A1A1A |
| Main text, selected control | #000000 | #F2F2F2 |
| Secondary text | #5C5C5C | #A8A8A8 |
| Control outline | #808080 | #7A7A7A |

- **Font:** Google Sans Flex only. It is Google's own typeface, released
  under the Open Font License. Two weights: regular and medium.
- **Sizes:** screen title 28sp, row label 16sp, secondary 14sp, pause
  countdown 96sp. Nothing below 14sp.
- **Layout:** left-aligned, 24dp side margins, 8dp spacing steps. The pause
  screen is the only centred screen.
- **Rows:** at least 56dp high with one line of text, 72dp with two.
- **Grouping:** space and short headings. The part controls sit in one
  grouped surface. Everything else sits on the plain background.
- **Icons:** Material Symbols, only where they do a job (back, add).
- **Motion:** only in response to a tap, about 200ms. The countdown number
  changes without effects. Reduced-motion setting is respected.

From Google's guidance: show the current value of each setting under its
name, group with headings, touch targets at least 48dp, text contrast at
least 4.5:1, control contrast at least 3:1.

**Words:** plain and short. "Reels is blocked", "Open for 30 min",
"Not now". No praise, guilt or jokes.

## 4. Screens

1. **Welcome:** one sentence and Get started. No account.
2. **Choose apps:** installed supported apps, with checkboxes.
3. **Access:** what the app reads, why, and that nothing leaves the phone.
   Agree or Not now. After Agree the page shows how to turn Dimmer on, with
   a button to Android's Accessibility setting. This is
   separate from any other notice, as Google requires. If declined, the app
   still opens and Home shows "Access is off" with a way back here.
4. **Home:** All apps, then each app with a summary such as "Reels blocked,
   greyscale". Add app at the bottom. Settings in the top corner.
5. **App page**

```
Instagram

Reels        Allow   Wait  [Block]
Explore      Allow  [Wait]  Block
Stories     [Allow]  Wait   Block

Wait before opening            Off
Wait length                 10 sec
Unlock for                  30 min
Greyscale                Whole app
Daily limit                 1 hour

Remove Instagram
```

6. **All apps:** same layout. "Short videos" covers Reels, Shorts, the
   TikTok feed, Spotlight and Facebook Reels. It shows "Mixed" when apps
   differ.
7. **Pause screen:** app name, countdown, then "Open for 30 min" and
   "Not now". "Not now" is available from the start.
8. **Settings:** pause everything, access check, light/dark/system, remove
   data.

## 5. How the settings behave

- Each part of an app is Allow, Wait or Block. **Block** goes back to where
  you were and shows "Reels is blocked".
- **Wait** shows the pause screen, then unlocks for the chosen time. The
  clock runs even if you leave the app. When it ends, the pause screen
  returns if you are still there. [Call]
- "Not now" on a part goes back. "Not now" on a whole app goes to the phone's
  home screen. [Call]
- Unlocking an app and unlocking a part are separate. A blocked part stays
  blocked while the app is unlocked. [Call]
- **Daily limit** counts time with the app on screen and resets at midnight.
  At the limit you get the pause screen, and can unlock again. If two pauses
  would apply at once, only one is shown. [Call]
- **Greyscale:** Off, Whole app, or Only in short videos. [Call]
- **All apps** writes the value to every app. Later changes to one app win.
  Newly added apps copy All apps. [Call]
- Wait length 5 to 60 seconds. Unlock 5, 15, 30 or 60 minutes. Daily limit
  None, or 15 minutes to 4 hours. [Call]
- Starting settings: short videos blocked, everything else allowed. TikTok
  starts with Wait before opening (10 seconds, 30 minutes) and its feed
  allowed, because blocking its feed is close to blocking the app. [Call]
- Every change takes effect at once and can be undone at any time. [Liam]
- A Reel a friend sent in a DM still plays. Swiping to the next one counts
  as Reels. [Call]

## 6. Backend

There is no server, account, database in the cloud or API key. All of it
runs on the phone. The app does not ask for internet permission in version
one, so it is unable to send anything out. [Call]

```
Social app on screen
      |
 1. Watcher        "something changed in Instagram"
      |
 2. Screen rules   "this is Reels"
      |
 3. Decision       settings + screen + time = block / pause / grey / nothing
      |
 4. Action         go back, show pause screen, switch greyscale
      |
 5. Storage        settings, unlock end times, time used today
```

1. **Watcher.** An Android Accessibility Service. It listens to the
   supported apps the user picked, plus which app is in front, so it knows
   when they leave. It limits how often it reads the screen to protect
   battery and avoid lag.
2. **Screen rules.** One set per app, kept as data, separate from the code.
   Each rule names on-screen elements that identify a section. It matches
   internal element names and not visible words where it can, so it works in
   any language. When unsure, it does nothing.
3. **Decision.** Plain Kotlin with no Android code, so every combination of
   settings can be tested on the PC in seconds, without a phone.
4. **Action.** Go back using Android's Back action. The pause screen is
   drawn over the app by the accessibility service. If Back would loop or
   leave the app, as with TikTok's feed, cover the video area instead.
5. **Storage.** Room for usage and app settings, DataStore for preferences.
   Unlock end times are saved, so restarting the phone does not lose them.

**Greyscale.** Android 15 and newer let an app own a "mode" that turns the
screen grey without silencing notifications, once the user grants Do Not
Disturb access. The docs describe it, but it needs proof on a device.
[Test] On Android 14 and older the setting is hidden in version one. [Call]

**Minimum version:** Android 10. [Call]

### What is known to be detectable

| Section | Status |
|---|---|
| Instagram Reels, Instagram Stories, YouTube Shorts, TikTok feed, Facebook Reels | Other open source blockers already detect these |
| Reel opened from a DM | Another open source blocker already detects this |
| Instagram Explore | [Test] Search is on the same tab, so cover the suggestions and keep search |
| Snapchat Spotlight and Stories, X For You and Explore, YouTube home, Facebook video and Stories, Reddit, Threads, Pinterest | [Test] |

If a section can't be detected reliably, its switch is not shown. That app
still gets wait, greyscale and daily limit.

### Using other people's code

- Scrolless is GPL-3.0. Copying its code would force this app to be GPL.
  We don't copy it. We find element names ourselves by inspecting the apps.
- Shorts Blocker is Apache-2.0, so parts can be reused with credit.

## 7. Testing on the PC

Checked on Liam's PC: 16 GB RAM, 6-core i5-9600K, GTX 1660 Ti, Java 21,
Android SDK 36.1, emulator with working acceleration, Android 16 images with
Play Store. Missing: Android command-line tools, a virtual phone. Drive C
has 13.5 GB free and D has 273 GB, so the virtual phone and build files go
on D.

| Level | What it covers |
|---|---|
| Tests on the PC | Decision logic and screen rules, using saved screen layouts |
| Virtual phone | The interface, permissions, pause screen, greyscale, and social apps that run there |
| Real phone over USB | Final check for each app, battery, speed, brand quirks |

**Debug tool:** debug builds include an inspector that shows which section
was detected and why, and saves the screen's layout. Text, names and
messages are removed before saving. Saved layouts become tests, so when
Instagram changes we can see which rule broke.

Claude does not type passwords. Liam signs in to Google and social apps.

## 8. Order of work

**Now: interface only** [Liam]

1. **Set up:** command-line tools, virtual phone, project, git.
2. **Interface:** every screen, clickable, settings saved on the phone.
   Nothing is blocked yet. The pause screen opens from a preview button.

**Later: backend, only when Liam says so** [Liam]

3. **Prove the risky parts** in a throwaway app: detect Shorts and Reels and
   go back, pause screen over another app, greyscale without a computer,
   TikTok. Change this plan if one fails.
4. **Decision logic** with tests.
5. **Connect** YouTube, Instagram and TikTok.
6. **Add** Snapchat, X, Facebook, Reddit, Threads, Pinterest.
7. **Real phone** testing, then Play Store preparation.

## 9. Risks

| Risk | Plan |
|---|---|
| A social app update breaks a rule | Rules are separate data, saved layouts show what broke, unsure means do nothing |
| Google rejects the app | Clear consent screen, declaration form and video, never claim to be a disability tool |
| Android 17 Advanced Protection turns off apps like this | Affects people who turn that on. Explain it in the app |
| Phone brands stop background apps | Access check in Settings, test on Samsung and Xiaomi |
| Social apps may not run or allow sign-in on a virtual phone | Use a real phone for those |

## 10. Needed for the Play Store, later

- Developer account: 25 dollars, once
- New personal accounts: 12 testers for 14 days in a row before launch
- Accessibility declaration with a short video
- Privacy policy page
- A name and icon
