package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.Weekday
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Long random use of apps that behave like apps, on phones from quick to very slow. What must always hold is checked
 * every 25 ms by [Sim]. `SIM_SEEDS=0-999` in the environment runs other phones, `SIM_READ=2500` makes them all read that slowly and `SIM_READ=A23` as unevenly as a real one, and `SIM_TRACE=file` keeps what happened.
 */
class LongUseTest {
    /** One phone and one person. */
    private class Use(val seed: Int, val model: Model) {
        val random = Random(seed * 31 + model.ordinal)
        val second = Model.entries.take(4).filter { it != model }.random(random)
        val readMillis = listOf(20L, 40, 60, 100, 150, 250, 400, 700, 1_100, 1_500).random(random).let { System.getenv("SIM_READ")?.toLongOrNull() ?: it }
        /** How rough this phone is. A third of them always react within the limits that Dimmer counts on. */
        val rough = seed % 3
        val sections = if (Kind.SHORTS in model.sections) some() + model.sections.getValue(Kind.SHORTS) + listOfNotNull(model.suggested.takeIf { random.nextInt(5) == 0 })
            // With the whole feed blocked, only the suggested one would never be tried.
            else if (model.suggested != null && random.nextBoolean()) some() - model.sections.getValue(Kind.HOME) + model.suggested!!
            else some() + model.sections.getValue(Kind.HOME)
        val sim = Sim(listOf(model, second), mapOf(model.app to blocked(*sections.toTypedArray()), second.app to AppSettings()), readMillis, Model.Variant(random.nextBoolean()))
        val reports = listOf("none", "on every page", "a burst after a page", "all the time")[seed / 3 % 4]
        private fun some() = model.sections.values.toSet().filter { random.nextInt(3) > 0 }.toSet()
        val video = listOf(null, 50L, 200, 500).random(random)
        var steps = 0

        init {
            if (random.nextInt(6) == 0) sim.apps[0].ghosts = setOf("post3", "clip3", "story3", "grid3", "message3", "home3", "reel3", "spot3", "opera3", "item3")
            if (rough == 2 && random.nextInt(5) == 0) sim.apps[0].homeIsDead = true
            sim.videoEvery = video
            // Apps differ in what they report as a new window.
            val often = Random(seed)
            when (reports) {
                "on every page" -> sim.reportsAfterPage = listOf(40)
                "a burst after a page" -> sim.reportsAfterPage = (0L..500 step 100).toList()
                "all the time" -> sim.reportsEvery = { often.nextLong(200, 600) }
            }
            // A real Galaxy A23 took 70 to 1570 ms for one and the same app.
            if (System.getenv("SIM_READ") == "A23") sim.nextRead = { listOf(70L, 110, 180, 260, 400, 650, 1_000, 1_570).random(random) }
            sim.react = {
                val longest = when (random.nextInt(20)) { in 0..12 -> 300; in 13..17 -> 1_000; else -> if (rough == 0) 1_000 else 2_000 }
                Reaction(random.nextLong(0, longest.toLong()), random.nextBoolean(), rough == 2 && random.nextInt(30) == 0)
            }
            sim.eventDelay = { if (random.nextInt(15) == 0) random.nextLong(100, 600) else random.nextLong(0, 80) }
            sim.draw = {
                Drawing(
                    oldPageStays = if (random.nextInt(4) == 0) random.nextLong(30, 500) else 0,
                    late = { keys -> if (random.nextInt(3) > 0) emptySet() else keys.filter { random.nextInt(5) == 0 }.toSet() },
                    lateFor = random.nextLong(50, if (rough == 0) 700 else 1_500),
                    windowEvent = random.nextInt(4) == 0,
                    stale = rough > 0 && random.nextInt(25) == 0,
                )
            }
            // One read to see it, one that began too early, one to be sure and one to press. Slow reads need 2.4 s of proof.
            val reads = (if (System.getenv("SIM_READ") == "A23") 1_570 else readMillis) * 14 / 10
            sim.openLimit = 9_000 + 6 * reads
            sim.pressLimit = 1_500 + 4 * reads + if (reads > 400) 2_400 else 0
            sim.bareLimit = 1_000 + 4 * reads
            sim.wrongLimit = 7_000 + 2 * reads
            sim.strayLimit = 900
        }

        private fun pages() = model.opens[sim.front?.top].orEmpty()

        fun step() {
            steps++
            val app = sim.front
            val mine = app?.model == model
            when (random.nextInt(40)) {
                in 0..9 -> if (mine) sim.tapTab(model.tabs.filterNotNull().random(random)) else sim.open(0)
                in 10..19 -> if (mine) pages().randomOrNull(random)?.let { sim.openPage(it) } else sim.open(0)
                in 20..24 -> if (app != null) sim.back() else sim.open(0)
                25 -> sim.goHome(listOf(null, CHROME).random(random))
                26 -> sim.open(1)
                27 -> { sim.goHome(); sim.pass(random.nextLong(0, 2_000)); sim.open(0, model.sections.keys.random(random)) }
                28 -> if (app != null) { sim.windows("screen off") { sim.screenOn = false }; sim.pass(random.nextLong(100, 5_000)); sim.windows("screen on") { sim.screenOn = true } }
                29 -> if (app != null) { sim.windows("shade down") { sim.shade = true }; sim.pass(random.nextLong(100, 3_000)); sim.windows("shade up") { sim.shade = false } }
                30 -> if (app != null) { sim.windows("a question") { sim.dialog = true }; sim.pass(random.nextLong(300, 3_000)); sim.windows("answered") { sim.dialog = false } }
                31 -> if (app != null) sim.windows("split: ${!sim.split}") { sim.split = !sim.split; sim.otherInUse = false }
                32 -> if (sim.split) sim.windows("other half in use: ${!sim.otherInUse}") { sim.otherInUse = !sim.otherInUse }
                33 -> sim.turn()
                34, 35 -> if (app != null && app.top in setOf(Kind.CHAT, Kind.SEARCH, Kind.COMMENTS, Kind.STORY)) sim.windows("keyboard: ${!sim.keyboard}") { sim.keyboard = !sim.keyboard }
                36 -> sim.block(model.app, if (random.nextInt(3) == 0) emptySet() else sections)
                37 -> {
                    val minute = 12 * 60 + ((sim.now + sim.clock.offset - noon) / 60_000).toInt()
                    sim.say("a schedule from minute ${minute + 1}")
                    val new = Schedule(1, Weekday.entries.toSet(), (minute + 1) % 1440, (minute + 2 + random.nextInt(3)) % 1440, sections = sections, greyscale = false, enabled = true)
                    sim.settings.value = sim.settings.value.copy(schedules = listOf(new))
                }
                38 -> repeat(random.nextInt(2, 12)) { if (app != null) sim.windowsChanged(); sim.pass(random.nextLong(50, 600)) }
                39 -> if (random.nextBoolean() && sim.dragRow(random.nextInt(100, 1_500))) Unit else { val open = sim.front; repeat(5) { open?.report(); sim.pass(100) } }
            }
            sim.pass(when (random.nextInt(10)) { 0, 1 -> random.nextLong(20, 300); in 2..5 -> random.nextLong(300, 2_000); in 6..8 -> random.nextLong(2_000, 8_000); else -> random.nextLong(8_000, 25_000) })
        }
        private val noon = sim.clock.offset

        /** Nothing happens any more. */
        fun rest(): String? {
            sim.videoEvery = null; sim.reportsEvery = null
            sim.pass(60_000, step = 100)
            val reads = sim.reads.size; val presses = sim.presses.size
            sim.pass(60_000, step = 100)
            val open = sim.front.takeIf { sim.screenOn }?.truth().orEmpty().any { it.section in sections && it.section.kind == SectionKind.PAGE }
            return when {
                sim.reads.size - reads > 40 -> "${sim.reads.size - reads} reads in a minute without a change, on ${sim.front?.shownKind}, reads take $readMillis"
                sim.presses.size - presses > if (open) 3 else 0 -> "${sim.presses.size - presses} presses in a minute without a change, on ${sim.front?.shownKind}"
                else -> null
            }
        }
    }

    private fun run(model: Model) {
        val given = System.getenv("SIM_SEEDS")?.split("-")?.map { it.toInt() }
        val seeds = if (given != null) given[0]..given[1] else 0..19
        val broken = mutableListOf<Pair<Use, Sim.Broken>>()
        val open = mutableListOf<Long>(); val bare = mutableListOf<Long>(); val inSight = mutableListOf<Long>(); val over = mutableListOf<Long>(); val first = mutableListOf<Long>()
        val free = mutableListOf<Long>(); val left = mutableMapOf<String, MutableList<Long>>()
        var scrolls = 0; var steps = 0; var presses = 0; var hours = 0L; var reads = 0; val pressedBy = IntArray(3); var races = 0; var lates = 0
        val out = System.getenv("SIM_TRACE")?.let { File("$it-$model.txt").printWriter() }
        for (seed in seeds) {
            val use = Use(seed, model)
            use.sim.verbose = System.getenv("SIM_VERBOSE") != null
            use.sim.start(); use.sim.open(0)
            repeat(120) { use.step() }
            use.rest()?.let { broken += use to Sim.Broken("NO REST", use.sim.now, it) }
            broken += use.sim.broken.map { use to it }
            inSight += use.sim.promises.bareFor; over += use.sim.promises.overFor; open += use.sim.openFor; bare += use.sim.bareFor; first += use.sim.firstPress; free += use.sim.freeFor
            use.sim.leftFor.forEach { (why, all) -> left.getOrPut(why) { mutableListOf() } += all }
            scrolls += use.sim.scrolls; steps += use.steps; presses += use.sim.presses.size; hours += use.sim.now; reads += use.sim.reads.size
            pressedBy[0] += use.sim.taps; pressedBy[1] += use.sim.backs; pressedBy[2] += use.sim.homes
            races += use.sim.races; lates += use.sim.lates
            use.sim.stop()
        }
        fun List<Long>.spread() = sorted().let { s -> if (s.isEmpty()) "none" else listOf(0.5, 0.9, 0.99, 1.0).joinToString { "${s[((s.size - 1) * it).toInt()]}" } }
        println("SIM $model: ${seeds.count()} phones (seeds $seeds), $steps steps, ${hours / 60_000} min, $reads reads, $presses presses (own Home ${pressedBy[0]}, Back ${pressedBy[1]}, phone's Home ${pressedBy[2]}), $races crossed with the user, $lates just too late, $scrolls scrolls back")
        println("SIM $model: blocked page open ms (50/90/99/100%) ${open.spread()} of ${open.size}; first press after ${first.spread()}; feed uncovered ${bare.spread()} of ${bare.size}")
        println("SIM $model: button free ${free.spread()} of ${free.size}; covers " + left.entries.joinToString { "${it.key} ${it.value.spread()} of ${it.value.size}" })
        println("SIM $model: blocked pictures in sight ms (50/90/99/100%) ${inSight.spread()} of ${inSight.size}; a cover over something else ${over.spread()} of ${over.size}")
        for ((rule, all) in broken.groupBy { it.second.rule }) {
            println("SIM $model $rule: ${all.size} times on ${all.map { it.first.seed }.distinct().size} phones, ${all.count { it.first.rough == 0 }} times on a phone that isn't rough")
            all.sortedBy { it.first.rough }.take(12).forEach { (use, b) -> println("SIM    seed ${use.seed} rough ${use.rough} windows ${use.reports} at ${b.at}: ${b.what}") }
        }
        out?.use { file ->
            for ((use, b) in broken) {
                file.println("=== $model seed ${use.seed} rough ${use.rough} read ${use.readMillis} swipeable ${use.sim.variant.swipeable} video ${use.video} ghosts ${use.sim.apps[0].ghosts.size} blocks ${use.sections}: ${b.rule} ${b.what}")
                val end = use.sim.trace.indexOfLast { it.take(7).trim().toLong() <= b.at + 1_500 }
                use.sim.trace.subList(maxOf(0, end - if (use.sim.verbose) 90 else 28), end + 1).forEach(file::println)
            }
        }
        // What only happens on rough phones is in LongUseFindingsTest.
        val smooth = broken.filter { it.first.rough == 0 }
        assertTrue("${smooth.size} broken rules, see above", smooth.isEmpty())
    }

    @Test fun `long use of Instagram`() = run(Model.INSTAGRAM)
    @Test fun `long use of YouTube`() = run(Model.YOUTUBE)
    @Test fun `long use of Snapchat`() = run(Model.SNAPCHAT)
    @Test fun `long use of Facebook`() = run(Model.FACEBOOK)
    @Test fun `long use of TikTok`() = run(Model.TIKTOK)
    @Test fun `long use of X`() = run(Model.X)
    @Test fun `long use of Reddit`() = run(Model.REDDIT)
    @Test fun `long use of Threads`() = run(Model.THREADS)
    @Test fun `long use of Pinterest`() = run(Model.PINTEREST)
}
