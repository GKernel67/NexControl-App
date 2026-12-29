package com.nexcontrol.feature.web

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nexcontrol.core.model.ConnectionId
import kotlinx.serialization.Serializable

/** Opens the saved web page [connectionId] in an in-app WebView. */
@Serializable
data class WebDestination(val connectionId: String)

fun NavController.navigateToWeb(connectionId: ConnectionId) = navigate(WebDestination(connectionId.value)) { launchSingleTop = true }

fun NavGraphBuilder.webGraph(navController: NavController, onHome: () -> Unit) {
    composable<WebDestination> { entry ->
        val route = entry.toRoute<WebDestination>()
        WebRoute(
            connectionId = ConnectionId(route.connectionId),
            onBack = { navController.popBackStack() },
            onHome = onHome,
        )
    }
}
