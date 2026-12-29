package com.nexcontrol.feature.settings

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.nexcontrol.feature.settings.backup.BackupScreen
import com.nexcontrol.feature.settings.credentials.CredentialsScreen
import com.nexcontrol.feature.settings.diagnostics.DiagnosticsScreen
import com.nexcontrol.feature.settings.security.KnownHostsScreen
import com.nexcontrol.feature.settings.security.PinSetupScreen
import kotlinx.serialization.Serializable

@Serializable data object SettingsDestination
@Serializable data object PinSetupDestination
@Serializable data object CredentialsDestination
@Serializable data object KnownHostsDestination
@Serializable data object BackupDestination
@Serializable data object DiagnosticsDestination
@Serializable data object LicensesDestination

fun NavGraphBuilder.settingsGraph(navController: NavController, appVersion: String) {
    val back: () -> Unit = { navController.popBackStack() }
    composable<SettingsDestination> {
        SettingsRoute(
            onSetupPin = { navController.navigate(PinSetupDestination) },
            onOpenCredentials = { navController.navigate(CredentialsDestination) },
            onOpenKnownHosts = { navController.navigate(KnownHostsDestination) },
            onOpenBackup = { navController.navigate(BackupDestination) },
            onOpenDiagnostics = { navController.navigate(DiagnosticsDestination) },
            onOpenLicenses = { navController.navigate(LicensesDestination) },
            appVersion = appVersion,
        )
    }
    composable<PinSetupDestination> { PinSetupScreen(onDone = back, onBack = back) }
    composable<CredentialsDestination> { CredentialsScreen(onBack = back) }
    composable<KnownHostsDestination> { KnownHostsScreen(onBack = back) }
    composable<BackupDestination> { BackupScreen(onBack = back) }
    composable<DiagnosticsDestination> { DiagnosticsScreen(onBack = back) }
    composable<LicensesDestination> { LicensesScreen(onBack = back) }
}
