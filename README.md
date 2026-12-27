# Dimmer

An Android app that changes how social media apps work for you. Block Reels, Shorts, Stories or a whole feed, open on people you follow, hide buttons, or turn an app grey. The rest of each app keeps working.

You set each app on its own, or all of them at once:

- **Allow or Block** each section.
  - A blocked page, such as Reels, can't be opened: its button does nothing. If you reach it another way, Dimmer goes straight back to the app's home. A Reel or other short video sent to you in one of these apps leads back to the chat. The chat itself is never touched.
  - A blocked feed is empty, in the app's own background colour. On Instagram and Facebook the stories row stays, unless you block Stories too. No message appears.
- **Following only.** When the app opens on its suggested feed, Dimmer switches to the feed of people you follow. The suggested feed stays empty meanwhile.
- **Hide buttons**, such as Reels in Instagram's bar.
- **Greyscale** while an app is open, or only in its short videos.

Under Advanced:

- **Schedules**: other settings at certain times and days, such as Reels blocked during school, or everything grey after 10 PM.
- **Usage**: your time per app and section.

Nothing is locked. You can change or turn off everything at any time, and "Pause everything" in Settings stops it all at once.

## What works where

| App | Block | Following only | Hide |
|---|---|---|---|
| Instagram | Home feed, Reels, Explore, Stories | yes, in about 17 languages | Reels button |
| TikTok | Video feed, Live | yes, in seven languages | |
| YouTube | Home feed, Shorts | yes, in English | Shorts button |
| Snapchat | Spotlight, Stories, Discover, Map | | Spotlight and Map buttons |
| X | Home feed | yes | Explore button |
| Facebook | Home feed, Reels, Stories, Marketplace | | Reels button |
| Reddit | Home feed, Video feed | where it has a Following tab | |
| Threads | Home feed | | |
| Pinterest | Home feed, Explore | | |

Greyscale, schedules and usage work for all nine. Instagram's Live and Shop, TikTok's Shop and Explore, and the Trending page on X can't be recognised yet, so they have no switch. Hiding the Explore button on X hides the way to Trending, and to search.

**No section is proven on the real apps yet.** The rules that recognise them come from published screen layouts. They were tested with practice apps and, for all but Threads and Pinterest, with pages rebuilt from such layouts. On the real apps a section may be missed. An update of a social media app can also break a rule until it is fixed.

## Install

You need Android 10 or newer. Greyscale needs a one-time setup on Samsung phones and on Android 12 to 14, and a computer once on Android 10 and 11. See [Greyscale](#greyscale).

These steps were seen on a virtual phone with Android 16, not on a real one. Names and order can differ on your phone.

**Install the APK**

1. Copy the APK to the phone and open it from Downloads in the Files app.
2. The first time, Android says your phone isn't allowed to install unknown apps from this source. Tap **Settings**, turn on **Allow from this source**, and you return to the question whether to install. Tap **Install**.
3. Google Play Protect may say "App scan recommended", because it hasn't seen this app before. **Scan app** sends the APK to Google. To install without that, tap **More details**, then **Install without scanning**.
4. Tap **Open**.

**Set it up**

1. Tap **Get started**, choose your apps and tap **Continue**.
2. Read what Dimmer looks at and why, and tap **Agree**. The page then shows how to turn Dimmer on. Tap **Open settings**.
3. In Android's Accessibility list Dimmer is grey and says "Controlled by Restricted Setting". Android does this with apps from outside a store. To allow it:
   - Tap the grey Dimmer once. Android says "App was denied access". Tap **Close**.
   - Go back to Dimmer and tap **Open App info**.
   - Tap the three dots in the top corner, then **Allow restricted settings**.
   - Go back to Dimmer and tap **Open settings**.
4. Tap **Dimmer**, turn on **Use Dimmer** and tap **Allow**. Android warns that the app gets full control of your device. That is its standard text for this permission, and it can also list taking screenshots. What Dimmer does with it is under Privacy.
5. For greyscale, choose it in an app's page in Dimmer. On a Samsung phone or Android 10 to 14, follow [Greyscale](#greyscale) instead. On other phones Dimmer asks for **Modes access** (on Android 15, which was not tried, it should be called Do Not Disturb access). Tap **Open settings**, turn it on and tap **Allow**. Notifications keep coming in as normal.

If Dimmer says it isn't running, turn its switch in Android off and on again. If access can't be turned on at all, Android's Advanced Protection may be blocking it. Then Dimmer works only with that protection off, and turning it off weakens the phone's security.

**On a Samsung phone**

These names come from guides, not from a phone of ours.

1. Turn off **Settings**, **Security and privacy**, **Auto Blocker**. Install the APK, over the old version if there is one, and turn Auto Blocker on again.
2. If Dimmer is grey under Accessibility, allow restricted settings as above.
3. Turn on **Settings**, **Accessibility**, **Installed apps**, **Dimmer**.
4. In Dimmer, open **Settings**, **Never sleeping apps** and add Dimmer. Samsung stops apps that weren't opened for 16 days, and Dimmer's switch then stays on while nothing is blocked.

## Greyscale

Dimmer can turn the screen grey in three ways, and uses the first one that is allowed:

- **Android's colour correction.** Works from Android 10, after one command from a computer.
- **An Android mode.** Needs no computer, but only exists from Android 15. Samsung phones accept it and then stay in colour, so Dimmer doesn't use it there.
- **Android's accessibility shortcut.** Needs no computer, but a one-time setup on the phone, from Android 12. Dimmer presses the shortcut for you when you open or leave a grey app. This works on a virtual phone with standard Android. On a Samsung this way hasn't been confirmed yet.

### Setting up the shortcut

1. Open Color correction. On Samsung: **Settings**, **Accessibility**, **Vision enhancements**, **Color correction**. On other phones "Open settings" in Dimmer leads there.
2. Choose **Grayscale**. If that only works with Color correction on, turn it on first and off again afterwards.
3. Give the shortcut with both volume keys to Color correction. It is on the same page, under **Color correction shortcut**: **Volume up and down buttons** on Samsung, **Volume keys** on other phones. Samsung also has it under **Accessibility**, **Accessibility shortcuts**.
4. Make sure nothing else uses that shortcut, also not Dimmer itself.
5. Go back to Dimmer. "Needs a one-time setup" is gone.

Dimmer never presses the shortcut when it is set to anything else. If you use it for something like TalkBack, use a computer instead. If the screen ever stays grey, hold both volume keys.

### Using a computer

To allow colour correction from Windows:

1. On the phone, open **Settings**, **About phone**, on Samsung then **Software information**, and tap **Build number** seven times. This turns on **Developer options**.
2. In **Developer options**, turn on **USB debugging**. If Samsung's Auto Blocker prevents that, it has to be off for these steps.
3. Connect the phone with a USB cable and accept the question about USB debugging on the phone.
4. Download [SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) from Google, unpack it, open a terminal in that folder and run:

   ```
   .\adb shell pm grant app.dimmer android.permission.WRITE_SECURE_SETTINGS
   ```

5. Open Dimmer once.

With this project on the computer, `powershell -ExecutionPolicy Bypass -File tools\allow-greyscale.ps1` does step 4 and checks the result.

Afterwards turn USB debugging off, and Auto Blocker on again if you use it. The permission stays through restarts and updates, until you uninstall Dimmer. It lets Dimmer change Android's protected settings. Dimmer only uses it for the two of colour correction, and puts your own choice back when you leave the app.

## Privacy

- Dimmer has no internet permission, so it can't send anything. There is no account, no server, no ads and no tracking.
- With Accessibility access it sees which app is in front, and the layout of the screen in the apps you added. That is how it tells Reels from your messages. It doesn't save messages, names or anything you type.
- If you agree, Dimmer takes a picture of an app's window to match its background, and at once reduces it to its background colours in memory. The picture is never kept, saved or sent. On Android 11 to 13 the picture is of the whole screen, on Android 10 there is none. You can turn this off in Settings under Accessibility. Blocked feeds may then not match in colour, and hidden buttons stay visible but blocked.
- It saves your settings and the time used per app and section each day. This stays on the phone and is left out of backups. "Remove all data" in Settings deletes it.

## Build

You need JDK 21 and the Android SDK with platform 37, with `ANDROID_HOME` pointing to the SDK.

```
./gradlew :core:test :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

The APK ends up in `app/build/outputs/apk/release/app-release.apk`. It is signed with the debug key of the computer that built it, so an update only installs over a version built on the same computer.

`core` holds the settings, the decisions and the screen rules. `app` is the Android app. `lab` holds the practice apps, and `lab/README.md` says how to run the checks on a virtual phone. On the PC this project is made on, builds go through `tools/gw.sh`, which lets one run at a time.

## Known limits

- Only tested on a virtual phone with Android 16. Real phones, and brands that stop background apps, are untested.
- Greyscale worked on one Samsung phone. On Android 10 to 14 it is untested on a real phone.
- Android fades to grey over about 3 seconds.
- In split screen with two controlled apps, only the one in use is blocked and counted.
- Only the buttons for Reels, Shorts, Spotlight and Snapchat's Map are recognised. Other blocked pages, and short videos sent to you, open for a moment before Dimmer leaves them.
- A blocked page is left wherever it was opened: a Reel on a profile, or a full-screen video in a Reddit post, closes too.
- Blocking Snapchat's Discover empties the Stories page below your friends' stories once its tiles have loaded, and closes a public story when you open it. Blocking Stories empties the whole page, but a friend's story opened elsewhere still plays.
- Following only on Reddit works only while its top bar is in view.
- If the app's Home button isn't on screen, Dimmer uses Back, and as a last resort goes to the phone's home screen.
- On TikTok the video still shows behind the row of tabs at the top of a blocked feed.
- The feed can show for a moment when you leave an app or come back to it.
- An empty feed can have a slightly different colour for a moment, and in apps with a strongly coloured background it stays different.
- Sound can keep playing behind an empty feed.
- While comments are open, Dimmer doesn't recognise the section under them.
- Following only: this happens once each time you open the app. If you go back to the suggested feed yourself, it is empty. The same happens if the switch doesn't work or the tab or menu row can't be found.
- Time per section means Dimmer looks at the screen of the apps you added now and then, also when nothing in them is blocked.
- "Force stop" in Android's settings also turns off Dimmer's Accessibility access. Turn it on again under Accessibility.

The full list, with what is and isn't tested, is in [docs/STATUS.md](docs/STATUS.md).
