package app.dimmer.core.rules.otherapps

import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.SocialApp.*
import app.dimmer.core.rules.otherapps.Page.*
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot

internal enum class Variant { PHONE, SPLIT, CUT_OFF, GERMAN }

internal enum class Page {
    MESSAGES, SEARCH, PROFILE, POSTING, COMMENTS, MESSAGE_VIDEO, TAPPED_VIDEO,
    HOME, VIDEO_FEED, CHAT_OVER_FEED,
    SPOTLIGHT, STORIES, PUBLIC_STORY, PRIVATE_SNAP, FRIEND_STORY, CAMERA,
    FOLLOWING, SCROLLED, FOR_YOU, EXPLORE, PHOTO, POST_OVER_FEED, LABEL_IN_CONTENT,
    POPULAR, SUBREDDIT, COMMENTS_OVER_FEED, IMAGE_PAGER,
    LINKED_POST, UPDATES, OPEN_PIN, PIN_OVER_FEED, UNSELECTED_HOME,
}

/**
 * Line references are to docs/section-evidence.md. Geometry, anonymous controls and
 * overlays are synthetic. Unknown screens have no invented IDs or user content.
 */
internal object OtherAppScreens {
    fun build(app: SocialApp, page: Page, variant: Variant = Variant.PHONE): ScreenSnapshot =
        Layout(page, variant).snapshot(app)

    private class Layout(val page: Page, val variant: Variant) {
        private val top = if (variant == Variant.SPLIT) 1220 else 0
        private val window = Bounds(0, top, 1080, 2400)
        private val bar = Bounds(0, top + 60, 1080, top + 200)
        private val nav = Bounds(0, 2180, 1080, 2330)
        private val body = Bounds(0, bar.bottom, 1080, nav.top)
        private val input = Bounds(24, body.bottom - 140, 880, body.bottom)
        private val send = Bounds(890, input.top, 1060, input.bottom)
        private val rows = List(3) { i ->
            Bounds(20, body.top + body.height * i / 3, 1060, body.top + body.height * (i + 1) / 3)
        }

        // L259-266: no German strings supplied. Redact translated accessibility
        // labels while retaining the controls and their selected state.
        private fun node(
            box: Bounds,
            id: String? = null,
            label: String? = null,
            selected: Boolean = false,
            click: Boolean = false,
            scroll: Boolean = false,
            children: List<ScreenNode> = emptyList(),
        ) = ScreenNode(
            viewId = id, bounds = box, selected = selected, clickable = click,
            label = label.takeUnless { variant == Variant.GERMAN },
            scrollable = scroll, children = children,
        )

        private fun tab(index: Int, id: String? = null, label: String? = null, active: Boolean = false): ScreenNode {
            val box = nav.copy(left = index * 216, right = (index + 1) * 216)
            return node(box, id, selected = active, click = true,
                children = if (label == null) emptyList() else listOf(node(box, label = label)))
        }

        private fun listBody(id: String? = null) =
            node(body, id, scroll = true, children = rows.map { node(it, click = true) })

        private fun chat(list: String? = null, field: String? = null, button: String? = null) =
            node(body, children = listOf(
                node(body.copy(bottom = input.top), list, scroll = true,
                    children = rows.take(2).map { node(it) }),
                node(input, field, click = true), node(send, button, click = true),
            ))

        private fun video(id: String? = null, player: String? = null) =
            node(window, id, children = listOf(node(window, player, click = true), node(send, click = true)))

        private fun shell(
            content: ScreenNode,
            tabs: List<ScreenNode>,
            toolbar: ScreenNode = node(bar, children = listOf(node(bar.copy(right = 140), click = true))),
            navId: String? = null,
        ) = node(window, children = listOf(toolbar, content, node(nav, navId, children = tabs)))

        fun snapshot(app: SocialApp): ScreenSnapshot {
            val full = when (app) {
                SNAPCHAT -> snapchat()
                X -> twitter()
                REDDIT -> reddit()
                THREADS -> threads()
                PINTEREST -> pinterest()
                else -> error("Unsupported app $app")
            }
            val complete = variant != Variant.CUT_OFF
            // Stop before Pinterest navigation, or just inside the first child.
            // For a public story stop before the first distinguishing label.
            val root = when {
                complete -> full
                app == PINTEREST -> full.copy(children = full.children.take(2))
                page == PUBLIC_STORY -> full.copy(children = emptyList())
                else -> full.copy(children = full.children.take(1).map { it.copy(children = emptyList()) })
            }
            return ScreenSnapshot(app.packages.single(), window = window, complete = complete, root = root)
        }

        private fun snapchat(): ScreenNode {
            // L60,63,69: persistent buttons with no known selected flag.
            val tabs = listOf(tab(0), tab(1), tab(2),
                tab(3, "ngs_community_icon_container", "Stories"),
                tab(4, "ngs_spotlight_icon_container", "Spotlight"))
            val spotlight = video("spotlight_container", "opera_viewer") // L58-59,67
            val messages = chat("chat_message_list", "chat_input_text_field") // L73
            return when (page) {
                SPOTLIGHT -> shell(spotlight, tabs)
                STORIES -> shell(node(body, scroll = true, children =
                    rows.map { node(it, "df_large_story", click = true) }), tabs) // L61-62
                PUBLIC_STORY -> node(window, "opera_viewer", children = listOf(
                    node(bar, label = "Sponsored"), node(input, label = "Subscribe", click = true))) // L64
                PRIVATE_SNAP, FRIEND_STORY, MESSAGE_VIDEO, TAPPED_VIDEO -> video("opera_viewer") // L67,77-78
                MESSAGES -> shell(messages, tabs)
                CHAT_OVER_FEED -> shell(node(window, children = listOf(spotlight, messages)), tabs)
                SEARCH -> shell(listBody(), tabs, node(bar, "search-textfield", click = true)) // L74
                CAMERA -> shell(video("camera_page"), tabs) // L75
                POSTING -> node(window, "preview_frame", children =
                    listOf(node(send, "send_to_send_button", click = true))) // L76
                PROFILE -> shell(listBody(), tabs) // L79
                COMMENTS -> node(window, children = listOf(video("opera_viewer"), chat())) // L67
                else -> error("Unknown Snapchat page $page")
            }
        }

        private fun twitter(): ScreenNode {
            // TimeHUD's three captures of the timeline mark the first tab as selected.
            val home = page in listOf(FOR_YOU, FOLLOWING, SCROLLED, LABEL_IN_CONTENT, POST_OVER_FEED)
            val tabs = listOf(tab(0, active = home), tab(1, label = "Explore", active = page in listOf(EXPLORE, SEARCH)),
                tab(2), tab(3), tab(4, label = "Messages", active = page == MESSAGES)) // L93,108
            val timeline = node(window, "scaffold_home_tabbed", children = buildList { // L89-92,98-99
                if (page != SCROLLED) {
                    val left = bar.copy(right = 540)
                    add(node(bar, scroll = true, children = listOf(
                        node(left, selected = page == FOR_YOU, click = true,
                            children = listOf(node(left, label = "For you"))),
                        node(bar.copy(left = 540), selected = page != FOR_YOU, click = true),
                    )))
                }
                add(listBody())
                add(node(send, label = "Post", click = true)) // L109
                if (page == LABEL_IN_CONTENT) add(node(rows.first(), label = "For you")) // L92,266
            })
            val content = when (page) {
                VIDEO_FEED, TAPPED_VIDEO, MESSAGE_VIDEO -> return video("VideoTab", "ImmersiveVideo") // L94-100,110
                PHOTO -> return video("MediaGallery") // L101
                FOR_YOU, FOLLOWING, SCROLLED, LABEL_IN_CONTENT -> timeline
                EXPLORE -> listBody()
                SEARCH -> listBody("Search") // L105
                PROFILE -> listBody("UserProfileScreen") // L107
                COMMENTS -> listBody("PostDetail") // L106
                POST_OVER_FEED -> node(window, children = listOf(timeline, listBody("PostDetail"))) // L106
                MESSAGES -> chat()
                POSTING -> node(body, children = listOf(node(rows.first(), click = true), node(send, click = true)))
                else -> error("Unknown X page $page")
            }
            return node(window, "MainLanding", children = listOf( // L89
                if (content.bounds == window) node(window, children = listOf(content, node(nav, children = tabs)))
                else shell(content, tabs)
            ))
        }

        private fun reddit(): ScreenNode {
            val tabs = listOf(tab(0), tab(1), tab(2, label = "Create", active = page == POSTING),
                tab(3, label = "Inbox", active = page == MESSAGES),
                tab(4, label = "You", active = page == PROFILE)) // L137-139
            val home = node(body, "home_screen_surface", children = listOf(listBody("feed_lazy_column"))) // L120-122
            val header = node(bar, "home_revamp_m1_app_bar", children = listOf( // L123,142
                node(bar.copy(right = 420), "home_tab_home", "For You", click = true),
                node(bar.copy(left = 420, right = 840), "home_tab_following", click = true),
                node(bar.copy(left = 840), "main_top_app_bar_search", click = true),
            ))
            return when (page) {
                HOME -> shell(home, tabs, header) // L131: no bottom_nav required.
                POPULAR -> shell(listBody(), tabs) // L124,128: no current marker.
                SUBREDDIT -> shell(node(body, "subreddit_screen_surface",
                    children = listOf(listBody("feed_lazy_column"))), tabs) // L129
                VIDEO_FEED, IMAGE_PAGER, TAPPED_VIDEO, MESSAGE_VIDEO -> {
                    val vertical = page == VIDEO_FEED || page == IMAGE_PAGER
                    val pager = if (vertical) "fbp_vertical_pager" else "fbp_horizontal_pager"
                    val media = if (page == IMAGE_PAGER) node(window, "fbp_image_screen")
                        else video("fbp_video", "content_video_view")
                    node(window, "fbp_screen", children =
                        listOf(node(window, pager, scroll = true, children = listOf(media)))) // L125-130,140
                }
                COMMENTS -> shell(listBody("comment_lazy_column"), tabs) // L135
                COMMENTS_OVER_FEED -> shell(node(body, children =
                    listOf(home, listBody("comment_lazy_column"))), tabs, header) // L135
                SEARCH -> shell(listBody(), tabs, node(bar, "search", click = true)) // L136
                MESSAGES -> shell(chat(), tabs, navId = "bottom_nav") // L131
                PROFILE -> shell(listBody(), tabs)
                POSTING -> shell(node(body, children = listOf(node(rows.first(), click = true))), tabs)
                else -> error("Unknown Reddit page $page")
            }
        }

        private fun threads(): ScreenNode {
            val tabs = listOf(tab(0, "barcelona_tab_main_feed"), tab(1), tab(2), tab(3), tab(4)) // L155
            val feed = listBody("MainFeedScreen") // L152-154,158
            val messages = chat("messaging_thread_row", "messaging_message_box", "messaging_send_button") // L163
            val screen = when (page) {
                HOME, LINKED_POST -> shell(feed, tabs)
                MESSAGES -> shell(messages, tabs)
                CHAT_OVER_FEED -> shell(node(body, children = listOf(feed, messages)), tabs)
                SEARCH -> shell(listBody(), tabs, node(bar, "BdsSearchBarInput", click = true)) // L164
                PROFILE -> shell(listBody("ProfileScreen"), tabs) // L165
                POSTING -> shell(node(body, "new_thread_screen_composer", click = true), tabs) // L166
                COMMENTS -> shell(chat(), tabs)
                MESSAGE_VIDEO, TAPPED_VIDEO -> video() // L167
                else -> error("Unknown Threads page $page")
            }
            return node(window, "compose_view", children = listOf(screen)) // L148
        }

        private fun pinterest(): ScreenNode {
            val selected = page in listOf(HOME, UPDATES, OPEN_PIN, PIN_OVER_FEED, COMMENTS, TAPPED_VIDEO)
            val tabs = listOf(tab(0, "bottom_nav_home_icon", active = selected), tab(1), tab(2), tab(3),
                tab(4, "profile_menu_view", active = page == PROFILE)) // L177-178,182,190
            val feed = listBody("home_feed_container") // L179
            val back = node(bar.copy(right = 144), "closeup_back_button", click = true) // L186
            return when (page) {
                HOME, UNSELECTED_HOME -> shell(feed, tabs, node(bar, children = listOf(
                    node(bar.copy(left = 920), "home_feed_greeting_header_create_icon", click = true)))) // L180
                UPDATES -> shell(listBody("fragment_news_hub_detail"), tabs) // L182,188
                OPEN_PIN -> shell(listBody(), tabs, back)
                PIN_OVER_FEED -> shell(node(body, children = listOf(feed, listBody())), tabs, back)
                SEARCH -> shell(node(body, "search_landing_bundle", children =
                    listOf(listBody("fragment_search_content"))), tabs,
                    node(bar, "view_typeahead_search_bar_container", click = true)) // L187
                MESSAGES -> shell(chat(field = "message_edit_text"), tabs) // L189: stripped conversation prefix
                PROFILE -> shell(listBody(), tabs)
                POSTING -> shell(node(body, children = listOf(node(send, click = true))), tabs) // L191: in-app
                COMMENTS -> shell(chat(), tabs, back)
                MESSAGE_VIDEO, TAPPED_VIDEO -> shell(node(body, click = true), tabs, back) // L186,192
                else -> error("Unknown Pinterest page $page")
            }
        }
    }
}
