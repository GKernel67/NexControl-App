package com.nexcontrol.feature.iot

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.feature.iot.devices.DevicesRoute
import com.nexcontrol.feature.iot.hub.HubRoute
import kotlinx.serialization.Serializable

/** A Home Assistant hub; [entityId] opens that entity's details right away (from the device list). */
@Serializable
data class IotHubDestination(val connectionId: String, val entityId: String? = null)

/** Every imported device, by room. */
@Serializable
data object DevicesDestination

fun NavController.navigateToIotHub(connectionId: ConnectionId, entityId: String? = null) =
    navigate(IotHubDestination(connectionId.value, entityId)) { launchSingleTop = true }

fun NavController.navigateToDevices() = navigate(DevicesDestination) { launchSingleTop = true }

fun NavGraphBuilder.iotGraph(
    navController: NavController,
    onHome: () -> Unit,
    onEditHub: (ConnectionId) -> Unit,
    onAddHub: () -> Unit,
    onOpenDashboard: (ConnectionId) -> Unit,
) {
    composable<IotHubDestination> { entry ->
        val route = entry.toRoute<IotHubDestination>()
        val id = ConnectionId(route.connectionId)
        HubRoute(
            connectionId = id,
            initialEntityId = route.entityId,
            onBack = { navController.popBackStack() },
            onHome = onHome,
            onEditHub = { onEditHub(id) },
            onOpenDashboard = { onOpenDashboard(id) },
        )
    }
    composable<DevicesDestination> {
        DevicesRoute(
            onBack = { navController.popBackStack() },
            onOpenHub = { id, entityId -> navController.navigateToIotHub(id, entityId) },
            onAddHub = onAddHub,
        )
    }
}
