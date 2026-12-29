package com.nexcontrol.app.navigation

import android.content.Intent
import androidx.navigation.NavController
import com.nexcontrol.feature.connections.list.ConnectionsRequest
import com.nexcontrol.feature.connections.list.KindFilter
import com.nexcontrol.feature.iot.navigateToDevices
import com.nexcontrol.feature.ssh.navigateToSsh

/** Handles launcher shortcuts (`res/xml/shortcuts.xml`): tab targets switch tabs, the SSH hub and Devices are pushed. */
object ShortcutRouter {
    const val ACTION_SHORTCUT = "com.nexcontrol.action.SHORTCUT"
    const val EXTRA_TARGET = "target"

    fun route(intent: Intent, navController: NavController) {
        if (intent.action != ACTION_SHORTCUT) return
        when (intent.getStringExtra(EXTRA_TARGET)) {
            "ssh" -> navController.navigateToSsh(null)
            "rdp" -> navController.openTab(TopLevel.CONNECTIONS, ConnectionsRequest(filter = KindFilter.RDP))
            "sql" -> navController.openTab(TopLevel.DATABASES)
            "devices" -> navController.navigateToDevices()
            "add" -> navController.openTab(TopLevel.CONNECTIONS, ConnectionsRequest(pickKind = true))
        }
    }
}
