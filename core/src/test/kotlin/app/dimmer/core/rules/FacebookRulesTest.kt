package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

class FacebookRulesTest {
    private val hidden = "(name removed)"
    private val header = node(null, row(80, 201), node(hidden, Bounds(827, 80, 948, 201), type = BUTTON, label = "Search"), label = "header")

    /** Facebook 583 was seen with its tabs at the top and at the bottom. */
    private fun tabs(selected: Int, top: Int) = Array(6) {
        node(hidden, Bounds(it * 180, top, it * 180 + 180, top + 121), type = VIEW, selected = it == selected, label = "tab")
    }

    private val storiesRow = node(null, row(500, 1140), type = GROUP, label = "Stories")
    private fun list(vararg children: ScreenNode) = node("list", row(80, 2276), *children, type = RECYCLER, scrollable = true)
    private fun home(selected: Int = 0, top: Int = 201, vararg extra: ScreenNode) =
        screen(FACEBOOK, list(storiesRow), header, *tabs(selected, top), *extra)

    private val page = node(null, row(81, 2150), type = BUTTON)
    private val reels = node(hidden, row(80, 2150), page, type = RECYCLER, scrollable = true)
    private val seekBar = node(hidden, row(2090, 2150), type = "android.widget.SeekBar")

    private val storyViewer = "com.facebook.stories.viewer.activity.StoryViewerActivity"
    private val story = arrayOf(
        node(null, row(80, 100), type = "android.widget.ProgressBar"),
        node(null, row(100, 2200), type = "android.view.TextureView"),
        node(null, row(2200, 2337), type = EDIT_TEXT),
    )

    @Test fun `home feed with tabs at the top or bottom`() {
        for (top in listOf(201, 2216)) {
            val found = assertFinds(Section.FACEBOOK_FEED, home(top = top), "header", "tab")
            assertEquals(Escape.COVER, found.escape)
            assertEquals("the stories row is part of the feed", if (top == 201) row(322, 2276) else row(201, 2216), found.region)
        }
    }

    @Test fun `what is at the top of the list is covered with it`() {
        val box = node(null, row(210, 330), node(null, Bounds(0, 210, 120, 330), type = VIEW))
        val page = screen(FACEBOOK, list(box, storiesRow), header, *tabs(0, 2216))
        assertEquals(row(201, 2216), assertFinds(Section.FACEBOOK_FEED, page, "header", "tab").region)
        val collapsed = screen(FACEBOOK, list(storiesRow), *tabs(0, 80))
        assertEquals("the header has scrolled away", row(201, 2276), assertFinds(Section.FACEBOOK_FEED, collapsed, "tab").region)
    }

    @Test fun `other tabs are left alone`() {
        for (tab in 1..5) assertNothing("tab $tab, such as notifications, has the same list", home(selected = tab))
    }

    @Test fun `reels`() {
        for (top in listOf(201, 2150)) {
            val found = assertFinds(Section.FACEBOOK_REELS, screen(FACEBOOK, reels, seekBar, header, *tabs(1, top)), "header", "tab")
            assertEquals(Escape.GO_BACK, found.escape)
        }
    }

    @Test fun `lists, profiles and single videos are not reels`() {
        val posts = node(hidden, row(80, 2150), node(null, row(300, 900), type = BUTTON), type = RECYCLER, scrollable = true)
        assertNothing("profile", screen(FACEBOOK, posts, header, *tabs(5, 201)))
        assertNothing("profile with a playing video", screen(FACEBOOK, posts, seekBar, header, *tabs(5, 201)))
        assertNothing("single video", screen(FACEBOOK, node(null, PHONE, type = BUTTON), seekBar))
        assertNothing("full-page photo", screen(FACEBOOK, reels))
    }

    @Test fun `a reels player kept off screen doesn't count`() {
        val aside = reels.edit { it.copy(bounds = Bounds(1080, it.bounds.top, 2160, it.bounds.bottom)) }
        assertEquals(listOf(Section.FACEBOOK_FEED), home(0, 201, aside).sections())
    }

    @Test fun `typing a comment, search or post is left alone`() {
        val typing = node(null, row(2100, 2250), type = EDIT_TEXT)
        assertNothing("home", home(0, 201, typing))
        assertNothing("reels", screen(FACEBOOK, reels, seekBar, typing))
    }

    @Test fun `stories need the window class and a viewer on screen`() {
        val found = screen(FACEBOOK, *story, windowClass = storyViewer).detect().single()
        assertEquals(Section.FACEBOOK_STORIES, found.section)
        assertEquals(Escape.GO_BACK, found.escape)
        assertNothing("class unknown", screen(FACEBOOK, *story))
        assertNothing("another class", screen(FACEBOOK, *story, windowClass = "com.facebook.katana.activity.FbMainTabActivity"))
        assertNothing("nothing of the viewer shown", screen(FACEBOOK, windowClass = storyViewer))
    }

    @Test fun `an out-of-date stories class doesn't turn the feed into stories`() {
        val loading = node(null, row(1200, 1300), type = "android.widget.ProgressBar")
        assertEquals(listOf(Section.FACEBOOK_FEED), home(0, 201, loading).copy(windowClass = storyViewer).sections())
        val comment = node(null, row(2200, 2337), type = EDIT_TEXT)
        assertNothing("comments still loading", screen(FACEBOOK, loading, comment, windowClass = storyViewer))
        assertNothing("another tab", screen(FACEBOOK, loading, header, *tabs(2, 201), windowClass = storyViewer))
        assertNothing("feed scrolled past its tabs", screen(FACEBOOK, list(), loading, windowClass = storyViewer))
    }
}
