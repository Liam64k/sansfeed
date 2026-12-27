package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import org.junit.Assert.assertTrue
import org.junit.Test

/** What PromisesTest and LongUseTest found on the merged branch of 27 December, each with as few steps as possible. */
class FuzzFindingsTest {
    /** Elements that Android counts but never hands over. */
    private val gaps = setOf("clip3", "message3", "opera3", "story3", "post3", "home3")

    private fun phone(model: Model, section: Section, read: Long, withGaps: Boolean, every: Long? = null): Sim {
        val sim = Sim(listOf(model), mapOf(model.app to blocked(section)), read)
        if (withGaps) sim.apps[0].ghosts = gaps
        sim.reportsEvery = every?.let { { it } }
        return sim.start()
    }

    private fun Sim.isEmpty() = cover.areas.any { it.region.height > 1_500 }
    private fun Sim.covers(place: Bounds) = cover.areas.any { it.section.kind != SectionKind.BUTTON && !it.region.within(place).isEmpty }

    /** How long a sent video is open and in sight, and how long the chat after it is covered. */
    private class Sent(val open: Long, val inSight: Long, val chatCovered: Long)
    private fun sent(model: Model, read: Long, withGaps: Boolean, every: Long?, video: Long? = 200): Sent {
        val sim = phone(model, model.sent!!, read, withGaps, every)
        sim.videoEvery = video
        sim.open(0, Kind.INBOX); sim.pass(12_000)
        sim.openPage(Kind.CHAT); sim.pass(6_000)
        sim.openPage(model.sentKind)
        var open = 0L; var inSight = 0L; var covered = 0L; var was = false
        repeat(600) {
            sim.pass(25)
            val page = sim.front?.shownKind
            if (page == model.sentKind) { was = true; open += 25; if (!sim.isEmpty()) inSight += 25 }
            if (page == Kind.CHAT && was && sim.isEmpty()) covered += 25
        }
        sim.stop()
        println("SIM sent $model, reads $read, ${if (withGaps) "gaps" else "whole"}, a window every $every ms, video reports every $video ms: open $open, in sight $inSight, then the chat covered $covered ms")
        return Sent(open, inSight, covered)
    }

    @Test fun `a sent video is left soon on slow reads`() {
        val took = listOf(Model.INSTAGRAM, Model.SNAPCHAT, Model.TIKTOK).flatMap { model -> listOf(false, true).flatMap { gaps -> listOf(null, 400L).flatMap { every -> listOf(null, 200L).map { video ->
            "$model gaps $gaps window $every video $video" to sent(model, 700, gaps, every, video).open
        } } } }
        assertTrue("${took.filter { it.second > 2_500 }}", took.all { it.second <= 2_500 })
    }

    @Test fun `the chat is free soon after Back from a sent video`() {
        val took = listOf(Model.INSTAGRAM, Model.SNAPCHAT, Model.TIKTOK).flatMap { model -> listOf(60L, 250, 700).map { read -> "$model $read" to sent(model, read, withGaps = true, every = null).chatCovered } }
        assertTrue("$took", took.all { it.second <= 1_000 })
    }

    /** How long the row of stories is away or covered after a drag, and how long posts are in sight. */
    private fun drag(model: Model, by: Int, read: Long, withGaps: Boolean, every: Long?): Pair<Long, Long> {
        val sim = phone(model, model.sections.getValue(Kind.HOME), read, withGaps, every)
        sim.open(0); sim.pass(12_000)
        sim.dragRow(by); sim.pass(300)
        var away = 0L; var posts = 0L
        repeat(800) {
            sim.pass(25)
            val app = sim.front!!
            val row = app.model.trayAt(app.scrolled)
            if (app.scrolled > 0 || row == null || sim.covers(row.copy(bottom = row.bottom - 60))) away += 25
            if (!sim.promises.isHidden) posts += 25
        }
        val back = sim.scrolls
        sim.stop()
        println("SIM drag $model by $by, reads $read, ${if (withGaps) "gaps" else "whole"}, a window every $every ms: row away for $away, posts in sight for $posts ms, scrolled back $back times")
        return away to posts
    }

    private fun drags(withGaps: Boolean, every: Long?) = listOf(Model.INSTAGRAM, Model.FACEBOOK).flatMap { model -> listOf(60L, 250, 700, 1_570).flatMap { read -> listOf(150, 1_200).map { by ->
        "$model $read by $by" to drag(model, by, read, withGaps, every)
    } } }

    @Test fun `the row of stories comes back after a drag`() {
        val took = drags(withGaps = false, every = null)
        assertTrue("$took", took.all { it.second.first <= 8_000 })
    }

    @Test fun `the row of stories comes back after a drag, also when an element is always missing`() {
        val took = drags(withGaps = true, every = null)
        assertTrue("$took", took.all { it.second.first <= 8_000 })
    }

    @Test fun `the row of stories comes back after a drag, also while Android reports windows`() {
        val took = drags(withGaps = false, every = 400)
        assertTrue("$took", took.all { it.second.first <= 8_000 })
    }

    @Test fun `posts stay hidden after a drag on slow reads with gaps while Android reports windows`() {
        val took = drags(withGaps = true, every = 400)
        assertTrue("$took", took.all { it.second.second <= 100 })
    }

    @Test fun `the inbox is free soon after a tap while Android reports windows`() {
        val took = listOf(Model.INSTAGRAM, Model.FACEBOOK, Model.SNAPCHAT, Model.REDDIT).flatMap { model -> listOf(60L, 250, 700).map { read ->
            val sim = phone(model, model.sections.getValue(Kind.HOME), read, withGaps = false, every = 400)
            sim.open(0, Kind.HOME); sim.pass(12_000)
            sim.tapTab(Kind.INBOX)
            val tapped = sim.now
            while (sim.isEmpty() && sim.now < tapped + 20_000) sim.pass(25)
            sim.stop()
            println("SIM inbox $model, reads $read: free after ${sim.now - tapped} ms")
            "$model $read" to sim.now - tapped
        } }
        assertTrue("$took", took.all { it.second <= 1_200 })
    }
}
