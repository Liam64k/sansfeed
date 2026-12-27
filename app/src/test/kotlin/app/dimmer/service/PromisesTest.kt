package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import kotlin.random.Random

/**
 * What the owner asked for after using it, in every app: on phones from quick to very slow, and with apps that report
 * a new window never, for every page, a few times after it opens or all the time.
 */
class PromisesTest {
    /** Null is as uneven as a real Galaxy A23: 70 to 1570 ms for one and the same app. */
    private val speeds = listOf(60L, 250, 700, 1_570, null)
    private val reports = listOf("none", "on every page", "a burst after a page", "all the time")
    private val problems = mutableListOf<String>()
    @get:Rule val name = TestName()

    private fun everywhere(model: Model, blocked: Set<Section>, use: Sim.() -> Unit) {
        for (read in speeds) for (how in reports) for (gaps in listOf(false, true)) {
            val sim = Sim(listOf(model), mapOf(model.app to blocked(*blocked.toTypedArray())), read ?: 400)
            val random = Random(7)
            if (read == null) sim.nextRead = { listOf(70L, 110, 180, 260, 400, 650, 1_000, 1_570).random(random) }
            if (gaps) sim.apps[0].ghosts = setOf("post3", "clip3", "story3", "grid3", "message3", "home3", "reel3", "spot3", "opera3", "item3", "live3")
            when (how) {
                "on every page" -> sim.reportsAfterPage = listOf(40)
                "a burst after a page" -> sim.reportsAfterPage = (0L..500 step 100).toList()
                "all the time" -> sim.reportsEvery = { random.nextLong(200, 600) }
            }
            sim.start()
            val where = "$model, reads ${read ?: "70-1570"}, windows $how${if (gaps) ", with gaps" else ""}"
            sim.note = { problems += "$where: $it" }
            sim.use()
            problems += sim.broken.map { "$where: ${it.rule} at ${it.at}, ${it.what}" }
            sim.stop()
        }
    }

    private fun allHeld() {
        println("SIM ${name.methodName}: ${problems.size} times")
        problems.forEach { println("SIM [${name.methodName}] $it") }
        assertTrue("${problems.size} times\n" + problems.take(12).joinToString("\n"), problems.isEmpty())
    }

    private fun Sim.must(what: String, holds: Boolean) { if (!holds) note("$what, on ${front?.top} after ${trace.takeLast(5)}") }

    @Test fun `a blocked feed is out of sight soon and stays so`() {
        for (model in Model.entries) for (kind in model.tabs.filterNotNull().filter { model.content(it) { true } != null }) {
            everywhere(model, setOf(model.sections.getValue(kind))) {
                open(0, model.quiet); pass(12_000)
                tapTab(kind); pass(20_000)
                must("covered", front!!.content == null || promises.isHidden)
            }
        }
        allHeld()
    }

    @Test fun `messages are never left or covered`() {
        for (model in Model.entries.filter { Kind.CHAT in it.opens[Kind.INBOX].orEmpty() }) everywhere(model, model.sections.values.toSet()) {
            open(0, model.home); pass(12_000)
            tapTab(Kind.INBOX); pass(1_500)
            openPage(Kind.CHAT); pass(20_000)
            must("still in the chat", front?.top == Kind.CHAT)
            must("nothing was pressed", presses.isEmpty())
        }
        allHeld()
    }

    @Test fun `a short video from a chat leads back to that chat`() {
        for (model in Model.entries.filter { it.sent != null }) everywhere(model, setOf(model.sent!!)) {
            open(0, Kind.INBOX); pass(12_000)
            openPage(Kind.CHAT); pass(6_000)
            openPage(model.sentKind); pass(20_000)
            must("back in the chat", front?.top == Kind.CHAT)
            must("one Back and nothing else, not ${presses.size} presses", backs == 1 && presses.size == 1)
        }
        allHeld()
    }

    @Test fun `a short video from a chat gets one Back, also in an app that is slow to close it`() {
        for (model in Model.entries.filter { it.sent != null }) everywhere(model, setOf(model.sent!!)) {
            open(0, Kind.INBOX); pass(12_000)
            openPage(Kind.CHAT); pass(6_000)
            react = { Reaction(1_000) }
            openPage(model.sentKind); pass(20_000)
            must("back in the chat", front?.top == Kind.CHAT)
            must("one Back and nothing else, not ${presses.size} presses", backs == 1 && presses.size == 1)
        }
        allHeld()
    }

    @Test fun `what is opened from a chat never leads to the phone's Home`() {
        for (model in Model.entries.filter { it.sent != null }) for (gap in listOf(300L, 1_000)) for (lost in listOf(false, true)) everywhere(model, model.sections.values.toSet()) {
            open(0, Kind.INBOX); pass(12_000)
            openPage(Kind.CHAT); pass(6_000)
            // The app loses every other Back.
            react = { Reaction(ignored = lost && backs % 2 == 1) }
            repeat(4) {
                if (front?.top == Kind.CHAT) openPage(model.opens.getValue(Kind.CHAT)[it % model.opens.getValue(Kind.CHAT).size])
                val pressed = presses.size
                val from = now
                while (presses.size == pressed && now < from + 6_000) pass(25)
                pass(gap)
                // Pages that stay open are closed by the user.
                if (front?.let { it.top != Kind.CHAT && !it.leaves(it.top) } == true) back()
            }
            pass(15_000)
            must("never the phone's Home, ${if (lost) "with lost Backs, " else ""}again after $gap ms", homes == 0 && front != null)
        }
        allHeld()
    }

    @Test fun `a button is free again at the latest at the second read after it is allowed`() {
        for (model in Model.entries) for (button in model.app.sections.filter { it.kind == SectionKind.BUTTON }) for (hidden in listOf(false, true)) {
            val blocked = if (hidden) button else button.opens ?: continue
            everywhere(model, setOf(blocked)) {
                open(0, model.quiet); pass(12_000)
                must("$button is covered at first", cover.areas.any { it.section == button })
                block(model.app, emptySet())
                val allowed = now
                while (cover.areas.any { it.section == button } && now < allowed + 15_000) pass(25)
                val whole = finished.count { it >= allowed }
                must("$button ${if (hidden) "hidden" else "guarded"} until ${now - allowed} ms and $whole reads after it was allowed", now - allowed <= 25 || whole <= 2 && now - allowed < 15_000)
            }
        }
        allHeld()
    }

    @Test fun `stories stay usable when only the feed is blocked`() {
        for (model in Model.entries.filter { it.tray != null }) everywhere(model, setOf(model.sections.getValue(Kind.HOME))) {
            open(0); pass(12_000)
            must("the row of stories can be touched", openPage(Kind.STORY)); pass(20_000)
            must("the story stays open", front?.top == Kind.STORY && presses.isEmpty())
            back(); pass(12_000)
            must("the feed is hidden", promises.isHidden)
        }
        allHeld()
    }

    @Test fun `a drag on the row of stories shows no post for long, and the row comes back`() {
        for (model in Model.entries.filter { it.tray != null }) for (by in listOf(150, 300, 1_200)) everywhere(model, setOf(model.sections.getValue(Kind.HOME))) {
            open(0); pass(12_000)
            must("the row can be touched", dragRow(by)); pass(300)
            val still = now
            while (!promises.isHidden && now < still + 15_000) pass(25)
            val whole = finished.count { it >= still }
            println("SIM drag $model by $by, reads $readMillis: posts gone after ${now - still} ms, $whole reads")
            must("posts gone after ${now - still} ms and $whole reads", now - still <= 25 || whole <= 1)
            pass(8_000)
            must("the row is back, still ${front!!.scrolled} away", front!!.scrolled == 0)
        }
        allHeld()
    }

    @Test fun `a blocked page is left once and never the app`() {
        for (model in Model.entries) for (kind in model.sections.keys.filter { model.content(it) { true } == null }) {
            val from = model.opens.keys.filter { kind in model.opens.getValue(it) }.minByOrNull { if (it == model.quiet) 0 else if (it in model.sections) 2 else 1 }
            everywhere(model, setOf(model.sections.getValue(kind))) {
                open(0, from ?: model.quiet); pass(12_000)
                if (from != null) openPage(kind) else front!!.click(front!!.tabKey(kind), "user")
                val opened = now
                pass(300)
                while (front?.top == kind && now < opened + 25_000) pass(25)
                must("left $kind, ${now - opened} ms", front?.top != kind)
                pass(10_000)
                must("still in the app", front != null)
                must("one press, not ${presses.size}", presses.size <= 1)
            }
        }
        allHeld()
    }
}
