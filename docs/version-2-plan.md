# Version 2

Decided by the owner on 26 December 2026. This replaces the matching parts of design-and-backend-plan.md.

## What changes for the user

- Every section is **Allow** or **Block**. Waiting is gone: "Wait before opening", "Wait length", "Open for", the pause screen and unlocks.
- The daily limit is gone too. It was a timer that ended in the pause screen.
- **Following only** (Instagram, TikTok, X, and others where it can be recognised): the app shows people you follow instead of the suggested feed.
- **Hide the Reels button**, and the same button in other apps: a small plain patch over it.
- More sections: Live, Shop, Discover, Map, Trending, Marketplace. Only where public evidence says how to recognise them.
- **Advanced** page: Schedules and Usage.
- App icons everywhere, much less text, same plain look.

## Core

`Section` covers everything that can be blocked, and has a `kind`:

- `PAGE`: Allow or Block. Counted in Usage.
- `SUGGESTED`: the suggested feed next to a Following feed. Shown as the switch "Following only". Blocking it means tapping Following.
- `BUTTON`: a button in the app's own bar. Shown as the switch "Hide Reels button". Always covered, never left with Back.

`Escape` gains `TAP`: press something in the app itself. `Detection.tap` says what. If there is nothing to press, or pressing doesn't help, `region` is covered.

`Schedule`: days, start, end, apps (null means all), sections to block, greyscale. It only adds blocks and grey to the normal settings, it never allows anything. A schedule that ends before it starts runs into the next morning and belongs to the day it began. `Schedules.effective` is pure, and says until when its answer holds.

The engine gets settings that already include the schedules. It gives one `Action` (none, go back, tap, cover) and separately the covers for buttons, so a hidden button stays hidden whatever else happens.

## Saved data

- Old settings files still load. `WAIT` becomes Allow; fields for waits and limits are ignored.
- The old unlocks file is deleted.
- Usage gets a section column. Old rows count as "no section".

## Reading the screen

Usage per section means the screen of an added app is read even when nothing is blocked there, but then slowly: every 2 seconds at most, only while that app is in front. Nothing that is read is saved, only the minutes.

## Not negotiable

- Never press Back or tap unless the app is surely in front and the section was just read.
- Messages, search, profiles and calls stay usable. When unsure, do nothing.
- No section is called proven until it has been seen working on the real app.
