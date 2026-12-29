package com.nexcontrol.app.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.toRoute
import com.nexcontrol.core.ui.motion.NexTransitions
import com.nexcontrol.feature.connections.ConnectionEditorDestination
import com.nexcontrol.feature.connections.list.ConnectionsRequest
import com.nexcontrol.feature.connections.requestConnections
import com.nexcontrol.feature.rdp.RdpDestination
import com.nexcontrol.feature.settings.PinSetupDestination
import com.nexcontrol.feature.ssh.SshDestination
import com.nexcontrol.feature.web.WebDestination

/**
 * Switches to [tab] the Material way, for the bottom bar, Home's quick actions, launcher shortcuts and
 * search results alike: back to Home first (saving the state of the tab being left), then the target
 * tab's saved state is restored (scroll position, search, filters, expanded folders). A tab is never
 * pushed on another screen and never stacked twice, so Back from any tab returns to Home and Back from
 * Home leaves the app.
 *
 * A [request] (filter, kind picker) is handed to the reused Connections tab instead of creating a new
 * route instance.
 */
fun NavController.openTab(tab: TopLevel, request: ConnectionsRequest? = null) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        // Not for Home: popUpTo files the screens it pops under Home as well, so restoring would bring the screen
        // that was just left straight back (the Home button in SSH, RDP, web and hub screens did nothing).
        restoreState = tab != TopLevel.HOME
    }
    if (request != null && tab == TopLevel.CONNECTIONS) requestConnections(request)
}

/** The tab [destination] belongs to, or null for a screen pushed on top of a tab. */
fun TopLevel.Companion.of(destination: NavDestination?): TopLevel? =
    TopLevel.entries.firstOrNull { tab -> destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true }

/**
 * Full-screen sessions (remote desktop, SSH, web pages) and tasks on top hide every navigation element; on
 * tablets the rail stays visible for the other second-level screens.
 */
fun NavBackStackEntry.isImmersive(): Boolean =
    destination.hasRoute<RdpDestination>() || destination.hasRoute<SshDestination>() || destination.hasRoute<WebDestination>() ||
        destination.hasRoute<OnboardingDestination>() || motionKind() == NexTransitions.Kind.MODAL

/**
 * How a destination moves ([NexTransitions]): tabs (and onboarding, which hands over to Home) fade through,
 * tasks on top (a new connection, PIN setup) rise on the Y axis, every other full-screen destination
 * (SSH hub, RDP and web sessions, editing a connection, search, settings sub-screens) slides on the X axis.
 */
fun NavBackStackEntry.motionKind(): NexTransitions.Kind = when {
    TopLevel.of(destination) != null || destination.hasRoute<OnboardingDestination>() -> NexTransitions.Kind.TAB
    destination.hasRoute<PinSetupDestination>() -> NexTransitions.Kind.MODAL
    destination.hasRoute<ConnectionEditorDestination>() && toRoute<ConnectionEditorDestination>().connectionId == null ->
        NexTransitions.Kind.MODAL
    else -> NexTransitions.Kind.PUSH
}
