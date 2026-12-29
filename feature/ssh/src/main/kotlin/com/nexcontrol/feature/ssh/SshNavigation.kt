package com.nexcontrol.feature.ssh

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.feature.ssh.ui.SshRoute
import kotlinx.serialization.Serializable

/** SSH sessions; with [connectionId] the screen attaches to (or opens) that connection's session. */
@Serializable
data class SshDestination(val connectionId: String? = null)

fun NavController.navigateToSsh(connectionId: ConnectionId?) = navigate(SshDestination(connectionId?.value)) { launchSingleTop = true }

fun NavGraphBuilder.sshGraph(navController: NavController, onAddConnection: () -> Unit, onHome: () -> Unit) {
    composable<SshDestination> { entry ->
        val route = entry.toRoute<SshDestination>()
        SshRoute(
            connectionId = route.connectionId?.let(::ConnectionId),
            onBack = { navController.popBackStack() },
            onAddConnection = onAddConnection,
            onHome = onHome,
        )
    }
}
