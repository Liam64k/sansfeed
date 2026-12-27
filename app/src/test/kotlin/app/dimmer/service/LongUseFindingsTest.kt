package app.dimmer.service

import app.dimmer.core.model.Section
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What [LongUseTest] found, each in as few steps as possible. */
class LongUseFindingsTest {
    private var sim: Sim? = null
    @After fun stop() { sim?.stop() }

    /** Someone who blocks Reels uses the app, and what they open next is a blocked page. */
    private fun phone(model: Model, section: Section, readMillis: Long = 60) =
        Sim(listOf(model), mapOf(model.app to blocked(section)), readMillis).also { sim = it }.start()

    private fun Sim.staysOpen(what: String, from: Kind = Kind.HOME) {
        pass(10_000)
        val story = trace.joinToString("\n", "\n")
        assertTrue("$what$story", front != null)
        assertEquals("$what$story", from, front!!.top)
    }

    // LongUseTest, Instagram seed 7. The app starts on Reels, and its main thread is busy for 1.3 s after Home was pressed.
    // Then it draws the old page for another half second.
    @Test fun `a frozen app that takes the Home button late isn't closed with Back`() {
        val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS)
        sim.react = { Reaction(1_300, stalls = true) }
        sim.draw = { Drawing(oldPageStays = 500) }
        sim.open(0, Kind.SHORTS)
        sim.staysOpen("Home worked, then Back closed the app")
    }

    // The same after Back out of a video: the second Back lands on the page below it.
    @Test fun `a frozen app that takes Back late doesn't get a second one`() {
        val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS)
        sim.open(0); sim.pass(6_000)
        sim.tapTab(Kind.PROFILE); sim.pass(3_000)
        sim.openPage(Kind.VIEWER); sim.pass(150)
        sim.react = { Reaction(1_600, stalls = true) }
        sim.draw = { Drawing(oldPageStays = 500) }
        sim.staysOpen("one Back was enough", from = Kind.PROFILE)
    }

    // LongUseTest, YouTube seed 131. Nothing is frozen, but Home is only drawn after 1.5 s.
    @Test fun `an app that shows its Home late isn't closed with Back`() {
        val sim = phone(Model.YOUTUBE, Section.YOUTUBE_SHORTS)
        sim.open(0); sim.pass(6_000)
        sim.react = { Reaction(1_500) }
        sim.openPage(Kind.VIEWER)
        sim.staysOpen("Home worked, then Back closed the app")
    }

    // LongUseTest, TikTok seed 44. A live video that doesn't take Back, so Dimmer presses the phone's Home, and the app is opened again.
    @Test fun `a blocked page that is opened again after the phone's Home is left again`() {
        val took = listOf(100L, 1_000, 3_000, 8_000).map { gap ->
            val sim = phone(Model.TIKTOK, Section.TIKTOK_LIVE)
            sim.open(0, Kind.INBOX); sim.pass(6_000)
            sim.react = { Reaction(ignored = sim.homes == 0 && sim.backs > 0) }
            sim.openPage(Kind.STORY)
            while (sim.homes == 0 && sim.now < 30_000) sim.pass(25)
            sim.pass(gap)
            val before = sim.presses.size
            sim.open(0)
            val opened = sim.now
            while (sim.presses.size == before && sim.now < opened + 60_000) sim.pass(25)
            println("SIM again after $gap ms, on ${sim.front?.top}: ${sim.now - opened} ms\n" + sim.trace.joinToString("\n") { "SIM   $it" })
            sim.stop()
            gap to sim.now - opened
        }
        assertTrue("$took", took.all { it.second <= 3_000 })
    }

    // LongUseTest, X seed 70 and Facebook seed 76. Android's copy misses one page, soon after another one was read.
    @Test fun `a page that Android has no new copy of is still left soon`() {
        val took = listOf(60L, 250, 700, 1_100).flatMap { read -> listOf(null, 200L).flatMap { video -> listOf(300L, 1_000, 2_000, 4_000).map { gap ->
            val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_STORIES, read)
            sim.videoEvery = video
            sim.open(0); sim.pass(20_000)
            sim.openPage(Kind.USER); sim.pass(gap + 2 * read)
            sim.draw = { Drawing(stale = true) }
            sim.openPage(Kind.STORY)
            val opened = sim.now
            while (sim.presses.isEmpty() && sim.now < opened + 60_000) sim.pass(25)
            sim.stop()
            Triple(read, "video $video, $gap ms after the last page", sim.now - opened)
        } } }
        took.forEach { println("SIM stale, reads ${it.first}, ${it.second}: ${it.third} ms") }
        assertTrue("$took", took.all { it.third <= 2_000 + 4 * it.first })
    }

    // LongUseTest, Pinterest seed 84 and Instagram seed 177. Every read finds the feed, but none is followed by a quiet moment.
    @Test fun `a feed is covered on a slow phone while Android reports windows`() {
        val took = listOf(60L, 390, 450, 700, 1_100, 1_570).flatMap { read -> listOf(null, 200L, 400, 600, 1_000).map { every ->
            val sim = phone(Model.PINTEREST, Section.PINTEREST_HOME, read)
            sim.open(0, Kind.PROFILE); sim.pass(8_000)
            sim.tapTab(Kind.HOME)
            val opened = sim.now
            fun again() { if (every != null) sim.after(every) { sim.windowsChanged(); again() } }
            again()
            while (sim.cover.areas.isEmpty() && sim.now < opened + 20_000) sim.pass(25)
            sim.stop()
            Triple(read, every, sim.now - opened)
        } }
        took.forEach { println("SIM windows, reads ${it.first}, one every ${it.second} ms: covered after ${it.third} ms") }
        assertTrue("$took", took.all { it.third <= 1_000 + 4 * it.first })
    }

    // PromisesTest: seen in all five apps with a page that only Back leaves.
    @Test fun `a blocked page is left while Android reports windows`() {
        val took = listOf(false, true).flatMap { gaps -> listOf(60L, 250, 700, 1_570).flatMap { read -> listOf(null, 300L, 450, 600, 1_000).map { every ->
            val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_STORIES, read)
            if (gaps) sim.apps[0].ghosts = setOf("story3")
            sim.open(0); sim.pass(12_000)
            sim.reportsEvery = every?.let { { it } }
            sim.openPage(Kind.STORY)
            val opened = sim.now
            while (sim.presses.isEmpty() && sim.now < opened + 30_000) sim.pass(25)
            sim.stop()
            Triple(read, "${if (gaps) "with gaps" else "whole"}, a window every $every ms", sim.now - opened)
        } } }
        took.forEach { println("SIM leave, reads ${it.first}, ${it.second}: ${it.third} ms") }
        assertTrue("$took", took.all { it.third <= (if (it.second.startsWith("with")) 4_500 else 3_500) + 4 * it.first })
    }

    // PromisesTest: the cover of the feed is still there after a tap on Messages, and takes the touches.
    @Test fun `the cover of a feed goes soon after a tap on messages`() {
        val took = listOf(60L, 250, 400, 700, 1_100, 1_570).map { read ->
            val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_FEED, read)
            sim.open(0); sim.pass(12_000)
            sim.tapTab(Kind.INBOX)
            val opened = sim.now
            while (sim.cover.areas.isNotEmpty() && sim.now < opened + 30_000) sim.pass(25)
            sim.stop()
            read to sim.now - opened
        }
        took.forEach { println("SIM messages, reads ${it.first}: free after ${it.second} ms") }
        assertTrue("$took", took.all { it.second <= 1_000 })
    }

    // PromisesTest: at 700 ms it can take four seconds until a sent video is left.
    @Test fun `a sent video that takes long to leave is empty meanwhile`() {
        val seen = listOf(false, true).flatMap { gaps -> listOf(60L, 250, 700, 1_570).flatMap { read -> listOf(null, 200L, 400, 600).map { every ->
            val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS, read)
            if (gaps) sim.apps[0].ghosts = setOf("clip3", "message3")
            sim.open(0, Kind.INBOX); sim.pass(12_000)
            sim.openPage(Kind.CHAT); sim.pass(6_000)
            sim.reportsEvery = every?.let { { it } }
            sim.openPage(Kind.SHARED)
            var open = 0L; var bare = 0L; var again = 0L; var wasEmpty = false
            repeat(400) {
                sim.pass(25)
                if (sim.front?.shownKind != Kind.SHARED) return@repeat
                open += 25
                val empty = sim.cover.areas.any { it.section == Section.INSTAGRAM_REELS && it.region.height > 1_500 }
                if (empty) wasEmpty = true else { bare += 25; if (wasEmpty) again += 25 }
            }
            sim.stop()
            println("SIM sent, reads $read, ${if (gaps) "gaps" else "whole"}, a window every $every ms: open $open ms, in sight $bare ms, again $again ms")
            Triple("$read $gaps $every", bare <= 200 + read, again)
        } } }
        assertTrue("$seen", seen.all { it.second && it.third == 0L })
    }

    @Test fun `the chat stays free when they are back in it before a slow read of the video is over`() {
        val over = listOf(700L, 1_100, 1_570).flatMap { read -> (100L..read step 100).map { stays ->
            val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS, read)
            sim.open(0, Kind.INBOX); sim.pass(12_000)
            sim.openPage(Kind.CHAT); sim.pass(6_000)
            sim.openPage(Kind.SHARED); sim.pass(stays); sim.back()
            var covered = 0L
            repeat(400) { sim.pass(25); if (sim.front?.shownKind == Kind.CHAT && sim.cover.areas.isNotEmpty()) covered += 25 }
            val inChat = sim.front?.top == Kind.CHAT
            sim.stop()
            Triple("$read, back after $stays", covered, inChat)
        } }
        assertTrue("$over", over.all { it.second == 0L && it.third })
    }

    // Someone who sees the video go blank often presses Back in the same moment. Until the app has changed the page nothing
    // tells that they did, so what remains is the 150 ms the simulated app takes.
    @Test fun `Back pressed by the user and by Dimmer at nearly the same moment only closes the chat while the app takes to react`() {
        val risky = listOf(60L, 250, 700).associateWith { read ->
            (0L..read + 500 step 20).count { stays ->
                val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS, read)
                sim.open(0, Kind.INBOX); sim.pass(12_000)
                sim.openPage(Kind.CHAT); sim.pass(6_000)
                sim.openPage(Kind.SHARED); sim.pass(stays)
                val open = sim.front?.top == Kind.SHARED
                if (open) sim.back()
                sim.pass(8_000)
                val left = sim.front?.top != Kind.CHAT
                sim.stop()
                left
            } * 20
        }
        risky.forEach { println("SIM two Backs, reads ${it.key}: the chat closes in ${it.value} ms of the time") }
        assertTrue("$risky", risky.values.all { it <= 170 })
    }

    // PromisesTest: a feed without its row is scrolled back, and the search for its list took longer than the cover lasted.
    @Test fun `the cover of a feed stays while it is scrolled back on a slow phone`() {
        val gone = listOf(700L, 1_100, 1_570).filter { read ->
            val sim = Sim(listOf(Model.FACEBOOK), mapOf(Model.FACEBOOK.app to blocked(Section.FACEBOOK_FEED)), read, variant = Model.Variant(stories = false)).also { sim = it }.start()
            sim.open(0, Kind.PROFILE); sim.pass(12_000)
            sim.tapTab(Kind.HOME)
            var covered = false; var blinks = false
            repeat(800) {
                sim.pass(25)
                if (sim.cover.areas.isNotEmpty()) covered = true else if (covered) blinks = true
            }
            assertTrue("it was scrolled back", sim.scrolls > 0)
            sim.stop()
            blinks || !covered
        }
        assertTrue("$gone", gone.isEmpty())
    }

    // LongUseTest, Reddit seed 2. Back worked, but the video is open again before a read has seen the page below it.
    @Test fun `a video opened again right after Back doesn't lead to the phone's Home`() {
        val left = mutableListOf<String>()
        for (atOnce in listOf(true, false)) for (read in listOf(60L, 250, 700, 1_100, 1_570)) for (gap in listOf(300L, 600, 1_000, 1_500, 2_500)) {
            val sim = phone(Model.REDDIT, Section.REDDIT_VIDEOS, read)
            sim.open(0, Kind.PROFILE); if (!atOnce) sim.pass(12_000)
            // The app opens on the page below the video, or was in use for a while.
            sim.tapTab(Kind.HOME); sim.pass(200)
            sim.openPage(Kind.VIEWER)
            repeat(4) {
                val pressed = sim.presses.size
                val from = sim.now
                while (sim.presses.size == pressed && sim.now < from + 15_000) sim.pass(25)
                sim.pass(gap)
                if (sim.front?.top == Kind.HOME) sim.openPage(Kind.VIEWER)
            }
            sim.pass(15_000)
            val how = "reads $read, again after $gap ms, ${if (atOnce) "app just opened" else "app in use"}"
            println("SIM again after Back, $how: ${sim.backs} times Back, ${sim.homes} times the phone's Home")
            if (sim.homes > 0) left += how
            sim.stop()
        }
        sim = null
        assertTrue("$left", left.isEmpty())
    }

    @Test fun `the same with an app that takes a second is fine`() {
        for (stalls in listOf(true, false)) for (model in listOf(Model.INSTAGRAM, Model.YOUTUBE, Model.FACEBOOK)) {
            val sim = phone(model, model.sections.getValue(Kind.SHORTS))
            sim.react = { Reaction(1_000, stalls) }
            sim.open(0, Kind.SHORTS)
            sim.staysOpen("$model, frozen: $stalls")
            sim.stop()
        }
        sim = null
    }
}
