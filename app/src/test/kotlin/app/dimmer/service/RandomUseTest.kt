package app.dimmer.service

import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Schedules
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Thousands of random events in odd orders. The rules that must always hold are checked after each one. */
class RandomUseTest {

    @Test fun `nothing lands on the wrong app or page, whatever happens`() {
        var backs = 0
        var taps = 0
        var covers = 0
        var homes = 0
        // `RANDOM_SEEDS=300-999` runs others, goes on after a failure and tells them all.
        val given = System.getenv("RANDOM_SEEDS")?.split("-")?.map { it.toInt() }
        val failed = mutableListOf<String>()
        for (seed in if (given != null) given[0]..given[1] else 0..299) {
            val h = try { run(seed) } catch (e: AssertionError) {
                if (given == null) throw e
                failed += "seed $seed: ${e.message}"
                continue
            }
            backs += h.phone.backs
            taps += h.phone.taps
            covers += h.cover.log.size
            homes += h.phone.homes
        }
        println("RANDOM seeds ${given?.joinToString("-") ?: "0-299"}: $backs times Back, $taps taps, $homes times the phone's home, $covers changes of covers")
        failed.forEach { println("RANDOM $it") }
        assertTrue("$failed", failed.isEmpty())
        assertTrue("It must really do something: $backs, $taps, $homes, $covers", backs > 100 && taps > 100 && homes > 50 && covers > 500)
    }

    private val choices = listOf(
        Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.INSTAGRAM_EXPLORE, Section.INSTAGRAM_FEED,
        Section.INSTAGRAM_SUGGESTED, Section.INSTAGRAM_REELS_BUTTON,
    )

    private fun <T> Random.some(of: List<T>) = of.filter { nextBoolean() }

    private fun Random.settings() =
        AppSettings(some(choices).associateWith { SectionMode.BLOCK }, GreyscaleMode.entries.random(this))

    private fun Random.schedule(id: Int): Schedule {
        val start = 12 * 60 + nextInt(-10, 40)
        return Schedule(id, some(Weekday.entries).toSet(), start, start + nextInt(1, 20), sections = some(choices).toSet(),
            greyscale = nextBoolean(), enabled = nextInt(4) > 0)
    }

    /** What was pressed since [page] opened, counted from the outside. */
    private class Stay(val page: Section?) {
        var homeButton = 0
        var backs = 0
        val homes = mutableListOf<Long>()
    }

    private fun run(seed: Int): Harness {
        val random = Random(seed)
        val h = Harness(random.settings()).start()
        var inFront = 0L
        var menuAt = Long.MIN_VALUE / 2

        fun blockedNow(section: Section): Boolean {
            val all = h.settings.value
            val normal = all.apps[SocialApp.INSTAGRAM] ?: return false
            return all.enabled && Schedules.effective(all.schedules, SocialApp.INSTAGRAM, normal, h.clock.now()).settings.blocks(section)
        }
        fun mayAct() = h.phone.usable && !h.phone.ringing && h.phone.windows.none { it.kind == WindowKind.KEYBOARD } &&
            h.phone.windows.any { it.packageName == INSTAGRAM && it.focused } &&
            h.phone.windows.none { it.packageName != INSTAGRAM && it.focused }

        /** The app's own Home button may also be pressed in the half of a split screen that isn't in use. */
        fun mayPressHomeButton() = mayAct() || h.phone.usable && !h.phone.ringing &&
            h.phone.windows.any { it.packageName == INSTAGRAM && it.bounds == TOP_HALF } && h.phone.windows.any { it.bounds == BOTTOM_HALF }

        var stay = Stay(null)
        fun follow() {
            val inApp = h.phone.usable && h.settings.value.enabled && h.settings.value.apps.isNotEmpty() &&
                h.phone.windows.any { it.packageName == INSTAGRAM }
            val page = h.phone.sections.firstOrNull { it.escape == Escape.GO_BACK }?.section.takeIf { inApp }
            if (page != stay.page) stay = Stay(page)
        }
        fun isBlockedPage() = h.phone.sections.any { it.escape == Escape.GO_BACK && blockedNow(it.section) }

        h.phone.onHome = {
            assertTrue("Home outside the app, seed $seed", mayAct() && h.phone.windows.all { it.packageName == INSTAGRAM })
            assertTrue("Home from ${h.phone.sections}, seed $seed", isBlockedPage())
            follow()
            val last = stay.homes.lastOrNull()
            assertTrue("Home again after ${last?.let { h.now() - it }} ms, seed $seed", last == null || h.now() - last >= 30_000)
            stay.homes += h.now()
            if (random.nextInt(3) > 0) h.phone.windows = listOf(app(LAUNCHER))
            follow()
        }
        h.phone.onBack = {
            follow()
            if (isBlockedPage()) assertTrue("Back ${stay.backs + 1} times, seed $seed", ++stay.backs <= 2)
            assertTrue("Back outside the app, seed $seed", mayAct())
            assertTrue("Back from ${h.phone.sections}, seed $seed",
                h.phone.sections.any { it.escape == Escape.GO_BACK && blockedNow(it.section) || it.tap == FOLLOWING_ROW } ||
                    // A menu that Dimmer opened itself and can't use.
                    h.now() - menuAt < 5_000)
            when (random.nextInt(4)) {
                0 -> h.show()
                1 -> h.phone.windows = listOf(app(LAUNCHER))
            }
            follow()
        }
        var homeDidNothing = false
        h.phone.onTap = { target: TapTarget ->
            if (target == MENU) menuAt = h.now()
            assertTrue("Tap outside the app, seed $seed", if (target == HOME_TAB) mayPressHomeButton() else mayAct())
            assertTrue("Tap on ${h.phone.sections}, seed $seed",
                h.phone.sections.any { it.escape != Escape.COVER && it.tap == target && blockedNow(it.section) })
            follow()
            if (target == HOME_TAB) assertTrue("The Home button again, seed $seed", ++stay.homeButton <= 2)
            if (stay.homeButton == 2) homeDidNothing = true
            when (random.nextInt(4)) {
                0 -> h.show()
                1 -> h.show(SUGGESTED.copy(tap = FOLLOWING_ROW))
                2 -> h.show(FEED)
            }
            follow()
        }
        val pages = listOf(
            listOf(REELS), listOf(REELS_NO_REGION), listOf(REELS_WITH_HOME), listOf(REELS_WITH_HOME), listOf(EXPLORE), listOf(FEED, SUGGESTED), listOf(FEED, SUGGESTED),
            listOf(SUGGESTED.copy(tap = MENU)), listOf(SUGGESTED.copy(tap = null)), listOf(FEED), listOf(FEED, STORY), emptyList(),
        )
        val waits = listOf(1L, 20, 90, 160, 400, 900, 900, 2_500, 20_000, 70_000)
        repeat(250) {
            when (random.nextInt(24)) {
                0, 1, 2, 3 -> h.windows(app(INSTAGRAM))
                4 -> h.windows(app(LAUNCHER))
                5 -> h.windows(app(DIALER))
                6 -> h.windows(shade(), app(INSTAGRAM, focused = false))
                7 -> random.nextBoolean().let { h.windows(app(INSTAGRAM, TOP_HALF, focused = it), app(CHROME, BOTTOM_HALF, layer = 2, focused = !it)) }
                8 -> h.windows(app(INSTAGRAM, layer = 2, id = random.nextInt(5)))
                9 -> h.windows()
                10 -> h.windows(app(INSTAGRAM), keyboard())
                in 11..17 -> {
                    val page = pages.random(random)
                    h.show(*(if (random.nextBoolean()) page + REELS_BUTTON else page).toTypedArray())
                }
                18 -> { h.phone.usable = random.nextInt(4) > 0; h.session.onWindows() }
                19 -> { h.phone.ringing = random.nextInt(3) == 0; h.session.onClockOrCallChanged() }
                20 -> {
                    val app = if (random.nextInt(4) == 0) emptyMap() else mapOf(SocialApp.INSTAGRAM to random.settings())
                    h.settings.value = h.settings.value.copy(apps = app, enabled = random.nextInt(6) > 0)
                }
                21 -> h.settings.value = h.settings.value.copy(schedules = List(random.nextInt(3)) { random.schedule(it) })
                22 -> { h.clock.wallOffset += random.nextLong(-30 * MINUTE, 30 * MINUTE); h.session.onClockOrCallChanged() }
                23 -> h.session.onScreenChanged()
            }
            follow()
            h.phone.complete = random.nextInt(5) > 0
            h.phone.readable = random.nextInt(8) > 0
            h.phone.hasGaps = random.nextInt(8) == 0
            h.phone.refusesBack = random.nextInt(10) == 0
            h.phone.refusesHome = random.nextInt(10) == 0
            h.pass(0)
            // Back can have closed the app just now, which Android then reports.
            h.session.onWindows()
            val isOn = h.settings.value.apps.isNotEmpty() && h.settings.value.enabled
            val here = h.phone.usable && isOn && h.phone.windows.any { it.packageName == INSTAGRAM }
            // With no windows at all or only the shade, the last visit still stands.
            val left = !h.phone.usable || !isOn || h.phone.windows.isNotEmpty() && !here
            if (left || h.phone.ringing) assertTrue("Cover after leaving, seed $seed", h.cover.areas.isEmpty())
            if (left) assertFalse("Grey after leaving, seed $seed", h.grey.on)
            for (area in h.cover.areas) {
                val blocks = if (area.style == CoverStyle.GUARD) Section.INSTAGRAM_REELS else area.section
                assertTrue("${area.section} is covered but allowed, seed $seed", blockedNow(blocks))
            }
            val wait = waits.random(random)
            if (here) inFront += wait
            if (random.nextBoolean() && wait <= 2_500) h.play(wait) else h.pass(wait)
        }
        h.phone.usable = true
        h.windows(app(LAUNCHER)); h.pass(1_000)
        assertTrue("Counted ${h.usage.total()} of $inFront, seed $seed", h.usage.total() <= inFront)
        assertTrue(h.cover.areas.isEmpty())
        val pagesCovered = h.cover.log.flatten().filter { it == Section.INSTAGRAM_REELS || it == Section.INSTAGRAM_STORIES }
        val mayRest = h.phone.backs + h.phone.taps + h.phone.homes >= 6
        assertTrue("A page was covered, seed $seed", pagesCovered.all { mayRest || homeDidNothing && it == Section.INSTAGRAM_REELS })
        val done = h.phone.backs + h.phone.tapsTried.size + h.phone.homes
        h.pass(600_000)
        assertEquals(done, h.phone.backs + h.phone.tapsTried.size + h.phone.homes)
        h.session.stop(); h.pass(0)
        return h
    }
}
