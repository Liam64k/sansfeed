package app.dimmer.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.AdvancedScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.LicencesScreen
import app.dimmer.ui.screens.LoadFailedScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.ScheduleScreen
import app.dimmer.ui.screens.SchedulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.screens.UsageScreen
import app.dimmer.ui.screens.WelcomeScreen
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.ScheduleFacts
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.UsagePeriod
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.asksForPictures
import app.dimmer.ui.state.groupsFor
import app.dimmer.ui.state.homeState
import app.dimmer.ui.state.newSchedule
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.state.readLicences
import app.dimmer.ui.state.scheduleLines
import app.dimmer.ui.state.usageState
import app.dimmer.ui.theme.Dimmer
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerType
import app.dimmer.ui.theme.MOTION
import kotlinx.coroutines.launch

private object Route {
    const val WELCOME = "welcome"
    const val CHOOSE = "choose"
    const val ACCESS = "access"
    const val PICTURES = "pictures"
    const val HOME = "home"
    const val ADD = "add"
    const val ALL = "all"
    const val SETTINGS = "settings"
    const val LICENCES = "licences"
    const val ADVANCED = "advanced"
    const val SCHEDULES = "schedules"
    const val SCHEDULE = "schedule/{id}"
    const val USAGE = "usage"
    fun schedule(id: Int) = "schedule/$id"
    const val APP = "app/{name}"
    fun app(app: SocialApp) = "app/${app.name}"
}

@Composable
fun DimmerUi(model: DimmerViewModel, snapshot: Snapshot?, phone: Phone, version: String) {
    Box(Modifier.fillMaxSize().background(Dimmer.colors.background)) {
        if (snapshot != null) {
            Screens(model, phone, version, snapshot)
        } else {
            // Loading takes a moment. An empty page is calmer than a spinner that flashes past.
            val loading by model.loading.collectAsStateWithLifecycle()
            if (loading != Loading.QUIET) LoadFailedScreen(loading == Loading.RETRYING, model::retryLoading)
        }
    }
}

@Composable
private fun Screens(model: DimmerViewModel, phone: Phone, version: String, snapshot: Snapshot) {
    val (s, facts, support) = snapshot
    val nav = rememberNavController()
    val messages = remember { SnackbarHostState() }
    var chosen by rememberSaveable { mutableStateOf(emptySet<SocialApp>()) }
    // An app can be uninstalled after it was chosen.
    val picked = chosen.filterTo(mutableSetOf()) { it in facts.installed }
    // Decided once. Finishing setup navigates by itself.
    val start = rememberSaveable { if (s.onboardingDone) Route.HOME else Route.WELCOME }
    // Android can bring back a page from before the settings were damaged. Only Welcome says what happened.
    var knowsDamage by rememberSaveable { mutableStateOf(false) }
    val damaged = s.resetAfterDamage && !s.onboardingDone
    LaunchedEffect(damaged) {
        if (damaged && !knowsDamage && nav.currentDestination?.route != Route.WELCOME) {
            nav.navigate(Route.WELCOME) { popUpTo(nav.graph.id) { inclusive = true } }
        }
        knowsDamage = damaged
    }
    val toggle = { app: SocialApp -> chosen = if (app in picked) picked - app else picked + app }

    fun home() = nav.navigate(Route.HOME) { popUpTo(nav.graph.id) { inclusive = true } }

    fun isOn(page: String) = nav.currentBackStackEntry?.id == page

    /** Does nothing when [page] is already on its way out, so a quick second tap can't leave two pages. */
    fun leave(page: String) {
        if (isOn(page)) nav.popBackStack()
    }

    fun edit(app: SocialApp?, edit: Edit) {
        val asks = asksForPictures(edit, s, facts)
        model.edit(app, edit)
        // The switch is on whatever the answer is.
        if (asks) nav.go(Route.PICTURES)
    }

    LaunchedEffect(model) {
        model.problem.collect { problem ->
            messages.currentSnackbarData?.dismiss()
            launch {
                messages.showSnackbar(
                    when (problem) {
                        Problem.NOT_SAVED -> "Couldn't save. Try again."
                        Problem.DATA_NOT_REMOVED -> "Some data wasn't removed. Choose Remove all data again."
                    },
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }
    LaunchedEffect(model) {
        model.done.collect { done ->
            val stillThere = isOn(done.page)
            when (done) {
                is Done.SetUp -> {
                    // Also after going back a page: setting up is over, so its pages lead nowhere.
                    // After Agree the same page goes on with how to turn Dimmer on.
                    if (!done.agreed || !stillThere) home()
                }
                is Done.Added -> {
                    // An Undo from before could be about one of these.
                    model.endUndo()
                    messages.currentSnackbarData?.dismiss()
                    leave(done.page)
                }
                is Done.Removed, is Done.ScheduleChanged -> leave(done.page)
                is Done.DataRemoved -> {
                    messages.currentSnackbarData?.dismiss()
                    chosen = emptySet()
                    nav.navigate(Route.WELCOME) { popUpTo(nav.graph.id) { inclusive = true } }
                }
            }
        }
    }

    val removal by model.removal.collectAsStateWithLifecycle()
    LaunchedEffect(removal) {
        val shown = removal ?: return@LaunchedEffect
        messages.currentSnackbarData?.dismiss()
        // The view model ends it, so a screen built anew shows it only for the time that is left.
        when (messages.showSnackbar("${shown.app.displayName} removed", "Undo", duration = SnackbarDuration.Indefinite)) {
            SnackbarResult.ActionPerformed -> model.undo(shown)
            SnackbarResult.Dismissed -> model.endUndo(shown)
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
            WelcomeScreen(s.resetAfterDamage, onStart = { nav.go(Route.CHOOSE) })
        }
        composable(Route.CHOOSE) { entry ->
            PickAppsScreen(
                apps = pickLines(s, facts, support),
                picked = picked,
                settingUp = true,
                onToggle = toggle,
                onDone = {
                    // With nothing to control there is nothing to ask access for.
                    if (picked.isEmpty()) model.finishSetup(entry.id, emptySet(), agreed = false) else nav.go(Route.ACCESS)
                },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.ACCESS) { entry ->
            // Still on the page that setting up ended with: what lies under it is over, so it only leads Home.
            val cameFromSetup = remember { nav.previousBackStackEntry?.destination?.route == Route.CHOOSE }
            val onlyHome = cameFromSetup && s.onboardingDone && s.accessibilityConsent
            BackHandler(onlyHome) { if (isOn(entry.id)) home() }
            val works = facts.access == Access.ON || facts.access == Access.STARTING
            LaunchedEffect(onlyHome, works) { if (onlyHome && works && isOn(entry.id)) home() }
            // The question stays while its page slides away.
            var answered by remember { mutableStateOf(false) }
            val answerPictures = { allowed: Boolean ->
                answered = true
                model.setPictures(allowed)
                leave(entry.id)
            }
            val step = when {
                !s.accessibilityConsent -> AccessStep.ASK
                facts.access == Access.OFF -> AccessStep.TURN_ON
                facts.access == Access.STUCK -> AccessStep.RESTART
                facts.takesPictures && s.pictureConsent == null || answered -> AccessStep.PICTURES
                else -> AccessStep.ON
            }
            // Each step starts at its top, wherever the one before was scrolled to.
            key(step) {
                AccessScreen(
                    state = AccessState(
                        step = step,
                        mayBeRestricted = remember { phone.mayBeRestricted() },
                        accessOn = works,
                        pictures = if (facts.takesPictures) s.pictureConsent == true else null,
                    ),
                    onAgree = {
                        when {
                            step == AccessStep.PICTURES -> answerPictures(true)
                            s.onboardingDone -> model.agree(entry.id)
                            else -> model.finishSetup(entry.id, picked, agreed = true)
                        }
                    },
                    onNotNow = {
                        when {
                            step == AccessStep.PICTURES -> answerPictures(false)
                            s.onboardingDone -> leave(entry.id)
                            else -> model.finishSetup(entry.id, picked, agreed = false)
                        }
                    },
                    onPictures = model::setPictures,
                    onOpenSettings = phone::openAccessibilitySettings,
                    onOpenAppInfo = phone::openAppInfo,
                    onBack = { if (!onlyHome) leave(entry.id) else if (isOn(entry.id)) home() },
                )
            }
        }
        composable(Route.PICTURES) { entry ->
            val answer = { allowed: Boolean -> model.setPictures(allowed); leave(entry.id) }
            AccessScreen(
                state = AccessState(AccessStep.PICTURES, mayBeRestricted = false),
                onAgree = { answer(true) },
                onNotNow = { answer(false) },
                onPictures = {},
                onOpenSettings = {},
                onOpenAppInfo = {},
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.HOME) {
            HomeScreen(
                state = homeState(s, facts, support),
                onOpenAll = { nav.go(Route.ALL) },
                onOpenApp = { nav.go(Route.app(it)) },
                onAdd = { chosen = emptySet(); nav.go(Route.ADD) },
                onAdvanced = { nav.go(Route.ADVANCED) },
                onSettings = { nav.go(Route.SETTINGS) },
                onAccess = { nav.go(Route.ACCESS) },
                onResume = { model.setPaused(false) },
            )
        }
        composable(Route.ADD) { entry ->
            // Apps leave the list once they are saved. The ones just added stay while the page slides away.
            var added by remember { mutableStateOf(emptySet<SocialApp>()) }
            val open = s.copy(apps = s.apps - added)
            // Undo can bring back an app that was picked here.
            val free = picked - open.apps.keys
            PickAppsScreen(
                apps = pickLines(open, facts, support),
                picked = free,
                settingUp = false,
                onToggle = toggle,
                onDone = { added = free; model.addApps(entry.id, free) },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.ALL) { entry ->
            RulesScreen(
                state = allAppsState(s, facts, support),
                // As they were on Home.
                allFaces = homeState(s, facts, support).apps.map { it.face },
                onEdit = { edit(null, it) },
                onOpenGreyscaleAccess = { phone.openGreyscaleAccess(facts.greyscale) },
                onRemove = {},
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.APP) { entry ->
            val app = SocialApp.entries.find { it.name == entry.arguments?.getString("name") } ?: return@composable
            // Kept while the page slides away after its app was removed.
            var last by remember { mutableStateOf(appState(app, s, facts, support)) }
            appState(app, s, facts, support)?.let { last = it }
            val state = last
            if (state == null) {
                // Android brought back the page of an app that is gone. After damage Welcome may be on its way already.
                LaunchedEffect(Unit) { if (isOn(entry.id)) home() }
                return@composable
            }
            RulesScreen(
                state = state,
                allFaces = emptyList(),
                onEdit = { edit(app, it) },
                onOpenGreyscaleAccess = { phone.openGreyscaleAccess(facts.greyscale) },
                onRemove = { model.remove(entry.id, app) },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.SETTINGS) { entry ->
            SettingsScreen(
                state = SettingsState(
                    paused = !s.enabled,
                    access = if (s.accessibilityConsent) facts.access else Access.OFF,
                    greyscaleStatus = facts.greyscale,
                    theme = s.theme,
                    version = version,
                    sleepsApps = Words.isSamsung(),
                ),
                onPause = model::setPaused,
                onAccess = { nav.go(Route.ACCESS) },
                onNeverSleeping = phone::openNeverSleepingApps,
                onGreyscaleAccess = { phone.openGreyscaleAccess(facts.greyscale) },
                onTheme = model::setTheme,
                onRemoveData = { model.removeData(entry.id) },
                onLicences = { nav.go(Route.LICENCES) },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.ADVANCED) { entry ->
            AdvancedScreen({ nav.go(Route.SCHEDULES) }, { nav.go(Route.USAGE) }, { leave(entry.id) })
        }
        composable(Route.SCHEDULES) { entry ->
            SchedulesScreen(
                schedules = scheduleLines(s, facts, support),
                onOpen = { nav.go(Route.schedule(it)) },
                onTurn = model::turnSchedule,
                onAdd = { nav.go(Route.schedule(DimmerViewModel.NEW_SCHEDULE)) },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.SCHEDULE) { entry ->
            val id = entry.arguments?.getString("id")?.toIntOrNull() ?: return@composable
            // What it was when the page opened. Null when Android brought back the page of one that is gone.
            val saved = remember(id) {
                if (id == DimmerViewModel.NEW_SCHEDULE) newSchedule(s, support) else s.schedules.find { it.id == id }
            }
            if (saved == null) {
                LaunchedEffect(Unit) { leave(entry.id) }
                return@composable
            }
            ScheduleScreen(
                saved = saved,
                isNew = id == DimmerViewModel.NEW_SCHEDULE,
                facts = ScheduleFacts({ groupsFor(it, s, support) }, s.addedApps(), facts.clock24, facts.greyscale),
                onSave = { model.saveSchedule(entry.id, it) },
                onDelete = { model.removeSchedule(entry.id, id) },
                onOpenGreyscaleAccess = { phone.openGreyscaleAccess(facts.greyscale) },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.USAGE) { entry ->
            var period by rememberSaveable { mutableStateOf(UsagePeriod.TODAY) }
            val used by model.usage.collectAsStateWithLifecycle(null)
            UsageScreen(
                period, { period = it },
                state = used?.let { all ->
                    usageState(all.uses.filter { period == UsagePeriod.WEEK || it.epochDay == all.today }, s, facts, support)
                },
                onBack = { leave(entry.id) },
            )
        }
        composable(Route.LICENCES) { entry ->
            val assets = LocalContext.current.assets
            LicencesScreen(remember { readLicences(assets) }, onBack = { leave(entry.id) })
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
