package app.dimmer

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dimmer.core.model.ThemeMode
import app.dimmer.ui.DimmerUi
import app.dimmer.ui.DimmerViewModel
import app.dimmer.ui.Loading
import app.dimmer.ui.Phone
import app.dimmer.ui.theme.DimmerTheme

class MainActivity : ComponentActivity() {
    private val phone by lazy { Phone(applicationContext) }
    private val model: DimmerViewModel by viewModels {
        viewModelFactory { initializer { DimmerViewModel(phone) { (application as DimmerApp).appGraph.uiServices() } } }
    }

    /** True once there is a page to show, or the news that there can't be one. */
    private var pageReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val snapshot by model.snapshot.collectAsStateWithLifecycle()
            val loading by model.loading.collectAsStateWithLifecycle()
            SideEffect { if (snapshot != null || loading != Loading.QUIET) pageReady = true }
            val theme = snapshot?.settings?.theme
            val dark = when (theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM, null -> isSystemInDarkTheme()
            }
            LaunchedEffect(theme) { theme?.let(phone::applyTheme) }
            DisposableEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
                onDispose {}
            }
            DimmerTheme(dark) { DimmerUi(model, snapshot, phone, BuildConfig.VERSION_NAME) }
        }
        waitForPage()
    }

    /** Android's launch screen stays until the first draw, so it covers the loading instead of an empty page. */
    private fun waitForPage() {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (pageReady) content.viewTreeObserver.removeOnPreDrawListener(this)
                return pageReady
            }
        })
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }
}
