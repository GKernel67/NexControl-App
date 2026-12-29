package com.nexcontrol.feature.connections

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.toRoute
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.feature.connections.detail.ConnectionDetailCard
import com.nexcontrol.feature.connections.database.databaseSessionGraph
import com.nexcontrol.feature.connections.database.navigateToDatabase
import com.nexcontrol.feature.connections.editor.ConnectionEditorRoute
import com.nexcontrol.feature.connections.editor.EditorArgs
import com.nexcontrol.feature.connections.list.ConnectionsRequest
import com.nexcontrol.feature.connections.list.ConnectionsRoute
import com.nexcontrol.feature.connections.list.KindFilter
import kotlinx.serialization.Serializable

/**
 * The Connections tab (connection manager). It is always the same route instance: other screens that
 * want a filter or the kind picker switch to the tab and then hand it a [ConnectionsRequest] through its
 * back stack entry ([requestConnections]), so the existing tab, its scroll position and state are reused.
 */
@Serializable
data object ConnectionsDestination

private const val REQUEST_FILTER = "connections.request.filter"
private const val REQUEST_PICK_KIND = "connections.request.pickKind"

/** Hands [request] to the Connections tab when it is the current screen (right after switching to it). */
fun NavController.requestConnections(request: ConnectionsRequest) {
    val entry = currentBackStackEntry?.takeIf { it.destination.hasRoute<ConnectionsDestination>() } ?: return
    entry.savedStateHandle[REQUEST_FILTER] = request.filter?.name
    entry.savedStateHandle[REQUEST_PICK_KIND] = request.pickKind
}

/** The request the Connections tab in this entry has not applied yet, if any. */
fun NavBackStackEntry.pendingConnectionsRequest(): ConnectionsRequest? {
    val filter = savedStateHandle.get<String>(REQUEST_FILTER)
    val pickKind = savedStateHandle.get<Boolean>(REQUEST_PICK_KIND) == true
    if (filter == null && !pickKind) return null
    return ConnectionsRequest(filter?.let { name -> KindFilter.entries.firstOrNull { it.name == name } }, pickKind)
}

/** Details for a connection whose protocol has no session screen yet. */
@Serializable
data class ConnectionDetailDestination(val connectionId: String)

fun NavController.navigateToConnectionDetail(id: ConnectionId) = navigate(ConnectionDetailDestination(id.value)) { launchSingleTop = true }

@Serializable
data class ConnectionEditorDestination(val connectionId: String? = null, val kind: String = ConnectionKind.SSH.name)

fun NavController.navigateToConnectionEditor(id: ConnectionId?, kind: ConnectionKind = ConnectionKind.SSH) =
    navigate(ConnectionEditorDestination(id?.value, kind.name))

fun NavGraphBuilder.connectionsGraph(
    navController: NavController,
    onConnect: (Connection) -> Unit,
    onHome: () -> Unit,
) {
    composable<ConnectionsDestination> { entry ->
        val handle = entry.savedStateHandle
        // Observed so a request made while the tab is already showing applies too.
        val filter by handle.getStateFlow<String?>(REQUEST_FILTER, null).collectAsStateWithLifecycle()
        val pickKind by handle.getStateFlow(REQUEST_PICK_KIND, false).collectAsStateWithLifecycle()
        ConnectionsRoute(
            initialFilter = KindFilter.ALL,
            request = remember(filter, pickKind) { entry.pendingConnectionsRequest() },
            onRequestHandled = {
                handle[REQUEST_FILTER] = null
                handle[REQUEST_PICK_KIND] = false
            },
            onConnect = onConnect,
            onEdit = { navController.navigateToConnectionEditor(it) },
            onCreate = { navController.navigateToConnectionEditor(null, it) },
        )
    }
    dialog<ConnectionDetailDestination> { entry ->
        val route = entry.toRoute<ConnectionDetailDestination>()
        val id = ConnectionId(route.connectionId)
        ConnectionDetailCard(
            connectionId = id,
            onEdit = {
                navController.popBackStack()
                navController.navigateToConnectionEditor(id)
            },
            onDismiss = { navController.popBackStack() },
            onConnect = { connection ->
                if (connection.kind == ConnectionKind.DATABASE) {
                    navController.popBackStack()
                    navController.navigateToDatabase(connection.id)
                }
            },
        )
    }
    composable<ConnectionEditorDestination> { entry ->
        val route = entry.toRoute<ConnectionEditorDestination>()
        ConnectionEditorRoute(
            args = EditorArgs(route.connectionId?.let(::ConnectionId), ConnectionKind.valueOf(route.kind)),
            onDone = { navController.popBackStack() },
            onHome = onHome,
            // A new connection is a task on top (modal motion, closes with ✕); editing one is a step deeper.
            closeIcon = route.connectionId == null,
        )
    }
    databaseSessionGraph(
        onBack = { navController.popBackStack() },
        onEdit = { id -> navController.navigateToConnectionEditor(id, ConnectionKind.DATABASE) },
    )
}
