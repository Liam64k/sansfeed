# Recognising app sections from the Android accessibility tree

Researched 2026-12-25. Public sources only: no APK was downloaded and nothing was run on a device.

What was found later, for the new sections, Following only and the buttons, is in [evidence-version-2](evidence-version-2). Where the two differ, that is newer.

## Summary

| App | Section | Best marker | Works in any language? | Confidence |
|---|---|---|---|---|
| Snapchat | Spotlight | `spotlight_container` | Yes | Strong |
| Snapchat | Stories/Discover page | `df_large_story` | Yes | Strong |
| Snapchat | Discover video, once open | `opera_viewer` plus public-story labels | No | Weak |
| X | Home timeline | tag `scaffold_home_tabbed` | Yes | Strong |
| X | For You rather than Following | label `For you` inside a selected parent | No | Weak |
| X | Explore | label `Explore` inside a selected parent | No | Weak |
| X | Full-screen video feed | tag `VideoTab` | Yes | Strong |
| Reddit | Home | tag `home_screen_surface` | Yes | Strong |
| Reddit | Popular | nothing for current builds | - | None |
| Reddit | Full-screen video feed | tag `fbp_vertical_pager` plus a video tag | Yes | Weak |
| Threads | Main feed | tag `MainFeedScreen` | Yes | Strong |
| Threads | For You rather than Following | no evidence | - | None |
| Pinterest | Home tab | `bottom_nav_home_icon`, selected | Yes | Strong |
| Pinterest | Home feed itself | `home_feed_container` | Yes | Weak |
| Instagram | Home feed | `feed_tab` (or its `tab_icon`) selected | Yes | Strong |
| Instagram | Explore | `search_tab` selected plus `explore_action_bar` | Yes | Strong |
| Facebook | Home feed | label `Home, tab 1 of 6`, selected | No | Weak |
| Facebook | Stories viewer | window class `StoryViewerActivity` | Yes | Strong |

**A video opened from a message** can be recognised only in Instagram, where a blocked Reel is left from there too, plus partly in Snapchat. There is no evidence for X, Reddit, Threads, Pinterest or Facebook.

### How confidence is graded

- **Strong**: seen in a published screen dump, or in a dated check on a real device, from a 2026 build.
- **Weak**: one source only, an old build, a label that changes with language, or a marker that also appears on other screens.
- **None**: no usable evidence found.

Strong means the marker exists on that screen. It does not mean anyone has tested it in our service.

### Licences

Repositories marked "no licence" are all rights reserved. Treat them like the GPL ones: the fact can be used, the code and rule text cannot. Only names and observations are recorded here.

## Read this before writing rules

1. **Compose tags have no package prefix.** X, Reddit and Threads expose bare names such as `VideoTab`. `findAccessibilityNodeInfosByViewId` does not find them, so the service has to walk the tree and compare `viewIdResourceName`. Two blockers report this independently: [LibreAscent][libre] and [Scrolless][scrolless].
2. **Hidden neighbours stay in the tree.** Instagram keeps off-screen pages attached ([capture][odisej-explore]). Always check `isVisibleToUser` and bounds.
3. **The selected flag may sit on a different node from the label.** In X the parent is selected and its child holds the label ([dump][timehud-back]). In Instagram the flag can be on `tab_icon` instead of `feed_tab` ([notes][taktik-state]).
4. **A selected tab does not prove which screen is showing.** A Pinterest dump has Home selected on an updates detail page ([dump][kobiton]).
5. **Most of this evidence comes from `uiautomator dump`.** An accessibility service can see a slightly different tree.

---

## Snapchat (`com.snapchat.android`)

Most IDs are obfuscated, but the ones below keep their names. All take the prefix `com.snapchat.android:id/`.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Spotlight | `spotlight_container`, full screen; reported absent from Camera, Chat, Stories and Map | [slowth notes][slowth-ids], [slowth dump][slowth-snap] | 2026-12-18, 14.37.0.56 | GPL-3.0 | Strong |
| Spotlight | `spotlight_container`, second device | [reel-counter][reelcounter] | 2026-10-08, version not given | No licence | Strong |
| Spotlight tab button | `ngs_spotlight_icon_container`, label `Spotlight` | [slowth dump][slowth-snap] | 14.37.0.56 | GPL-3.0 | Strong that it exists; it is on every tab, so not a section marker |
| Stories/Discover page | `df_large_story` (Discover tiles) | [slowth notes][slowth-ids] | 14.37.0.56 | GPL-3.0 | Strong |
| Stories/Discover page | `df_large_story` | [Custos][custos] | 2026-12-04, version not given | MIT | Strong |
| Stories tab button | `ngs_community_icon_container`, label `Stories` | [slowth dump][slowth-snap] | 14.37.0.56 | GPL-3.0 | Same limit as the Spotlight button |
| Public or Discover story, open | `opera_viewer` plus labels such as `Subscribe` or `Sponsored` | [Custos][custos] | 2026-12-04 | MIT | Weak, labels only |
| Public or Discover story, open | `opera_viewer` plus `View Profile`, with no `Reply to ...` | [LibreAscent][libre] | 2026-10-20 | GPL-3.0 | Weak, English only |

**Never use `opera_viewer` alone.** The same viewer plays Spotlight, stories and private Snaps ([slowth][slowth-ids], [Custos][custos]). Custos also reports that a friend's story can run on into public stories in the same viewer.

No evidence that the `ngs_*` tab buttons expose a selected state.

| Never block | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Chat | `chat_message_list`, `chat_input_text_field` | [Puma][puma] | 2026-11-23, 14.33.1.0 | EUPL-1.2 | Strong |
| Search | bare tag `search-textfield` | [Puma][puma] | same | EUPL-1.2 | Strong |
| Camera | `camera_page` | [Puma][puma], [slowth][slowth-ids] | 14.33.1.0, 14.37.0.56 | EUPL-1.2, GPL-3.0 | Strong |
| Editing and sending a Snap | `preview_frame` or tag `snap_editor/preview_frame`; `send_to_send_button` | [Puma][puma] | 14.33.1.0 | EUPL-1.2 | Strong |
| Snap opened from chat | `opera_viewer` without `spotlight_container` | [slowth][slowth-ids] | 14.37.0.56 | GPL-3.0 | Weak: also matches public stories |
| Spotlight video shared in a chat | No evidence | | | | None |
| Profile | No evidence | | | | None |

---

## X (`com.twitter.android`)

X 12.x is Jetpack Compose. Tags are bare and case-sensitive.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Home timeline | `scaffold_home_tabbed` inside `MainLanding` | [TimeHUD dump][timehud-back] | 2026-10-13, 12.33.1 | No licence | Strong |
| Home timeline | same | [slowth dump][slowth-x] | 2026-12-18, 12.52.0 | GPL-3.0 | Strong |
| Home timeline | `scaffold_home_tabbed` | [Zen Mode][zen-x] | 2026-12-12, version not given | MIT | Strong |
| For You tab | child label `For you`; its unlabelled parent is selected | [TimeHUD dump][timehud-back] | 12.33.1 | No licence | Weak, label only |
| Explore | bottom tab label `Explore`; the selected flag is on the parent | [TimeHUD dump][timehud-back] | 12.33.1 | No licence | Weak: the dump shows the button, not the Explore screen |
| Video feed | `VideoTab`, full screen; still there after swiping to the next video, gone after Back | [TimeHUD findings][timehud] | 12.33.1 | No licence | Strong |
| Video feed | `VideoTab` containing `ImmersiveVideo` | [slowth dump][slowth-xv] | 12.52.0 | GPL-3.0 | Strong |
| Video feed | `VideoTab` at 60% of screen height or more | [Scrolless][scrolless], [its test][scrolless-x] | 2026-12-24, 12.53 | GPL-3.0 | Strong |

- **For You and Following look the same** apart from the tab row. Following also sits inside `scaffold_home_tabbed`.
- **The tab row can disappear** when the header scrolls away. One app remembers the last tab for that reason ([source][noforyou], no licence; its README says it is untested on a device).
- **`VideoTab` also covers a single video** the user tapped in the timeline. The first video and the endless feed share one screen. Allowing the first and blocking after a swipe is the only split the evidence supports.
- **Photos** use `MediaGallery`, not `VideoTab` ([Scrolless test][scrolless-x]).

| Never block | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Search | tag `Search` | [Zen Mode][zen-x] | 2026-12-12 | MIT | Weak: unclear whether it also covers the Explore landing page |
| Opened post | tag `PostDetail` | [Zen Mode][zen-x] | 2026-12-12 | MIT | Weak: one source, no version |
| Profile | tag `UserProfileScreen` | [SaneFeed][sanefeed] | 2026-11-19, 12.x | No licence | Weak: no dump published |
| Messages | Only the bottom tab label `Messages` | [TimeHUD dump][timehud-back] | 12.33.1 | No licence | Weak; no evidence for the conversation screen |
| Posting | No evidence. The label `Post` on Home is only the button | | | | None |
| Video opened from a message | No evidence. It may well use `VideoTab` too | | | | None |

---

## Reddit (`com.reddit.frontpage`)

Mostly Compose with bare tags, inside a few older views. Reddit announced a For You / Following split of Home on 2026-10-28, rolling out over the following weeks ([TechCrunch][techcrunch]), so layouts currently differ between accounts.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Home | `home_screen_surface` containing `feed_lazy_column` | [Veil dump][veil] | 2026-11-14, version not given | No licence | Strong |
| Home | same pair | [DPS dump][dps-home] | 2026-03-06, version not given | No licence | Strong |
| Home | same pair | [MobileAgentMCP][mam-reddit] | 2026-09-01, 2026.33.2 | No licence | Strong |
| Home, new layout | `home_revamp_m1_app_bar`, `home_tab_home` (text `For You`), `home_tab_following` | [Veil dump][veil] | 2026-11-14 | No licence | Strong that they exist; this dump format has no selected flag |
| Popular, old layout | tab label `Popular`, selected, inside `com.reddit.frontpage:id/tab_layout` | [DroidBot capture][droidbot] | captured 2025-07-29 but running **2022.6.2** | No licence | None for current builds |
| Video feed | `fbp_vertical_pager` | [MobileAgentMCP][mam-reddit] (listed), [LibreAscent][libre] (used) | 2026.33.2; 2026-10-20 | No licence; GPL-3.0 | Weak: no dump of the swipeable feed is public |
| Full-screen video | `fbp_screen`, `fbp_video`, `content_video_view` | [DPS dump][dps-video] | 2026-03-06 | No licence | Strong for one video; this dump has `fbp_horizontal_pager` and no vertical pager |

- **Popular has no current marker.** A December 2025 report says a test moved it from the home tabs to the top-left menu ([PiunikaWeb][piunika]). Nothing shows what tag the Popular page now uses, or whether it shares `home_screen_surface`.
- **`feed_lazy_column` alone is not Home.** Subreddit pages use it too, with `subreddit_screen_surface` ([source][inviter], 2026-11-24, no licence).
- **`fbp_*` is not video only.** The 2026.33.2 list also has `fbp_image_screen`, so pair the pager with `fbp_video` or `content_video_view`.
- **The bottom bar is unreliable.** `bottom_nav` is in the March dump and missing from the November one.

| Never block | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Comments | `comment_lazy_column` | [MobileAgentMCP][mam-reddit] | 2026.33.2 | No licence | Strong |
| Search | `com.reddit.frontpage:id/search` (text field) | [RedditAutomation][oto] | 2023-12 | No licence | Weak, old |
| Messages/chat | Only the tab label `Inbox` | [DPS dump][dps-home] | 2026-03-06 | No licence | Weak; no evidence for a chat screen |
| Profile | Only the tab label `You` | [DPS dump][dps-home] | 2026-03-06 | No licence | Weak |
| Posting | Only the tab label `Create` | [DPS dump][dps-home] | 2026-03-06 | No licence | Weak |
| Video opened from a chat | No evidence | | | | None |

`main_top_app_bar_search` is the search button on Home, not the search screen.

---

## Threads (`com.instagram.barcelona`)

Compose inside one real view, `com.instagram.barcelona:id/compose_view` ([hook notes][threadshide], 2026-12-10, GPL-3.0). Tags are bare.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Main feed | `MainFeedScreen` | [ai-doomscroller][doomscroller] | 2026-12-17, version not given | MIT | Strong |
| Main feed | `MainFeedScreen` | [Taktik][taktik-threads] | dumps from 2026-04-22/23 | GPL-3.0 | Strong |
| Main feed | `MainFeedScreen` | [HushThreads][hushthreads] | 2026-12-06, links read from 453 | GPL-3.0 | Strong |
| Main feed tab button | `barcelona_tab_main_feed` | [ai-doomscroller][doomscroller], [Taktik][taktik-threads] | as above | MIT, GPL-3.0 | Strong that it exists; no evidence of a selected flag |
| For You rather than Following | No evidence of a tag, or of a selected flag on the header | | | | None |

- **An opened post can also be `MainFeedScreen`.** HushThreads notes that a post link opens as the feed with that post on top. A blocker using this tag would block posts opened from links.
- A blocker can target "the Threads main feed", but nothing found separates For You from Following.

| Never block | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Messages | `messaging_thread_row`, `messaging_message_box`, `messaging_send_button` | [flows.py][emulator] | 2026-11-26, version not given | No licence | Weak: one source, no dump |
| Search | `BdsSearchBarInput` | [HushThreads][hushthreads], [ai-doomscroller][doomscroller] | December 2026 | GPL-3.0, MIT | Strong |
| Profile | `ProfileScreen` | [HushThreads][hushthreads], [Taktik][taktik-threads] | December and April 2026 | GPL-3.0 | Strong |
| Posting | `new_thread_screen_composer` | [test dump][aretalents] | 2026-11-20 | No licence | Weak: one test sample |
| Video opened from a message | No evidence | | | | None |

---

## Pinterest (`com.pinterest`)

Ordinary views with readable IDs. All take the prefix `com.pinterest:id/` unless shown.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Home tab | `bottom_nav_home_icon`, selected | [Kobiton dump][kobiton] | 2026-10-05, version not given | Apache-2.0 | Strong for the tab, **not** for the feed |
| Home tab | `bottom_nav_home_icon` | [HushPinterest audit][hushpin] | seen live on 14.38.0, still defined in 14.39.0 | GPL-3.0 | Strong |
| Home feed | `home_feed_container` with the Home tab selected | [Curbox][curbox-hide] | 2026-12-10 | GPL-3.0 | Weak: one source, and not in the audit's list |
| Home header | `home_feed_greeting_header_create_icon` | [HushPinterest audit][hushpin] | 14.38.0 | GPL-3.0 | Strong that it exists; unknown whether it survives scrolling |

**The Home tab stays selected on screens opened from it.** The Kobiton dump shows `bottom_nav_home_icon` selected while `fragment_news_hub_detail` is on screen. Require a feed marker as well, and rule out the screens below.

| Never block | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Opened pin | `closeup_back_button` | [HushPinterest audit][hushpin] | 14.38.0 | GPL-3.0 | Strong |
| Search | `search_landing_bundle`, `view_typeahead_search_bar_container`, `fragment_search_content` | [HushPinterest audit][hushpin] | 14.38.0 | GPL-3.0 | Strong |
| Updates | `fragment_news_hub_detail` | [Kobiton dump][kobiton] | 2026-10-05 | Apache-2.0 | Strong |
| Messages | `com.pinterest.conversation:id/message_edit_text` (different prefix) | [Appium tests][pin-appium] | 2022-05 | No licence | Weak, old |
| Profile/Saved | `profile_menu_view` is the tab button | [Kobiton dump][kobiton] | 2026-10-05 | Apache-2.0 | Weak for the screen |
| Posting | Activity `com.pinterest.activity.create.PinItActivity`, for pins shared from other apps | [factory map][hushpin-map] | 14.39.0 manifest | GPL-3.0 | Weak: in-app creation not covered |
| Video opened from a message | No evidence | | | | None |

---

## Instagram (`com.instagram.android`)

The best documented app. Ordinary views, prefix `com.instagram.android:id/`.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Home feed | `feed_tab`, selected; `main_feed_action_bar` visible | [Odisej capture][odisej-feed] | 2026-10-31, 453.0.0.57.79 | No licence | Strong |
| Home feed | `feed_tab` unselected but its child `tab_icon` selected | [Taktik][taktik-state] | version 410 | GPL-3.0 | Strong: check both |
| Home feed | `title_logo` with the five tab IDs | [Hopa][hopa] | 2026-12-20, 459.0.0.47.68 | Apache-2.0 | Weak alone: Hopa lists `title_logo` on its post viewer too |
| Explore | `search_tab`, selected; `explore_action_bar` visible | [Odisej capture][odisej-explore] | 453.0.0.57.79 | No licence | Strong |
| Explore | `explore_action_bar`, `grid_card_layout_container` | [Taktik dump, French][taktik-explore] | version 447 | GPL-3.0 | Strong, and shows the IDs hold in French |
| Explore | `search_tab`, `action_bar_search_edit_text`, `explore_action_bar_secondary_button_stub` | [Hopa][hopa] | 459.0.0.47.68 | Apache-2.0 | Strong |

- **Explore and Search share a tab and a search box.** `action_bar_search_edit_text` is on both. Look for Explore's grid, and allow the screen when the box is focused or has text. [Glance][glance] (2026-11-21, GPL-3.0) works this way and rates it medium confidence.
- **Home can play Reels in place.** Curbox notes a newer Home with a For you tab that plays them ([source][curbox-reel], 2026-12-11, GPL-3.0).

| Never block | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Conversation | `direct_thread_header`, `row_thread_composer_edittext`, `message_list` | [Odisej capture][odisej-dm] | 453.0.0.57.79 | No licence | Strong |
| Inbox | `direct_inbox_action_bar` | [Hopa][hopa] | 459.0.0.47.68 | Apache-2.0 | Strong |
| Profile | `profile_header_metrics_full_width` (others), `edit_name_and_bio_description` (own) | [Hopa][hopa] | 459.0.0.47.68 | Apache-2.0 | Strong |
| Posting | `new_post_title`, `cam_dest_feed`, `cam_dest_story` | [Hopa][hopa] | 459.0.0.47.68 | Apache-2.0 | Strong |
| **Reel opened from a message** | `clips_viewer_view_pager` **with** `sender_username_or_fullname`, `sender_timestamp`, `reel_viewer_message_composer` | [Odisej capture][odisej-dmreel] | 453.0.0.57.79 | No licence | Strong |
| Next reel after swiping on from it | the sender IDs are gone and `suggested_title` appears | [Odisej capture][odisej-dmnext] | 453.0.0.57.79 | No licence | Strong |

Scrolless uses the same sender and `suggested_title` split ([source][scrolless], 2026-12-24, GPL-3.0). It adds that opening the comment keyboard hides the message views for a moment, so do not block on one missing read.

Hopa's conversation IDs (`direct_thread_text_input` and similar) are left out: its notes say the test account's inbox was empty, and they do not match the Odisej capture.

---

## Facebook (`com.facebook.katana`)

Facebook replaces its own IDs with the literal text `(name removed)` ([capture][unscroll-home]). That leaves labels, window classes and layout shape.

| Section | Marker | Source | Date / version | Licence | Confidence |
|---|---|---|---|---|---|
| Home feed | label `Home, tab 1 of 6`, selected, in `com.facebook.katana.activity.FbMainTabActivity` | [Sitr][sitr] | 2026-11-22, version 588 | MPL-2.0 | Weak, label only |
| Stories viewer | window class `com.facebook.stories.viewer.activity.StoryViewerActivity` | [Unscroll capture][unscroll-stories] | 2026-10-11, version not given | No licence | Strong |
| Stories viewer | same | [Sitr][sitr] | version 588 | MPL-2.0 | Strong |
| Stories viewer | same | [Scrolless][scrolless] | 2026-12-24 | GPL-3.0 | Strong |
| Stories row on Home | No evidence | | | | None |

- **`FbMainTabActivity` is not Home.** Home, Friends, Groups, Notifications, Reels and a profile all report it in the [Unscroll captures][unscroll-dir].
- **There is no language-free marker for Home.** `android:id/list` looked promising, but it is on Notifications as well as Home.
- **The Stories class is not in the node tree.** Read it from the `TYPE_WINDOW_STATE_CHANGED` event and remember it. A service that starts mid-story misses it.
- **The viewer does not reveal whose story it is.** No evidence separates a friend's story from a page's.
- **Reels run elsewhere**, in `com.facebook.katana.immersiveactivity.ImmersiveActivity` ([Sitr][sitr]).

| Never block | Marker | Source | Confidence |
|---|---|---|---|
| Messages | Messenger is a separate app, `com.facebook.orca`. No evidence for chats inside the Facebook app | | None |
| Search | No evidence | | None |
| Profile | No distinguishing marker; it shares `FbMainTabActivity` | [Unscroll captures][unscroll-dir] | None |
| Posting | No evidence | | None |
| Video opened from a message | No evidence | | None |

---

## Where only labels work, and how that breaks

| App and section | Label | What happens in other languages |
|---|---|---|
| X: For You, Explore | `For you`, `Explore` | Translated. One app carries ten languages of `For you` ([source][noforyou]) and misses the rest |
| Facebook: Home and all tabs | `Home, tab 1 of 6` | Word order changes as well as words. In Bengali the Reels tab reads `Reels, ৬টির ট্যাব ২`, and an unread count can come first ([Sitr][sitr]). A "starts with" test fails |
| Snapchat: public stories | `Subscribe`, `Sponsored`, `View Profile` | Translated. Custos lists English and French only |
| Reddit: chat, profile, posting | `Inbox`, `You`, `Create` | Expect translation; no non-English capture found |

- Labels also change without a language change. A Snapchat script notes the camera tab's label became `Explore` while its ID stayed the same ([source][snaphelfer], 2026-10-31, custom licence).
- Labels can be left in English on a translated app. The French Instagram dump still has `Home` on `feed_tab` ([dump][taktik-explore]).
- Labels can appear in posts. Only trust one on a selected tab in the expected place.
- **Tab position** (first tab in the row) is a possible language-free fallback for X and Facebook. That is my suggestion, not something a source tested. Extra X list tabs, right-to-left layouts and tab reordering would all affect it.

## IDs that look right but have no evidence behind them

These appear in public blockers, often in several. I found no dump or device check for any of them, and some contradict the dumps above. Do not copy them.

| App | IDs |
|---|---|
| Snapchat | `spotlight_pager`, `spotlight_view_pager`, `spotlight_feed_container`, `spotlight_page_container`, `ngs_discover_icon_container` |
| X | `com.twitter.android:id/immersive_video_player`, `.../video_tab`, `.../home_timeline`, `.../timeline_list_view`, `.../reels_container` |
| Reddit | `com.reddit.frontpage:id/video_feed_container`, `.../watch_feed_recycler`, `.../popular_feed_recycler`, `.../home_tab`, `.../popular_tab` |
| Threads | `com.instagram.barcelona:id/clips_video_container` |
| Facebook | `com.facebook.katana:id/tab_news_feed`, `.../bottom_bar_tab_home`, `.../reels_viewer_container`. Current builds hide these names |

## Suggested approach

These are my recommendations, based on the gaps above.

1. **Block only on a positive match.** Treat an unknown screen as allowed.
2. **Check the never-block markers first**, and let them win if both match.
3. **Track the previous screen.** For X, Reddit, Threads, Pinterest and Facebook, the only safe way to handle a video opened from a message is to notice that a message screen came just before it. Those message screens need capturing first.
4. **Leave these off, or label them experimental, until checked on a phone:** Reddit Popular, Threads For You as separate from Following, X Explore, and Facebook Home outside English.

## Check on a real phone first

1. X: conversation, composer, Explore landing page, search results, and a video opened from a message.
2. Reddit: Popular, chat, search, profile, posting, and the video feed after one swipe.
3. Threads: the For You / Following header, and whether either side is marked selected.
4. Facebook: Home in a second language, search, composer, and any in-app chat.
5. Pinterest: whether `home_feed_container` exists, and whether it goes away on an opened pin.
6. Snapchat: a Spotlight video opened from a chat, a friend's story and a Discover story.

Pause any video before dumping. `uiautomator dump` timed out during playback in X ([TimeHUD][timehud]), and it suspends other accessibility services while it runs ([slowth][slowth-ids]).

## Search coverage

- GitHub code search gave nearly all the usable evidence.
- Web searches for Tasker/AutoInput threads, Appium forum posts and bug reports gave nothing usable on these sections.
- No usable Maestro script turned up in the one search run for it (Reddit).
- Code search shows at most 30 results per query here, so other sources may exist.

[slowth-ids]: https://github.com/skar404/slowth/blob/cb3bec545f/android/docs/view-ids.md
[slowth-snap]: https://github.com/skar404/slowth/blob/cb3bec545f/android/app/src/test/resources/fixtures/snapchat-spotlight.json
[slowth-x]: https://github.com/skar404/slowth/blob/cb3bec545f/android/app/src/test/resources/fixtures/x-home-with-video.json
[slowth-xv]: https://github.com/skar404/slowth/blob/cb3bec545f/android/app/src/test/resources/fixtures/x-immersive-video.json
[reelcounter]: https://github.com/amanshukla2004/reel-counter-android/blob/17266d218e/app/src/main/java/com/reelcounter/Platform.kt
[custos]: https://github.com/joshdeutc/custos-ultimus/blob/e50d81318e/docs/correctifs/2026-12-04_partial_access_whatsapp_et_snapchat_stories.md
[libre]: https://github.com/M-Umar-Hameed/LibreAscent/blob/356b7bf1e4/mobile/modules/freedom-accessibility-service/android/src/main/java/expo/modules/freedomaccessibility/ReelsDetector.kt
[puma]: https://github.com/NetherlandsForensicInstitute/puma/blob/750f6e0d01/puma/apps/android/snapchat/xpaths.py
[snaphelfer]: https://github.com/nesreduel-friday/friday-web-public/blob/42a310ed9f/host-helfer/snap_helfer.py
[timehud]: https://github.com/athersaeed/TimeHUD_new/blob/017ff238c4/x-feed-inspection/findings.md
[timehud-back]: https://github.com/athersaeed/TimeHUD_new/blob/017ff238c4/x-feed-inspection/after-back.xml
[zen-x]: https://github.com/MaximilianMauroner/zen-mode/blob/cf0979a7e2/modules/zen-guard/android/src/main/java/com/maxmauroner/zenguard/XGuardStateMachine.kt
[scrolless]: https://github.com/duartebarbosadev/Scrolless/blob/bdf14a01d3/core/domain/src/main/java/com/scrolless/app/core/model/BlockableApp.kt
[scrolless-x]: https://github.com/duartebarbosadev/Scrolless/blob/bdf14a01d3/core/domain/src/test/kotlin/com/scrolless/app/core/domain/model/XViewerDetectionTest.kt
[noforyou]: https://github.com/adamcz5/x.com-without-for-you-page/blob/97f1dca8be/app/src/main/java/com/su/noforyou/ForYouBlockerService.kt
[sanefeed]: https://github.com/andi-frame/SaneFeed/blob/721ca15e67/android/app/src/main/java/app/sanefeed/accessibility/x/XSelectors.kt
[veil]: https://github.com/jadolg/veil/blob/fde31250e0/engine/src/test/resources/fixtures/reddit/home-no-ad.json
[dps-home]: https://github.com/HelloYoung2025/DPS/blob/7ed18597d9/Screenshots/ADB/reddit_ui.xml
[dps-video]: https://github.com/HelloYoung2025/DPS/blob/7ed18597d9/Screenshots/ADB/reddit_detail.xml
[mam-reddit]: https://github.com/Arnavvs/MobileAgentMCP/blob/b5a181a972/src/mobileagent/selectors/reddit.json
[droidbot]: https://github.com/quanjay/app_screenshot/blob/4a8bb56979/batch_1/output_com.reddit.frontpage/states/state_2025-07-29_213338.json
[inviter]: https://github.com/green-tea-labs/reddit-inviter/blob/c35c0ec3e7/daily_inviter/reddit_inviter.py
[oto]: https://github.com/OtoGvazava/RedditAutomation/blob/HEAD/src/main/java/app/loc/view/SearchViewLoc.java
[techcrunch]: https://techcrunch.com/2026/10/28/reddit-is-the-latest-platform-to-embrace-the-for-you-feed/
[piunika]: https://piunikaweb.com/2025/12/11/reddit-r-popular-buried-ui-test
[threadshide]: https://github.com/MrxSiN/ThreadsHideAds/blob/ebee241530/HOOK_NOTES.md
[doomscroller]: https://github.com/huml1/ai-doomscroller/blob/c632eb1a9d/src/ai_doomscroller/threads_controller.py
[taktik-threads]: https://github.com/masterFuf/taktik-bot/blob/8ce77a0092/taktik/core/social_media/threads/ui/__init__.py
[hushthreads]: https://github.com/SysAdminDoc/HushThreads/blob/474569f87c/scripts/walk-app-core.ps1
[emulator]: https://github.com/AndreyKutsak/acount_emulator/blob/d7729a7e2c/automation/flows.py
[aretalents]: https://github.com/amogusdrip285/AreTalentsJobFetchBot/blob/ec6bb75a55/test/adbDevice.test.js
[kobiton]: https://github.com/kobiton/ai-mobile-testing-benchmark/blob/6141b388d3/data/xml/48b59f705d9f2460ed6dfa88d106b477e031928aca5d85ccd5953894c0c3edba.xml
[hushpin]: https://github.com/SysAdminDoc/HushPinterest/blob/d6cd9f2468/docs/pinterest-14.39.0-audit.md
[hushpin-map]: https://github.com/SysAdminDoc/HushPinterest/blob/b9bd66d8b6/docs/pinterest-14.39.0-factory-map.md
[curbox-hide]: https://github.com/curbox-app/curbox-android/blob/0baec20a82/app/src/main/java/neth/iecal/curbox/hardcoded/UiHiderSamples.kt
[curbox-reel]: https://github.com/curbox-app/curbox-android/blob/13cddd76b4/app/src/main/java/neth/iecal/curbox/hardcoded/ReelAppConfig.kt
[pin-appium]: https://github.com/prantakunduqa/Appium_Java_Cucumber_Pinterest/blob/5204ce1807/src/main/java/pages/SendMessagePage.java
[odisej-feed]: https://github.com/paco208/odisej/blob/58bca7f820/app/src/test/resources/trees/feed.txt
[odisej-explore]: https://github.com/paco208/odisej/blob/58bca7f820/app/src/test/resources/trees/explore.txt
[odisej-dm]: https://github.com/paco208/odisej/blob/58bca7f820/app/src/test/resources/trees/dm-pogovor.txt
[odisej-dmreel]: https://github.com/paco208/odisej/blob/58bca7f820/app/src/test/resources/trees/reel-iz-dm.txt
[odisej-dmnext]: https://github.com/paco208/odisej/blob/58bca7f820/app/src/test/resources/trees/reel-iz-dm-naslednji.txt
[taktik-state]: https://github.com/masterFuf/taktik-bot/blob/c7eaea049b/taktik/core/social_media/instagram/ui/selectors/shell/screen_state.py
[taktik-explore]: https://github.com/masterFuf/taktik-bot/blob/cfeb2790ab/tests/unit/social_media/instagram/fixtures/ig447_fr_explore_grid.xml
[hopa]: https://github.com/agents-demo/hopa/blob/b0219dc608/spec/anchors/instagram/graph.json
[glance]: https://github.com/danish-119/glance/blob/dca3d3f1ad/docs/DETECTION.md
[unscroll-home]: https://github.com/SharanSapkota/Unscroll/blob/7627cb6445/app/captures/facebook-home.txt
[unscroll-stories]: https://github.com/SharanSapkota/Unscroll/blob/7627cb6445/app/captures/facebook-stories.txt
[unscroll-dir]: https://github.com/SharanSapkota/Unscroll/tree/7627cb6445/app/captures
[sitr]: https://github.com/terrancoder/sitr/blob/de80c1d5a9/apps/android/core/src/test/kotlin/com/sitrshield/core/GuardRulesReelsTest.kt
