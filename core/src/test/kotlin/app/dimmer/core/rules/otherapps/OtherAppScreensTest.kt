package app.dimmer.core.rules.otherapps

import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.*
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.SocialApp.*
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.rules.otherapps.Page.*
import app.dimmer.core.screen.SectionDetector
import org.junit.Assert.assertEquals
import org.junit.Test

class OtherAppScreensTest {
    @Test
    fun bundledScreens() {
        checkScreens(RuleDetector(RuleSet.bundled())) // Real detector creation point
    }

    fun checkScreens(detector: SectionDetector) {
        val failures = mutableListOf<String>()
        for (case in cases) {
            for (variant in Variant.entries) {
                val snapshot = OtherAppScreens.build(case.app, case.page, variant)
                val expected = when (variant) {
                    Variant.PHONE, Variant.SPLIT, Variant.GERMAN -> case.expected
                    Variant.CUT_OFF -> emptyList() // Each prefix lacks a distinguishing condition.
                }
                val basis = if (variant == Variant.PHONE) case.basis else "assumption"
                val actual = detector.detect(snapshot).map { it.section }.filter { it.kind != SectionKind.BUTTON }.sorted()
                if (expected.sorted() != actual) {
                    failures += "${case.app}/${case.page}/$variant ($basis) expected $expected, got $actual"
                }
            }
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    private data class Case(
        val app: SocialApp,
        val page: Page,
        val basis: String,
        val expected: List<Section>,
    )

    // Evidence describes the distinguishing observation, never a verified device result.
    private val cases = buildList {
        fun evidence(app: SocialApp, page: Page, vararg sections: Section) {
            add(Case(app, page, "evidence", sections.toList()))
        }
        fun assumption(app: SocialApp, page: Page, vararg sections: Section) {
            add(Case(app, page, "assumption", sections.toList()))
        }

        for (app in listOf(SNAPCHAT, X, REDDIT, THREADS, PINTEREST)) {
            // The owner's wish of 26 December 2026: a shared video doesn't open while videos are blocked.
            val video = if (app == REDDIT) arrayOf(REDDIT_VIDEOS) else emptyArray()
            assumption(app, MESSAGE_VIDEO, *video)
            assumption(app, TAPPED_VIDEO, *video)
            if (app != REDDIT) assumption(app, COMMENTS)
        }

        evidence(SNAPCHAT, SPOTLIGHT, SNAPCHAT_SPOTLIGHT)
        evidence(SNAPCHAT, STORIES, SNAPCHAT_STORIES, SNAPCHAT_DISCOVER_TILES)
        assumption(SNAPCHAT, PUBLIC_STORY) // Only English labels tell it from a private Snap in the same viewer.
        evidence(SNAPCHAT, PRIVATE_SNAP)
        assumption(SNAPCHAT, FRIEND_STORY)
        evidence(SNAPCHAT, MESSAGES)
        evidence(SNAPCHAT, SEARCH)
        evidence(SNAPCHAT, CAMERA)
        evidence(SNAPCHAT, POSTING)
        assumption(SNAPCHAT, PROFILE)
        assumption(SNAPCHAT, CHAT_OVER_FEED)

        evidence(X, FOLLOWING, X_HOME)
        evidence(X, SCROLLED, X_HOME)
        evidence(X, FOR_YOU, X_HOME, X_FOR_YOU)
        assumption(X, EXPLORE) // Nothing known tells it from an open search, where Explore stays selected.
        assumption(X, SEARCH)
        assumption(X, MESSAGES)
        evidence(X, PROFILE)
        assumption(X, POSTING)
        evidence(X, PHOTO)
        evidence(X, VIDEO_FEED) // L100: a snapshot cannot establish a swipe.
        assumption(X, POST_OVER_FEED)
        assumption(X, LABEL_IN_CONTENT, X_HOME)

        evidence(REDDIT, HOME, REDDIT_HOME, REDDIT_SUGGESTED)
        assumption(REDDIT, POPULAR)
        assumption(REDDIT, VIDEO_FEED, REDDIT_VIDEOS)
        evidence(REDDIT, SUBREDDIT)
        evidence(REDDIT, COMMENTS)
        assumption(REDDIT, COMMENTS_OVER_FEED)
        evidence(REDDIT, SEARCH)
        assumption(REDDIT, MESSAGES)
        assumption(REDDIT, PROFILE)
        assumption(REDDIT, POSTING)
        assumption(REDDIT, IMAGE_PAGER)

        evidence(THREADS, HOME, THREADS_HOME) // L158: identical to LINKED_POST.
        evidence(THREADS, LINKED_POST, THREADS_HOME)
        evidence(THREADS, MESSAGES)
        evidence(THREADS, SEARCH)
        evidence(THREADS, PROFILE)
        evidence(THREADS, POSTING)
        assumption(THREADS, CHAT_OVER_FEED)

        assumption(PINTEREST, HOME, PINTEREST_HOME)
        evidence(PINTEREST, UPDATES)
        evidence(PINTEREST, OPEN_PIN)
        assumption(PINTEREST, PIN_OVER_FEED)
        assumption(PINTEREST, UNSELECTED_HOME)
        evidence(PINTEREST, SEARCH)
        evidence(PINTEREST, MESSAGES)
        assumption(PINTEREST, PROFILE)
        assumption(PINTEREST, POSTING)
    }
}
