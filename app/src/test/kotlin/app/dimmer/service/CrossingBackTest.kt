package app.dimmer.service

import org.junit.Assert.assertTrue
import org.junit.Test

/** The user presses Back on a video from a chat themselves, at the moment when Dimmer is about to. */
class CrossingBackTest {
    /** The app takes 150 ms to show the chat, and until then nothing tells that the video is closing. */
    private val inSight = 200L
    private val gaps = setOf("clip3", "message3", "opera3", "story3", "post3", "home3")

    /** When Dimmer pressed Back, counted from the user's, for each time at which that closed the chat too. */
    private fun chatsClosed(model: Model, read: Long, withGaps: Boolean, every: Long?): List<Pair<Long, Long>> =
        (100L..(4 * read + 1_500) step 50).mapNotNull { at ->
            val sim = Sim(listOf(model), mapOf(model.app to blocked(model.sent!!)), read)
            if (withGaps) sim.apps[0].ghosts = gaps
            sim.reportsEvery = every?.let { { it } }
            sim.start()
            sim.open(0, Kind.INBOX); sim.pass(12_000)
            sim.openPage(Kind.CHAT); sim.pass(6_000)
            val before = sim.presses.size
            sim.openPage(model.sentKind); sim.pass(at)
            if (sim.presses.size > before) { sim.stop(); return@mapNotNull null }
            val pressedAt = sim.now
            sim.back()
            var dimmerAt: Long? = null
            repeat(200) { sim.pass(25); if (dimmerAt == null && sim.presses.size > before) dimmerAt = sim.now }
            val lost = sim.front?.top != Kind.CHAT
            sim.stop()
            if (lost) at to (dimmerAt ?: 0L) - pressedAt else null
        }

    @Test fun `once the chat is there again it stays open`() {
        val lost = listOf(Model.INSTAGRAM, Model.SNAPCHAT).flatMap { model -> listOf(60L, 250, 700).flatMap { read ->
            listOf(false, true).flatMap { gaps -> listOf(null, 400L).map { every ->
                val closed = chatsClosed(model, read, gaps, every)
                "$model $read $gaps $every" to closed
            } }
        } }
        assertTrue("$lost", lost.all { (_, closed) -> closed.all { it.second <= inSight } })
    }
}
