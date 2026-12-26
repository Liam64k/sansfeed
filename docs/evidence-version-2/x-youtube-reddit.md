# Screen markers for X, YouTube and Reddit

Researched 26 Dec 2026 from public code, published screen captures and news pages. Nothing here was tested on a phone or emulator. No APK was downloaded and no outside code was run.

**Grades**

- **Strong**: seen in a published screen capture, or a dated real-device check, from a 2026 build.
- **Weak**: one source without a capture, an old build, a label that changes with language, or a marker that also appears on other screens.
- **None**: no usable evidence. Do not ship a rule.

A Strong grade covers the marker itself. Where the click or the rule built on it is untested, the text says so.

Numbers such as [X1] point to the source list at the end. Most source repos have no licence or are GPL, so only facts were taken from them.

---

## What this changes in the current rules

These come from comparing the captures with `core/src/main/resources/rules.json`. They are inferences, not test results.

1. **`youtube_home` probably also covers Subscriptions on new YouTube builds.** Subscriptions is now a top tab called "Subs" inside Home. The bottom Home button, `youtube_logo` and `results` are all expected to be there on both tabs. Fix: when `tabs_bar_view` exists, also require the first `tabs_bar_text_tab_view` to be selected.
2. **`x_home` and `x_for_you` stop matching once the user scrolls.** Both need the bottom bar's selected first button. In two captures of a scrolled feed, the tab row and the whole bottom bar are missing from the tree. Fix: `MainLanding` plus `scaffold_home_tabbed` is enough for Home. For For You, remember the last tab seen while the row was visible.
3. **`reddit_videos` misses one kind of Reddit player.** A March 2026 capture has `fbp_horizontal_pager`, not `fbp_vertical_pager`.
4. **`feed_lazy_column` is not only Reddit's home feed.** It also appears inside a post page. The current rule is safe because it asks for `home_screen_surface` as well. Keep that.

---

# X (com.twitter.android)

X 12.x is a Compose rewrite (public release about 20 July 2026, activity `com.x.android.main.MainActivity`). Its tags are bare names with no package prefix, so walk the tree. `findAccessibilityNodeInfosByViewId` does not match them [X2].

## 1. For You and Following

**Structure on Home** (12.33.1-prod.01, 13 Oct 2026, English) [X1]:

```
MainLanding
  scaffold_home_tabbed
    home_navigation_bar_title
    View  (holds the row and the "Add tab" button)
      View  SCROLLABLE                      <- tab row
        View  SELECTED, not clickable       <- tab 0, child label "For you"
        View  CLICKABLE                     <- tab 1, child label "Following"
        View  CLICKABLE                     <- pinned list, if any
        View                                <- underline, not a tab
      ImageView "Add tab"  CLICKABLE        <- sibling of the row, not a tab
```

- No tab has an id. The selected and clickable flags are on the outer View; the label is on a child.
- **Is For You showing?** Inside `scaffold_home_tabbed`, find the horizontal scrollable row just under `home_navigation_bar_title`. Child 0 is selected.
- **Switch to Following:** use the same row and call `ACTION_CLICK` on child 1, only if it is clickable and not selected. Then re-read and confirm child 1 is selected.
- **Any language:** the structure route needs no text. The order was only seen in English, left-to-right.
- **Label fallback:** one blocker lists both labels in ten languages, for example Für dich / Folge ich, Para ti / Siguiendo, Pour vous / Abonnements [X3]. Weak.

**Does the click work?** Two projects do this: one clicks the parent node [X4], one taps with a gesture [X3]. A third says accessibility clicks on these tabs are unreliable [X5]. None published proof, so test it and fall back to a gesture tap at the tab's centre.

**Risks**

- The row and the bottom bar leave the tree while scrolling [X2]. "No row" does not mean "not For You".
- If the row is scrolled sideways to a pinned list, the first visible child may not be For You [X3].
- Explore has its own "For You" tab [X6]. Never match that label outside `scaffold_home_tabbed`.

**Is the choice remembered?** X's help page says yes. A December 2025 article says Android keeps it. User reports from July 2026 say it resets [X7]. Treat it as not remembered and check on every opening.

**Grade:** structure and tags Strong. Switching by click Weak until tested.

## 2. Explore, Trending and search

- **Explore button:** second item in the bottom bar, label `Explore` [X1]. Selected should mean Explore is open, but no capture shows that state.
- **Explore page tag:** no evidence. Searches for likely names found nothing.
- **Search:** one blocker treats the tag `Search` as a separate page and allows it [X8]. A second groups `SearchQuery`, `Search`, `SearchResults`, `SearchLanding` and `search_screen` together [X9]. Neither published a capture. It is not known whether `Search` also covers the Trending landing page.
- **Search results on a real device** (24 Nov 2026): tabs top, latest, people, media, lists, with the query shown in the bar above them [X10]. No ids recorded.
- **False-positive risk:** high. Search is reached through Explore, so a rule on "Explore selected" could also block search results.

**Safest option:** cover only the Explore button, or leave this off until both pages are captured.

**Grade:** Explore button Strong. Explore page None. Search tag Weak.

## 3. Full-screen video

- **Marker:** `VideoTab`, containing `ImmersiveVideo`. Seen in 12.33.1 and 12.52.0 [X1] [X11].
- **Similar screens:** photos use `MediaGallery`. Posts use `PostDetail`.
- **Risk:** `VideoTab` also covers a single video the user tapped on purpose, including one sent by a friend. There is no separate marker for swiping on to the next one.
- **Leaving:** Back.
- **Any language:** yes.

**Grade:** Strong.

## 4. Spaces, Grok, Communities

- **Grok button:** third item in the bottom bar, label `Grok` [X1]. Posts also carry a button labelled "Explain this post with Grok" [X2], so match the exact label inside the bottom row only.
- **Grok page:** no evidence of a page tag.
- **Communities and Spaces:** the app's internal tab list contains both names, but the tabs a patch project offers are only Home, Explore, Grok, Notifications and DM [X12]. No capture shows either one. Press coverage said Spaces was not fully supported in the rebuilt app at launch.

**Grade:** Grok button Strong. Grok page, Communities and Spaces None.

## 5. Bottom bar

Five equal items in one row at the bottom of `MainLanding`. No ids [X1].

| Position | Label (English) |
|---|---|
| 0 | Home |
| 1 | Explore |
| 2 | Grok |
| 3 | Notifications tab |
| 4 | Messages |

- The selected item is selected and not clickable. The others are clickable.
- To cover one button, use its outer View's bounds.
- The whole bar leaves the tree while scrolling, so remove the cover when the bar goes.
- Position works in any language if there are five items. X may change the set, so check the count first.

**Grade:** Strong (captured in English).

## Pages that must never be blocked

| Page | Tag | Grade |
|---|---|---|
| Message conversation | `RootDm`, `message_list_v2` | Strong [X2] |
| Message list | `xchat_conversation_list`; no `scaffold_home_tabbed` | Strong [X2] |
| Single post | `PostDetail` | Strong [X2] |
| Notifications | `NotificationTabbed` | Weak [X3] |
| Profile | `UserProfileScreen` | See section-evidence.md; nothing new found |

---

# YouTube (com.google.android.youtube)

## 1. Bottom bar and the Shorts button

`bottom_bar_container` > `pivot_bar` > LinearLayout > Buttons. The buttons have no ids; the label is the Button's content description.

| Layout | Buttons in order | Seen in |
|---|---|---|
| New | Home, Shorts, Create, You | 21.44 [Y1], 21.49.124 [Y2], 21.50.522 [Y3] |
| Old, signed in | Home, Shorts, Create, Subscriptions, You | Oct 2026 [Y4] |
| Old, signed out | Home, Shorts, Subscriptions, You | Aug 2026, Indonesian [Y5] |

- **Shorts button:** second button in every capture. Its label stayed "Shorts" in English, Indonesian and European Portuguese. Match the label `Shorts` inside `pivot_bar` and check it is at position 1.
- **Cover:** use that Button's bounds. It was 270 px wide of 1080 in the new layout. Read it live, never hard-code it.
- **The bar stays on screen in the Shorts player**, with Shorts selected in one capture [Y1]. A second device kept Home selected in one run and Shorts in another [Y2]. Do not use the selected button to detect Shorts; use the player ids.
- **The bar can leave the tree.** It is absent from a scrolled Home capture [Y1] and from the watch page [Y5]. Remove the cover then.
- **Tablet and landscape:** no evidence. Do not assume `pivot_bar` exists there.
- Names such as `pivot_bar_shorts` and `shorts_tab` appear only in blockers with no capture. Do not use them.

**Grade:** Strong on phones in portrait. None for tablet and landscape.

## 2. Subscriptions as "following only"

**New layout** (21.44) [Y1]: top tabs inside Home.

```
tabs_bar_view > tabs_bar > LinearLayout
  Button tabs_bar_text_tab_view  "Home"   SELECTED
  Button tabs_bar_text_tab_view  "Subs"
  Button tabs_bar_text_tab_view  "Music", "Live", "More"
```

- **Open it:** click the second `tabs_bar_text_tab_view`. Untested.
- **Detect it:** the second tab is selected. One project reads a selected "Subs" tab this way from 21.47 on [Y6], without a capture.
- **Any language:** the position needs no text, but the order is controlled by YouTube's servers and users can add their own tabs. Check the label too where it is known.
- **Risk:** channel pages and the Shorts sound picker use the same `tabs_bar_text_tab_view` id. Require `youtube_logo` and `pivot_bar` as well.

**Old layout:** the page has `mysubs_filter_bar` when signed in, which needs no text [Y4]. Open it with the bottom button labelled Subscriptions. Its position changes, so do not use position. The signed-out page does not have the id [Y5].

**Shortcut** (not documented by Google):

- Action `com.google.android.youtube.action.open.subscriptions`, component `com.google.android.youtube/com.google.android.youtube.app.honeycomb.Shell$HomeActivity`. Read from a real phone's shortcut list on 24 Oct 2026 [Y7].
- The component is exported in a published manifest excerpt from 2026, so other apps can start it [Y8].
- Web link alternative: `https://www.youtube.com/feed/subscriptions` sent to the YouTube package. The same source tested it with Tasker [Y8].
- **Risk:** one project saw screen starts from its accessibility service silently dropped on a Vivo with Android 17 while YouTube was in front [Y9]. Android's current page on background starts does not list accessibility services among its exceptions; it does list the "display over other apps" permission [Y10].
- Use the tab click first and the shortcut as a fallback. Confirm the page changed afterwards.

**Grade:** new tab layout Strong. Selected "Subs" state Weak. `mysubs_filter_bar` Strong on the old layout. Shortcut exists: Strong. Starting it from the service: Weak.

## 3. Shorts shelves

- **Home** (21.44) [Y1]: inside `results`, a row holds a header with content description `Shorts`. The next row holds cards whose description ends ` - play Short`.
- European Portuguese uses ` – reproduzir Short`, with a longer dash [Y11]. The header stayed `Shorts`.
- Ordinary videos end `- play video`, so the full ending matters.
- **No id exists.** `reel_shelf` appears in one published test file, but that file is made up. Do not use it.
- **Subscriptions and search:** no capture of a shelf in either place.

**Grade:** Home Weak (depends on language). Subscriptions and search None.

## 4. Comments panel

- No capture of an open panel was found.
- **Do not use `engagement_panel_wrapper`.** It is present on the watch page with no panel open [Y5].
- `engagement_panel_content`, `comments_entry_point_header` and similar names come only from blockers without captures.

**Grade:** None.

## 5. Related videos under a playing video

- **Page markers:** `watch_player`, `video_metadata_layout`, `watch_list` [Y5].
- `watch_list` is one list holding the title, channel, like row, comments teaser and related videos. Related videos have no marker of their own.
- Covering `watch_list` hides all of it. One blocker offers exactly that as "everything except the video". Label the option honestly.
- **Any language:** yes, for covering the whole list.

**Grade:** whole list Strong. Related videos alone None.

## 6. Live, Shopping, Explore, Trending, Playables

- **Live tab:** a top tab labelled "Live" in the new layout [Y1]. Label and position both vary.
- **Live videos in lists:** marked only by translated words in the row's description. Weak.
- **Shopping, Explore, Trending, Playables pages:** no evidence.

**Grade:** Live Weak. The rest None.

## Shorts player and search

- **Shorts player:** `reel_recycler` and `reel_player_page_container` are the safest pair. Both appear in 21.44 [Y1] and 21.49.124 [Y2]. `reel_watch_player` and `reel_watch_fragment_root` are in the first but were not seen in the second. Strong, any language.
- **Never use `reel_time_bar`.** It is on ordinary pages too [Y4].
- **Search results:** `search_query` in the toolbar and no `youtube_logo`. Strong. Keep this as an exclusion on every Home rule.

---

# Reddit (com.reddit.frontpage)

Reddit's Compose tags are also bare names.

## 1. Home, Popular, Latest, News, Explore

**Home tabs** (14 Nov 2026) [R1]:

```
home_revamp_m1_app_bar
  home_tab_bar
    home_tab_home        "For You"      (not clickable = current)
    home_tab_following   "Following"    CLICKABLE
```

- **Open Following:** click `home_tab_following`. Language-free. The click itself is untested.
- **Which tab is showing:** the current tab was not clickable while the other was. The capture format has no selected flag, so check `isSelected` on a phone. When the header is scrolled away, neither tab is clickable.
- **Rollout:** Reddit announced the For You and Following split on 28 Oct 2026, reaching everyone "over the coming weeks", with For You as the default [R2]. Some accounts may still lack these tabs. Whether the app remembers the last tab is not confirmed.
- **Popular:** a patch project shows some builds have a `popular` home tab and others do not [R3]. No capture. `home_tab_popular` is only a guess from the naming pattern; do not use it. A December 2025 test moved Popular into the top-left menu.
- **Latest, News, Explore/Communities:** no evidence. The top-left button is `main_top_app_bar_navigation`.
- **Risk:** `feed_lazy_column` also appears in post pages [R4]. Always pair it with `home_screen_surface`.

**Grade:** Home, For You and Following tags Strong. Popular, Latest, News and Explore None.

## 2. Full-screen video

| Marker | Build | Grade |
|---|---|---|
| `fbp_screen` > `fbp_horizontal_pager` > `content_video_view` > `fbp_video` | Capture, 6 Mar 2026 [R5] | Strong for that build |
| `fbp_vertical_pager` | 2026.33.2, list of ids only [R6]; also used by one blocker [R7] | Weak on its own |

- **Suggested rule:** `fbp_screen` containing `fbp_video` or `content_video_view`, with either pager. The combination is untested on a current build.
- **Similar screens:** full-screen photos also use `fbp_screen` (`fbp_image_screen` is in the same id list), so the video part is required.
- **Risk:** it also covers one video opened on purpose. One blocker allows the first and acts only after a swipe, by comparing the post title [R7].
- **Any language:** yes.

## 3. Bottom bar

`bottom_nav` > four `bottom_nav_button`, each with `bottom_nav_button_label`. Same in March and November 2026 [R5] [R1].

| Position | Label (English) |
|---|---|
| 0 | Home |
| 1 | Create |
| 2 | Inbox |
| 3 | You |

- All four share one id, so tell them apart by position. That works in any language if there are four.
- The current button is not clickable; the March capture also marks it selected.
- `bottom_nav` is missing from a capture with the header scrolled away [R1]. Remove any cover then.

**Grade:** Strong.

## 4. Reddit Answers and chat

- **Answers:** no page marker. Patches show an "Ask" button in the search bar, behind a server switch, but no tag.
- **Inbox:** `inbox_screen`, `inbox_tab_group`, `notifications_list`. The author says these came from a device on 8 Mar 2026 but did not publish the capture [R8]. Weak.
- **Chat:** a patch project's notes say chat opens as a tab of the Inbox. No tag for it. Blocking Inbox would also block replies and private messages.

**Grade:** Answers None. Chat None. Inbox Weak.

---

## Capture these on a phone first

1. YouTube with **Subs** selected, and with a comments panel open.
2. X **Explore** landing page, then a search result, in the same session.
3. X Home at the top, scrolled down, then scrolled back up.
4. Reddit's current video player, opened from the feed and from a post.
5. Reddit's top-left menu, then Popular.
6. One device in a second language, to check positions.

---

## Summary table

| App | Item | Marker | Any language | Grade |
|---|---|---|---|---|
| X | Home | `MainLanding` + `scaffold_home_tabbed` | Yes | Strong |
| X | For You showing | Tab row child 0 selected | Yes, by position | Strong; row vanishes on scroll |
| X | Switch to Following | Click tab row child 1 | Yes, by position | Weak (click untested) |
| X | Explore / Trending page | None found | – | None |
| X | Search | `Search` | Yes | Weak |
| X | Full-screen video | `VideoTab` + `ImmersiveVideo` | Yes | Strong |
| X | Bottom bar, including Explore and Grok buttons | Positions 0–4 | Yes, by position | Strong |
| X | Grok page, Spaces, Communities | None found | – | None |
| YouTube | Shorts button | `pivot_bar` button 1, `Shorts` | Yes in 3 languages | Strong; phone portrait only |
| YouTube | Shorts player | `reel_recycler` + `reel_player_page_container` | Yes | Strong |
| YouTube | Subscriptions, new layout | `tabs_bar_text_tab_view` 1 ("Subs") | By position | Strong; selected state Weak |
| YouTube | Subscriptions, old layout | `mysubs_filter_bar` | Yes | Strong |
| YouTube | Subscriptions shortcut | `…action.open.subscriptions` | Yes | Exists: Strong. Start from service: Weak |
| YouTube | Shorts shelf, Home | `Shorts` header, ` - play Short` | No | Weak |
| YouTube | Shorts shelf, Subscriptions and search | None found | – | None |
| YouTube | Comments panel | None found | – | None |
| YouTube | Area under a video | `watch_list` (hides everything) | Yes | Strong; related alone None |
| YouTube | Live | Label only | No | Weak |
| YouTube | Shopping, Explore, Trending, Playables | None found | – | None |
| YouTube | Tablet and landscape | None found | – | None |
| Reddit | For You / Following | `home_tab_home` / `home_tab_following` | Yes | Strong; click untested |
| Reddit | Popular, Latest, News, Explore | None found | – | None |
| Reddit | Full-screen video | `fbp_screen` + `fbp_video` or `content_video_view` | Yes | Strong (Mar 2026); vertical pager Weak |
| Reddit | Bottom bar | `bottom_nav_button` 0–3 | Yes, by position | Strong |
| Reddit | Inbox | `inbox_screen` | Yes | Weak |
| Reddit | Answers, chat | None found | – | None |

---

## Sources

**X**

- [X1] TimeHUD captures, X 12.33.1-prod.01, Samsung SM-S721W, 13 Oct 2026, no licence: https://github.com/athersaeed/TimeHUD_new/blob/017ff238c4/x-feed-inspection/timeline.xml
- [X2] tolerance captures (`feed`, `feed_with_ad`, `dm_conversation`, `dm_inbox`, `post_detail`), 11 Nov 2026, X version not stated, custom licence: https://github.com/gtech/tolerance/tree/17757d82ec/android/app/src/test/resources/fixtures/x
- [X3] adamcz5 blocker, 22 Dec 2026, no licence, no capture: https://github.com/adamcz5/x.com-without-for-you-page/blob/97f1dca8be/app/src/main/java/com/su/noforyou/ForYouBlockerService.kt
- [X4] peternaf, 1 Dec 2026, "experimental", English only: https://github.com/peternaf/x-following-tab (commit 170c083523)
- [X5] tapback, 31 Aug 2026, no capture: https://github.com/ruhani-j/tapback (commit 8f0cb53dab)
- [X6] ayheikal blocker, 17 Oct 2026: https://github.com/ayheikal/X-For-you-tab-blocker (commit 85352ab14c)
- [X7] https://help.x.com/using-x/x-timeline and https://piunikaweb.com/2025/12/16/x-feed-keeps-defaulting-to-for-you-instead-of-following/
- [X8] Zen Mode, MIT, page order in `XGuardStateMachine.kt`: https://github.com/MaximilianMauroner/zen-mode
- [X9] SocialPurifier, decompiled code, 16 Nov 2026, no capture: https://github.com/girishlade111/SocialPurifier (commit befbc5b599)
- [X10] Socialaizero device report, 24 Nov 2026, no licence: https://github.com/bash-24-7/Socialaizero/blob/707e6bd768/FINAL_X_SEARCH_LATEST_REPAIR_REPORT.md
- [X11] slowth, X 12.52.0, GPL-3.0: https://github.com/skar404/slowth/blob/cb3bec545f/android/app/src/test/resources/fixtures/x-immersive-video.json
- [X12] Piko, 21 Dec 2026, GPL-3.0: https://github.com/crimera/piko/blob/f93e416d5c/patches/src/main/kotlin/app/crimera/patches/newx/misc/navbar/NavBarTabData.kt

**YouTube**

- [Y1] tolerance captures (`home_21_44`, `shorts_player_21_44`, `shorts_shelf_21_44`), YouTube 21.44, 11 Nov 2026: https://github.com/gtech/tolerance/tree/17757d82ec/android/app/src/test/resources/fixtures/youtube
- [Y2] LightLock device notes, YouTube 21.49.124, Galaxy A23, 7 Dec 2026, GPL-3.0: https://github.com/ZerChicken/LightLock/blob/5ba97cd97f/docs/OBSERVATIONS.md
- [Y3] slowth, YouTube 21.50.522, Pixel 7 Pro, 18 Dec 2026, GPL-3.0: https://github.com/skar404/slowth/blob/cb3bec545f/android/app/src/test/resources/fixtures/youtube-home-tab-bar.json
- [Y4] Unscroll capture, 11 Oct 2026, version not stated, no licence: https://github.com/SharanSapkota/Unscroll/blob/7627cb6445/app/captures/youtube-subscription.txt
- [Y5] enkaku captures, 28 Aug 2026, Indonesian, version not stated, no licence: https://github.com/viandwi24/enkaku/blob/37c73bf39e/plugins/youtube-automation-pack/src/__fixtures__/screen-player-video.json and `screen-subscription-tab.json` in the same folder
- [Y6] data-donation, 9 Dec 2026, no licence: https://github.com/Chaitya0623/data-donation/blob/bf0a3d42ce/mobile-app/src/core/surface.ts
- [Y7] Blab shortcut dump, 24 Oct 2026, YouTube versionCode 1553337816, no licence: https://github.com/nastiaez/Blab/blob/6eacf7ac56/docs/qa/2026-10-24-notification-arrow-photos/shortcut-dump.txt
- [Y8] SiloCityLabs blog, spring 2026: https://github.com/SiloCityLabs/blog/blob/0cc565923d/content/post/2026/android-intent-youtube.md
- [Y9] reelsblocker decisions log, 21 Dec 2026, no licence: https://github.com/naimhasan2711/reelsblocker/blob/570293492d/docs/DECISIONS.md
- [Y10] https://developer.android.com/guide/components/activities/background-starts
- [Y11] free-social rules, YouTube 21.43.523, Nov 2026, MIT: https://github.com/K3vinb5/free-social/blob/6fe0bc61da/docs/rules/RULES.md
- Subs moving into Home: https://9to5google.com/2026/10/22/youtube-subscriptions-android-ios/

**Reddit**

- [R1] Veil captures (`home-ad-actions`, `home-no-ad`), 14 Nov 2026, app version not stated, no licence: https://github.com/jadolg/veil/blob/fde31250e0/engine/src/test/resources/fixtures/reddit/home-ad-actions.json
- [R2] https://www.tubefilter.com/2026/10/28/reddit-for-you-following-split-homepage-feeds/
- [R3] Morphe patches, GPL-3.0: https://github.com/MorpheApp/morphe-patches/blob/1ee6efe557/extensions/reddit/src/main/java/app/morphe/extension/reddit/patches/HideHomeTabsPatch.java and https://github.com/MorpheApp/morphe-patches/blob/492527e1fd/extensions/reddit/src/main/java/app/morphe/extension/reddit/patches/HomeFeedTabsPatch.java
- [R4] Veil post page: https://github.com/jadolg/veil/blob/fde31250e0/engine/src/test/resources/fixtures/reddit/comments-ad.json
- [R5] DPS captures, 6 Mar 2026, no licence: https://github.com/HelloYoung2025/DPS/blob/7ed18597d9/Screenshots/ADB/reddit_detail.xml and `reddit_ui.xml` in the same folder
- [R6] MobileAgentMCP id list, Reddit 2026.33.2, no licence: https://github.com/Arnavvs/MobileAgentMCP/blob/b5a181a972/src/mobileagent/selectors/reddit.json
- [R7] LibreAscent, 20 Oct 2026, GPL-3.0: https://github.com/M-Umar-Hameed/LibreAscent/blob/356b7bf1e4/mobile/modules/freedom-accessibility-service/android/src/main/java/expo/modules/freedomaccessibility/ReelsDetector.kt
- [R8] DPS config, 16 Mar 2026, no licence: https://github.com/HelloYoung2025/DPS/blob/6fe6d1319e/Config/PlatformsConfig.json
- Popular moved to the menu: https://piunikaweb.com/2025/12/11/reddit-r-popular-buried-ui-test
