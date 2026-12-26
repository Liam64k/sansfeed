package app.dimmer.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.screens.WelcomeScreen
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.homeState
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.MOTION
import kotlinx.coroutines.launch

private object Route {
    const val WELCOME = "welcome"
    const val CHOOSE = "choose"
    const val ACCESS = "access"
    const val HOME = "home"
    const val ADD = "add"
    const val ALL = "all"
    const val SETTINGS = "settings"
    const val APP = "app/{name}"
    fun app(app: SocialApp) = "app/${app.name}"
}

@Composable
fun DimmerUi(model: DimmerViewModel, snapshot: Snapshot?, phone: Phone, version: String) {
    Box(Modifier.fillMaxSize().background(Dimmer.colors.background)) {
        // Loading takes a moment. An empty page is calmer than a spinner that flashes past.
        if (snapshot != null) Screens(model, phone, version, snapshot)
    }
}

@Composable
private fun Screens(model: DimmerViewModel, phone: Phone, version: String, snapshot: Snapshot) {
    val (s, facts, support) = snapshot
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    var picked by rememberSaveable { mutableStateOf(emptySet<SocialApp>()) }
    // Decided once. Finishing setup navigates by itself.
    val start = rememberSaveable { if (s.onboardingDone) Route.HOME else Route.WELCOME }
    val toggle = { app: SocialApp -> picked = if (app in picked) picked - app else picked + app }

    fun home() = nav.navigate(Route.HOME) { popUpTo(nav.graph.id) { inclusive = true } }

    LaunchedEffect(model) {
        model.saveFailed.collect {
            messages.currentSnackbarData?.dismiss()
            launch { messages.showSnackbar("Couldn't save. Try again.") }
        }
    }

    NavHost(
        navController = nav,
        startDestination = start,
        enterTransition = { fadeIn(tween(MOTION)) + slide(AnimatedContentTransitionScope.SlideDirection.Start) },
        exitTransition = { fadeOut(tween(MOTION / 2)) },
        popEnterTransition = { fadeIn(tween(MOTION)) },
        popExitTransition = {
            fadeOut(tween(MOTION / 2)) +
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(MOTION)) { it / 12 }
        },
    ) {
        composable(Route.WELCOME) {
            WelcomeScreen(
                installed = SocialApp.entries.filter { it in facts.installed }.map { faceOf(it, null, facts, support) },
                onStart = { nav.go(Route.CHOOSE) },
            )
        }
        composable(Route.CHOOSE) {
            PickAppsScreen(
                apps = pickLines(DimmerSettings(), facts, support),
                picked = picked,
                settingUp = true,
                onToggle = toggle,
                onDone = { nav.go(Route.ACCESS) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Route.ACCESS) {
            AccessScreen(
                state = AccessState(
                    step = when {
                        !s.accessibilityConsent -> AccessStep.ASK
                        !facts.accessOn -> AccessStep.TURN_ON
                        else -> AccessStep.ON
                    },
                    mayBeRestricted = remember { phone.mayBeRestricted() },
                ),
                onAgree = {
                    val next = { if (!facts.accessOn) phone.openAccessibilitySettings() }
                    if (s.onboardingDone) model.agree(saved = next)
                    else model.finishSetup(picked, agreed = true) { home(); next() }
                },
                onNotNow = {
                    if (s.onboardingDone) nav.popBackStack()
                    else model.finishSetup(picked, agreed = false) { home() }
                },
                onOpenSettings = phone::openAccessibilitySettings,
                onOpenAppInfo = phone::openAppInfo,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Route.HOME) {
            HomeScreen(
                state = homeState(s, facts, support),
                onOpenAll = { nav.go(Route.ALL) },
                onOpenApp = { nav.go(Route.app(it)) },
                onAdd = { picked = emptySet(); nav.go(Route.ADD) },
                onSettings = { nav.go(Route.SETTINGS) },
                onTurnOnAccess = { nav.go(Route.ACCESS) },
                onResume = { model.setPaused(false) },
            )
        }
        composable(Route.ADD) {
            PickAppsScreen(
                apps = pickLines(s, facts, support),
                picked = picked,
                settingUp = false,
                onToggle = toggle,
                onDone = { model.addApps(picked) { nav.popBackStack() } },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Route.ALL) {
            RulesScreen(
                state = allAppsState(s, facts, support),
                allFaces = s.addedApps().map { faceOf(it, s.apps[it], facts, support) },
                onEdit = { model.edit(null, it) },
                onOpenGreyscaleAccess = phone::openGreyscaleAccess,
                onRemove = {},
                onBack = { nav.popBackStack() },
            )
        }
        composable(Route.APP) { entry ->
            val app = SocialApp.valueOf(entry.arguments?.getString("name")!!)
            val used by remember(app) { model.usedToday(app) }.collectAsStateWithLifecycle(0L)
            // Kept while the page slides away after its app was removed.
            var last by remember { mutableStateOf(appState(app, s, facts, support, used)) }
            appState(app, s, facts, support, used)?.let { last = it }
            last?.let { state ->
                RulesScreen(
                    state = state,
                    allFaces = emptyList(),
                    onEdit = { model.edit(app, it) },
                    onOpenGreyscaleAccess = phone::openGreyscaleAccess,
                    onRemove = {
                        s.apps[app]?.let { old ->
                            model.remove(app) {
                                nav.popBackStack()
                                scope.launch {
                                    messages.currentSnackbarData?.dismiss()
                                    val result = messages.showSnackbar(
                                        "${app.displayName} removed", "Undo", duration = SnackbarDuration.Long,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) model.putBack(app, old)
                                }
                            }
                        }
                    },
                    onBack = { nav.popBackStack() },
                )
            }
        }
        composable(Route.SETTINGS) {
            SettingsScreen(
                state = SettingsState(
                    paused = !s.enabled,
                    accessOn = facts.accessOn && s.accessibilityConsent,
                    greyscaleAvailability = facts.greyscale,
                    theme = s.theme,
                    version = version,
                ),
                onPause = model::setPaused,
                onAccess = { nav.go(Route.ACCESS) },
                onGreyscaleAccess = phone::openGreyscaleAccess,
                onTheme = model::setTheme,
                onRemoveData = {
                    model.removeData { nav.navigate(Route.WELCOME) { popUpTo(nav.graph.id) { inclusive = true } } }
                },
                onBack = { nav.popBackStack() },
            )
        }
    }

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), Alignment.BottomCenter) {
        SnackbarHost(messages) { data -> Message(data.visuals.message, data.visuals.actionLabel, data::performAction) }
    }
}

@Composable
private fun Message(text: String, action: String?, onAction: () -> Unit) = Row(
    Modifier
        .padding(horizontal = DimmerSize.margin, vertical = 16.dp)
        .widthIn(max = 480.dp)
        .fillMaxWidth()
        .background(Dimmer.colors.text, RoundedCornerShape(28.dp))
        .heightIn(min = DimmerSize.oneLineRow)
        .padding(start = 24.dp, end = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, style = DimmerType.body, color = Dimmer.colors.background, modifier = Modifier.weight(1f))
    if (action != null) TextButton(onAction) {
        Text(action, style = DimmerType.bodyMedium, color = Dimmer.colors.background)
    }
}

/** A second tap during the transition must not open the same page twice. */
private fun NavController.go(route: String) = navigate(route) { launchSingleTop = true }

private fun AnimatedContentTransitionScope<*>.slide(direction: AnimatedContentTransitionScope.SlideDirection) =
    slideIntoContainer(direction, tween(MOTION)) { it / 12 }
