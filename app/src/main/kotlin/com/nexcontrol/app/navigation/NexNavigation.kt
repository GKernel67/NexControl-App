package com.nexcontrol.app.navigation

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nexcontrol.app.BuildConfig
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.ui.components.ActiveSessionsBar
import com.nexcontrol.core.ui.motion.NexTransitions
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.connections.connectionsGraph
import com.nexcontrol.feature.connections.list.ConnectionsRequest
import com.nexcontrol.feature.connections.list.ConnectionsRoute
import com.nexcontrol.feature.connections.list.KindFilter
import com.nexcontrol.feature.connections.navigateToConnectionDetail
import com.nexcontrol.feature.connections.navigateToConnectionEditor
import com.nexcontrol.feature.connections.database.navigateToDatabase
import com.nexcontrol.feature.home.HomeDestination
import com.nexcontrol.feature.home.QuickAction
import com.nexcontrol.feature.home.homeGraph
import com.nexcontrol.feature.rdp.navigateToRdp
import com.nexcontrol.feature.rdp.rdpGraph
import com.nexcontrol.feature.settings.PinSetupDestination
import com.nexcontrol.feature.settings.onboarding.OnboardingScreen
import com.nexcontrol.feature.iot.iotGraph
import com.nexcontrol.feature.iot.navigateToDevices
import com.nexcontrol.feature.iot.navigateToIotHub
import com.nexcontrol.feature.iot.session.entityIdOrNull
import com.nexcontrol.feature.settings.settingsGraph
import com.nexcontrol.feature.ssh.navigateToSsh
import com.nexcontrol.feature.ssh.sshGraph
import com.nexcontrol.feature.web.navigateToWeb
import com.nexcontrol.feature.web.webGraph
import kotlinx.coroutines.flow.StateFlow

@Composable
fun NexNavigation(
    settings: AppSettings,
    locked: Boolean,
    pendingIntent: StateFlow<Intent?>,
    onIntentConsumed: () -> Unit,
    onOnboardingFinished: () -> Unit,
    activeSessions: List<SessionInfo> = emptyList(),
    navController: NavHostController = rememberNavController(),
) {
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val currentTab = TopLevel.of(destination)
    // A pushed screen keeps the tab it was opened from selected (on a rail, which stays visible).
    var lastTab by rememberSaveable { mutableStateOf(TopLevel.HOME) }
    LaunchedEffect(currentTab) { if (currentTab != null) lastTab = currentTab }
    val selectedTab = currentTab ?: lastTab

    // Material keeps the bottom bar in every short window. On a phone in landscape that is a quarter of the height,
    // so the tabs move to a rail there; for pushed screens the window still counts as a phone.
    val window = LocalWindowInfo.current.containerDpSize
    val landscapePhone = window.height < COMPACT_HEIGHT && window.width >= RAIL_MIN_WIDTH
    val adaptiveType = if (landscapePhone) {
        NavigationSuiteType.NavigationRail
    } else {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
    }
    val compact = landscapePhone || adaptiveType == NavigationSuiteType.NavigationBar
    val reducedMotion = LocalReducedMotion.current

    // The bar never switches the layout type (that made the layout jump): it slides out with a fade while a
    // full-screen destination comes in, and back in on Back, in step with the screen transition. On tablets
    // the rail stays for second-level screens that are not immersive.
    val showSuite = currentTab != null || (!compact && backStack?.isImmersive() == false)
    val suiteState = rememberNavigationSuiteScaffoldState(if (showSuite) NavigationSuiteScaffoldValue.Visible else NavigationSuiteScaffoldValue.Hidden)
    LaunchedEffect(showSuite, reducedMotion) {
        val target = if (showSuite) NavigationSuiteScaffoldValue.Visible else NavigationSuiteScaffoldValue.Hidden
        when {
            reducedMotion -> suiteState.snapTo(target)
            showSuite -> suiteState.show()
            else -> suiteState.hide()
        }
    }
    val suiteAlpha by animateFloatAsState(
        targetValue = if (showSuite) 1f else 0f,
        animationSpec = tween(if (reducedMotion) NexTransitions.REDUCED_MILLIS else NexTransitions.SHARED_AXIS_MILLIS),
        label = "navigation suite",
    )

    // A launcher shortcut or notification opened while locked waits here until the user unlocks.
    val intent by pendingIntent.collectAsStateWithLifecycle()
    LaunchedEffect(intent, locked) {
        if (locked) return@LaunchedEffect
        intent?.let {
            ShortcutRouter.route(it, navController)
            onIntentConsumed()
        }
    }

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val motion = remember(density, layoutDirection, reducedMotion) {
        NexTransitions.Spec(
            distancePx = with(density) { NexTransitions.SharedAxisDistance.roundToPx() },
            rtl = layoutDirection == LayoutDirection.Rtl,
            reduced = reducedMotion,
        )
    }

    val router = ConnectionRouter(navController)
    NavigationSuiteScaffold(
        layoutType = adaptiveType,
        state = suiteState,
        navigationSuiteItems = {
            TopLevel.entries.filter { !compact || it.compactVisible }.forEach { item ->
                val selected = item == selectedTab
                item(
                    selected = selected,
                    onClick = { navController.openTab(item) },
                    icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                    // One line at any font scale: a wrapped label ("Connection / s") reads worse than an ellipsis.
                    label = { Text(stringResource(item.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.graphicsLayer { alpha = suiteAlpha },
                )
            }
        },
    ) {
        // Running sessions are one tap away from every tab: a bar just above the navigation (Home shows its own card).
        val showSessionsBar = activeSessions.isNotEmpty() && currentTab != null && currentTab != TopLevel.HOME
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            // One motion system for every destination; the predictive back gesture scrubs the same pop animation.
            // The container is the theme background, so a crossfade never shows anything else (dark, AMOLED).
            NavHost(
                navController = navController,
                startDestination = if (settings.onboardingCompleted) HomeDestination else OnboardingDestination,
                modifier = Modifier.weight(1f).background(MaterialTheme.colorScheme.background),
                enterTransition = { motion.enter(targetState.motionKind()) },
                exitTransition = { motion.exit(targetState.motionKind()) },
                popEnterTransition = { motion.popEnter(initialState.motionKind(), targetState.motionKind()) },
                popExitTransition = { motion.popExit(initialState.motionKind(), targetState.motionKind()) },
                predictivePopEnterTransition = { motion.popEnter(initialState.motionKind(), targetState.motionKind()) },
                predictivePopExitTransition = { motion.popExit(initialState.motionKind(), targetState.motionKind()) },
            ) {
                composable<OnboardingDestination> {
                    OnboardingScreen(
                        onSetupPin = { navController.navigate(PinSetupDestination) },
                        onAddConnection = { kind -> navController.navigateToConnectionEditor(null, kind) },
                        onFinish = {
                            onOnboardingFinished()
                            navController.navigate(HomeDestination) { popUpTo<OnboardingDestination> { inclusive = true } }
                        },
                    )
                }
                homeGraph(
                    navController = navController,
                    onQuickAction = router::quickAction,
                    onOpenConnection = router::open,
                    onOpenDevice = router::device,
                    onOpenRoutine = { navController.openTab(TopLevel.HOME) },
                    onOpenSnippet = { navController.openTab(TopLevel.CONNECTIONS) },
                    onOpenSettings = { navController.openTab(TopLevel.SETTINGS) },
                    onOpenSession = router::session,
                )
                connectionsGraph(navController, onConnect = router::open, onHome = { navController.openTab(TopLevel.HOME) })
                composable<DatabasesDestination> {
                    ConnectionsRoute(
                        initialFilter = KindFilter.DATABASE,
                        onConnect = router::open,
                        onEdit = { navController.navigateToConnectionEditor(it) },
                        onCreate = { navController.navigateToConnectionEditor(null, it) },
                    )
                }
                webGraph(navController, onHome = { navController.openTab(TopLevel.HOME) })
                rdpGraph(
                    navController,
                    onHome = { navController.openTab(TopLevel.HOME) },
                    onEditConnection = { id -> navController.navigateToConnectionEditor(id, ConnectionKind.RDP) },
                )
                settingsGraph(navController, appVersion = BuildConfig.VERSION_NAME)
                iotGraph(
                    navController,
                    onHome = { navController.openTab(TopLevel.HOME) },
                    onEditHub = { id -> navController.navigateToConnectionEditor(id, ConnectionKind.IOT_HUB) },
                    onAddHub = { navController.navigateToConnectionEditor(null, ConnectionKind.IOT_HUB) },
                    onOpenDashboard = { id -> navController.navigateToWeb(id) },
                )
                sshGraph(
                    navController,
                    onAddConnection = { navController.navigateToConnectionEditor(null, ConnectionKind.SSH) },
                    onHome = { navController.openTab(TopLevel.HOME) },
                )
            }
            AnimatedVisibility(
                visible = showSessionsBar,
                enter = if (reducedMotion) EnterTransition.None else expandVertically() + fadeIn(),
                exit = if (reducedMotion) ExitTransition.None else shrinkVertically() + fadeOut(),
            ) {
                ActiveSessionsBar(
                    count = activeSessions.size,
                    onClick = { activeSessions.firstOrNull()?.let(router::session) },
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                )
            }
        }
    }
}

/** Opens a connection with the right module, and Home's quick actions. */
class ConnectionRouter(private val navController: NavController) {
    fun open(connection: Connection) {
        when (connection.kind) {
            ConnectionKind.SSH -> navController.navigateToSsh(connection.id)
            ConnectionKind.WEB -> navController.navigateToWeb(connection.id)
            ConnectionKind.RDP -> navController.navigateToRdp(connection.id)
            ConnectionKind.DATABASE -> navController.navigateToDatabase(connection.id)
            // Home Assistant hubs have a live screen; an MQTT broker has no adapter yet, so its details are shown.
            ConnectionKind.IOT_HUB ->
                if ((connection.config as? IotHubConfig)?.provider == IotHubType.HOME_ASSISTANT) {
                    navController.navigateToIotHub(connection.id)
                } else {
                    navController.navigateToConnectionDetail(connection.id)
                }
        }
    }

    /** A device opens in its hub with its details; devices without a hub are listed on the Devices screen. */
    fun device(device: Device) {
        val hub = device.hubConnectionId
        if (hub != null) navController.navigateToIotHub(hub, device.entityIdOrNull()) else navController.navigateToDevices()
    }

    /** Back to a running session: SSH sessions live in the SSH screen's tabs, a desktop in its own screen. */
    fun session(info: SessionInfo) {
        val id = info.connectionId
        when {
            info.kind == ConnectionKind.RDP && id != null -> navController.navigateToRdp(id)
            info.kind == ConnectionKind.WEB && id != null -> navController.navigateToWeb(id)
            info.kind == ConnectionKind.DATABASE && id != null -> navController.navigateToDatabase(id)
            info.kind == ConnectionKind.IOT_HUB && id != null -> navController.navigateToIotHub(id)
            else -> navController.navigateToSsh(null)
        }
    }

    /** Quick actions that correspond to a tab switch tabs (never push); the SSH hub is a full-screen push. */
    fun quickAction(action: QuickAction) {
        when (action) {
            QuickAction.SSH -> navController.navigateToSsh(null)
            QuickAction.RDP -> navController.openTab(TopLevel.CONNECTIONS, ConnectionsRequest(filter = KindFilter.RDP))
            QuickAction.SQL -> navController.openTab(TopLevel.DATABASES)
            QuickAction.WEB -> navController.openTab(TopLevel.CONNECTIONS, ConnectionsRequest(filter = KindFilter.WEB))
            QuickAction.DEVICES -> navController.navigateToDevices()
            QuickAction.ADD_CONNECTION -> navController.openTab(TopLevel.CONNECTIONS, ConnectionsRequest(pickKind = true))
        }
    }
}

private val COMPACT_HEIGHT = 480.dp
private val RAIL_MIN_WIDTH = 600.dp
