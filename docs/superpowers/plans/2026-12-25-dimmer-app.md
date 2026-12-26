# Dimmer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** An Android app that blocks, delays or greys out chosen parts of social media apps, set per app or for all apps at once.

**Architecture:** `:core` is plain Kotlin and holds the model, screen rules and decisions, so it is tested on the PC. `:app` holds the accessibility service, overlays, greyscale, storage and Compose interface. The service turns the screen into a `ScreenSnapshot`, `SectionDetector` names the sections, `DecisionEngine` picks one `Action`, and the service carries it out.

**Tech Stack:** Kotlin, Jetpack Compose, Room, DataStore, kotlinx.serialization, JUnit 4. "Dimmer" is a working name.

**Spec:** `docs/design-and-backend-plan.md` and `app-overview.txt`. Where this plan differs, this plan wins.

## Global Constraints

- Min SDK 29, target 36, compile 37.2, package `app.dimmer`. No internet permission. No analytics.
- Nothing is forced: every setting can be changed at any time. No strict mode, no settings lock.
- No counts of videos, streaks, badges, praise, guilt, jokes, emojis or exclamation marks.
- Colours, sizes and layout exactly as in spec section 3. Google Sans Flex only, weights 400 and 500. No gradients, shadows, all-caps labels, or a card per row.
- When detection is unsure, do nothing. Blocking a DM is worse than missing a Reel.
- Never log, save or show message text, names or anything typed.
- Do not copy code or rule text from Scrolless (GPL-3.0). Shorts Blocker (Apache-2.0) may be reused with credit in `licenses/`.
- Shared contracts (`Contracts.kt`, `Catalog.kt`, `Settings.kt`, `ScreenSnapshot.kt`, `Greyscale.kt`, `AppGraph.kt`) and Gradle files belong to the coordinator. Need a change? Say so in your report.

## Working rules for every agent

- Touch only the files your task owns. Work on your own branch and commit often.
- Build only with `tools/gw.sh <task>`. It queues builds so the PC has enough memory. Run it in the background if it may take over a minute.
- One virtual phone is shared: `emulator-5554`. Take it with `mkdir /d/AndroidDev/phone.lock`, release it with `rmdir`. Hold it under 10 minutes at a time. `adb` is in `$LOCALAPPDATA/Android/Sdk/platform-tools`.
- Test first. Report what you ran and its real output, including failures and anything unproven.
- Never sign in to an account or type a password. Never download APKs.

## Review Focus

1. Phone rotated, split screen or a foldable: detection still works or does nothing. It must not press Back repeatedly.
2. User leaves the app while the pause screen shows: it disappears and never covers the home screen, a call or another app.
3. Service killed or phone restarted during greyscale: the screen must not stay grey.
4. Clock, time zone or midnight changes: usage and unlocks stay sensible.
5. Back does not leave the section: stop after two tries and cover it. Never loop or close the app.

## Lifetime rules (after the design review)

- An action belongs to one visit to one app window. When the visit ends, its timers, callbacks, overlays and Back presses are void at once. Leaving is never throttled, only screen reads are.
- A decision is the whole wanted state. Anything it doesn't mention is hidden.
- A settings change is applied immediately, including while a pause or cover is showing.
- Time spent looking at Dimmer's pause, or with the screen off, is not counted as use. Use is saved at least once a minute.
- Decide again at local midnight and after clock or time zone changes.
- Showing our own overlay is not the user leaving the app.
- Removing an app also revokes its unlocks. Its usage for today stays.

## Tasks

### Task 1: Decision engine
**Files:** `core/src/main/kotlin/app/dimmer/core/engine/DefaultDecisionEngine.kt`, tests beside it in `core/src/test`.
**Produces:** `class DefaultDecisionEngine : DecisionEngine`.
**Rules, in order:**
1. `settings == null` gives `Decision.NOTHING`.
2. Limit reached (`usedTodayMillis >= limit`) and no live `PastLimit(app, epochDay)` unlock: `ShowPause(PastLimit, DAILY_LIMIT)`. An opening unlock does not lift the limit.
3. `waitBeforeOpening` and no live `WholeApp` or `PastLimit(app, epochDay)` unlock: `ShowPause(WholeApp, OPENING)`.
4. First detection whose mode is BLOCK and escape is GO_BACK: `GoBack(section, region)`.
5. First detection whose mode is WAIT with no live `Part` unlock: `ShowPause(Part, SECTION)`.
6. Every detection whose mode is BLOCK, escape is COVER and region is not empty: one `Cover` with all of them. COVER without a region is skipped.
7. Otherwise `None`.
`grants`: the pause's own target, `WholeApp` as well when the target is `PastLimit`, and `Part` for every WAIT section on screen. Never a blocked section.
Greyscale: WHOLE_APP is always true, SHORT_VIDEOS is true when a detected section `isShortVideo` and the action is not `GoBack`. It is false when the app is not controlled.
`recheckAtMillis`: the earliest of the live unlock ends that matter, and the moment the daily limit would be reached.
**Tests:** one per rule, each rule pair that can conflict, unlock ending exactly now counts as ended, a blocked section stays blocked during a `WholeApp` unlock.

### Task 2: Rule format, detector, first four apps
**Files:** `core/.../rules/*`, `core/src/main/resources/rules.json`, tests.
**Produces:** `class RuleDetector(rules: RuleSet) : SectionDetector`, `RuleSet.bundled()`, `RuleSet.parse(json: String): RuleSet`, `RuleSet.supports(section): Boolean`, `RuleSet.isProven(section): Boolean`.
Matchers must be able to express: view id exact or contained, class name, selected, scrollable, minimum share of the screen, label prefix, ancestor and descendant, and "unless" exceptions. Rules cover Instagram, YouTube, TikTok, Facebook. A Reel opened from a DM is not detected as Reels. `proven` is true only if checked against the real app.

### Task 3: Rules for Snapchat, X, Reddit, Threads, Pinterest
Starts after Task 2 merges. Only add a rule with evidence for its element names. Unproven rules are marked `proven: false`. No evidence means no rule, and the interface hides that switch.

Evidence is in `docs/section-evidence.md`. X has both "Home feed" (any language) and "For You" (English label only, unproven). Threads has only "Home feed", because For You can't be told apart. Reddit Popular has no evidence, so it gets no rule. A marker that also appears on a screen we must not block (`opera_viewer`, `VideoTab`, `MainFeedScreen`, Pinterest's Home tab) needs a second condition, or no rule.

### Task 4: Watcher service
**Files:** `app/.../service/*`, `app/src/main/res/xml/accessibility_service.xml`, service entry in the manifest.
**Produces:** `DimmerAccessibilityService`, `SnapshotReader`, `AppSession` (testable without Android), `ScreenCaptureSink` hook for debug builds.
Listens only to controlled packages, plus window changes to know when they leave. Reads the screen at most every 150 ms, capped at 600 nodes and 40 levels. Carries out `Action`s, tracks foreground time while the screen is on, honours `recheckAtMillis`, owns the Back safety limit.

### Task 5: Overlays
**Files:** `app/.../overlay/*` except `Contracts.kt`.
**Produces:** `ComposePauseOverlay(service)`, `WindowCoverOverlay(service)`, `WindowNotice(service)`.
Uses `TYPE_ACCESSIBILITY_OVERLAY`. Copy: "Open for 30 min", "Not now", "Reels is blocked". "Not now" works from the first moment, the open button after the countdown. TalkBack, rotation and font scaling work. Media in the app underneath is paused through audio focus.

### Task 6: Greyscale
**Files:** `app/.../greyscale/*` except `Greyscale.kt`.
**Produces:** `ModeGreyscale(context) : Greyscale`.
Android 15+: own an `AutomaticZenRule` with `INTERRUPTION_FILTER_ALL` and `ZenDeviceEffects` greyscale. Also supports `WRITE_SECURE_SETTINGS` when it has been granted by a computer, which covers older versions. Prove it on the virtual phone, including that notifications still arrive and that a killed app does not leave the screen grey.

### Task 7: Storage and setting edits
**Files:** `app/.../data/*` except `Contracts.kt`, `core/.../model/SettingsEdits.kt`, tests.
**Produces:** `DataStoreSettingsStore`, `RoomUsageStore`, `DataStoreUnlockStore`, and in core `object SettingsEdits` with `addApps(s, apps)`, `removeApp(s, app)`, `editApp(s, app, transform)`, `setSection(s, section, mode)`, `setShortVideosEverywhere(s, mode)`, `editAll(s, transform)`, `commonShortVideoMode(s): SectionMode?`, `common(s, selector): T?` where null means the apps differ, and `defaultsFor(app)`.
Defaults: short videos BLOCK, all else ALLOW. TikTok: feed ALLOW, wait before opening on. A new app copies the values all current apps share. What TikTok blocks and how it opens is neither copied to it nor from it.

### Task 8: Interface
**Files:** `app/.../ui/*`, `MainActivity.kt`, `res/values*/themes.xml`, launcher icon.
**Consumes:** `AppGraph`, `SettingsEdits`, `RuleSet.supports`.
Screens from spec section 4, with every supported section shown for every app and "Not fully tested" under unproven ones. Compose previews and UI tests for each screen in light and dark, at font scale 1 and 2.

### Task 9: Lab apps
**Files:** `lab/*`.
Small fake apps that use the real package names and element names, built locally and installed only on the virtual phone, plus `tools/e2e.sh`, which drives them and checks block, wait, cover, greyscale and limit from start to finish.

### Task 10: Screen inspector (debug builds only)
**Files:** `app/src/debug/*`.
Saves the current layout as `ScreenSnapshot` JSON with labels and all text removed, and shows which section was detected and by which rule.

### Task 11: Join it together
Coordinator. `RealAppGraph`, `DimmerApp`, manifest, full run on the virtual phone against real YouTube and the lab apps.

### Task 12: Adversarial review
Separate reviewers for blocking, timing, privacy, battery, accessibility and look, by Claude and by Codex. Each finding is checked before it is fixed.
