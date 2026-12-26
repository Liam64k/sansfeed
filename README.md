# Dimmer

An Android app that blocks, delays or greys out the parts of social media apps that are hard to put down, such as Reels, Shorts and Stories. The rest of each app keeps working.

You set each app on its own, or all of them at once:

- **Block** a section. Dimmer goes back to where you were, or covers that part of the screen.
- **Wait** before a section or a whole app opens: a pause of 5 to 60 seconds, then it stays open for 5 minutes to 1 hour.
- **Daily limit** for each app. At the limit you see the same pause, and can carry on after it.
- **Greyscale** while an app is open, or only in its short videos.

Nothing is locked. You can change or turn off everything at any time, and "Pause everything" in Settings stops it all at once.

## What works where

| App | Sections you can block or delay |
|---|---|
| Instagram | Home feed, Reels, Explore, Stories |
| TikTok | Video feed |
| YouTube | Shorts, Home feed |
| Snapchat | Spotlight, Stories |
| X | Home feed, For You (only in English) |
| Facebook | Home feed, Reels, Stories |
| Reddit | Home feed, Video feed |
| Pinterest | Home feed |
| Threads | none |

The wait before opening, the daily limit and greyscale work on a whole app, so they are there for all nine.

**No section is proven on the real apps yet.** The rules that recognise them come from published screen layouts and were tested with practice apps made for this project. On the real apps a section may be missed. An update of a social media app can also break a rule until it is fixed.

## Install

You need Android 10 or newer. Greyscale without a computer needs Android 15 or newer.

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
4. Tap **Dimmer**, turn on **Use Dimmer** and tap **Allow**. Android warns that the app gets full control of your device. That is its standard text for this permission. What Dimmer does with it is under Privacy.
5. For greyscale, choose it in an app's page in Dimmer. Dimmer then asks for **Modes access** (on Android 15, which was not tried, it should be called Do Not Disturb access). Tap **Open settings**, turn it on and tap **Allow**. Notifications keep coming in as normal.

If Dimmer says "Access is off" while its switch in Android is on, turn that switch off and on again.

## Privacy

- Dimmer has no internet permission, so it can't send anything. There is no account, no server, no ads and no tracking.
- With Accessibility access it sees which app is in front, and the layout of the screen in the apps you added. That is how it tells Reels from your messages. It doesn't save messages, names or anything you type.
- It saves your settings, the time used per app per day, and what is open after a pause. This stays on the phone and is left out of backups. "Remove all data" in Settings deletes it.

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
- Greyscale on Android 10 to 14 needs a permission that only a computer can give, and is untested.
- Android fades to grey over about 3 seconds.
- In split screen with two controlled apps, only the one in use is blocked and counted.
- Sound can keep playing behind a covered section.
- While comments are open, Dimmer doesn't recognise the section under them. If an unlock ends then, the pause comes when you close them.
- "Force stop" in Android's settings also turns off Dimmer's Accessibility access. Turn it on again under Accessibility.

The full list, with what is and isn't tested, is in [docs/STATUS.md](docs/STATUS.md).
