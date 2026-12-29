package com.nexcontrol.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.domain.VaultProtection
import com.nexcontrol.core.model.AppSettings
import com.nexcontrol.core.model.NotificationCategory
import com.nexcontrol.core.model.ThemeMode
import com.nexcontrol.core.model.ThemePalette
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.ConstrainedContent
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.ChoiceCards
import com.nexcontrol.core.ui.components.PaletteChoice
import com.nexcontrol.core.ui.components.SectionHeader
import com.nexcontrol.core.ui.components.SwitchRow
import com.nexcontrol.core.ui.components.ThemeModeSwatch
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.settings.security.AppLockCard
import com.nexcontrol.feature.settings.security.AppLockCardActions
import com.nexcontrol.feature.settings.security.AppLockCardState
import com.nexcontrol.feature.settings.security.UnlockGuardDialog
import com.nexcontrol.feature.settings.security.UnlockMethod
import com.nexcontrol.feature.settings.security.rememberBiometricEnrollment
import com.nexcontrol.feature.settings.security.rememberUnlockGuard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    onSetupPin: () -> Unit,
    onOpenCredentials: () -> Unit,
    onOpenKnownHosts: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenLicenses: () -> Unit,
    appVersion: String,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val vault by viewModel.vault.collectAsStateWithLifecycle()
    val hasPin by viewModel.hasPin.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshPin() }
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            // Settings is a top-level tab on every layout: there is nothing to go back to from here.
            TopAppBar(title = { Text(stringResource(R.string.settings_title)) })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val s = settings
        if (s == null) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        ConstrainedContent(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
                AppearanceSection(s, viewModel::update)
                SecuritySection(s, vault, hasPin, viewModel, onSetupPin)
                TerminalSection(s, viewModel, snackbar)
                SectionHeader(stringResource(R.string.settings_database))
                Column(Modifier.padding(horizontal = Spacing.lg)) {
                    SwitchRow(
                        stringResource(R.string.settings_safe_mode),
                        s.sqlSafeModeDefault,
                        { v -> viewModel.update { it.copy(sqlSafeModeDefault = v) } },
                        description = stringResource(R.string.settings_safe_mode_desc),
                    )
                }
                NotificationsSection(s, viewModel::update)
                SectionHeader(stringResource(R.string.settings_data))
                NavRow(Icons.Outlined.Key, stringResource(R.string.settings_credentials), stringResource(R.string.settings_credentials_desc), onOpenCredentials)
                NavRow(Icons.Outlined.VerifiedUser, stringResource(R.string.settings_known_hosts), stringResource(R.string.settings_known_hosts_desc), onOpenKnownHosts)
                NavRow(Icons.Outlined.Backup, stringResource(R.string.settings_backup), stringResource(R.string.settings_backup_desc), onOpenBackup)
                NavRow(Icons.Outlined.BugReport, stringResource(R.string.settings_diagnostics), stringResource(R.string.settings_diagnostics_desc), onOpenDiagnostics)
                Column(Modifier.padding(horizontal = Spacing.lg)) {
                    SwitchRow(
                        stringResource(R.string.settings_advanced),
                        s.showAdvancedSettings,
                        { v -> viewModel.update { it.copy(showAdvancedSettings = v) } },
                        description = stringResource(R.string.settings_advanced_desc),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
                SectionHeader(stringResource(R.string.settings_about))
                Column(Modifier.padding(horizontal = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(R.string.settings_version, appVersion), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.settings_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NavRow(Icons.Outlined.Info, stringResource(R.string.settings_licenses), null, onOpenLicenses)
            }
        }
    }
}

@Composable
private fun AppearanceSection(s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    SectionHeader(stringResource(R.string.settings_appearance))
    Column(Modifier.padding(horizontal = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        ChoiceCards(
            label = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selected = s.themeMode,
            preview = { ThemeModeSwatch(it) },
            optionLabel = {
                stringResource(
                    when (it) {
                        ThemeMode.SYSTEM -> R.string.theme_system
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                        ThemeMode.AMOLED -> R.string.theme_amoled
                    },
                )
            },
            onSelect = { mode -> update { it.copy(themeMode = mode) } },
        )
        PaletteChoice(
            label = stringResource(R.string.settings_palette),
            options = ThemePalette.entries,
            selected = s.themePalette,
            optionLabel = {
                stringResource(when (it) {
                    ThemePalette.BLUE -> R.string.palette_blue
                    ThemePalette.AMBER -> R.string.palette_amber
                    ThemePalette.GREEN -> R.string.palette_green
                    ThemePalette.VIOLET -> R.string.palette_violet
                })
            },
            onSelect = { palette -> update { it.copy(themePalette = palette) } },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(stringResource(R.string.settings_dynamic_color), s.dynamicColor, { v -> update { it.copy(dynamicColor = v) } })
        }
        SwitchRow(
            stringResource(R.string.settings_reduced_motion),
            s.reducedMotion,
            { v -> update { it.copy(reducedMotion = v) } },
            description = stringResource(R.string.settings_reduced_motion_desc),
        )
    }
}

@Composable
private fun SecuritySection(s: AppSettings, vault: VaultProtection, hasPin: Boolean, viewModel: SettingsViewModel, onSetupPin: () -> Unit) {
    val activity = LocalActivity.current as? FragmentActivity
    val capability by viewModel.capability.collectAsStateWithLifecycle()
    val biometric by viewModel.biometric.collectAsStateWithLifecycle()
    var confirmDisable by rememberSaveable { mutableStateOf(false) }
    val guard = rememberUnlockGuard()
    // What the device offers can change in system settings (enrolment) while NexControl is in the background.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshCapability()
        onPauseOrDispose { }
    }
    val enrol = rememberBiometricEnrollment(onReturn = viewModel::refreshCapability)
    SectionHeader(stringResource(R.string.settings_security))
    Column(Modifier.padding(horizontal = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        AppLockCard(
            AppLockCardState(s, hasPin, capability, biometric.problem, biometric.busy),
            AppLockCardActions(
                onLockChange = { enable -> if (enable) onSetupPin() else confirmDisable = true },
                onUnlockMethod = { method ->
                    if (method == UnlockMethod.PIN) viewModel.disableBiometrics() else activity?.let(viewModel::enableBiometrics)
                },
                onSetUpBiometrics = enrol,
                onTimeout = { t -> viewModel.update { it.copy(lockTimeout = t) } },
                onRequireUnlockChange = { on ->
                    if (on) {
                        viewModel.update { it.copy(requireUnlockForSensitiveActions = true) }
                    } else {
                        guard.require { viewModel.update { it.copy(requireUnlockForSensitiveActions = false) } }
                    }
                },
                onChangePin = { guard.require(onSetupPin) },
                onLockNow = viewModel::lockNow,
            ),
        )
        SwitchRow(
            stringResource(R.string.settings_secure_screen),
            s.secureScreen,
            { v -> viewModel.update { it.copy(secureScreen = v) } },
            description = stringResource(R.string.settings_secure_screen_desc),
        )
        Row(Modifier.padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(Icons.Outlined.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(stringResource(R.string.settings_vault), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(
                        when (vault) {
                            VaultProtection.STRONGBOX -> R.string.vault_strongbox
                            VaultProtection.TRUSTED_ENVIRONMENT -> R.string.vault_tee
                            VaultProtection.SOFTWARE -> R.string.vault_software
                            VaultProtection.UNKNOWN -> R.string.vault_unknown
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (confirmDisable) {
        ConfirmationDialog(
            title = stringResource(R.string.disable_lock_title),
            message = stringResource(R.string.disable_lock_message),
            confirmLabel = stringResource(R.string.disable_lock_confirm),
            onConfirm = {
                confirmDisable = false
                guard.require { viewModel.disableLock() }
            },
            onDismiss = { confirmDisable = false },
        )
    }
    UnlockGuardDialog(guard)
}

@Composable
private fun TerminalSection(s: AppSettings, viewModel: SettingsViewModel, snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val cleared = stringResource(R.string.settings_history_cleared)
    val undo = stringResource(com.nexcontrol.core.ui.R.string.ui_undo)
    var clearing by rememberSaveable { mutableStateOf(false) }
    SectionHeader(stringResource(R.string.settings_terminal))
    Column(Modifier.padding(horizontal = Spacing.lg)) {
        SwitchRow(
            stringResource(R.string.settings_suggestions),
            s.commandSuggestions,
            { v -> viewModel.update { it.copy(commandSuggestions = v) } },
            description = stringResource(R.string.settings_suggestions_desc),
        )
        SwitchRow(
            stringResource(R.string.settings_suggestions_history),
            s.suggestionsFromHistory,
            { v -> viewModel.update { it.copy(suggestionsFromHistory = v) } },
            enabled = s.commandSuggestions,
            description = stringResource(R.string.settings_suggestions_history_desc),
        )
        // Clearing is offered back for a few seconds: the history is only deleted once the snackbar goes away.
        OutlinedButton(
            enabled = !clearing,
            onClick = {
                clearing = true
                scope.launch {
                    var undone = false
                    try {
                        undone = snackbar.showSnackbar(cleared, actionLabel = undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
                    } finally {
                        if (!undone) viewModel.clearCommandHistory()
                        clearing = false
                    }
                }
            },
        ) { Text(stringResource(R.string.settings_clear_history)) }
    }
}

@Composable
private fun NotificationsSection(s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    SectionHeader(stringResource(R.string.settings_notifications))
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    Column(Modifier.padding(horizontal = Spacing.lg)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            NavRowText(stringResource(R.string.notif_permission), stringResource(R.string.notif_permission_desc)) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        NotificationCategory.entries.forEach { category ->
            SwitchRow(
                title = stringResource(
                    when (category) {
                        NotificationCategory.CONNECTIVITY -> R.string.notif_connectivity
                        NotificationCategory.DATABASE -> R.string.notif_database
                        NotificationCategory.DEVICES -> R.string.notif_devices
                        NotificationCategory.AUTOMATION -> R.string.notif_automation
                        NotificationCategory.SESSIONS -> R.string.notif_sessions
                    },
                ),
                checked = category in s.enabledNotifications,
                onCheckedChange = { on ->
                    update { it.copy(enabledNotifications = if (on) it.enabledNotifications + category else it.enabledNotifications - category) }
                },
            )
        }
    }
}

@Composable
private fun NavRow(icon: ImageVector, title: String, description: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun NavRowText(title: String, description: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = Spacing.sm),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

