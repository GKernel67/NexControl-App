package com.nexcontrol.feature.home

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.SessionInfo
import com.nexcontrol.core.model.Snippet
import kotlinx.serialization.Serializable

@Serializable
data object HomeDestination

@Serializable
data object SearchDestination

/**
 * Home and search. [onOpenRoutine] is used by search results only: routines have no screen of their own, and
 * on Home they are listed for information (opening one used to "navigate" to Home while already there).
 */
fun NavGraphBuilder.homeGraph(
    navController: NavController,
    onQuickAction: (QuickAction) -> Unit,
    onOpenConnection: (Connection) -> Unit,
    onOpenDevice: (Device) -> Unit,
    onOpenRoutine: (Routine) -> Unit,
    onOpenSnippet: (Snippet) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSession: (SessionInfo) -> Unit,
) {
    composable<HomeDestination> {
        HomeRoute(
            onQuickAction = onQuickAction,
            onOpenConnection = onOpenConnection,
            onOpenDevice = onOpenDevice,
            onOpenRoutine = null,
            onOpenSearch = { navController.navigate(SearchDestination) },
            onOpenSettings = onOpenSettings,
            onOpenSession = onOpenSession,
        )
    }
    composable<SearchDestination> {
        SearchRoute(
            onBack = { navController.popBackStack() },
            onOpenConnection = onOpenConnection,
            onOpenDevice = onOpenDevice,
            onOpenRoutine = onOpenRoutine,
            onOpenSnippet = onOpenSnippet,
        )
    }
}
