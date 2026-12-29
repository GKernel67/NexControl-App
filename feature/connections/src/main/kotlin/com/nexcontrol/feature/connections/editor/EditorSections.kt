package com.nexcontrol.feature.connections.editor

import android.content.ClipData
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.Credential
import com.nexcontrol.core.model.CredentialKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.EngineSupport
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.WebConfig
import com.nexcontrol.core.model.IotHubType
import com.nexcontrol.core.model.RdpAudioMode
import com.nexcontrol.core.model.RdpCodec
import com.nexcontrol.core.model.RdpColorDepth
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.core.model.RdpOrientation
import com.nexcontrol.core.model.RdpResolution
import com.nexcontrol.core.model.RdpSecurity
import com.nexcontrol.core.model.SshConfig
import com.nexcontrol.core.model.SslMode
import com.nexcontrol.core.model.TerminalColorSchemeIds
import com.nexcontrol.core.model.TerminalPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import com.nexcontrol.core.ui.components.CheckboxRow
import com.nexcontrol.core.ui.components.ChoiceChips
import com.nexcontrol.core.ui.components.ChoiceSegmented
import com.nexcontrol.core.ui.components.NexDropdownMenu
import com.nexcontrol.core.ui.components.SliderField
import com.nexcontrol.core.ui.components.OptionSelector
import com.nexcontrol.core.ui.components.RemovableChip
import com.nexcontrol.core.ui.components.SecretField
import com.nexcontrol.core.ui.components.SwitchRow
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.connections.R
import kotlinx.coroutines.launch
import kotlin.math.abs

private typealias ConfigEdit = ((ConnectionConfig) -> ConnectionConfig) -> Unit
private typealias FormEdit = ((EditorForm) -> EditorForm) -> Unit

@Composable
internal fun DatabaseEngineField(
    db: DatabaseConfig,
    errors: Set<FieldError>,
    onEdit: FormEdit,
    onConfig: ConfigEdit,
    onImportSqlite: (Uri) -> Unit,
) {
    OptionSelector(
        label = stringResource(R.string.field_engine),
        options = DatabaseEngine.entries,
        selected = db.engine,
        optionLabel = { if (it.support == EngineSupport.SUPPORTED) it.displayName else stringResource(R.string.engine_planned, it.displayName) },
        optionEnabled = { it.support == EngineSupport.SUPPORTED },
        supportingText = if (FieldError.ENGINE_UNSUPPORTED in errors) errorText(FieldError.ENGINE_UNSUPPORTED) else null,
        onSelect = { engine ->
            onEdit { form ->
                val old = form.config as DatabaseConfig
                form.copy(
                    config = old.copy(engine = engine, port = engine.defaultPort),
                    portText = if (engine.usesNetwork) engine.defaultPort.toString() else "",
                )
            }
        },
    )
    if (!db.engine.usesNetwork) {
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportSqlite) }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Outlined.FileOpen, contentDescription = null)
                    Text(stringResource(R.string.sqlite_choose), Modifier.padding(start = Spacing.sm))
                }
                Text(
                    db.filePath.substringAfterLast('/').ifBlank { stringResource(R.string.field_sqlite_file) },
                    style = CodeTextStyle,
                    modifier = Modifier.weight(1f),
                )
            }
            if (FieldError.FILE_REQUIRED in errors) {
                Text(errorText(FieldError.FILE_REQUIRED), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.sqlite_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun HubBasicFields(hub: IotHubConfig, onEdit: FormEdit, onConfig: ConfigEdit) {
    ChoiceSegmented(
        label = stringResource(R.string.field_hub_type),
        options = IotHubType.entries,
        selected = hub.provider,
        optionLabel = { it.displayName },
        onSelect = { type ->
            onEdit { form ->
                val current = form.config as IotHubConfig
                // The port follows the hub type unless the user typed their own.
                val portText = if (form.portText == current.provider.defaultPort.toString() || form.portText.isBlank()) {
                    type.defaultPort.toString()
                } else {
                    form.portText
                }
                form.copy(config = current.copy(provider = type, useTls = type.defaultTls), portText = portText)
            }
        },
    )
    if (hub.provider == IotHubType.MQTT_BROKER) UsernameField(hub.username, emptySet(), onConfig)
}

@Composable
internal fun AuthenticationSection(
    form: EditorForm,
    errors: Set<FieldError>,
    credentials: List<Credential>,
    onEdit: FormEdit,
    onGenerateKey: () -> Unit,
    onImportKey: (Uri) -> Unit,
    onDone: () -> Unit = {},
) {
    SectionTitle(stringResource(R.string.editor_authentication))
    if (form.kind == ConnectionKind.SSH) {
        ChoiceSegmented(
            label = null,
            options = SshAuthType.entries.toList(),
            selected = form.sshAuthType,
            optionLabel = {
                stringResource(
                    when (it) {
                        SshAuthType.PASSWORD -> R.string.auth_password
                        SshAuthType.PUBLIC_KEY -> R.string.auth_key_short
                        SshAuthType.KEYBOARD_INTERACTIVE -> R.string.auth_interactive_short
                    },
                )
            },
            onSelect = { type ->
                onEdit {
                    it.copy(
                        sshAuthType = type,
                        credential = when (type) {
                            SshAuthType.PASSWORD -> CredentialChoice.NewPassword()
                            SshAuthType.PUBLIC_KEY -> CredentialChoice.NewKey()
                            SshAuthType.KEYBOARD_INTERACTIVE -> CredentialChoice.None
                        },
                    )
                }
            },
        )
        when (form.sshAuthType) {
            SshAuthType.PASSWORD -> PasswordCredential(form, credentials, CredentialKind.PASSWORD, R.string.field_password, onEdit, onDone)
            SshAuthType.PUBLIC_KEY -> KeyCredential(form, errors, credentials, onEdit, onGenerateKey, onImportKey)
            SshAuthType.KEYBOARD_INTERACTIVE -> Text(
                stringResource(R.string.auth_interactive),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        val isToken = (form.config as? IotHubConfig)?.provider == IotHubType.HOME_ASSISTANT
        PasswordCredential(
            form,
            credentials,
            if (isToken) CredentialKind.TOKEN else CredentialKind.PASSWORD,
            if (isToken) R.string.field_token else R.string.field_password,
            onEdit,
            onDone,
        )
    }
}

/**
 * Password (or token): the field is shown by default; a checkbox switches to "ask every time" /
 * "no password", and saved credentials can be picked from a menu when any exist.
 */
@Composable
private fun PasswordCredential(
    form: EditorForm,
    credentials: List<Credential>,
    kind: CredentialKind,
    labelRes: Int,
    onEdit: FormEdit,
    onDone: () -> Unit,
) {
    val saved = credentials.filter { it.kind == kind }
    val current = form.credential
    val asks = form.kind == ConnectionKind.SSH || form.kind == ConnectionKind.RDP
    val skipLabel = stringResource(if (asks) R.string.cred_ask_check else R.string.cred_none_check)
    if (current !is CredentialChoice.Saved) {
        CheckboxRow(
            title = skipLabel,
            checked = current is CredentialChoice.None,
            onCheckedChange = { checked ->
                onEdit { it.copy(credential = if (checked) CredentialChoice.None else CredentialChoice.NewPassword()) }
            },
        )
    }
    when (current) {
        is CredentialChoice.NewPassword -> SecretField(
            value = current.password,
            onValueChange = { v -> onEdit { it.copy(credential = CredentialChoice.NewPassword(v)) } },
            label = stringResource(labelRes),
            supportingText = stringResource(R.string.cred_stored_securely),
            imeAction = ImeAction.Done,
            onDone = onDone,
        )
        is CredentialChoice.Saved -> SavedChip(
            label = stringResource(R.string.cred_saved, saved.firstOrNull { it.id == current.id }?.label ?: "•••"),
            onRemove = { onEdit { it.copy(credential = CredentialChoice.NewPassword()) } },
        )
        else -> Unit
    }
    if (saved.isNotEmpty() && current !is CredentialChoice.Saved) {
        SavedPicker(
            title = stringResource(R.string.cred_use_saved),
            items = saved.map { it.id to it.label },
            onPick = { id -> onEdit { it.copy(credential = CredentialChoice.Saved(id)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedChip(label: String, onRemove: () -> Unit) {
    RemovableChip(label = label, onRemove = onRemove, leadingIcon = Icons.Outlined.Lock)
}

@Composable
private fun <T> SavedPicker(title: String, items: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(title) }
        NexDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onPick(id)
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyCredential(
    form: EditorForm,
    errors: Set<FieldError>,
    credentials: List<Credential>,
    onEdit: FormEdit,
    onGenerateKey: () -> Unit,
    onImportKey: (Uri) -> Unit,
) {
    val keys = credentials.filter { it.kind == CredentialKind.PRIVATE_KEY }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportKey) }
    val current = form.credential
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FilterChip(
            selected = current is CredentialChoice.NewKey,
            onClick = { onEdit { it.copy(credential = CredentialChoice.NewKey()) } },
            label = { Text(stringResource(R.string.cred_paste)) },
            leadingIcon = { Icon(Icons.Outlined.ContentPaste, contentDescription = null) },
        )
        AssistChip(
            onClick = { picker.launch(arrayOf("*/*")) },
            label = { Text(stringResource(R.string.cred_import_file)) },
            leadingIcon = { Icon(Icons.Outlined.FileOpen, contentDescription = null) },
        )
        FilterChip(
            selected = current is CredentialChoice.GeneratedKeyChoice,
            onClick = onGenerateKey,
            label = { Text(stringResource(R.string.cred_generate_key)) },
            leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
        )
    }
    if (keys.isNotEmpty() && current !is CredentialChoice.Saved) {
        SavedPicker(
            title = stringResource(R.string.cred_use_saved_key),
            items = keys.map { it.id to it.label },
            onPick = { id -> onEdit { it.copy(credential = CredentialChoice.Saved(id)) } },
        )
    }
    val keyError = listOf(FieldError.KEY_REQUIRED, FieldError.KEY_INVALID, FieldError.KEY_PASSPHRASE).firstOrNull { it in errors }
    when (current) {
        is CredentialChoice.NewKey -> {
            var hasPassphrase by rememberSaveable { mutableStateOf(current.passphrase.isNotEmpty()) }
            SecretField(
                value = current.privateKey,
                onValueChange = { v -> onEdit { it.copy(credential = current.copy(privateKey = v)) } },
                label = stringResource(R.string.field_private_key),
                supportingText = keyError?.let { errorText(it) } ?: stringResource(R.string.field_private_key_hint),
                isError = keyError != null,
                singleLine = false,
                minLines = 3,
            )
            CheckboxRow(
                title = stringResource(R.string.cred_has_passphrase),
                checked = hasPassphrase,
                onCheckedChange = { checked ->
                    hasPassphrase = checked
                    if (!checked) onEdit { it.copy(credential = current.copy(passphrase = "")) }
                },
            )
            if (hasPassphrase) {
                SecretField(
                    value = current.passphrase,
                    onValueChange = { v -> onEdit { it.copy(credential = current.copy(passphrase = v)) } },
                    label = stringResource(R.string.field_passphrase),
                    isError = FieldError.KEY_PASSPHRASE in errors,
                )
            }
        }
        is CredentialChoice.GeneratedKeyChoice -> PublicKeyCard(current.key.publicKeyLine)
        is CredentialChoice.Saved -> {
            SavedChip(
                label = stringResource(R.string.cred_saved, keys.firstOrNull { it.id == current.id }?.label ?: "•••"),
                onRemove = { onEdit { it.copy(credential = CredentialChoice.NewKey()) } },
            )
            keys.firstOrNull { it.id == current.id }?.publicInfo?.takeIf(String::isNotBlank)?.let { PublicKeyCard(it) }
        }
        else -> Unit
    }
}

@Composable
private fun PublicKeyCard(publicKey: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Icon(Icons.Outlined.Lock, contentDescription = null)
                Text(stringResource(R.string.cred_public_key), style = MaterialTheme.typography.labelLarge)
            }
            Text(publicKey, style = CodeTextStyle, maxLines = 4)
            TextButton(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("public key", publicKey))) }
            }) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                Text(stringResource(R.string.cred_copy_public), Modifier.padding(start = Spacing.sm))
            }
        }
    }
}

@Composable
internal fun SshAdvanced(c: SshConfig, onConfig: ConfigEdit) {
    fun term(transform: (TerminalPreferences) -> TerminalPreferences) = onConfig { val s = it as SshConfig; s.copy(terminal = transform(s.terminal)) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        ChoiceChips(
            label = stringResource(R.string.field_keepalive),
            options = listOf(0, 15, 30, 60, 120),
            selected = c.keepAliveSeconds,
            optionLabel = { if (it == 0) stringResource(R.string.off) else stringResource(R.string.seconds, it) },
            onSelect = { v -> onConfig { (it as SshConfig).copy(keepAliveSeconds = v) } },
        )
        ChoiceChips(
            label = stringResource(R.string.field_connect_timeout),
            options = listOf(5, 10, 15, 30, 60),
            selected = c.connectTimeoutSeconds,
            optionLabel = { stringResource(R.string.seconds, it) },
            onSelect = { v -> onConfig { (it as SshConfig).copy(connectTimeoutSeconds = v) } },
        )
        OutlinedTextField(
            value = c.startupCommand,
            onValueChange = { v -> onConfig { (it as SshConfig).copy(startupCommand = v) } },
            label = { Text(stringResource(R.string.field_startup_command)) },
            textStyle = CodeTextStyle,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OptionSelector(
            label = stringResource(R.string.field_terminal_type),
            options = listOf("xterm-256color", "xterm", "vt100", "linux"),
            selected = c.terminal.terminalType,
            optionLabel = { it },
            onSelect = { v -> term { it.copy(terminalType = v) } },
        )
        SliderField(
            label = stringResource(R.string.field_font_size),
            values = FONT_SIZES,
            selected = c.terminal.fontSizeSp,
            valueLabel = { stringResource(R.string.sp, it) },
            onSelect = { v -> term { it.copy(fontSizeSp = v) } },
        )
        OptionSelector(
            label = stringResource(R.string.field_color_scheme),
            options = TerminalColorSchemeIds.all,
            selected = c.terminal.colorScheme,
            optionLabel = { it.replace('-', ' ').replaceFirstChar(Char::uppercase) },
            onSelect = { v -> term { it.copy(colorScheme = v) } },
        )
        ChoiceChips(
            label = stringResource(R.string.field_scrollback),
            options = listOf(1_000, 5_000, 10_000, 20_000, TerminalPreferences.MAX_SCROLLBACK),
            selected = c.terminal.scrollbackLines,
            optionLabel = { stringResource(R.string.lines, it) },
            onSelect = { v -> term { it.copy(scrollbackLines = v) } },
        )
        SwitchRow(stringResource(R.string.field_suggestions), c.terminal.suggestionsEnabled, { v -> term { it.copy(suggestionsEnabled = v) } })
        SwitchRow(stringResource(R.string.field_backspace_delete), c.terminal.backspaceSendsDelete, { v -> term { it.copy(backspaceSendsDelete = v) } })
        SwitchRow(stringResource(R.string.field_compression), c.compression, { v -> onConfig { (it as SshConfig).copy(compression = v) } })
    }
}

private val FONT_SIZES = (TerminalPreferences.MIN_FONT_SIZE_SP..20).toList() + listOf(22, 24, 28, 32)

/** Trackpad speed in percent (RdpConfig.cursorSpeed × 100, within its 0.5–3.0 range). */
private val CURSOR_SPEEDS = listOf(50, 75, 100, 125, 150, 200, 250, 300)
private const val PERCENT = 100

@Composable
internal fun RdpAdvanced(c: RdpConfig, onConfig: ConfigEdit) {
    fun rdp(transform: (RdpConfig) -> RdpConfig) = onConfig { transform(it as RdpConfig) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        val resolutions: List<RdpResolution> = listOf(RdpResolution.FitDevice) + RdpResolution.presets
        OptionSelector(
            label = stringResource(R.string.field_resolution),
            options = resolutions,
            selected = c.resolution,
            optionLabel = {
                when (it) {
                    RdpResolution.FitDevice -> stringResource(R.string.resolution_fit)
                    is RdpResolution.Fixed -> stringResource(R.string.resolution_fixed, it.width, it.height)
                }
            },
            onSelect = { v -> rdp { it.copy(resolution = v) } },
        )
        ChoiceChips(
            label = stringResource(R.string.field_color_depth),
            options = RdpColorDepth.entries.toList(),
            selected = c.colorDepth,
            optionLabel = { stringResource(R.string.bpp, it.bitsPerPixel) },
            onSelect = { v -> rdp { it.copy(colorDepth = v) } },
        )
        ChoiceSegmented(
            label = stringResource(R.string.field_security),
            options = RdpSecurity.entries.toList(),
            selected = c.security,
            optionLabel = {
                stringResource(
                    when (it) {
                        RdpSecurity.NEGOTIATE -> R.string.security_negotiate
                        RdpSecurity.NLA -> R.string.security_nla
                        RdpSecurity.TLS -> R.string.security_tls
                    },
                )
            },
            onSelect = { v -> rdp { it.copy(security = v) } },
        )
        ChoiceSegmented(
            label = stringResource(R.string.field_input_mode),
            options = RdpInputMode.entries.toList(),
            selected = c.defaultInputMode,
            optionLabel = { stringResource(if (it == RdpInputMode.TOUCH) R.string.input_touch else R.string.input_mouse) },
            onSelect = { v -> rdp { it.copy(defaultInputMode = v) } },
        )
        SliderField(
            label = stringResource(R.string.field_cursor_speed),
            values = CURSOR_SPEEDS,
            selected = CURSOR_SPEEDS.minBy { abs(it - c.cursorSpeed * PERCENT) },
            valueLabel = { stringResource(R.string.percent, it) },
            onSelect = { v -> rdp { it.copy(cursorSpeed = v / PERCENT.toFloat()) } },
        )
        SwitchRow(
            title = stringResource(R.string.field_natural_scrolling),
            checked = c.naturalScrolling,
            onCheckedChange = { v -> rdp { it.copy(naturalScrolling = v) } },
            description = stringResource(R.string.field_natural_scrolling_desc),
        )
        ChoiceSegmented(
            label = stringResource(R.string.field_orientation),
            options = RdpOrientation.entries.toList(),
            selected = c.orientation,
            optionLabel = {
                stringResource(
                    when (it) {
                        RdpOrientation.AUTO -> R.string.orientation_auto
                        RdpOrientation.PORTRAIT -> R.string.orientation_portrait
                        RdpOrientation.LANDSCAPE -> R.string.orientation_landscape
                    },
                )
            },
            onSelect = { v -> rdp { it.copy(orientation = v) } },
        )
        ChoiceChips(
            label = stringResource(R.string.field_codec),
            options = RdpCodec.entries.toList(),
            selected = c.codec,
            optionLabel = {
                stringResource(
                    when (it) {
                        RdpCodec.AUTO -> R.string.codec_auto
                        RdpCodec.H264 -> R.string.codec_h264
                        RdpCodec.REMOTEFX -> R.string.codec_remotefx
                        RdpCodec.BITMAP -> R.string.codec_bitmap
                    },
                )
            },
            onSelect = { v -> rdp { it.copy(codec = v) } },
        )
        Text(stringResource(R.string.field_codec_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChoiceSegmented(
            label = stringResource(R.string.field_audio),
            options = RdpAudioMode.entries.toList(),
            selected = c.audio,
            optionLabel = { stringResource(if (it == RdpAudioMode.OFF) R.string.audio_off else R.string.audio_server) },
            onSelect = { v -> rdp { it.copy(audio = v) } },
        )
        ChoiceChips(
            label = stringResource(R.string.field_connect_timeout),
            options = listOf(10, 20, 30, 60),
            selected = c.connectTimeoutSeconds,
            optionLabel = { stringResource(R.string.seconds, it) },
            onSelect = { v -> rdp { it.copy(connectTimeoutSeconds = v) } },
        )
        SwitchRow(stringResource(R.string.field_clipboard), c.clipboard, { v -> rdp { it.copy(clipboard = v) } })
        SwitchRow(
            title = stringResource(R.string.field_drive_redirection),
            checked = false,
            onCheckedChange = {},
            enabled = false,
            description = stringResource(R.string.field_drive_redirection_planned),
        )
        SectionTitle(stringResource(R.string.field_performance))
        val p = c.performance
        SwitchRow(stringResource(R.string.field_wallpaper), p.wallpaper, { v -> rdp { it.copy(performance = p.copy(wallpaper = v)) } })
        SwitchRow(stringResource(R.string.field_themes), p.themes, { v -> rdp { it.copy(performance = p.copy(themes = v)) } })
        SwitchRow(stringResource(R.string.field_font_smoothing), p.fontSmoothing, { v -> rdp { it.copy(performance = p.copy(fontSmoothing = v)) } })
        SwitchRow(stringResource(R.string.field_full_window_drag), p.fullWindowDrag, { v -> rdp { it.copy(performance = p.copy(fullWindowDrag = v)) } })
        SwitchRow(stringResource(R.string.field_menu_animations), p.menuAnimations, { v -> rdp { it.copy(performance = p.copy(menuAnimations = v)) } })
        SwitchRow(stringResource(R.string.field_desktop_composition), p.desktopComposition, { v -> rdp { it.copy(performance = p.copy(desktopComposition = v)) } })
    }
}

@Composable
internal fun DatabaseAdvanced(c: DatabaseConfig, onConfig: ConfigEdit) {
    fun db(transform: (DatabaseConfig) -> DatabaseConfig) = onConfig { transform(it as DatabaseConfig) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        if (c.engine.usesNetwork) {
            ChoiceChips(
                label = stringResource(R.string.field_ssl_mode),
                options = SslMode.entries.toList(),
                selected = c.sslMode,
                optionLabel = {
                    stringResource(
                        when (it) {
                            SslMode.DISABLE -> R.string.ssl_disable
                            SslMode.REQUIRE -> R.string.ssl_require
                            SslMode.VERIFY_CA -> R.string.ssl_verify_ca
                            SslMode.VERIFY_FULL -> R.string.ssl_verify_full
                        },
                    )
                },
                onSelect = { v -> db { it.copy(sslMode = v) } },
            )
            if (c.sslMode == SslMode.REQUIRE) {
                Text(stringResource(R.string.ssl_require_warning), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (c.sslMode == SslMode.VERIFY_CA || c.sslMode == SslMode.VERIFY_FULL) {
                OutlinedTextField(
                    value = c.caCertificatePem.orEmpty(),
                    onValueChange = { v -> db { it.copy(caCertificatePem = v.ifBlank { null }) } },
                    label = { Text(stringResource(R.string.field_ca_cert)) },
                    textStyle = CodeTextStyle,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ChoiceChips(
                label = stringResource(R.string.field_connect_timeout),
                options = listOf(5, 10, 15, 30, 60),
                selected = c.connectTimeoutSeconds,
                optionLabel = { stringResource(R.string.seconds, it) },
                onSelect = { v -> db { it.copy(connectTimeoutSeconds = v) } },
            )
        }
        ChoiceChips(
            label = stringResource(R.string.field_query_timeout),
            options = listOf(10, 30, 60, 120, 300, 600),
            selected = c.queryTimeoutSeconds,
            optionLabel = { stringResource(R.string.seconds, it) },
            onSelect = { v -> db { it.copy(queryTimeoutSeconds = v) } },
        )
        if (c.engine == DatabaseEngine.REDIS) {
            OptionSelector(
                label = stringResource(R.string.field_redis_db),
                options = (0..15).toList(),
                selected = c.redisDatabaseIndex,
                optionLabel = { it.toString() },
                onSelect = { v -> db { it.copy(redisDatabaseIndex = v) } },
            )
        }
        SwitchRow(stringResource(R.string.field_safe_mode), c.safeMode, { v -> db { it.copy(safeMode = v) } }, description = stringResource(R.string.field_safe_mode_desc))
        SwitchRow(stringResource(R.string.field_read_only), c.readOnly, { v -> db { it.copy(readOnly = v) } }, description = stringResource(R.string.field_read_only_desc))
    }
}

@Composable
internal fun HubAdvanced(c: IotHubConfig, onConfig: ConfigEdit) {
    fun hub(transform: (IotHubConfig) -> IotHubConfig) = onConfig { transform(it as IotHubConfig) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SwitchRow(stringResource(R.string.field_use_tls), c.useTls, { v -> hub { it.copy(useTls = v) } })
        if (c.provider == IotHubType.MQTT_BROKER) {
            OutlinedTextField(
                value = c.clientId,
                onValueChange = { v -> hub { it.copy(clientId = v.take(MAX_CLIENT_ID)) } },
                label = { Text(stringResource(R.string.field_client_id)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            ChoiceChips(
                label = stringResource(R.string.field_keepalive),
                options = listOf(15, 30, 60, 120, 300),
                selected = c.keepAliveSeconds,
                optionLabel = { stringResource(R.string.seconds, it) },
                onSelect = { v -> hub { it.copy(keepAliveSeconds = v) } },
            )
        }
        if (!c.useTls) {
            SwitchRow(
                title = stringResource(R.string.field_allow_insecure),
                checked = c.allowInsecureRemote,
                onCheckedChange = { v -> hub { it.copy(allowInsecureRemote = v) } },
                description = stringResource(R.string.field_allow_insecure_desc),
            )
        }
    }
}

@Composable
internal fun WebAdvanced(c: WebConfig, onConfig: ConfigEdit) {
    fun web(transform: (WebConfig) -> WebConfig) = onConfig { transform(it as WebConfig) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SwitchRow(stringResource(R.string.field_javascript), c.javaScriptEnabled, { v -> web { it.copy(javaScriptEnabled = v) } })
        SwitchRow(stringResource(R.string.field_desktop_site), c.desktopSite, { v -> web { it.copy(desktopSite = v) } })
        if (c.isCleartext) {
            SwitchRow(
                title = stringResource(R.string.field_allow_insecure),
                checked = c.allowInsecureRemote,
                onCheckedChange = { v -> web { it.copy(allowInsecureRemote = v) } },
                description = stringResource(R.string.field_allow_insecure_desc),
            )
        }
    }
}

private const val MAX_CLIENT_ID = 64
