package com.nexcontrol.feature.rdp

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.feature.rdp.ui.RdpRoute
import kotlinx.serialization.Serializable

/** A remote desktop session for [connectionId] (attaches to it when it is already running). */
@Serializable
data class RdpDestination(val connectionId: String)

fun NavController.navigateToRdp(connectionId: ConnectionId) = navigate(RdpDestination(connectionId.value)) { launchSingleTop = true }

fun NavGraphBuilder.rdpGraph(navController: NavController, onHome: () -> Unit, onEditConnection: (ConnectionId) -> Unit) {
    composable<RdpDestination> { entry ->
        val route = entry.toRoute<RdpDestination>()
        RdpRoute(
            connectionId = ConnectionId(route.connectionId),
            onBack = { navController.popBackStack() },
            onHome = onHome,
            onEditConnection = onEditConnection,
        )
    }
}
