# A cover that is attached to the app's window

An idea, not built and not tried. Written on 27 December 2026.

## Why

Dimmer's covers are windows of their own above the app. Two faults come from that:

- **They don't move with the app.** When the user leaves, the app shrinks and fades. Dimmer has to take the cover away before that, so the feed shows for a moment. On the virtual phone the home screen was reported 0.30 to 0.49 s after the cover was ordered away, when it could already be seen. Once the cover closed 0.28 s late and stood as a white block over the home screen.
- **They come late.** On returning, the feed was empty 0.5 to 1.2 s after the cover was ordered, while the app was opening. Both windows are drawn in one frame of Dimmer's main thread. Other ways to open them were no faster.

## What Android offers

- `AccessibilityService.attachAccessibilityOverlayToWindow(windowId, surfaceControl)`, from Android 14. The documentation says to use it when the overlay should move and resize with the window. A service can attach several and order them with `setLayer`. `Transaction().reparent(surfaceControl, null)` removes one.
- The content is a view in a `SurfaceControlViewHost`. Its documentation says that the view receives input according to where its surface is on the screen. The constructor takes a host token, which may be null. It is used for error reports and for handing over a touch, and from Android 15 it is an `InputTransferToken`.
- Android 10 to 13 have nothing like it, so today's windows would have to stay for them.

## What to try first, in this order

Each can end the idea. A small test service is enough, with the Instagram replica on the virtual phone, and then a real phone.

1. **Touches.** Does the attached view take them, so that nothing under it can be pressed or scrolled? The documentation of the attaching method doesn't say. Try it with a null token, since Dimmer can't get one from another app. Do touches beside it still reach the app? Without this only the look could be attached, and a window would still have to take the touches.
2. **Leaving.** Does it shrink and fade with the app, and is it in the small picture in the recents? Film the Home key, the swipe home and the recents.
3. **An app that is starting.** From when can it be attached? On the virtual phone (Android 16) a window got a new id each time it had been out of sight, so it has to be attached again on every return. Until Android has named the window, Dimmer doesn't know whose it is.
4. **Speed.** From the order to the first film frame with an empty feed, in the same frames as today's windows. It is still drawn by Dimmer, so it may be no faster.
5. **Colour and place.** The same colour as the app's background in light and dark, also while the window is scaled. Places count from the window's edge, not the screen's (`getBoundsInWindow`).
6. **What lies above it.** The app's own menus, dialogs and keyboard are windows of their own and should then be above the cover by themselves. That could replace part of today's work of cutting holes.
7. **Pictures.** Dimmer takes a picture of the app's window to find the colour. Is the cover in it?
8. **Crashes.** What stays on the screen when Dimmer is stopped, updated or switched off while a cover is attached? Nothing may.

## Sources

- [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService)
- [SurfaceControlViewHost](https://developer.android.com/reference/android/view/SurfaceControlViewHost)
