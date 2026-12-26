# Section markers, part 2: Instagram, Threads, Facebook

Research date: 26 December 2026. Public code and public UI captures only. Nothing here was checked on a device by us.

**Grades**

- **Strong**: published screen capture, or a dated real-device check, from a 2026 build.
- **Weak**: one source only, an old build, a label that depends on language, or a marker that also appears on other screens.
- **None**: no usable evidence. Do not ship a rule for it.

Instagram ids below are short for `com.instagram.android:id/...`. Threads tags have no package prefix, so `findAccessibilityNodeInfosByViewId` will not find them; the tree has to be walked. Facebook ids are stripped (`(name removed)`), so only class, label, selected state, shape and window class are left.

**Applies to every Instagram rule:** Instagram keeps neighbouring pages in the tree while they are off screen. In the 459.1 inbox capture the whole Home page and the whole Reels player are still there, with bounds left of the screen. Every match must check `isVisibleToUser` and that the bounds are on screen. ([459.1 captures][sl])

---

## Instagram

### 1. Following feed

**Grade: Strong for the separate page (the usual layout) when our own menu click opened it; Weak when judged by the title text alone, because the text is translated. Weak for the in-place layout some accounts have.**

#### How a person opens it

Tap the Instagram logo or title at the top of Home. A two-row menu opens: Following, then Favorites.

#### The nodes

| Node | Id | Notes |
|---|---|---|
| Header | `main_feed_action_bar` | Scrolls away with the feed |
| **Tap target** | `action_bar_title_view` (ViewAnimator) | This is the clickable one |
| Child, variant A | `title_logo_chevron_container` > `title_logo` | Image. Not clickable itself. Seen in 447, 456, 459.1 |
| Child, variant B | `text_title_chevron_container` > `title_text` + `title_chevron` | Shows a feed name as text. Seen in 453 and the French capture |
| Menu | `context_menu` > `context_menu_options_list` (RecyclerView) | A **separate window** |
| Menu rows | `context_menu_item` (Button, clickable), label in `context_menu_item_label` | Row 0 Following, row 1 Favorites |

One capture (version not given) has no `main_feed_action_bar`, and the clickable node is a Button **without an id** above `title_logo_chevron_container` ([source][envoy]). So find either chevron container, then climb to the nearest clickable parent.

#### Click sequence to switch to Following

1. If `action_bar_title_view` is not visible, click `feed_tab` to bring the header back, then wait about 400 ms. ([source][mmpolicy])
2. `ACTION_CLICK` on `action_bar_title_view`, or the nearest clickable parent of either chevron container.
3. Poll the windows for `context_menu_options_list`. Continue only if it holds exactly two `context_menu_item` rows. Otherwise press Back and stop.
4. `ACTION_CLICK` the upper row. This uses position, so it needs no language. As a second check the label is "Following" (English), "Suivi(e)" or "Abonnements" (French).
5. Confirm the result with the markers below. If they do not appear, stop. Do not retry in a loop.

One project ran this on a device on 456.1.0.56.78 and saw no loop over 14 seconds; pressing Back to Home made it switch again ([source][rubentasks]). A second project uses the same clicks ([source][sansreels]). Switch once per arrival on Home, otherwise Back traps the user.

#### Markers that Following is on screen

- `layout_listview_parent_container` > `android:id/list` with `row_feed_*` rows
- `action_bar` > `action_bar_new_title_container` > `action_bar_button_back` and `action_bar_title`
- **absent:** `sticky_header_list`, `main_feed_action_bar`, `tab_bar`, `feed_tab`, `clips_tab`
- `action_bar_title` text: "Following" / "Suivi(e)"

Sources: [447.0.0.55.81, 22 Sep 2026][nudge]; [456.1.0.56.78, 20 Nov 2026][ruben]; [French capture, 12 Nov 2026, version not given][mmfollow]; [Hush captures, version not given][hush].

#### What it can be confused with

- **Favorites** has the same structure. One project separates them by the number of children of `action_bar`: Following 1, Favorites 2 ([source][hushrules]).
- **A list of posts opened from a profile** also has the same structure. In 459.1 it has `layout_listview_parent_container`, `action_bar_button_back` and `action_bar_title`, with the title "Posts" ([459.1, `post_list.json`][sl]). That capture has a second child in `action_bar`, a `follow_button`. My inference: without that button it would also have one child, so **the child count alone is not safe**.
- **Conclusion:** structure alone does not prove Following. Require the title text for known languages, or remember that our own menu click opened the page. If neither is available, treat the page as unknown.

Home against Following is safe in any language: Home has a visible `sticky_header_list` and `tab_bar`; the Following page has neither.

#### The in-place layout (Weak)

On some accounts the picker changes the feed inside Home, with the tab bar still there:

- Curbox handles a Home with `merged_feed_view_pager` ("its own pager with a feed picker and a For you tab") and a Home tab named `feed_switcher` instead of `feed_tab` ([source][curboxui]).
- FeurStagram describes three main layouts "picked per account and sometimes per launch", one of them with `feed_switcher` and no stories row ([source][feurlog]).
- HushGram describes a Home that is "one feed the picker switches in place (457 on some accounts)", with the feed's name in the header ([source][hgfollow]).

No capture was found. The likely marker is `title_text` saying "Following" while Home is selected, which depends on language. The current `instagram_feed` rule would still match here, so **a user on Following could be blocked as if on For you**.

#### Direct link

**None works.** Tested on 447 with captures: `https://www.instagram.com/?variant=following` opens the app on ordinary Home, and `instagram://feed?variant=following` does not resolve ([`variant-link.xml`, `scheme-link.xml`][nudge]).

#### Does it stay on Following?

A cold start goes back to Home. Returning to a running app can resume on Following ([captures][nudge]).

### 1b. Friends tab inside Reels

**Grade: Strong that the tab exists. Weak for "Friends is selected".**

`clips_viewer_action_bar` > `clips_viewer_action_bar_title_container` > `action_bar_tab_layout` (HorizontalScrollView) > one LinearLayout > one LinearLayout per tab, each with `android:id/text1`; the second also has `android:id/icon`. The first tab is Reels, the second is Friends. The tabs have no ids of their own, so use position.

Sources: [453.0.0.57.79][odreels]; [459.1.0.56.68, `reels_tab.json`][sl]; the name "Friends" from [lobotagram][loboto] and [FeurStagram][feur].

Every capture shows the first tab selected. The marker for the Friends tab, "second tab has `selected=true`", is an inference. `action_bar_tab_layout` is a general name, so only read it inside `clips_viewer_action_bar`. Meta decides per account who gets the tab.

### 2. Live viewer

**Grade: None. No evidence.** No 2026 capture of a live broadcast was found.

- `iglive_view_root`, `live_broadcast_root`: only in one rule list ([source][deadd]).
- `iglive_comment_list`, `reel_viewer_broadcast_cover`: from an old module ([source][xinsta]).

Do not use any of these. One capture taken while watching a live would settle it. Lives also appear between reels in the Reels tab, where the Reels rule covers them.

### 3. Shop

**Grade: None. No evidence, and no Shop button in any 2026 tab bar capture found.** `shopping_tab`, `shop_tab` and `shopping_home_root` appear only in guess lists ([source][intime], [source][deadd]).

### 4. Bottom bar, for the cover over Reels

**Grade: Strong.**

- Parent: `tab_bar` (LinearLayout), with `tab_bar_shadow` above it.
- Buttons left to right: `feed_tab`, **`clips_tab`**, `direct_tab`, `search_tab`, `profile_tab`. Each is a clickable FrameLayout about one fifth of the bar, with `tab_icon` inside (`tab_avatar` on profile).
- Works in any language by id. English labels: Home, Reels, Message, Search and explore, Profile.

| Version | Screen | `clips_tab` bounds | Source |
|---|---|---|---|
| 447.0.0.55.81 | 1080x2160 | [216,1896][432,2028] | [capture][nudge] |
| 453.0.0.57.79 | 1220x2712 | [244,2442][488,2577] | [capture][odfeed] |
| 456.1.0.56.78 | 1080x2400 | [216,2211][432,2337] | [capture][ruben] |
| 459.1.0.56.68 | 1440x3120 | [338,2854][592,3022] | [capture][sl] |

In 459.1 the buttons start 84 px in from the edge, so they are no longer exact fifths of the screen. **Read the bounds of `clips_tab` each time; never calculate them.** The same order is also recorded for [459.0.0.47.68][hopa].

**Selected state:** on both the button and `tab_icon` in 453 and 459.1, but only on `tab_icon` in 447 and 456 ([source][nudgesurf]). Check both.

**Other layouts:** InstaEclipse says the names are stable from 436 to 451 and also lists `creation_tab` and `news_tab` ([source][eclipse]). `news_tab` can also be the notifications button in the top header (459.1). An older layout has no Messages tab, and large screens use a side rail ([source][feurlog]).

**The cover does not close every way into Reels:**

- **Sideways swipe.** Home and Reels are neighbouring pages of `swipeable_tab_view_pager`, so a swipe on Home opens Reels without touching the button ([source][signals]).
- Reels inside the feed, Explore, profiles, messages and links.
- Keep the Reels screen rule active behind the cover.

**When to remove the cover:** whenever `clips_tab` is missing or not visible. It is absent on the Following page, in the story viewer, in a message thread and in a post list. Sheets can cover the bar while it stays in the tree. The cover raises window events of its own, which must be ignored.

A mask over `clips_tab` was tested on a device on 456: touches were blocked, in light and dark mode ([source][rubentasks]).

### 5. Stories row on Home

**Grade: Strong.**

`reels_tray_container` (FrameLayout) inside `sticky_header_list` > `android:id/list`. Items: `outer_container` with `username`. By id, so any language. Seen in [447][nudge], [453][odfeed], [456][ruben], [459.0.0.47.68][slowth] and [459.1][sl].

- Despite the name it is stories, not Reels.
- The first tile is the user's own story, so a full cover also hides "add story".
- It scrolls away with the feed, so the cover must follow it.
- Another node, `overlay_stories_tray_container`, exists outside the list and can be present but invisible ([source][singled]).
- The story viewer itself is `reel_viewer_root`.

### 6. Other things people block

| Item | Marker | Grade | Notes |
|---|---|---|---|
| Notes row in Messages | `cf_hub_recycler_view` holding `pog_root_view` with `pog_note_bubble_view` | **Strong** on the older inbox | [410 English][takt410], [447 French][takt447]. The Map bubble is `map_pog_container` in the same row. **Some accounts have a Compose inbox**, where FeurStagram says these views are not used ([source][feurlog]). The 459.1 inbox capture is Compose and has none of them, but no notes row is visible in it either. |
| Instants stack in Messages | `direct_quick_snap_consumption_preview` | **Strong** | [447][takt447], [459.1][sl]. It stays in the tree off screen on Home and in stories, so check that it is visible. |
| Notes names in guess lists | `notes_tray`, `direct_notes_tray`, `note_bubble`, `direct_inbox_notes_row` | **None** | Not in any capture I read. Do not use. |
| Suggested posts on Home | `inline_follow_button` in `row_feed_profile_header` | **Weak** | [453][odfeed], [456][ruben]. Means "you do not follow this account", so ads match too. |
| Threads promo in the feed | none | **None** | Other projects filter it from server data, not by view. |
| Suggested accounts on a profile | `similar_accounts_container` | **Weak** | [One source][eclipse], no capture. |

---

## Threads

Package `com.instagram.barcelona`.

### For You and Following

**Grade: None for telling them apart.**

- Both show the same `MainFeedScreen`. No tag, selected flag or capture was found that separates them.
- One script looks for the texts "For you" and "Following" ([source][duo]). It depends on English, does not say which is active, and the same file uses a tab name that contradicts real captures.
- HushThreads names both feeds as features ([source][htreadme]).
- **How a person switches:** older news reports say tapping the Threads logo or the Home icon shows the two tabs, and that swiping between feeds was added in November 2024 ([9to5Google, 2023](https://9to5google.com/2023/07/25/threads-following-tab-android/), [TechCrunch, 2024](https://techcrunch.com/2024/11/27/threads-now-lets-you-swipe-between-different-feeds-right-from-the-home-screen)). I saw these in search summaries only and found no 2026 confirmation, no node names and no direct link.

An automatic switch to Following cannot be built from this evidence. It needs a capture of each feed.

### Main feed and bottom bar

**Grade: Strong for the names.** Bar: `tabs_bottom_bar` with `barcelona_tab_main_feed`, `barcelona_tab_messaging`, `barcelona_tab_create`, `barcelona_tab_activity_feed`, `barcelona_tab_profile` ([captures of 22 and 23 April 2026][taktthreads]). No Search tab in those builds. `MainFeedScreen` also appears when a post is opened from a link, so also require the main feed tab.

### Search and trending

**Grade: Strong for the search page. None for trending alone.**

- Search page: `BdsSearchBarInput` ([HushThreads][htwalk], whose README supports 460.0.0.49.74; also [December 2026 script][doom]). April 2026 captures show `BdsSearchBar` ([source][taktthreads]). Accept both.
- Button on the feed: `main_feed_search_button` ([source][doom]). Weak, one source.
- Recent searches, trending and people search share this page, and nothing separates them. Blocking it also stops the user from finding a person.
- `TabHeaderItem` is also on profiles. Do not use it.
- Some accounts can swipe from the feed into Search ([source][htreadme]).

---

## Facebook

Package `com.facebook.katana`.

### The tab bar

**Class.** In captures from 587 and 588, tabs are **`android.app.ActionBar$Tab`**: six clickable siblings of equal width, the open one with `selected=true` ([587.0.0.39.55 captures, 14 Nov 2026][singled]; [587 and 588.0.0.42.55 notes][timehud]; [588 French captures][mmzones]). Other 2026 captures show the selected tab as `android.view.View` ([source][unscroll]).

**This affects the current rules.** `facebook_feed` and `facebook_stories` require `className: "android.view.View"`, and the engine compares class names exactly. They probably miss the tabs on builds like 587 and 588. Accept both classes. This is from reading the rules and the captures; I did not run it.

**Label.** `<name>, tab N of M`, sometimes with a count added. French: `Reels, onglet 3 sur 6`. Bengali puts the number in a different place ([source][sitr]). Match the start of the label, not the whole of it.

**Order.** It differs per account. Reels has been seen at 1, 2 and 3; Marketplace at 3 and 4. Users can also edit the bar, and some accounts open on Reels ([source][hfb]). **Never identify a tab by position.** Home as the first tab is common but not certain.

**Place.** The row can be at the top or the bottom. It moves up when the header collapses and disappears on scroll, so "no tab found" does not mean "not on this tab".

### Sections

| Section | Marker | Grade | Notes |
|---|---|---|---|
| Marketplace | Selected `ActionBar$Tab`, label starts with "Marketplace" | **Weak** as a label, but device-checked | `Marketplace, tab 4 of 6`, blocked on a real device on 587 ([source][timehud]). The word is the same in English, French and Hungarian ([source][feedcut]), not proven for all languages. Opened from the Menu it may have no selected tab: no evidence. |
| Reels tab | Selected tab, label starts with "Reels" | **Weak** as a label, but captured and device-checked | [587][singled], [588 French][mmzones], blocked on a real device on 587 ([source][timehud]). The word is translated in some languages, for example Vietnamese. |
| Reels player opened from the feed | Window class `com.facebook.katana.immersiveactivity.ImmersiveActivity` | **Weak** | One source, 588 ([source][sitr]). Not checked whether photos or other full-screen pages use it. |
| Video / Watch tab | Label "Video, tab 2 of 6" | **Weak** | Only in one pattern list ([source][mono]). The same tab is called Video or Reels depending on the account ([source][hfb]). |
| Gaming | Label "Gaming" or "Games" | **Weak** | One source, 580, no capture ([source][fbads]). |
| Friends tab | Label "Friends, tab 2 of 6" | **Weak** | Pattern list, English only ([source][scrolldeep]). |
| Feeds tab | none | **None** | Known as a tab type in the app's code ([source][hfb]). No label or capture. |
| Live viewer | none | **None** | No capture found. |
| Story viewer | Window class `com.facebook.stories.viewer.activity.StoryViewerActivity` | **Strong** | Already in our rules, any language. |
| Stories row on Home | Label "Story tray" | **Weak** | One source, 588, English ([source][timehud]). By shape: a horizontal RecyclerView directly inside `android:id/list` ([587 capture][singled]), which other carousels could match. |

**Opening a tab directly.** HushFacebook lists numbers for an extra called `target_tab_id` on `FbMainTabActivity` (Feeds 608920319153834, for example; 577 and 580) ([source][hfb]). Whether another app may start that screen is unverified. Do not rely on it.

---

## What a device capture would settle

1. Threads: For You and Following, one capture each.
2. Instagram: a live broadcast, and the Friends tab selected in Reels.
3. Instagram: an account where Following opens inside Home.
4. Facebook: Marketplace opened from the Menu, the Feeds tab, and a live broadcast.

## Limits of this research

- Several sources have no licence (`rubenyh/app-blocker`, `Por-Tra/mobile-manager`, `guilhermenovais/screenlimit`) and others are GPL-3.0. Use the facts; do not copy their code or captures.
- Repository dates are commit dates, not always the date of the capture.
- Two code searches failed on server errors and were not repeated: Instagram live viewer ids, and the Threads promo in the feed.

[curboxui]: https://github.com/curbox-app/curbox-android/blob/aadf3ee09e21a8716911ea3a990ff371987ed58d/app/src/main/java/neth/iecal/curbox/hardcoded/UiHiderSamples.kt
[deadd]: https://github.com/shayanmohd/DeAddictagram/blob/4dcbfed612667a86a4b09c5e6359fb81848078ff/rules/rulepack.json
[doom]: https://github.com/huml1/ai-doomscroller/blob/c632eb1a9d/src/ai_doomscroller/threads_controller.py
[duo]: https://github.com/artokun/duoplus-dashboard/blob/d421e555741f44165c4e171a8e2f777a6abf5d20/platform/threads.ts
[eclipse]: https://github.com/Ndrag3476/InstaEclipse/blob/b1fcafa677c0a873208adc52b00eb062e95da410/app/src/main/java/ps/reso/instaeclipse/mods/ui/DistractionFreeUIHook.java
[envoy]: https://github.com/sanjeevexe/envoy/blob/9cfa260963f70d4a7d91e032ac3039905d3c0d91/eval/results/creator/recon/22-home-clean.xml
[fbads]: https://github.com/Loukious/FacebookAppAdsRemover/blob/9ab49eab9678b01ac99708d1457e3ccd240e5326/app/src/main/java/tn/loukious/facebookappadsremover/hooks/NavigationTabPolicy.kt
[feedcut]: https://github.com/Yxonyx/feedcut/blob/046ff157e1e4d7df4ed45cc51b5d4cfd7b46d9c3/docs/fix-rule.md
[feur]: https://github.com/jean-voila/FeurStagram/blob/c32a4a84c25ae3054186da9f1f59247322c2a17f/extensions/extension/src/main/java/com/feurstagram/extension/Hiders.java
[feurlog]: https://github.com/jean-voila/FeurStagram/blob/c32a4a84c25ae3054186da9f1f59247322c2a17f/CHANGELOG.md
[hfb]: https://github.com/SysAdminDoc/HushFacebook/blob/532cee13f58679cc50625a946cfdea355ff6bee7/extensions/facebook/src/main/java/app/morphe/extension/facebook/navigation/FacebookTabs.java
[hgfollow]: https://github.com/SysAdminDoc/HushGram/blob/3d863d3d5bec23f6d89306c7dccf0fb84fd0d580/extensions/instagram/src/main/java/app/hushgram/extension/instagram/feed/FollowingFeed.java
[hopa]: https://github.com/agents-demo/hopa/blob/b0219dc608c7cf374089e9ee9d7aacd1a9d36aef/spec/anchors/instagram/graph.json
[htreadme]: https://github.com/SysAdminDoc/HushThreads/blob/92075c289dc20e6691eccf8b50c27683957e94ec/README.md
[htwalk]: https://github.com/SysAdminDoc/HushThreads/blob/92075c289dc20e6691eccf8b50c27683957e94ec/scripts/walk-app-core.ps1
[hush]: https://github.com/Mahmoud-Alshinawy/Hush/tree/c580c90e3bf087213c69eeabb6046b7dd607210d/app/src/test/resources/screens/instagram
[hushrules]: https://github.com/Mahmoud-Alshinawy/Hush/blob/c580c90e3bf087213c69eeabb6046b7dd607210d/app/src/main/kotlin/app/hushfocus/hush/rules/InstagramRules.kt
[intime]: https://github.com/AndreaAguilarJ/InTime/blob/75e0bbe2b456efb789b87d6b8c0f73842d567375/app/src/main/java/com/momentummm/app/data/engine/AdvancedDetectionEngine.kt
[loboto]: https://github.com/lordbagel42/lobotagram/blob/b9bc02e6f089a64cb5ee7d8630cb68a74f6dd303/docs/patches/ui.md
[mmfollow]: https://github.com/Por-Tra/mobile-manager/blob/e2738b2058dd080ce6708beb0d2e9ec457303ecf/core/domain/src/test/resources/zones/instagram_following.json
[mmpolicy]: https://github.com/Por-Tra/mobile-manager/blob/e2738b2058dd080ce6708beb0d2e9ec457303ecf/core/domain/src/main/kotlin/com/lucas/mobilemanager/domain/zones/InstagramFeedPolicy.kt
[mmzones]: https://github.com/Por-Tra/mobile-manager/tree/e2738b2058dd080ce6708beb0d2e9ec457303ecf/core/domain/src/test/resources/zones
[mono]: https://github.com/FeurisPT2/MonoFocus/blob/1291f762e0/xposed/src/main/kotlin/com/monofocus/xposed/FacebookReelsMatcher.kt
[nudge]: https://github.com/astraedus/nudge/tree/8353424bada449305042fb5f6bfc0b21a007aaae/app/src/test/resources/surface-fixtures
[nudgesurf]: https://github.com/astraedus/nudge/blob/8353424bada449305042fb5f6bfc0b21a007aaae/app/src/main/java/com/astraedus/nudge/domain/surfaces/InstagramSurfaces.kt
[odfeed]: https://github.com/paco208/odisej/blob/58bca7f8207d7791fee3cd5ed6355ad950fae6c0/app/src/test/resources/trees/feed.txt
[odreels]: https://github.com/paco208/odisej/blob/58bca7f8207d7791fee3cd5ed6355ad950fae6c0/app/src/test/resources/trees/reels-tab.txt
[ruben]: https://github.com/rubenyh/app-blocker/tree/3238ef4b19ea9500862eb279f8e2f738c2a71115/app/app/src/test/resources/fixtures/instagram
[rubentasks]: https://github.com/rubenyh/app-blocker/blob/3238ef4b19ea9500862eb279f8e2f738c2a71115/TASKS.md
[sansreels]: https://github.com/Mflavien01/sans-reels/blob/7f4ac71012d19514ce4e824b6cd7e572cb96ce2d/app/src/main/kotlin/app/sansreels/ReelsBlockerService.kt
[scrolldeep]: https://github.com/luca-maxim/scrollingInTheDeep/blob/710050c77e010acec1e6c3e0d107699d1c7e47a4/InfiniteScape/app/src/main/java/com/interventions/infinite_scrolling/AppCheckerService.kt
[signals]: https://github.com/Ayouubyy/SingleD/blob/02a13d9b4ddaac5bc7ed04cae30c5490ea5971eb/docs/SIGNALS.md
[singled]: https://github.com/Ayouubyy/SingleD/tree/02a13d9b4ddaac5bc7ed04cae30c5490ea5971eb/app/src/test/resources/dumps
[sitr]: https://github.com/terrancoder/sitr/blob/de80c1d5a90e12bc2d45621f319ac608f6a2b2df/apps/android/core/src/main/kotlin/com/sitrshield/core/lock/ReelsRules.kt
[sl]: https://github.com/guilhermenovais/screenlimit/tree/3342f624293bf4cd6a9e463f269683aa9aac4110/core/screenfilter/src/test/resources/ig/459.1
[slowth]: https://github.com/skar404/slowth/blob/8b8b05ee606cfb2f8f8b47fb9e68d0e1593c0473/android/docs/view-ids.md
[takt410]: https://github.com/masterFuf/taktik-bot/blob/2d140d102c93d2fab764d0c5898048990871f193/tests/unit/social_media/instagram/fixtures/ig410_en_dm_inbox.xml
[takt447]: https://github.com/masterFuf/taktik-bot/blob/2d140d102c93d2fab764d0c5898048990871f193/tests/unit/social_media/instagram/fixtures/ig447_fr_dm_inbox_pills.xml
[taktthreads]: https://github.com/masterFuf/taktik-bot/blob/2d140d102c93d2fab764d0c5898048990871f193/taktik/core/social_media/threads/ui/__init__.py
[timehud]: https://github.com/athersaeed/TimeHUD_new/blob/561747c601b841cd5ed5a04b6857cf6e64d513a8/PROJECT_CONTEXT.md
[unscroll]: https://github.com/SharanSapkota/Unscroll/tree/23a3e630465abfdba3939df980bedba8e131e0bb/app/captures
[xinsta]: https://github.com/iHelp101/XInsta/blob/99cd61a6fffc3e10afba64abade80a692d7d1a76/app/src/main/java/com/ihelp101/instagram/Module.java

---

## Summary table

| Item | Marker | Any language | Version | Grade |
|---|---|---|---|---|
| **IG** Following page | `action_bar_title` "Following" + `action_bar_button_back` + `layout_listview_parent_container`; no `sticky_header_list` or `tab_bar` | Title no | 447, 456 | Strong after our own menu click; title alone Weak |
| IG switch to Following | Click `action_bar_title_view`, then upper `context_menu_item` of two | Yes | 447, 456 | Strong |
| IG Following inside Home | `title_text`; `merged_feed_view_pager` / `feed_switcher` | No | 457, some accounts | Weak |
| IG Following link | None works | – | 447 | None |
| IG Reels Friends tab | 2nd tab in `clips_viewer_action_bar` > `action_bar_tab_layout`, selected | Yes | 453, 459.1 | Exists Strong; selected Weak |
| IG Live, Shop | No evidence | – | – | None |
| IG Reels button | `clips_tab` in `tab_bar` | Yes | 447–459.1 | Strong |
| IG stories row | `reels_tray_container` | Yes | 447–459.1 | Strong |
| IG Notes row | `cf_hub_recycler_view` > `pog_root_view` | Yes, not Compose inbox | 410, 447 | Strong |
| IG Instants | `direct_quick_snap_consumption_preview`, visible | Yes | 447, 459.1 | Strong |
| **Threads** For You vs Following | No evidence | – | – | None |
| Threads search page | `BdsSearchBarInput` / `BdsSearchBar` | Yes | Apr 2026, 460 | Strong; trending alone None |
| **FB** Marketplace | Selected `ActionBar$Tab`, label starts "Marketplace" | Mostly | 587, 588 | Weak (label), device-checked |
| FB Reels tab | Same, "Reels" | No | 587, 588 | Weak (label), device-checked |
| FB Video, Gaming, Friends | Label only | No | 580+ | Weak |
| FB Feeds, Live | No evidence | – | – | None |
| FB story viewer | `StoryViewerActivity` window | Yes | In our rules | Strong |
| FB stories row | "Story tray" | No | 588 | Weak |
