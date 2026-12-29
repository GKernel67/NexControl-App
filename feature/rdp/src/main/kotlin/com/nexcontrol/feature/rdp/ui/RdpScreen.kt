package com.nexcontrol.feature.rdp.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.OnPictureInPictureModeChangedProvider
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.core.model.RdpOrientation
import com.nexcontrol.core.model.SessionState
import com.nexcontrol.core.ui.components.ErrorPanel
import com.nexcontrol.core.ui.components.HideKeyboardOnLeave
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.rdp.R
import com.nexcontrol.feature.rdp.session.RdpSession
import kotlinx.coroutines.flow.combine
import kotlin.math.roundToInt

@Composable
fun RdpRoute(
    connectionId: ConnectionId,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onEditConnection: (ConnectionId) -> Unit,
    viewModel: RdpViewModel = hiltViewModel(),
) {
    val availability by viewModel.availability.collectAsStateWithLifecycle()
    // Window size in pixels: "fit device" desktops are sized from it.
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(connectionId, availability) {
        if (availability == RdpViewModel.Availability.Available) viewModel.open(connectionId, window.width, window.height)
    }
    val session by viewModel.session.collectAsStateWithLifecycle()
    val openError by viewModel.openError.collectAsStateWithLifecycle()
    val current = session
    when {
        availability is RdpViewModel.Availability.Unavailable -> MessagePage(onBack, onHome) {
            Text(stringResource(R.string.rdp_unavailable_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.rdp_unavailable_message))
            Text(
                (availability as RdpViewModel.Availability.Unavailable).reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        openError != null -> MessagePage(onBack, onHome, card = false) { ErrorPanel(openError!!, onRetry = null) }
        current != null -> SessionPage(
            session = current,
            viewModel = viewModel,
            onBack = onBack,
            onHome = onHome,
            onEditConnection = { onEditConnection(connectionId) },
        )
        else -> MessagePage(onBack, onHome) { CircularProgressIndicator() }
    }
}

/** A page outside a running desktop (loading, unavailable, error), with the usual way back. */
@Composable
private fun MessagePage(onBack: () -> Unit, onHome: () -> Unit, card: Boolean = true, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.align(Alignment.TopStart)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back))
                }
                IconButton(onClick = onHome) { Icon(Icons.Filled.Home, stringResource(com.nexcontrol.core.ui.R.string.ui_home)) }
            }
            if (card) CenteredCard(content) else Box(Modifier.fillMaxSize().padding(Spacing.lg), contentAlignment = Alignment.Center) { content() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionPage(
    session: RdpSession,
    viewModel: RdpViewModel,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onEditConnection: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val state by session.state.collectAsStateWithLifecycle()
    val mode by session.inputMode.collectAsStateWithLifecycle()
    val clipboardSync by session.clipboardSync.collectAsStateWithLifecycle()
    val stats by session.stats.collectAsStateWithLifecycle()
    val keyboard = remember(session) { viewModel.keyboardFor(session) }
    val inPip = rememberPictureInPictureMode(activity)
    val sessionKey = session.id.value

    var view by remember(session) { mutableStateOf<RdpSessionView?>(null) }
    var keyboardShown by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var extraKeys by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var extraKeysAuto by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var statsShown by rememberSaveable { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(true) }
    var orientationLock by rememberSaveable(sessionKey) { mutableStateOf(session.orientation) }
    var mouseCaptured by remember(session) { mutableStateOf(false) }
    var zoomPercent by remember(session) { mutableIntStateOf(PERCENT) }
    var viewBottom by remember { mutableFloatStateOf(0f) }
    var overlayTop by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val obscured = (viewBottom - overlayTop).coerceAtLeast(0f).roundToInt()
    val live = state == SessionState.CONNECTED || state == SessionState.RECONNECTING

    // Rotation, split screen, folding: with "fit device" the remote desktop follows the window (debounced).
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(session, window, inPip) {
        if (!inPip) session.onWindowResized(window.width, window.height)
    }
    LaunchedEffect(session, view) {
        val target = view ?: return@LaunchedEffect
        session.desktop.collect { target.onDesktopChanged() }
    }
    LaunchedEffect(session, view) {
        val target = view ?: return@LaunchedEffect
        combine(session.pointer, session.pointerVisible, ::Pair).collect { (shape, visible) -> target.setPointer(shape, visible) }
    }
    LaunchedEffect(session) {
        // Android 13+ confirms clipboard writes itself; older versions get a short notice.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) session.remoteCopied.collect { toast(context, R.string.rdp_remote_copied) }
    }

    fun hideKeyboard() {
        view?.hideKeyboard()
        keyboardShown = false
        if (extraKeysAuto) {
            extraKeys = false
            extraKeysAuto = false
        }
    }

    // The soft keyboard was closed by the system (Back, swipe): reflect it in the toolbar.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            imeWasVisible = true
        } else if (imeWasVisible) {
            imeWasVisible = false
            if (keyboardShown) hideKeyboard()
        }
    }

    OrientationLock(activity, orientationLock)
    ImmersiveMode(fullScreen && !inPip)
    ReleaseInputWhenStopped(view)
    ClipboardSync(session, enabled = clipboardSync && state == SessionState.CONNECTED)

    val actions = object : RdpToolbarActions {
        override fun toggleKeyboard() {
            if (keyboardShown) {
                hideKeyboard()
            } else {
                view?.showKeyboard()
                keyboardShown = true
                if (!extraKeys) {
                    extraKeys = true
                    extraKeysAuto = true
                }
            }
        }

        override fun toggleMode() {
            val next = if (mode == RdpInputMode.MOUSE) RdpInputMode.TOUCH else RdpInputMode.MOUSE
            session.setInputMode(next)
            toast(context, if (next == RdpInputMode.MOUSE) R.string.rdp_mode_mouse else R.string.rdp_mode_touch)
        }

        override fun toggleExtraKeys() {
            extraKeys = !extraKeys
            extraKeysAuto = false
        }

        override fun zoom(preset: ZoomPreset) {
            view?.zoomTo(preset)
        }

        override fun orientation(orientation: RdpOrientation) {
            orientationLock = orientation
        }

        override fun toggleClipboard() {
            val enabled = !clipboardSync
            session.setClipboardSync(enabled)
            toast(context, if (enabled) R.string.rdp_clipboard_on else R.string.rdp_clipboard_off)
        }

        override fun ctrlAltDelete() = keyboard.ctrlAltDelete()

        override fun toggleStats() {
            statsShown = !statsShown
        }

        override fun toggleLowBandwidth() {
            val enabled = !session.options.lowBandwidth
            toast(context, if (enabled) R.string.rdp_low_bandwidth_switching else R.string.rdp_low_bandwidth_off)
            viewModel.setLowBandwidth(enabled)
        }

        override fun toggleFullScreen() {
            fullScreen = !fullScreen
        }

        override fun toggleMouseCapture() {
            view?.setMouseCapture(!mouseCaptured)
        }

        override fun pictureInPicture() {
            hideKeyboard()
            activity?.let { enterPictureInPicture(it, session) }
        }

        override fun editConnection() = onEditConnection()

        override fun home() = onHome()

        override fun disconnect() {
            viewModel.disconnect()
            onBack()
        }
    }

    HideKeyboardOnLeave()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        key(session) {
            AndroidView(
                factory = { ctx ->
                    RdpSessionView(ctx, session, keyboard).also { v ->
                        v.onViewChanged = { zoomPercent = v.zoomPercent }
                        v.onMouseCaptureChanged = { mouseCaptured = it }
                        view = v
                    }
                },
                update = { v ->
                    v.setMode(mode)
                    v.obscuredBottom = obscured
                    v.pictureInPicture = inPip
                },
                onRelease = { it.releaseInput() },
                modifier = Modifier
                    .fillMaxSize()
                    // Full screen: bars that appear briefly (edge swipe, with the keyboard) overlay the desktop
                    // instead of resizing it; only the camera cutout is kept clear.
                    .windowInsetsPadding(
                        when {
                            inPip -> WindowInsets(0)
                            fullScreen -> WindowInsets.displayCutout
                            else -> WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        },
                    )
                    // Unclipped positions: an empty bar has zero height and its clipped bounds would be empty.
                    .onGloballyPositioned { viewBottom = it.positionInWindow().y + it.size.height },
            )
        }
        if (!inPip) {
            // Extra keys sit on the soft keyboard and, like it, cover the desktop instead of shrinking it.
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
                    .onGloballyPositioned { overlayTop = it.positionInWindow().y },
            ) {
                if (extraKeys && live) RdpExtraKeys(keyboard)
            }
            if (live) {
                val chromeInsets = if (fullScreen) WindowInsets.displayCutout else WindowInsets.systemBars.union(WindowInsets.displayCutout)
                Box(Modifier.fillMaxSize().windowInsetsPadding(chromeInsets)) {
                    RdpToolbar(
                        state = RdpToolbarState(
                            keyboardShown = keyboardShown,
                            mode = mode,
                            extraKeys = extraKeys,
                            zoomPercent = zoomPercent,
                            orientation = orientationLock,
                            clipboardSync = clipboardSync,
                            statsShown = statsShown,
                            lowBandwidth = session.options.lowBandwidth,
                            fullScreen = fullScreen,
                            mouseCaptured = mouseCaptured,
                            pictureInPictureSupported = pictureInPictureSupported(context),
                            quality = stats.quality,
                        ),
                        actions = actions,
                    )
                    if (statsShown) RdpStatsOverlay(stats, Modifier.align(Alignment.TopStart).padding(start = Spacing.sm, top = STATS_TOP.dp))
                }
            }
            SessionOverlay(
                session = session,
                state = state,
                onReconnect = viewModel::reconnect,
                onClose = {
                    viewModel.disconnect()
                    onBack()
                },
                onEdit = onEditConnection,
            )
            session.prompts.pending.collectAsStateWithLifecycle().value?.let { RdpPromptDialog(it) }
        }
    }
}

@Composable
private fun SessionOverlay(
    session: RdpSession,
    state: SessionState,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
    onEdit: () -> Unit,
) {
    val error by session.error.collectAsStateWithLifecycle()
    val attempt by session.reconnectAttempt.collectAsStateWithLifecycle()
    val endReason by session.endReason.collectAsStateWithLifecycle()
    when (state) {
        SessionState.CONNECTING -> CenteredCard {
            CircularProgressIndicator()
            Text(stringResource(R.string.rdp_connecting, session.connection.endpointSummary))
            TextButton(onClick = onClose) { Text(stringResource(R.string.rdp_cancel)) }
        }
        SessionState.AUTHENTICATING -> CenteredCard {
            CircularProgressIndicator()
            Text(stringResource(R.string.rdp_authenticating))
        }
        // The last picture stays visible underneath while FreeRDP reconnects with its auto-reconnect cookie.
        SessionState.RECONNECTING -> CenteredCard {
            CircularProgressIndicator()
            Text(stringResource(R.string.rdp_reconnecting, attempt.coerceAtLeast(1)))
            TextButton(onClick = onClose) { Text(stringResource(R.string.rdp_disconnect)) }
        }
        SessionState.FAILED -> Box(Modifier.fillMaxSize().padding(Spacing.lg), contentAlignment = Alignment.Center) {
            ErrorPanel(
                error = error ?: NexException(ErrorKind.UNKNOWN),
                modifier = Modifier.widthIn(max = 560.dp),
                onRetry = onReconnect,
                extraAction = {
                    if (error?.kind == ErrorKind.AUTHENTICATION_FAILED || error?.kind == ErrorKind.PERMISSION_DENIED) {
                        TextButton(onClick = onEdit) { Text(stringResource(R.string.rdp_edit_connection)) }
                    }
                    // Always: this screen has no app bar, so there is no other way out in sight.
                    TextButton(onClick = onClose) { Text(stringResource(R.string.rdp_close)) }
                },
            )
        }
        SessionState.DISCONNECTED -> CenteredCard {
            Text(stringResource(R.string.rdp_session_ended), style = MaterialTheme.typography.titleMedium)
            // The server's own words when it ended the session (logoff, administrator, time limit).
            Text(endReason ?: stringResource(R.string.rdp_session_ended_message))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = onClose) { Text(stringResource(R.string.rdp_close)) }
                Button(onClick = onReconnect) { Text(stringResource(R.string.rdp_reconnect)) }
            }
        }
        SessionState.CONNECTED -> Unit
    }
}

@Composable
private fun CenteredCard(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(Spacing.lg), contentAlignment = Alignment.Center) {
        Card(Modifier.widthIn(max = 480.dp)) {
            Column(
                Modifier.padding(Spacing.xl).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) { content() }
        }
    }
}

/** Sends the phone's clipboard to the remote desktop when it changes or the screen comes back. */
@Composable
private fun ClipboardSync(session: RdpSession, enabled: Boolean) {
    if (!enabled) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(session, lifecycle) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        fun push() {
            val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            if (!text.isNullOrEmpty()) session.sendClipboard(text)
        }
        val listener = ClipboardManager.OnPrimaryClipChangedListener { push() }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) push() }
        clipboard?.addPrimaryClipChangedListener(listener)
        lifecycle.addObserver(observer)
        push()
        onDispose {
            clipboard?.removePrimaryClipChangedListener(listener)
            lifecycle.removeObserver(observer)
        }
    }
}

/** Lifts every held key and button when the app goes to the background, so nothing stays pressed remotely. */
@Composable
private fun ReleaseInputWhenStopped(view: RdpSessionView?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) view?.releaseInput() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** Applies the session's orientation lock while the session is on screen. */
@Composable
private fun OrientationLock(activity: Activity?, orientation: RdpOrientation) {
    DisposableEffect(activity, orientation) {
        activity?.requestedOrientation = when (orientation) {
            RdpOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            RdpOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            RdpOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        }
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/** Hides the system bars while [enabled] (an edge swipe shows them briefly) and restores them afterwards. */
@Composable
private fun ImmersiveMode(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (enabled) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Whether the activity is in picture-in-picture (the desktop keeps rendering there; input pauses). */
@Composable
private fun rememberPictureInPictureMode(activity: Activity?): Boolean {
    var inPip by remember(activity) { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val provider = activity as? OnPictureInPictureModeChangedProvider
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        provider?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { provider?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

private fun pictureInPictureSupported(context: Context): Boolean =
    context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

private fun enterPictureInPicture(activity: Activity, session: RdpSession) {
    val desktop = session.desktop.value
    // Android accepts aspect ratios between 1:2.39 and 2.39:1.
    val ratio = desktop?.let { (it.width.toFloat() / it.height).coerceIn(1f / MAX_PIP_RATIO, MAX_PIP_RATIO) } ?: 1f
    val params = PictureInPictureParams.Builder()
        .setAspectRatio(Rational((ratio * RATIO_SCALE).roundToInt(), RATIO_SCALE))
        .build()
    runCatching { activity.enterPictureInPictureMode(params) }
}

private fun toast(context: Context, @StringRes text: Int) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

private fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

private const val PERCENT = 100
private const val STATS_TOP = 64
private const val MAX_PIP_RATIO = 2.39f
private const val RATIO_SCALE = 1000
