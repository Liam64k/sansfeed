package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.*
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SectionMode.ALLOW
import app.dimmer.core.model.SectionMode.BLOCK
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.BehindBar
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultDecisionEngineTest {
    private val engine = DefaultDecisionEngine()
    private val page = Bounds(0, 100, 1080, 2000)
    private val other = Bounds(0, 0, 1080, 90)
    private val empty = Bounds(0, 500, 1080, 500)
    private val tab = Bounds(216, 2200, 432, 2400)
    private val following = TapTarget("following", "android.widget.Button", Bounds(540, 100, 800, 200))

    private fun modes(vararg modes: Pair<Section, SectionMode>) = AppSettings(sections = mapOf(*modes))
    private fun blocking(vararg sections: Section) = AppSettings(sections.associateWith { BLOCK })
    private fun back(section: Section, region: Bounds? = null) = Detection(section, Escape.GO_BACK, region)
    private fun cover(section: Section, region: Bounds? = page) = Detection(section, Escape.COVER, region)
    private fun tap(section: Section, target: TapTarget? = following, region: Bounds? = page) =
        Detection(section, Escape.TAP, region, target)

    private fun covered(vararg areas: Pair<Section, Bounds>) = Action.Cover(areas.map { CoverArea(it.first, it.second) })

    private fun decide(settings: AppSettings?, vararg detections: Detection) =
        engine.decide(EngineInput(detections.firstOrNull()?.section?.app ?: SocialApp.INSTAGRAM, settings, detections.toList()))

    /** What appears first on screen must not matter. */
    private fun assertAction(expected: Action, settings: AppSettings, vararg detections: Detection) {
        assertEquals(expected, decide(settings, *detections).action)
        assertEquals("reversed", expected, decide(settings, *detections.reversedArray()).action)
    }

    // Nothing to do

    @Test fun `an app without settings is left alone`() = assertEquals(
        Decision.NOTHING,
        decide(null, back(INSTAGRAM_REELS), tap(INSTAGRAM_SUGGESTED), cover(INSTAGRAM_REELS_BUTTON, tab)),
    )

    @Test fun `allowed and unset sections are left alone`() = assertEquals(
        Decision(Action.None),
        decide(
            modes(INSTAGRAM_REELS to ALLOW, INSTAGRAM_REELS_BUTTON to ALLOW),
            back(INSTAGRAM_REELS), cover(INSTAGRAM_FEED), tap(INSTAGRAM_SUGGESTED), cover(INSTAGRAM_REELS_BUTTON, tab),
        ),
    )

    @Test fun `a blocked section that is not on screen does nothing`() =
        assertEquals(Decision(Action.None), decide(blocking(INSTAGRAM_REELS, INSTAGRAM_REELS_BUTTON), cover(INSTAGRAM_FEED)))

    // Pages

    @Test fun `a blocked page is left with Back, and carries what to cover if that fails`() {
        assertAction(Action.Leave(INSTAGRAM_REELS), blocking(INSTAGRAM_REELS), back(INSTAGRAM_REELS))
        assertAction(Action.Leave(INSTAGRAM_REELS, region = page), blocking(INSTAGRAM_REELS), back(INSTAGRAM_REELS, page))
    }

    @Test fun `every blocked page with an area is covered at once`() = assertEquals(
        covered(INSTAGRAM_STORIES to page, INSTAGRAM_FEED to other),
        decide(
            blocking(INSTAGRAM_STORIES, INSTAGRAM_EXPLORE, INSTAGRAM_SHOP, INSTAGRAM_FEED),
            cover(INSTAGRAM_STORIES), cover(INSTAGRAM_EXPLORE, null), cover(INSTAGRAM_SHOP, empty), cover(INSTAGRAM_LIVE),
            cover(INSTAGRAM_FEED, other),
        ).action,
    )

    @Test fun `the row that a feed spares goes when its own section is blocked`() {
        val under = page.copy(top = 400)
        for (found in listOf(cover(INSTAGRAM_FEED, under), cover(INSTAGRAM_FEED, null)).map { it.copy(whole = page, spares = INSTAGRAM_STORIES) }) {
            assertAction(found.region?.let { Action.Cover(listOf(CoverArea(INSTAGRAM_FEED, it, whole = page))) } ?: Action.None, blocking(INSTAGRAM_FEED), found)
            assertAction(covered(INSTAGRAM_FEED to page), blocking(INSTAGRAM_FEED, INSTAGRAM_STORIES), found)
            assertAction(Action.None, blocking(INSTAGRAM_STORIES), found)
        }
        val suggested = tap(INSTAGRAM_SUGGESTED, region = under).copy(whole = page, spares = INSTAGRAM_STORIES)
        assertAction(Action.Tap(INSTAGRAM_SUGGESTED, following, under), blocking(INSTAGRAM_SUGGESTED), suggested)
        assertAction(Action.Tap(INSTAGRAM_SUGGESTED, following, page), blocking(INSTAGRAM_SUGGESTED, INSTAGRAM_STORIES), suggested)
    }

    @Test fun `the tiles of a grid come along with its cover`() {
        val tiles = listOf(Bounds(0, 100, 358, 458), Bounds(361, 100, 719, 458))
        assertAction(Action.Cover(listOf(CoverArea(INSTAGRAM_EXPLORE, page, tiles = tiles))),
            blocking(INSTAGRAM_EXPLORE), cover(INSTAGRAM_EXPLORE).copy(tiles = tiles))
    }

    @Test fun `what shows behind a floating bar goes along with the cover`() {
        val behind = BehindBar(Bounds(0, 2100, 1080, 2400), Bounds(60, 2140, 1020, 2270))
        assertAction(Action.Cover(listOf(CoverArea(INSTAGRAM_FEED, page, behindBar = behind))),
            blocking(INSTAGRAM_FEED), cover(INSTAGRAM_FEED).copy(behindBar = behind))
        assertAction(Action.Tap(INSTAGRAM_SUGGESTED, following, page, behind),
            blocking(INSTAGRAM_SUGGESTED), tap(INSTAGRAM_SUGGESTED).copy(behindBar = behind))
    }

    @Test fun `nothing happens when there is no area to cover`() {
        assertAction(Action.None, blocking(INSTAGRAM_FEED), cover(INSTAGRAM_FEED, null))
        assertAction(Action.None, blocking(INSTAGRAM_FEED), cover(INSTAGRAM_FEED, empty))
    }

    // Which one wins

    @Test fun `going back wins over a cover and a tap`() {
        val all = blocking(INSTAGRAM_REELS, INSTAGRAM_FEED, INSTAGRAM_SUGGESTED)
        assertAction(Action.Leave(INSTAGRAM_REELS), all, back(INSTAGRAM_REELS), cover(INSTAGRAM_FEED))
        assertAction(Action.Leave(INSTAGRAM_REELS), all, back(INSTAGRAM_REELS), tap(INSTAGRAM_SUGGESTED))
        assertAction(Action.Leave(INSTAGRAM_REELS), all, back(INSTAGRAM_REELS), cover(INSTAGRAM_FEED), tap(INSTAGRAM_SUGGESTED))
    }

    @Test fun `a suggested feed on a covered page is ignored`() {
        val both = blocking(X_HOME, X_FOR_YOU)
        for (suggested in listOf(tap(X_FOR_YOU), tap(X_FOR_YOU, target = null), cover(X_FOR_YOU), back(X_FOR_YOU)))
            assertAction(covered(X_HOME to page), both, cover(X_HOME), suggested)
    }

    @Test fun `only a blocked page that can be covered hides the suggested feed`() {
        val press = Action.Tap(X_FOR_YOU, following, page)
        assertAction(press, blocking(X_FOR_YOU), cover(X_HOME), tap(X_FOR_YOU))
        assertAction(press, blocking(X_HOME, X_FOR_YOU), cover(X_HOME, null), tap(X_FOR_YOU))
    }

    // Following only

    @Test fun `a blocked suggested feed is left by tapping, and carries what to cover if that fails`() {
        assertAction(Action.Tap(TIKTOK_SUGGESTED, following, page), blocking(TIKTOK_SUGGESTED), tap(TIKTOK_SUGGESTED))
        assertAction(Action.Tap(TIKTOK_SUGGESTED, following), blocking(TIKTOK_SUGGESTED), tap(TIKTOK_SUGGESTED, region = null))
    }

    @Test fun `with nothing to tap the suggested feed is covered`() {
        val settings = blocking(TIKTOK_SUGGESTED)
        assertAction(covered(TIKTOK_SUGGESTED to page), settings, tap(TIKTOK_SUGGESTED, target = null))
        assertAction(Action.None, settings, tap(TIKTOK_SUGGESTED, target = null, region = null))
        assertAction(Action.None, settings, tap(TIKTOK_SUGGESTED, target = null, region = empty))
    }

    @Test fun `a suggested feed can also be covered or left with Back`() {
        assertAction(covered(X_FOR_YOU to page), blocking(X_FOR_YOU), cover(X_FOR_YOU))
        assertAction(Action.Leave(X_FOR_YOU, region = page), blocking(X_FOR_YOU), back(X_FOR_YOU, page))
    }

    // Buttons

    @Test fun `a hidden button stays hidden whatever the action is`() {
        val settings = blocking(INSTAGRAM_REELS, INSTAGRAM_FEED, INSTAGRAM_SUGGESTED, INSTAGRAM_REELS_BUTTON)
        val button = cover(INSTAGRAM_REELS_BUTTON, tab)
        val hidden = listOf(CoverArea(INSTAGRAM_REELS_BUTTON, tab))
        val actions = listOf(
            arrayOf<Detection>() to Action.None,
            arrayOf(back(INSTAGRAM_REELS)) to Action.Leave(INSTAGRAM_REELS),
            arrayOf(cover(INSTAGRAM_FEED)) to covered(INSTAGRAM_FEED to page),
            arrayOf(tap(INSTAGRAM_SUGGESTED)) to Action.Tap(INSTAGRAM_SUGGESTED, following, page),
        )
        for ((found, action) in actions) {
            assertEquals(Decision(action, hidden), decide(settings, *found, button))
            assertEquals(Decision(action, hidden), decide(settings, button, *found))
        }
    }

    @Test fun `a button without an area is not hidden`() {
        assertEquals(Decision(Action.None), decide(blocking(YOUTUBE_SHORTS_BUTTON), cover(YOUTUBE_SHORTS_BUTTON, null)))
        assertEquals(Decision(Action.None), decide(blocking(YOUTUBE_SHORTS_BUTTON), cover(YOUTUBE_SHORTS_BUTTON, empty)))
    }

    @Test fun `hiding the button doesn't block the page, and blocking the page guards the button`() {
        val found = arrayOf(back(YOUTUBE_SHORTS), cover(YOUTUBE_SHORTS_BUTTON, tab))
        assertEquals(
            Decision(Action.None, listOf(CoverArea(YOUTUBE_SHORTS_BUTTON, tab))),
            decide(blocking(YOUTUBE_SHORTS_BUTTON), *found),
        )
        assertEquals(
            Decision(Action.Leave(YOUTUBE_SHORTS), listOf(CoverArea(YOUTUBE_SHORTS_BUTTON, tab, CoverStyle.GUARD))),
            decide(blocking(YOUTUBE_SHORTS), *found),
        )
    }

    @Test fun `the button of a blocked page is guarded on every page of the app`() {
        for (button in Section.entries.filter { it.opens != null }) {
            val guard = listOf(CoverArea(button, tab, CoverStyle.GUARD))
            assertEquals(button.name, Decision(Action.None, guard), decide(blocking(button.opens!!), cover(button, tab)))
            assertEquals("the page is allowed", Decision(Action.None), decide(AppSettings(), cover(button, tab)))
            assertEquals("no area", Decision(Action.None), decide(blocking(button.opens), cover(button, empty)))
        }
    }

    @Test fun `a hidden button is blank and not guarded as well`() = assertEquals(
        Decision(Action.None, listOf(CoverArea(INSTAGRAM_REELS_BUTTON, tab, CoverStyle.BLANK))),
        decide(blocking(INSTAGRAM_REELS, INSTAGRAM_REELS_BUTTON), cover(INSTAGRAM_REELS_BUTTON, tab)),
    )

    @Test fun `one of Snapchat's buttons can be hidden while the other is guarded`() = assertEquals(
        setOf(CoverArea(SNAPCHAT_SPOTLIGHT_BUTTON, tab), CoverArea(SNAPCHAT_MAP_BUTTON, other, CoverStyle.GUARD)),
        decide(blocking(SNAPCHAT_SPOTLIGHT_BUTTON, SNAPCHAT_MAP), cover(SNAPCHAT_MAP_BUTTON, other), cover(SNAPCHAT_SPOTLIGHT_BUTTON, tab)).buttons.toSet(),
    )

    @Test fun `leaving a page carries the app's Home button`() {
        val found = Detection(INSTAGRAM_REELS, Escape.GO_BACK, page, following)
        assertAction(Action.Leave(INSTAGRAM_REELS, following, page), blocking(INSTAGRAM_REELS), found)
    }

    // Greyscale

    @Test fun `whole app greyscale is on everywhere, also while something is blocked`() {
        val grey = blocking(INSTAGRAM_REELS, INSTAGRAM_FEED, INSTAGRAM_SUGGESTED).copy(greyscale = GreyscaleMode.WHOLE_APP)
        assertTrue(decide(grey).greyscale)
        for (found in listOf(back(INSTAGRAM_REELS), cover(INSTAGRAM_FEED), tap(INSTAGRAM_SUGGESTED), cover(INSTAGRAM_LIVE)))
            assertTrue("$found", decide(grey, found).greyscale)
    }

    @Test fun `short video greyscale follows what is on screen`() {
        val grey = AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)
        assertFalse(decide(grey).greyscale)
        assertFalse(decide(grey, cover(INSTAGRAM_FEED)).greyscale)
        assertFalse("a button is not a video", decide(grey, cover(INSTAGRAM_REELS_BUTTON, tab)).greyscale)
        assertTrue(decide(grey, cover(INSTAGRAM_FEED), back(INSTAGRAM_REELS)).greyscale)
    }

    @Test fun `short video greyscale leaves out blocked videos, however they are blocked`() {
        val grey = blocking(INSTAGRAM_REELS).copy(greyscale = GreyscaleMode.SHORT_VIDEOS)
        for (found in listOf(back(INSTAGRAM_REELS), cover(INSTAGRAM_REELS), cover(INSTAGRAM_REELS, null)))
            assertFalse("$found", decide(grey, found).greyscale)
    }

    @Test fun `allowed videos are grey beside a cover and while changing to Following, not while going back`() {
        val grey = GreyscaleMode.SHORT_VIDEOS
        assertTrue(decide(blocking(INSTAGRAM_STORIES).copy(greyscale = grey), back(INSTAGRAM_REELS), cover(INSTAGRAM_STORIES, other)).greyscale)
        assertTrue(decide(blocking(TIKTOK_SUGGESTED).copy(greyscale = grey), cover(TIKTOK_FEED), tap(TIKTOK_SUGGESTED)).greyscale)
        assertFalse(decide(blocking(INSTAGRAM_STORIES).copy(greyscale = grey), back(INSTAGRAM_REELS), back(INSTAGRAM_STORIES)).greyscale)
    }

    @Test fun `greyscale off stays off in short videos`() = assertFalse(decide(AppSettings(), back(INSTAGRAM_REELS)).greyscale)
}
