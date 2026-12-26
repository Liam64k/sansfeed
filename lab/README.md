# Practice apps

Use an unlocked, portrait emulator-5554 with the software keyboard available. From Git Bash run `tools/e2e.sh` for all nine apps or `tools/e2e.sh instagram` for one. The build is queued before the phone lock. Installation uses replacement only. Existing real social apps and any old fixtures installed under real package names are left alone.

The default pass runs in each practice APK. Leave Dimmer paused if it already recognises the labs. The runner reads live accessibility nodes with view ID reporting enabled, checks the complete set of sections, escape actions, Home buttons and usable regions with the bundled core, and exercises Android Back, including a fresh task and the IME. The place of every button that can be hidden is compared with the real one. Greyscale is a decision-engine check with local inputs. A suggested feed must also match the home feed it is part of.

For manual checks the launcher opens a list of destinations. Open Messages, then the shared video. On Instagram, tap Comment to open the keyboard without the sender markers. Back dismisses the keyboard, then returns to the shared video. Swiping up or tapping Next video replaces the shared viewer, so Back from the recommendation returns to Messages. To start at a task root use an explicit new, cleared **practice task** with the string extra `screen` set to the destination from `sections` in LabActivity.kt. Facebook Stories and TikTok Live use activities of their own, declared in the manifests of those two. A tab or menu switches between the suggested feed and Following on the same page. Fields reject typed input and drafts never publish.

## App branch integration

In debug builds only, derive an exact allowlist from `SocialApp.entries`. Map `"app.dimmer.lab." + app.name.lowercase()` to `app.packages.first()` for each app. Include these packages in the service event filter and any package visibility checks. Keep the actual package for window ownership, foreground checks and activity launches. Resolve the alias before controlled-app lookup, session and usage accounting, and snapshot detection. For example, send `snapshot.copy(packageName = canonical)` to the detector. Leave the activity class unchanged. No release aliases or edits to the shared catalog are needed.

Enable view ID reporting, walk the tree and normalise IDs with `substringAfter(":id/")`. Preserve bare names, case and slashes. Use content descriptions for the X tab label. Track the real window-state event for Facebook Stories. The runner checks that event and verifies raw Compose tags before normalisation.

Run `DIMMER_LIVE=1 tools/e2e.sh instagram` (any number of apps, or none for all, `DIMMER_ONLY=reels` for one page). It switches the debug service on, and puts the saved settings and the phone's light or dark mode back at the end. Accessibility services stay on. There are two passes:

1. Every page that has a rule is blocked.
   - Reels, Shorts and the like are opened from another page, as the first page and by their tab. The page must be left in time, end on the app's home page if its bar was on screen, otherwise on the page before or outside the app, stay away, and never have a cover over it.
   - Their buttons look as always and do nothing. Every other tab and the top bar take a real touch.
   - Feeds are covered from bar to bar, in light and dark, and a screenshot of that area has one colour, the practice app's own. They stay covered while they scroll, while a finger drags and after switching tabs.
   - Pages that aren't blocked are left alone.
2. Following only is on and every button is hidden, and no page is blocked. The suggested feed switches to the followed one, exactly the buttons are covered in the app's colour, and pressing there does nothing.

Each measured check prints its time and its limit, and every app its total. The limits are at the top of LabChecks.kt, five times as long with `DIMMER_SLOW=1`. Times count from the moment the practice app shows the page. How soon a cover is there comes from Android's list of windows, which can be a frame or two off from what is drawn.

In Instagram, YouTube, Facebook and Snapchat the tabs switch pages in the same activity. The others open one, and there the checks return with Back. Every practice app has its own background colour in light and dark, also in its bars, and its posts have another one. The colours are within what Dimmer accepts from a picture and differ from its table of usual colours, so a pass shows that the colour was taken from the app.

It expects overlay windows to expose a root owned by `app.dimmer.debug`. Actual display desaturation, schedules and saved usage are not part of it.
