package com.nexcontrol.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.ui.graphics.vector.ImageVector
import com.nexcontrol.app.R
import com.nexcontrol.feature.connections.ConnectionsDestination
import com.nexcontrol.feature.home.HomeDestination
import com.nexcontrol.feature.settings.SettingsDestination
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

/** The Databases tab: the connection manager pre-filtered to database connections. */
@Serializable
data object DatabasesDestination

@Serializable
data object OnboardingDestination

enum class TopLevel(
    val route: Any,
    val routeClass: KClass<*>,
    val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    /** Settings is reachable from the Home top bar on phones, so it only shows on rails/drawers. */
    val compactVisible: Boolean = true,
) {
    HOME(HomeDestination, HomeDestination::class, R.string.nav_home, Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    CONNECTIONS(ConnectionsDestination, ConnectionsDestination::class, R.string.nav_connections, Icons.Outlined.Lan, Icons.Filled.Lan),
    DATABASES(DatabasesDestination, DatabasesDestination::class, R.string.nav_databases, Icons.Outlined.Storage, Icons.Filled.Storage),
    SETTINGS(SettingsDestination, SettingsDestination::class, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
    ;

    companion object
}
