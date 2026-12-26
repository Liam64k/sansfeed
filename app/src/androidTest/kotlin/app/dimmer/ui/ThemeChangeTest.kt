package app.dimmer.ui

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.MainActivity
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class ThemeChangeTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(60)

    /** Being rebuilt for it showed an empty page for up to a second and a half. */
    @Test fun changingTheThemeKeepsTheSamePage() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        val manager = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(UiModeManager::class.java)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun activity(): MainActivity { lateinit var a: MainActivity; scenario.onActivity { a = it }; return a }
            fun dark() = activity().resources.configuration.isNight()
            val before = activity()
            val wasDark = dark()
            try {
                manager.setApplicationNightMode(if (wasDark) UiModeManager.MODE_NIGHT_NO else UiModeManager.MODE_NIGHT_YES)
                val end = System.currentTimeMillis() + 20_000
                while (dark() == wasDark && System.currentTimeMillis() < end) {
                    assertSame("the page was rebuilt", before, activity())
                    Thread.sleep(100)
                }
                assertTrue("the theme never changed", dark() != wasDark)
                assertSame("the page was rebuilt", before, activity())
                assertTrue(scenario.state == Lifecycle.State.RESUMED)
            } finally {
                // Or later tests would no longer follow the phone. The app sets its own again when it starts.
                manager.setApplicationNightMode(UiModeManager.MODE_NIGHT_AUTO)
            }
        }
    }

    private fun Configuration.isNight() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}
