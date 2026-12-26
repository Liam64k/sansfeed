package app.dimmer.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.graphics.drawable.toBitmap
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.theme.DimmerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File

/**
 * Saves a picture of every screen and state, in whatever theme, text size and density the phone is set to now.
 * `only` limits it to some, by name. They land in the app's external files folder. `standInIcons` borrows the icons
 * of other apps on the phone for social apps that aren't installed, to judge colour. Those pictures never show the
 * real icon of an app.
 */
class GalleryTest {
    /** Long, because one test here goes through every screen. */
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(480)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun everyScreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val borrow = InstrumentationRegistry.getArguments().getString("standInIcons") == "true"
        val config = context.resources.configuration
        val width = config.smallestScreenWidthDp.takeIf { it < 400 }?.let { "-$it" }.orEmpty()
        val prefix = (if (config.isNightModeActive) "dark" else "light") + (if (config.fontScale > 1.5f) "-large" else "") + width
        val folder = File(context.getExternalFilesDir(null), if (borrow) "borrowed" else "gallery").apply { mkdirs() }
        val icons = Phone(context).installedIcons().filterKeys { it.reallyInstalled() } + if (borrow) borrowedIcons() else emptyMap()
        val s = Samples(icons)
        val only = InstrumentationRegistry.getArguments().getString("only")?.split(",")
        val shots = shots(s).filter { only == null || it.name in only }

        var shot by mutableStateOf<Shot?>(null)
        rule.runOnUiThread { rule.activity.enableEdgeToEdge() }
        rule.setContent { shot?.let { key(it.name) { DimmerTheme { it.content() } } } }
        shots.forEach {
            shot = null
            rule.waitForIdle()
            shot = it
            rule.waitForIdle()
            it.before(rule)
            rule.waitForIdle()
            Thread.sleep(250)
            var picture = instrumentation.uiAutomation.takeScreenshot()
            // The picture can be ahead of the screen.
            repeat(8) {
                if (!picture.isBlank()) return@repeat
                Thread.sleep(250)
                picture = instrumentation.uiAutomation.takeScreenshot()
            }
            File(folder, "$prefix-${it.name}.png").outputStream().use { out -> picture.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    /** Practice apps count as installed in debug builds, but would show the wrong icon here. */
    private fun SocialApp.reallyInstalled() = packages.any {
        val manager = InstrumentationRegistry.getInstrumentation().targetContext.packageManager
        runCatching { manager.getApplicationInfo(it, 0) }.isSuccess
    }

    /** One colour everywhere below the status bar. */
    private fun Bitmap.isBlank(): Boolean {
        val soft = copy(Bitmap.Config.ARGB_8888, false)
        val first = soft.getPixel(width / 2, height / 10)
        return (height / 10 until height * 95 / 100 step 6).all { y -> (0 until width step 6).all { x -> soft.getPixel(x, y) == first } }
    }

    private fun borrowedIcons(): Map<SocialApp, ImageBitmap> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lenders = listOf(
            "com.google.android.apps.photos", "com.google.android.apps.maps", "com.google.android.youtube", "com.android.chrome",
            "com.google.android.gm", "com.google.android.calendar", "com.google.android.apps.docs", "com.google.android.apps.messaging",
            "com.google.android.deskclock",
        )
        return SocialApp.entries.zip(lenders).mapNotNull { (app, lender) ->
            runCatching { context.packageManager.getApplicationIcon(lender).toBitmap(192, 192).asImageBitmap() }.getOrNull()
                ?.let { app to it }
        }.toMap()
    }
}
