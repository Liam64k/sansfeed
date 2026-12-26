package app.dimmer.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.viewModelScope
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.SettingsStore
import app.dimmer.service.Harness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.time.ZonedDateTime

/** The interface removes while the real service logic is still saving. Nothing removed may come back. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemovalTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(10)

    private var model: DimmerViewModel? = null

    @After fun tearDown() {
        model?.viewModelScope?.cancel()
        Dispatchers.resetMain()
    }

    /** Settings take [settingsDelay] to save, so the service can save something in between. */
    private fun Harness.interfaceModel(settingsDelay: Long): DimmerViewModel {
        val dispatcher = StandardTestDispatcher(scheduler)
        Dispatchers.setMain(dispatcher)
        val stored = settings
        val store = object : SettingsStore {
            override val settings get() = stored
            override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
                delay(settingsDelay)
                stored.update(transform)
            }
        }
        val phone = object : PhoneInfo {
            override fun installed(): Set<SocialApp> = emptySet()
            override fun installedIcons(): Map<SocialApp, ImageBitmap> = emptyMap()
            override fun accessOn() = true
            override fun accessSwitchedOn() = true
            override fun greyscaleAllowed() = true
            override fun messageMillis(millis: Long) = millis
            override fun clock24() = true
            override fun takesPictures() = true
            override val now = MutableStateFlow(ZonedDateTime.now())
        }
        return DimmerViewModel(phone, dispatcher) {
            UiServices(store, usage, grey, RuleSet.bundled().asSupport())
        }.also { model = it; pass(0) }
    }

    @Test fun `usage does not come back after removing all data`() {
        with(Harness().start()) {
            val model = interfaceModel(settingsDelay = 300)
            open()
            pass(90_000)
            assertTrue(usage.saved.value.isNotEmpty())
            model.removeData("page")
            pass(120_000)
            assertTrue(usage.saved.value.isEmpty())
        }
    }
}
