package com.nexcontrol.feature.connections.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.model.ConnectionConfig
import com.nexcontrol.core.model.ConnectionEnvironment
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.RdpConfig
import com.nexcontrol.core.model.SshConfig
import com.nexcontrol.core.model.WebConfig
import com.nexcontrol.core.ui.components.ChipInput
import com.nexcontrol.core.ui.components.ChoiceChips
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.ConstrainedContent
import com.nexcontrol.core.ui.components.ErrorPanel
import com.nexcontrol.core.ui.components.ExpandableSection
import com.nexcontrol.core.ui.components.LoadingState
import com.nexcontrol.core.ui.components.NexDropdownMenu
import com.nexcontrol.core.ui.components.OptionSelector
import com.nexcontrol.core.ui.components.environmentColor
import com.nexcontrol.core.ui.components.environmentLabel
import com.nexcontrol.core.ui.components.label
import com.nexcontrol.core.ui.theme.NexTheme
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.connections.R
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * Hosts the editor for a route or a list-detail pane; [onDone] is called after save/delete/back. [closeIcon]
 * shows ✕ instead of ← when the editor is a task on top (a new connection) rather than a step back.
 */
@Composable
fun ConnectionEditorRoute(
    args: EditorArgs,
    onDone: () -> Unit,
    showBack: Boolean = true,
    onHome: (() -> Unit)? = null,
    closeIcon: Boolean = false,
) {
    val viewModel = hiltViewModel<ConnectionEditorViewModel, ConnectionEditorViewModel.Factory>(
        key = "editor-${args.connectionId?.value ?: "new-${args.kind}"}",
    ) { factory -> factory.create(args) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val credentials by viewModel.credentials.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved, state.deleted, state.notFound) {
        if (state.saved || state.deleted || state.notFound) onDone()
    }
    ConnectionEditorScreen(
        state = state,
        folders = folders,
        credentials = credentials,
        showBack = showBack,
        closeIcon = closeIcon,
        onBack = onDone,
        onHome = onHome,
        onEdit = viewModel::edit,
        onConfig = viewModel::updateConfig,
        onSave = viewModel::save,
        onDelete = viewModel::delete,
        onTest = viewModel::testConnection,
        onGenerateKey = viewModel::generateKey,
        onImportKey = viewModel::importKeyFile,
        onImportSqlite = viewModel::importSqliteFile,
    )
}

internal typealias EditorConfigEdit = ((ConnectionConfig) -> ConnectionConfig) -> Unit
internal typealias EditorFormEdit = ((EditorForm) -> EditorForm) -> Unit

/** Focus handles so a failed save can jump to the first invalid field. */
internal class FocusTargets {
    val name = FocusRequester()
    val host = FocusRequester()
    val username = FocusRequester()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ConnectionEditorScreen(
    state: EditorUiState,
    folders: List<Folder>,
    credentials: List<com.nexcontrol.core.model.Credential>,
    showBack: Boolean,
    closeIcon: Boolean = false,
    onBack: () -> Unit,
    onHome: (() -> Unit)? = null,
    onEdit: EditorFormEdit,
    onConfig: EditorConfigEdit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onTest: () -> Unit,
    onGenerateKey: () -> Unit,
    onImportKey: (android.net.Uri) -> Unit,
    onImportSqlite: (android.net.Uri) -> Unit,
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val requestBack = { if (state.dirty) confirmDiscard = true else onBack() }
    BackHandler(enabled = state.dirty, onBack = { confirmDiscard = true })
    val haptics = LocalHapticFeedback.current
    val focus = remember { FocusTargets() }

    // Jump to the first invalid field after a failed save.
    LaunchedEffect(state.errors) {
        val e = state.errors
        when {
            FieldError.NAME_REQUIRED in e -> focus.name
            FieldError.HOST_REQUIRED in e || FieldError.HOST_INVALID in e || FieldError.PORT_INVALID in e -> focus.host
            FieldError.USERNAME_REQUIRED in e -> focus.username
            else -> null
        }?.let { runCatching { it.requestFocus() } }
    }

    val form = state.form
    // Test and Save sit on the keyboard while typing. A short window has no room for that: Save moves to the top.
    val imeVisible = WindowInsets.isImeVisible
    val showActionBar = !(imeVisible && LocalWindowInfo.current.containerDpSize.height < COMPACT_HEIGHT)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (form == null || !form.isNew) {
                            stringResource(R.string.editor_edit_title)
                        } else {
                            stringResource(R.string.editor_new_title, form.kind.label())
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // "New Database connection" is a little too long at full size.
                        autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize),
                    )
                },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = requestBack) {
                            Icon(
                                if (closeIcon) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(
                                    if (closeIcon) com.nexcontrol.core.ui.R.string.ui_close else com.nexcontrol.core.ui.R.string.ui_back,
                                ),
                            )
                        }
                    }
                },
                actions = {
                    if (form != null) {
                        IconToggleButton(
                            checked = form.favorite,
                            onCheckedChange = { v ->
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                onEdit { it.copy(favorite = v) }
                            },
                        ) {
                            Icon(
                                if (form.favorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = stringResource(
                                    if (form.favorite) com.nexcontrol.core.ui.R.string.ui_remove_favorite else com.nexcontrol.core.ui.R.string.ui_add_favorite,
                                ),
                            )
                        }
                    }
                    if (onHome != null) {
                        IconButton(onClick = onHome) {
                            Icon(Icons.Filled.Home, contentDescription = stringResource(com.nexcontrol.core.ui.R.string.ui_home))
                        }
                    }
                    if (!showActionBar) {
                        TextButton(onClick = onSave, enabled = form != null && !state.saving) {
                            Text(stringResource(R.string.editor_save))
                        }
                    }
                    if (form != null && !form.isNew) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(com.nexcontrol.core.ui.R.string.ui_more_options))
                            }
                            NexDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        menuOpen = false
                                        confirmDelete = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (form != null && showActionBar) ActionBar(form, state, imeVisible, onTest, onSave)
        },
    ) { padding ->
        if (state.loading || form == null) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        ConstrainedContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                BasicSection(form, state.errors, focus, onEdit, onConfig, onImportSqlite)
                AuthenticationSection(form, state.errors, credentials, onEdit, onGenerateKey, onImportKey, onDone = onSave)
                OrganisationSection(form, folders, onEdit)
                AdvancedSection(form, onConfig)
            }
        }
    }

    if (confirmDiscard) {
        ConfirmationDialog(
            title = stringResource(R.string.editor_discard_title),
            message = stringResource(R.string.editor_discard_message),
            confirmLabel = stringResource(R.string.editor_discard),
            onConfirm = {
                confirmDiscard = false
                onBack()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
    if (confirmDelete && form != null) {
        ConfirmationDialog(
            title = stringResource(R.string.delete_connection_title, form.name.ifBlank { form.config.host }),
            message = stringResource(R.string.delete_connection_message),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Sticky bottom bar: secondary "Test connection" with inline result, primary "Save". */
/** Test and Save, above the navigation bar or the keyboard, with the test's outcome on a line of its own. */
@Composable
private fun ActionBar(form: EditorForm, state: EditorUiState, imeVisible: Boolean, onTest: () -> Unit, onSave: () -> Unit) {
    val db = form.config as? DatabaseConfig
    val canTest = form.config !is WebConfig && (db == null || db.engine.usesNetwork)
    val focusManager = LocalFocusManager.current
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            // Not next to the keyboard: the two together would leave no room for the form.
            (state.test as? TestState.Failure)?.takeIf { !imeVisible }?.let {
                Column(
                    Modifier
                        .heightIn(max = LocalWindowInfo.current.containerDpSize.height * MAX_FAILURE_HEIGHT)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    ErrorPanel(it.error, onRetry = onTest)
                    if (it.databases.isNotEmpty()) {
                        Text(
                            stringResource(R.string.editor_test_databases, it.databases.joinToString(", ")),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            (state.test as? TestState.Success)?.takeIf { canTest }?.let { t ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = NexTheme.status.online)
                    Text(
                        stringResource(R.string.editor_test_ok, t.latencyMillis.toInt(), t.address),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canTest) {
                    OutlinedButton(
                        onClick = {
                            // Closes the keyboard over the result, and lets the host field take a pasted address apart.
                            focusManager.clearFocus()
                            onTest()
                        },
                        enabled = state.test != TestState.Running,
                    ) {
                        if (state.test == TestState.Running) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.editor_testing), Modifier.padding(start = Spacing.sm))
                        } else {
                            Icon(Icons.Outlined.NetworkCheck, contentDescription = null)
                            Text(stringResource(R.string.editor_test), Modifier.padding(start = Spacing.sm))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        onSave()
                    },
                    enabled = !state.saving,
                ) { Text(stringResource(R.string.editor_save)) }
            }
        }
    }
}

/** Share of the window a failed test may take from the form. */
private const val MAX_FAILURE_HEIGHT = 0.4f

/** Below this height (a phone in landscape) the button bar gives way to the keyboard. */
private val COMPACT_HEIGHT = 480.dp

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = Spacing.sm).semantics { heading() },
    )
}

@Composable
internal fun errorText(error: FieldError): String = stringResource(
    when (error) {
        FieldError.NAME_REQUIRED -> R.string.error_name_required
        FieldError.HOST_REQUIRED -> R.string.error_host_required
        FieldError.HOST_INVALID -> R.string.error_host_invalid
        FieldError.PORT_INVALID -> R.string.error_port_invalid
        FieldError.USERNAME_REQUIRED -> R.string.error_username_required
        FieldError.FILE_REQUIRED -> R.string.error_file_required
        FieldError.ENGINE_UNSUPPORTED -> R.string.error_engine_unsupported
        FieldError.KEY_REQUIRED -> R.string.error_key_required
        FieldError.KEY_INVALID -> R.string.error_key_invalid
        FieldError.KEY_PASSPHRASE -> R.string.error_key_passphrase
    },
)

@Composable
private fun BasicSection(
    form: EditorForm,
    errors: Set<FieldError>,
    focus: FocusTargets,
    onEdit: EditorFormEdit,
    onConfig: EditorConfigEdit,
    onImportSqlite: (android.net.Uri) -> Unit,
) {
    val nameError = FieldError.NAME_REQUIRED.takeIf { it in errors }
    OutlinedTextField(
        value = form.name,
        onValueChange = { v -> onEdit { it.copy(name = v, nameTouched = true) } },
        label = { Text(stringResource(R.string.field_name)) },
        placeholder = { Text(form.config.host.ifBlank { stringResource(R.string.field_name_hint) }) },
        isError = nameError != null,
        supportingText = nameError?.let { { Text(errorText(it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().focusRequester(focus.name),
    )
    val db = form.config as? DatabaseConfig
    if (db != null) DatabaseEngineField(db, errors, onEdit, onConfig, onImportSqlite)
    if (form.config is WebConfig) {
        UrlField(form.config.url, errors, focus, onConfig)
    } else if (db == null || db.engine.usesNetwork) {
        HostPortFields(form, errors, focus, onEdit)
    }
    when (val c = form.config) {
        is SshConfig -> UsernameField(c.username, errors, onConfig, focus.username)
        is RdpConfig -> {
            UsernameField(c.username, errors, onConfig, focus.username)
            OutlinedTextField(
                value = c.domain,
                onValueChange = { v -> onConfig { (it as RdpConfig).copy(domain = v) } },
                label = { Text(stringResource(R.string.field_domain)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is DatabaseConfig -> if (c.engine.usesNetwork && c.engine != com.nexcontrol.core.model.DatabaseEngine.REDIS) {
            OutlinedTextField(
                value = c.database,
                onValueChange = { v -> onConfig { (it as DatabaseConfig).copy(database = v) } },
                label = { Text(stringResource(R.string.field_database)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            UsernameField(c.username, errors, onConfig, focus.username)
        }
        is IotHubConfig -> HubBasicFields(c, onEdit, onConfig)
        is WebConfig -> UsernameField(c.username, errors, onConfig, focus.username)
    }
}

@Composable
private fun HostPortFields(
    form: EditorForm,
    errors: Set<FieldError>,
    focus: FocusTargets,
    onEdit: EditorFormEdit,
) {
    val hostError = listOf(FieldError.HOST_REQUIRED, FieldError.HOST_INVALID).firstOrNull { it in errors }
    val portError = FieldError.PORT_INVALID.takeIf { it in errors }
    var hostFocused by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.Top) {
        OutlinedTextField(
            value = form.config.host,
            // Split user@host:port only for a paste into an empty field, or when leaving the field (below).
            onValueChange = { v -> onEdit { it.withHostInput(v, split = it.config.host.isBlank() && v.length > 1) } },
            label = { Text(stringResource(R.string.field_host)) },
            isError = hostError != null,
            supportingText = hostError?.let { { Text(errorText(it)) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus.host)
                .onFocusChanged { state ->
                    if (hostFocused && !state.isFocused) onEdit { it.withHostInput(it.config.host, split = true) }
                    hostFocused = state.isFocused
                },
        )
        OutlinedTextField(
            value = form.portText,
            onValueChange = { v -> onEdit { it.copy(portText = v.filter(Char::isDigit).take(5)) } },
            label = { Text(stringResource(R.string.field_port)) },
            isError = portError != null,
            supportingText = portError?.let { { Text(errorText(it)) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            modifier = Modifier.width(112.dp),
        )
    }
}

@Composable
private fun UrlField(value: String, errors: Set<FieldError>, focus: FocusTargets, onConfig: EditorConfigEdit) {
    val error = listOf(FieldError.HOST_REQUIRED, FieldError.HOST_INVALID).firstOrNull { it in errors }
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onConfig { (it as WebConfig).copy(url = v.trim()) } },
        label = { Text(stringResource(R.string.field_url)) },
        isError = error != null,
        supportingText = error?.let { { Text(errorText(it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().focusRequester(focus.host),
    )
}

@Composable
internal fun UsernameField(
    value: String,
    errors: Set<FieldError>,
    onConfig: EditorConfigEdit,
    focusRequester: FocusRequester? = null,
) {
    val error = FieldError.USERNAME_REQUIRED.takeIf { it in errors }
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onConfig { it.withUsername(v) } },
        label = { Text(stringResource(R.string.field_username)) },
        isError = error != null,
        supportingText = error?.let { { Text(errorText(it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().let { if (focusRequester != null) it.focusRequester(focusRequester) else it },
    )
}

@Composable
private fun OrganisationSection(form: EditorForm, folders: List<Folder>, onEdit: EditorFormEdit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf(form.description.isNotBlank()) }
    val folderNames = folders.associate { it.id to folderPath(it, folders) }
    val unfiled = stringResource(R.string.connections_unfiled)
    val tags = form.tags().toList()
    val summary = buildList {
        add(stringResource(R.string.editor_summary_folder, form.folderId?.let { folderNames[it] } ?: unfiled))
        if (form.environment != ConnectionEnvironment.NONE) add(environmentLabel(form.environment))
        if (tags.isNotEmpty()) add(pluralStringResource(R.plurals.editor_tag_count, tags.size, tags.size))
    }.joinToString(" · ")
    ExpandableSection(stringResource(R.string.editor_organisation), summary, expanded, { expanded = it }) {
        val folderOptions: List<FolderId?> = listOf(null) + folders.map { it.id }
        OptionSelector(
            label = stringResource(R.string.field_folder),
            options = folderOptions,
            selected = form.folderId,
            optionLabel = { id -> id?.let { folderNames[it] } ?: stringResource(R.string.connections_unfiled) },
            onSelect = { id -> onEdit { it.copy(folderId = id) } },
        )
        ChoiceChips(
            label = stringResource(R.string.field_environment),
            options = ConnectionEnvironment.entries.toList(),
            selected = form.environment,
            optionLabel = { if (it == ConnectionEnvironment.NONE) stringResource(R.string.env_label_none) else environmentLabel(it) },
            onSelect = { env -> onEdit { it.copy(environment = env) } },
            chipColors = { env ->
                val color = environmentColor(env)
                FilterChipDefaults.filterChipColors(
                    selectedContainerColor = color.copy(alpha = if (env == ConnectionEnvironment.PRODUCTION) PROD_ALPHA else SOFT_ALPHA),
                    selectedLabelColor = if (env == ConnectionEnvironment.PRODUCTION) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
                )
            },
        )
        ChipInput(
            label = stringResource(R.string.field_tags),
            chips = tags,
            onChipsChange = { list -> onEdit { it.copy(tagsText = list.joinToString(", ")) } },
            hint = stringResource(R.string.field_tags_hint),
        )
        ExpandableSection(stringResource(R.string.field_notes), form.description.lineSequence().firstOrNull(), notes, { notes = it }) {
            OutlinedTextField(
                value = form.description,
                onValueChange = { v -> onEdit { it.copy(description = v) } },
                label = { Text(stringResource(R.string.field_description)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** "Servers / Production" style path for a folder. */
internal fun folderPath(folder: Folder, all: List<Folder>): String {
    val byId = all.associateBy { it.id }
    val parts = generateSequence(folder) { f -> f.parentId?.let(byId::get) }.take(MAX_FOLDER_DEPTH).map { it.name }.toList()
    return parts.asReversed().joinToString(" / ")
}

private const val MAX_FOLDER_DEPTH = 16
private const val PROD_ALPHA = 1f
private const val SOFT_ALPHA = 0.28f

@Composable
private fun AdvancedSection(form: EditorForm, onConfig: EditorConfigEdit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ExpandableSection(stringResource(R.string.editor_advanced), advancedSummary(form.config), expanded, { expanded = it }) {
        when (val c = form.config) {
            is SshConfig -> SshAdvanced(c, onConfig)
            is RdpConfig -> RdpAdvanced(c, onConfig)
            is DatabaseConfig -> DatabaseAdvanced(c, onConfig)
            is IotHubConfig -> HubAdvanced(c, onConfig)
            is WebConfig -> WebAdvanced(c, onConfig)
        }
    }
}

@Composable
private fun advancedSummary(config: ConnectionConfig): String = when (config) {
    is SshConfig -> stringResource(
        R.string.editor_summary_ssh,
        config.keepAliveSeconds,
        config.terminal.fontSizeSp,
        config.terminal.terminalType,
    )
    is RdpConfig -> stringResource(R.string.editor_summary_rdp, config.colorDepth.bitsPerPixel, config.security.name.lowercase())
    is DatabaseConfig -> stringResource(R.string.editor_summary_db, config.sslMode.name.lowercase().replace('_', '-'), config.queryTimeoutSeconds)
    is IotHubConfig -> stringResource(if (config.useTls) R.string.editor_summary_tls_on else R.string.editor_summary_tls_off)
    is WebConfig -> stringResource(if (config.javaScriptEnabled) R.string.editor_summary_js_on else R.string.editor_summary_js_off)
}
