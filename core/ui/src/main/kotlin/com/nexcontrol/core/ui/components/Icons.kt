package com.nexcontrol.core.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.DeviceType
import com.nexcontrol.core.ui.R

val ConnectionKind.icon: ImageVector
    get() = when (this) {
        ConnectionKind.SSH -> Icons.Outlined.Terminal
        ConnectionKind.RDP -> Icons.Outlined.DesktopWindows
        ConnectionKind.DATABASE -> Icons.Outlined.Storage
        ConnectionKind.IOT_HUB -> Icons.Outlined.Hub
        ConnectionKind.WEB -> Icons.Outlined.Language
    }

@Composable
fun ConnectionKind.label(): String = stringResource(
    when (this) {
        ConnectionKind.SSH -> R.string.kind_ssh
        ConnectionKind.RDP -> R.string.kind_rdp
        ConnectionKind.DATABASE -> R.string.kind_database
        ConnectionKind.IOT_HUB -> R.string.kind_iot_hub
        ConnectionKind.WEB -> R.string.kind_web
    },
)

val DeviceType.icon: ImageVector
    get() = when (this) {
        DeviceType.LIGHT -> Icons.Outlined.Lightbulb
        DeviceType.PLUG -> Icons.Outlined.Power
        DeviceType.SWITCH -> Icons.Outlined.ToggleOn
        DeviceType.FAN -> Icons.Outlined.Air
        DeviceType.SENSOR -> Icons.Outlined.Sensors
        DeviceType.THERMOSTAT -> Icons.Outlined.Thermostat
        DeviceType.COMPUTER -> Icons.Outlined.Computer
        DeviceType.OTHER -> Icons.Outlined.Devices
    }
