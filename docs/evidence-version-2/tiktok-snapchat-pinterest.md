# TikTok, Snapchat and Pinterest: section markers, second pass

Researched 2026-12-26. Public code, published screen dumps and web search only. No APK was downloaded, no repository was cloned, nothing was run on a device. This adds to `docs/section-evidence.md`; it does not repeat everything there.

**Grades.** Strong: seen in a published screen dump, or in a dated check on a real device, from a 2026 build. Weak: one source only, an old build, a label that changes with language, or a marker that also appears on other screens. None: no usable evidence. A Strong grade means the marker was on that screen. It does not mean anyone has tried it in our service.

**Two warnings about the evidence**

- Most TikTok dumps come from `uiautomator dump`. Those from SingleD, Unscroll, tolerance and terminal-launcher come from accessibility services or are used to test one.
- Repositories under GPL, or with no licence: use the facts, do not copy the code or rule text.

---

# TikTok

Packages `com.zhiliaoapp.musically` and `com.ss.android.ugc.trill`. IDs below take the prefix `<package>:id/`.

## Sources

| Short name | What it is | Version, date |
|---|---|---|
| [taktik][taktik] | Dumps `tt4314_*`, `tt4663_*`, `tt4693_*`, `tt4703_*`, English and French, GPL-3.0 | musically 43.1.4, 46.6.3, 46.9.3, 47.0.3 |
| [Unscroll][unscroll] | Captures of For You, Friends, Inbox, Profile on a Pixel 8 | musically 47.0.3, 2026-10-11 |
| [tolerance][tolerance] | Test fixtures from real captures | musically 47.5 and 47.6, repo 2026-12-24 |
| [SingleD][singled] | Dumps of For You and **a video opened from a direct message**, Poco X3 | musically 47.7.3, 2026-11-14 |
| [slowth][slowth] | Dumps and notes, Pixel 7 Pro, GPL-3.0 | musically 48.2.4, 2026-12-23 |
| [Hushfeed][hushfeed] | List of IDs with the class that uses each one | musically 48.3.3, 2026-12-23 |
| [Kobiton][kobiton] | 14 dumps of the trill package, Apache-2.0 | trill, version not given, added 2026-10-05 |

IDs of two to four letters change with every release. The bottom Home tab was `omq` in 47.0.3, `opf` in 47.7.3 and `q7a` in 48.3.3. Do not use them. Names that stayed readable from 46.9.3 to 48.3.3: `view_pager_layout_wrapper`, `viewpager_container`, `view_rootview`, `long_press_layout`, `player_view`, `video_container_area`, `video_seek_bar`, `title`, `desc`. In 43.1.4 the first and `video_container_area` were missing.

## 1. Top tabs, and switching to Following

**Structure** (43.1.4, 46.9.3, 47.0.3, 47.5, 47.6, 47.7.3 and trill Oct 2026):

```
android.widget.TabHost
  android.widget.HorizontalScrollView          no stable id, top of screen
    android.widget.LinearLayout
      wrapper, one per tab                     obfuscated class, clickable, selected on the active tab
        LinearLayout / FrameLayout / ViewGroup content-desc = tab name, selected on the active tab
          TextView id/text1                    text = tab name, selected on the active tab
```

| Build | Tabs from left to right | Selected |
|---|---|---|
| 43.1.4, signed out, English | Following, For You | For You |
| 43.1.4, French | Explorer, (name removed), Suivis, Boutique, Pour toi | Pour toi |
| 46.9.3, English | two (names removed), Following, Shop, For You | For You |
| 47.0.3, French | Communauté, (name removed), Suivis, Boutique, Pour toi | Pour toi |
| 47.5, 47.6, English | Community, Following, For You | For You |
| 47.7.3 | three tabs, text stripped | the last one |
| trill, Oct 2026 | Community, Friends, Following, For You | For You |
| 48.2.4 | Community, Following, For You | For You |

- **For You**: it was the last tab in every capture. "Last child of the row is selected, and the row has at least two children" needs no language. That For You stays last is an observation, not a promise. Grade **Strong** for the structure.
- **Following**: position is not fixed, because Shop can sit between it and For You. It must be found by label. Labels seen: Following, Suivis; [Hushfeed's test script][hf-walk] adds Italian Seguiti. In every full dump the labelled child of Following was a `FrameLayout`, while For You, Explore and Community used `LinearLayout` and Shop used `ViewGroup`. That could serve as a language-free hint, but no source relies on it. **Weak**.
- **Selected state when Following is open**: no published dump shows it. tolerance reads the selected description `Following` in 47.5 to 47.6 ([code][tol-code]), which fits the same structure. **Weak**.
- **LIVE**: a separate clickable icon left of the row, with an obfuscated ID and no label in the dumps. **Weak**, inferred.
- **STEM**: only a name in tolerance's code. No dump. **None**.
- 48.2.4 also has a readable `title_bar_container` around the row and Search ([slowth][slowth]). One source.
- **The row is sometimes missing on For You**: in `tt4703_fr_draft_banner_for_you`, `tt4314_fr_feed_people_card` and whenever comments are open. A missing row means "unknown", not "Following".

**Click sequence to reach Following**

1. Require `TabHost`, and require the first bottom tab (Home) to be selected.
2. Find the `HorizontalScrollView` in the top third of the screen, then its `LinearLayout`.
3. Take the child whose subtree has content-desc or `text1` equal to the Following label. Match the whole string. Suivis and Following are also used on follow buttons, so never search the whole screen.
4. Click that child (the wrapper). The labelled node inside it is **not** clickable.
5. Read the tree again and check the wrapper is selected. If it is not, stop. Do not click repeatedly.

The structure is Strong. That the click works through an accessibility service is **untested in any source I could read**. Hushfeed's release script opens Following by tapping its label on a real phone, which shows the tab reacts to a tap, not to `ACTION_CLICK`.

## 2. LIVE viewer

- Window class `com.ss.android.ugc.aweme.live.LivePlayActivity`. Match the ending `.LivePlayActivity`; it needs no language. tolerance uses it on 47.5 to 47.6 ([service][tol-service], 2026-12-24). A Taku OS review reached it from search results in December 2026 ([review][taku]).
- False positives: none reported. False negatives: the same project also handles LIVE inside `com.ss.android.ugc.aweme.detail.ui.DetailActivity`, which also shows ordinary videos, so do not match that class ([notes][taku-readme]). The class arrives only in a window event, so a service that starts while a room is already open misses it.
- No dump of a room's node tree was found. Nothing to match in the tree.
- A LIVE **preview** inside For You is not the viewer: `long_press_layout` with description `LIVE`, plus `tv_live_tips` and `tv_live_nickname` (47.6, tolerance). The last two IDs need no language.

Grade: **Strong** for `LivePlayActivity`; **Strong** for the preview IDs.

## 3. Shop

- musically: top tab labelled Shop or Boutique, 43.1.4 to 47.0.3. Missing in 47.5, 47.6 and 48.2.4 captures, so it depends on account or region.
- trill, Oct 2026: second **bottom** tab labelled Shop.
- Shop **page**: no dump. That the tab reads as selected while the page shows is an assumption.

Grade: button **Weak** (label, language-dependent). Page **None**.

## 4. Friends, Explore, Stories, Inbox, Search

**Bottom bar.** A `LinearLayout` with five children (`FrameLayout`, the Create one a `Button`), each with a content-desc. `selected=true` on the active child. Seen in every build above. Works in any language by position, with one trap: the second tab is **Friends** in musically and **Shop** in trill.

| Section | Marker | Tells it apart from | Language-free | Version | Grade |
|---|---|---|---|---|---|
| Friends page | second bottom tab selected, plus a top `HorizontalScrollView` with exactly **one** child, selected | For You has two or more top tabs; Shop in trill has the same bottom position | Structure yes, Friends or Shop no | 46.6.3, 47.0.3 | Strong |
| Friends page | `vp_story_list`, `view_pager`, no `view_pager_layout_wrapper` | For You had none of the first two | Yes | 47.0.3 [Unscroll][unscroll]; the last two facts also 48.2.4 [slowth][slowth] | Weak: `vp_story_list` has one source |
| Explore | top tab label Explorer only (43.1.4). Newer captures show Community there | - | No | 43.1.4 | Button Weak, page None |
| Community page | Home stays selected on it ([Hushfeed changelog][hf-log], 0.86.0, 2026-11-29) | "Home selected" alone therefore does not prove For You | - | not stated | None for the page |
| Stories viewer | `vp_story_immersive_feed`, `vp_story_collection` | Not on For You or Friends. `viewpager_container` is shared, ignore it | Yes | 48.2.4 slowth; `vp_story_collection` also 48.3.3 Hushfeed | Strong |
| Inbox | `TabHost` plus fourth bottom tab selected; no `view_pager_layout_wrapper` | A message thread has no `TabHost` | Yes | 43.1.4, 46.9.3, 47.0.3, 47.6 | Strong |
| Message thread | no `TabHost`, an `EditText` hinting `Message...` | Comments also have an `EditText` | No | 47.6 and older | Weak |
| Search | no `TabHost`, an `EditText`, and a tab row Top, Users, Videos | - | No | 46.9.3 | Weak |
| Own profile | `TabHost` plus fifth bottom tab selected | Other people's profile has no `TabHost`. One 47.0.3 dump, `tt4703_fr_draft_banner_profile`, has neither `TabHost` nor bottom bar | Yes | 43.1.4, 47.0.3 | Strong |

## 5. Comments panel

- The box hint reads `Add comment...` or `Ajouter un commentaire…`. **This does not prove the panel is open.** A video opened from a profile or search shows the same box with the panel closed (`tt4703_fr_video_page_comment_bar`).
- Opened over For You: `TabHost` stays, but the top tab row and the bottom bar leave the tree (43.1.4 and trill Oct 2026). So a For You rule goes quiet by itself while comments are open.
- `tv_like_count` is readable (46.6.3 dump; 48.3.3 Hushfeed ties it to comment rows), but only appears where comments have likes. `translate_intro_anchor` is tied to the comment header in 48.3.3, with no dump showing it.
- Panel container IDs are obfuscated.

Grade: **Weak**.

## 6. For You, or a video opened from somewhere else?

This is the clearest result of this pass.

| | For You | Video from profile, likes or search | Video from a direct message |
|---|---|---|---|
| `android.widget.TabHost` | present | **absent** | **absent** |
| Top tab row | normally present | absent | absent |
| Bottom bar with Home selected | present | absent | absent |
| `view_pager_layout_wrapper`, `view_rootview`, `long_press_layout`, `video_seek_bar` | present | **present** | **present** |
| Versions | 43.1.4 to 47.7.3, trill | 43.1.4, 46.9.3, 47.0.3 | 47.7.3 only |

The direct-message dump is [tt_inbox_video.txt][singled-dm]. It is one capture. It was also in a separate window from the feed captured the same day.

**Marker for For You:** `TabHost`, first bottom tab selected, top row of two or more tabs with the **last** one selected, and a feed node (`view_pager_layout_wrapper` or `view_rootview`). In the 47.0.3 captures `player_view`, `view_rootview` and `long_press_layout` also appear on Friends.

- The current rule needs `TabHost` and a five-child bottom bar. That already excludes videos from messages, profiles and search. It does **not** separate For You from Following: slowth notes that `view_pager_layout_wrapper` is also on Following (48.2.4), and both sit under Home.
- Check on 48.x before relying on it: slowth's 48.2.4 file leaves out class names, so `TabHost` is unconfirmed there.
- tolerance and Unscroll class names differ by build for everything except the `android.widget.*` ones above.
- Neighbouring pages stay in the tree at zero height or off screen, and [Curbox][curbox-cfg] reports that TikTok marks the video node as hidden while it is visible. Check bounds, and do not rely on `isVisibleToUser` alone.

Grade: **Strong** for "not a video from profile, search or messages". **Strong** for For You selected when the row is present.

---

# Snapchat

Package `com.snapchat.android`. IDs take the prefix `com.snapchat.android:id/` unless marked "bare".

## Sources

| Short name | What it is | Version, date |
|---|---|---|
| [terminal-launcher][zou] | 18 accessibility-service captures: Chat, Camera, Stories, Spotlight, public story. Apache-2.0 | 14.31.0.56, published 2026-12-03 |
| [slowth][slowth] | Camera and Spotlight dumps | 14.37.0.56, 2026-12 |
| [dereel][dereel] | Device check, Pixel 9 | 14.32.0.54, 2026-11-20 |
| [distraction_blocker][distraction] | Three dumps, Xiaomi 12T Pro | 2026-09-29 |
| [TimeHUD][timehud] | Device check, Samsung S721W | 2026-11-18 |
| [Curbox][curbox-hide] | Rules for the full-screen viewer | 2026-12-26 |
| [autoSChat][autoschat] | Dumps of Map and Chat | 2024-07-31, old |

## 1. Map

- Button `ngs_map_icon_container`, description `Map`, 14.31 to 14.37. It is on every main tab, so it is **not** a page marker. Useful for blocking the click itself.
- Page: `map_screen_features`, `mapview`, `map_search_bar`, `map_layer_selector`, `map_footer`, `footer_friend_button`, and description `Snap Map`. All from 2024 only.
- dereel visited Map on 14.32 and reported that `spotlight_container` was absent and that one screen after it had no `ngs_*` IDs. It published no tree.

Grade: button **Strong**. Page **Weak** (one 2024 source). Needs a check on a phone.

## 2. Discover against friends' Stories

**On the Stories page** both sit in one scrolling list. Friends are `friend_card_frame` cards; Discover tiles are `df_large_story`, plus small tiles with obfuscated IDs. [Stillpoint][stillpoint] found by static inspection that 14.33.2.0 also has bare IDs `content_discover/large_story_card`, `content_discover/small_story_card`, `content_discover/promoted_story_card`; nobody has seen them on screen. Rules should accept either form only after a phone check.

**In the open viewer** `opera_viewer` is shared by friends' stories, Discover, Spotlight and other media. What marks public content:

| Marker (bare IDs, walk the tree) | Meaning | Source |
|---|---|---|
| `context_chrome_header/chrome_subscribe_button` | public or creator story you do not follow; description `Add` | 14.31 capture; TimeHUD; Curbox |
| `context_chrome_header/notification_opt_in_view` | seen in the same place on another public story, probably one already followed | 14.31 capture only |
| `context_vertical_actions/context_vertical_action_favorite` | shows and Discover videos | Curbox only |

False-positive risks:

- **Neighbouring stories stay in the tree.** In the 14.31 capture the same button appears at x = -1417, 743, 1823 and 2903 on a phone about 1080 wide. Require it on screen.
- A suggested person in the Friends row can look public; TimeHUD reports `from Quick Add` in `chrome_subtitle`.
- TimeHUD treats a reply box as proof of a friend's story and lets it win. LibreAscent notes that the box appears late, and waits 800 ms ([code][libre]).
- After the last friend's story Snapchat can run on into public ones ([Custos][custos]).
- Curbox and TimeHUD say friends' stories lack the button, and TimeHUD tested it. **No published tree of a friend's story exists** to confirm it.

Grade: Stories page **Strong**. Public story through `chrome_subscribe_button` on screen **Strong** that it exists, **Weak** as a separator. Language-free. A followed publisher may be missed.

## 3. Spotlight

- `spotlight_container`, full screen: 14.31.0.56, 14.32.0.54, 14.37.0.56 and 2026-09-29. dereel matched it on 5 of 5 openings and never on Stories, Map, Chat or Camera.
- During a tab change both it and the Stories list are in the tree (14.31, 05:13:02). Check bounds.
- Spotlight videos shown inside Discover lack it (Curbox). A Spotlight video opened from a chat: no evidence.

Grade: **Strong**, language-free.

## 4. Bottom bar

- Five clickable `ViewGroup`s: `ngs_map_icon_container`, `ngs_chat_icon_container`, `ngs_camera_icon_container`, `ngs_community_icon_container` (Stories), `ngs_spotlight_icon_container`. 14.31 to 14.37.
- **No selected state.** Every one of them reads `selected=false` in the 14.31 captures, including the open tab. distraction_blocker found the same on its phone. A rule must use page content.
- The buttons can stay in the tree under an open story (14.31), so their presence does not prove a main tab is showing.
- To leave a blocked page: click `ngs_chat_icon_container`. Custos uses that, and Back inside the full-screen viewer. dereel confirms Back leaves Spotlight and stays in Snapchat.
- **Simple or three-tab layout**: no dump. [Beebom][beebom] reports Snapchat returned to five tabs after its three-tab test. All late-2026 captures show five. `ngs_discover_icon_container` appears only in unproven rule lists; do not use it.

Grade: buttons **Strong**. Selected state **None**. Three-tab layout **None**.

## 5. Lenses and Games

- `lenses_camera_carousel_list_view` is on the normal camera (14.31). Blocking it would block the camera.
- Games: only a chat filter, `list-picker-pill-Games`, and a button description `Games` in chat. No page.

Grade: **None** for both.

---

# Pinterest

Package `com.pinterest`. IDs take the prefix `com.pinterest:id/`.

## Sources

- [Kobiton][kobiton]: 24 dumps, version not given, added 2026-10-05, Apache-2.0. File names below are the first eight characters.
- [HushPinterest audit][hushpin]: live check of 14.38.0, IDs confirmed present in 14.39.0, Oct 2026, GPL-3.0.
- [Scraping script][scrap]: 2026-12-11, uses the same IDs for search results and opened pins.

| Section | Marker | Tells it apart from | Grade |
|---|---|---|---|
| Bottom bar | `bottom_nav_bar` with `bottom_nav_home_icon`, `menu_search`, `profile_menu_view`; `selected=true` on the active one | - | Strong |
| Home feed | `bottom_nav_home_icon` selected **and** `home_feed_container` | Home stays selected on Inbox, updates and opened pages, so the tab alone is not enough (`0e29b40c`, `1d38afd0`) | Strong (two sources now) |
| Home, For you tab | `multi_tab_homefeed_tab_id` selected, inside `home_feed_view_pager_tab_layout` | Board tabs use `multi_tab_homefeed_first_more_ideas_tab` | Weak: tab row not on every Home screen |
| Search and explore page | `menu_search` selected **and** `static_search_bar` (or `search_landing_bundle`) (`3a2f5b27`, `6c3680e2`) | Typing and results use the IDs below | Strong |
| Typing a search | `fragment_search_typeahead`, `search_src_text`, no bottom bar (`def81c91`) | - | Strong |
| Search results | `fragment_search_content` | - | Strong (audit), no dump |
| Inbox | `unified_inbox_toolbar_container`, `inbox_title` (`f15d36bc`) | Messages and updates share this page | Strong |
| Updates list | `fragment_news_hub_detail`, `news_hub_recycler_view` (`48b59f70`) | No messages here | Strong |
| Saved, own profile | `profile_menu_view` selected, `user_profile` (`697d4cd4`) | - | Strong |
| Opened pin | `closeup_back_button`, `pin_closeup_avatar_with_right_text` | Same page for pins from Home, search and probably messages | Strong (audit), no dump |
| Video pin | none proven. `simple_exoplayer_view` appears once, on a visual-search sheet (`690ae09e`) | - | None |
| Watch tab | none | - | None |
| Shopping page | none. Shopping appears as modules inside search and pins | - | None |

To allow searching but block browsing, match the search page only when neither `fragment_search_typeahead` nor `fragment_search_content` is present. All IDs are language-free. The audit notes that the app's code defines five tab kinds, including Create and Notifications, so other accounts may see more than three buttons.

---

# Still to check on a phone

1. TikTok with Following open: is its wrapper selected, and does `ACTION_CLICK` on the wrapper switch to it?
2. TikTok 48.x: is `android.widget.TabHost` still there?
3. TikTok Shop page, Explore page, LIVE room.
4. Snapchat: a friend's story (no `chrome_subscribe_button`?), a followed publisher, the Map page.
5. Pinterest: a video pin, and a pin opened from a message.

---

# Table

| App | Item | Best marker | Any language | Version | Grade |
|---|---|---|---|---|---|
| TikTok | For You | `TabHost` + Home selected + last of two or more top tabs selected | Yes | 43.1.4-47.7.3 | Strong |
| TikTok | Following, click | tab wrapper found by label, click the wrapper | No | 43.1.4-48.2.4 | Weak |
| TikTok | Video from profile, search, message | no `TabHost` | Yes | 43.1.4-47.7.3 | Strong |
| TikTok | LIVE viewer | window class `.LivePlayActivity` | Yes | 47.6, Dec 2026 | Strong |
| TikTok | LIVE preview | `tv_live_tips`, `tv_live_nickname` | Yes | 47.6 | Strong |
| TikTok | Shop | tab label only | No | 47.0.3 | Weak; page None |
| TikTok | Friends | second bottom tab + single top tab | Partly | 46.6.3-47.0.3 | Strong |
| TikTok | Explore | tab label only | No | 43.1.4 | Weak; page None |
| TikTok | STEM | - | - | - | None |
| TikTok | Stories | `vp_story_immersive_feed`, `vp_story_collection` | Yes | 48.2.4 | Strong |
| TikTok | Inbox | `TabHost` + fourth bottom tab selected | Yes | 43.1.4-47.6 | Strong |
| TikTok | Search | no `TabHost`, text box, result tabs | No | 46.9.3 | Weak |
| TikTok | Comments | text box hint | No | 43.1.4-47.0.3 | Weak |
| Snapchat | Spotlight | `spotlight_container` | Yes | 14.31-14.37 | Strong |
| Snapchat | Stories page | `df_large_story` | Yes | 14.31-14.32 | Strong |
| Snapchat | Open public story | `chrome_subscribe_button`, on screen | Yes | 14.31 | Weak |
| Snapchat | Map | button `ngs_map_icon_container`; page `map_screen_features` | Yes | 14.37; 2024 | Button Strong; page Weak |
| Snapchat | Bottom bar | five `ngs_*_icon_container` | Yes | 14.31-14.37 | Strong; selected None |
| Snapchat | Three-tab layout, Lenses, Games | - | - | - | None |
| Pinterest | Home | `bottom_nav_home_icon` selected + `home_feed_container` | Yes | Oct 2026 | Strong |
| Pinterest | Search page | `menu_search` selected + `static_search_bar` | Yes | Oct 2026 | Strong |
| Pinterest | Inbox; updates | `unified_inbox_toolbar_container`; `fragment_news_hub_detail` | Yes | Oct 2026 | Strong |
| Pinterest | Shopping page, video pins, Watch | - | - | - | None |

[taktik]: https://github.com/masterFuf/taktik-bot/tree/2d140d102c/tests/unit/social_media/tiktok/fixtures
[unscroll]: https://github.com/SharanSapkota/Unscroll/tree/23a3e63046/app/captures
[tolerance]: https://github.com/gtech/tolerance/tree/960764fbcd/android/app/src/test/resources/fixtures/tiktok
[tol-code]: https://github.com/gtech/tolerance/blob/960764fbcd/android/app/src/main/java/lol/tolerance/android/extraction/TikTokExtractor.kt
[tol-service]: https://github.com/gtech/tolerance/blob/960764fbcd/android/app/src/main/java/lol/tolerance/android/service/ToleranceAccessibilityService.kt
[singled]: https://github.com/Ayouubyy/SingleD/blob/02a13d9b4d/docs/SIGNALS.md
[singled-dm]: https://github.com/Ayouubyy/SingleD/blob/02a13d9b4d/app/src/test/resources/dumps/tt_inbox_video.txt
[slowth]: https://github.com/skar404/slowth/blob/8b8b05ee60/android/docs/view-ids.md
[hushfeed]: https://github.com/SysAdminDoc/HushFeed/blob/49eaa978bb/patches/src/test/resources/view-id-anchors.txt
[hf-walk]: https://github.com/SysAdminDoc/HushFeed/blob/49eaa978bb/scripts/walk-app-core.ps1
[hf-log]: https://github.com/SysAdminDoc/HushFeed/blob/49eaa978bb/CHANGELOG.md
[kobiton]: https://github.com/kobiton/ai-mobile-testing-benchmark/tree/9ea899be84/data/xml
[taku]: https://github.com/Taku-OS/taku-os/blob/d44ad8c640/docs/reviews/live-tryon-2026-12-18/README.md
[taku-readme]: https://github.com/Taku-OS/taku-os/blob/d44ad8c640/system/shopping-observer/README.md
[curbox-cfg]: https://github.com/curbox-app/curbox-android/blob/aadf3ee09e/app/src/main/java/neth/iecal/curbox/hardcoded/ReelAppConfig.kt
[curbox-hide]: https://github.com/curbox-app/curbox-android/blob/aadf3ee09e/app/src/main/java/neth/iecal/curbox/hardcoded/UiHiderSamples.kt
[zou]: https://github.com/Zouriel/terminal-launcher/blob/9bac451f85/android/app/src/test/resources/snapchat-14.31-screens.txt
[dereel]: https://github.com/abdoulaahmad/dereel/blob/cc0d0407b7/docs/COMPATIBILITY.md
[distraction]: https://github.com/Theo-Artigala/distraction_blocker/blob/89f79b33e3/app/src/main/assets/detection_config.json
[timehud]: https://github.com/athersaeed/TimeHUD_new/blob/561747c601/PROJECT_CONTEXT.md
[autoschat]: https://github.com/physical168/autoSChat/tree/9d7bcd4bbe
[stillpoint]: https://github.com/PrinceG16/android-feed-blocker/blob/cd612c8da5/VERIFICATION.md
[libre]: https://github.com/M-Umar-Hameed/LibreAscent/blob/0b14b9e713/mobile/modules/freedom-accessibility-service/android/src/main/java/expo/modules/freedomaccessibility/ReelsDetector.kt
[custos]: https://github.com/joshdeutc/custos-ultimus/tree/e438ebc72e
[beebom]: https://beebom.com/snapchat-brings-back-five-tab-layout
[hushpin]: https://github.com/SysAdminDoc/HushPinterest/blob/049911c0e6/docs/pinterest-14.39.0-audit.md
[scrap]: https://github.com/deswaazhar147-pixel/Scrappingtools_Pinterest_Mobile_kelompok3/tree/3d21c330ae/src/scraper
