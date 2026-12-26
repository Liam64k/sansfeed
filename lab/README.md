# Practice apps

Use an unlocked, portrait emulator-5554 with the software keyboard available. From Git Bash run `tools/e2e.sh` for all nine apps or `tools/e2e.sh instagram` for one. The build is queued before the phone lock. Installation uses replacement only. Existing real social apps and any old fixtures installed under real package names are left alone.

The default pass runs in each practice APK. Leave Dimmer paused if it already recognises the labs. The runner reads live accessibility nodes with view ID reporting enabled, checks the complete set of sections, escape actions and usable regions with the bundled core, and exercises Android Back, including a fresh task and the IME. The place of every button that can be hidden is compared with the real one. Greyscale is a decision-engine check with local inputs. A suggested feed must also match the home feed it is part of.

For manual checks the launcher opens a list of destinations. Open Messages, then the shared video. On Instagram, tap Comment to open the keyboard without the sender markers. Back dismisses the keyboard, then returns to the shared video. Swiping up or tapping Next video replaces the shared viewer, so Back from the recommendation returns to Messages. To start at a task root use an explicit new, cleared **practice task** with the string extra `screen` set to the destination from `sections` in LabActivity.kt. Facebook Stories and TikTok Live use activities of their own, declared in the manifests of those two. A tab or menu switches between the suggested feed and Following on the same page. Fields reject typed input and drafts never publish.

## App branch integration

In debug builds only, derive an exact allowlist from `SocialApp.entries`. Map `"app.dimmer.lab." + app.name.lowercase()` to `app.packages.first()` for each app. Include these packages in the service event filter and any package visibility checks. Keep the actual package for window ownership, foreground checks and activity launches. Resolve the alias before controlled-app lookup, session and usage accounting, and snapshot detection. For example, send `snapshot.copy(packageName = canonical)` to the detector. Leave the activity class unchanged. No release aliases or edits to the shared catalog are needed.

Enable view ID reporting, walk the tree and normalise IDs with `substringAfter(":id/")`. Preserve bare names, case and slashes. Use content descriptions for the X tab label. Track the real window-state event for Facebook Stories. The runner checks that event and verifies raw Compose tags before normalisation.

Run `DIMMER_LIVE=1 tools/e2e.sh instagram` (any number of apps, or none for all). It switches the debug service on and puts the saved settings back at the end. Accessibility services stay on. There are two passes:

1. Every page is blocked. It checks for Dimmer's actual overlay, automatic Back after a stay on the menu, a cover when the app opens straight on a section, and unobstructed safe pages.
2. Following only is on and every button is hidden, and no page is blocked. It checks that the suggested feed switches to the followed one, both when the app opens on it and later, that exactly the buttons are covered, and that pressing there does nothing.

It expects overlay windows to expose a root owned by `app.dimmer.debug`. Actual display desaturation, schedules and saved usage are not part of it.
