package com.nexcontrol.feature.rdp.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DataSaverOn
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardCommandKey
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.SignalCellularAlt1Bar
import androidx.compose.material.icons.outlined.SignalCellularAlt2Bar
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StayCurrentLandscape
import androidx.compose.material.icons.outlined.StayCurrentPortrait
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.RdpInputMode
import com.nexcontrol.core.model.RdpOrientation
import com.nexcontrol.core.ui.components.NexDropdownMenu
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import com.nexcontrol.feature.rdp.R
import com.nexcontrol.feature.rdp.session.RdpStats
import kotlin.math.roundToInt

/** What the floating toolbar shows. */
data class RdpToolbarState(
    val keyboardShown: Boolean = false,
    val mode: RdpInputMode = RdpInputMode.MOUSE,
    val extraKeys: Boolean = false,
    val zoomPercent: Int = 100,
    val orientation: RdpOrientation = RdpOrientation.AUTO,
    val clipboardSync: Boolean = true,
    val statsShown: Boolean = false,
    val lowBandwidth: Boolean = false,
    val fullScreen: Boolean = true,
    val mouseCaptured: Boolean = false,
    val pictureInPictureSupported: Boolean = false,
    val quality: RdpStats.Quality = RdpStats.Quality.UNKNOWN,
)

/** What the floating toolbar can do. */
interface RdpToolbarActions {
    fun toggleKeyboard()
    fun toggleMode()
    fun toggleExtraKeys()
    fun zoom(preset: ZoomPreset)
    fun orientation(orientation: RdpOrientation)
    fun toggleClipboard()
    fun ctrlAltDelete()
    fun toggleStats()
    fun toggleLowBandwidth()
    fun toggleFullScreen()
    fun toggleMouseCapture()
    fun pictureInPicture()
    fun editConnection()
    fun home()
    fun disconnect()
}

/**
 * RustDesk-style floating session toolbar (behaviour reimplemented, no RustDesk code): a small pill that can
 * be dragged by its handle and collapsed to the handle, replacing the app bar so the desktop uses the whole
 * screen. The handle shows the connection quality.
 */
@Composable
fun RdpToolbar(state: RdpToolbarState, actions: RdpToolbarActions, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    var dragX by rememberSaveable { mutableFloatStateOf(0f) }
    var dragY by rememberSaveable { mutableFloatStateOf(0f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val reducedMotion = LocalReducedMotion.current
    // Fills the area it may be dragged in; without a touch handler of its own, touches pass to the desktop.
    BoxWithConstraints(modifier.fillMaxSize()) {
        val limitX = ((constraints.maxWidth - size.width) / 2f).coerceAtLeast(0f)
        val limitY = (constraints.maxHeight - size.height).toFloat().coerceAtLeast(0f)
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = TOOLBAR_ALPHA),
            tonalElevation = 3.dp,
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .absoluteOffset { IntOffset(dragX.coerceIn(-limitX, limitX).roundToInt(), dragY.coerceIn(0f, limitY).roundToInt()) }
                .onSizeChanged { size = it },
        ) {
            ToolbarRow(state, actions, expanded, reducedMotion, onToggleExpanded = { expanded = !expanded }) { dx, dy ->
                dragX = (dragX + dx).coerceIn(-limitX, limitX)
                dragY = (dragY + dy).coerceIn(0f, limitY)
            }
        }
    }
}

@Composable
private fun ToolbarRow(
    state: RdpToolbarState,
    actions: RdpToolbarActions,
    expanded: Boolean,
    reducedMotion: Boolean,
    onToggleExpanded: () -> Unit,
    onDrag: (Float, Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Handle(state.quality, onDrag)
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) EnterTransition.None else expandHorizontally() + fadeIn(),
            exit = if (reducedMotion) ExitTransition.None else shrinkHorizontally() + fadeOut(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToolbarButton(
                    if (state.keyboardShown) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard,
                    stringResource(if (state.keyboardShown) R.string.rdp_keyboard_hide else R.string.rdp_keyboard_show),
                    actions::toggleKeyboard,
                )
                ToolbarButton(
                    if (state.mode == RdpInputMode.MOUSE) Icons.Outlined.Mouse else Icons.Outlined.TouchApp,
                    stringResource(if (state.mode == RdpInputMode.MOUSE) R.string.rdp_mode_switch_to_touch else R.string.rdp_mode_switch_to_mouse),
                    actions::toggleMode,
                )
                ToolbarButton(
                    Icons.Outlined.KeyboardCommandKey,
                    stringResource(if (state.extraKeys) R.string.rdp_extra_keys_hide else R.string.rdp_extra_keys_show),
                    actions::toggleExtraKeys,
                    selected = state.extraKeys,
                )
                ZoomMenu(state.zoomPercent, actions)
                MoreMenu(state, actions)
            }
        }
        ToolbarButton(
            if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            stringResource(if (expanded) R.string.rdp_toolbar_collapse else R.string.rdp_toolbar_expand),
            onToggleExpanded,
        )
    }
}

@Composable
private fun Handle(quality: RdpStats.Quality, onDrag: (Float, Float) -> Unit) {
    val currentOnDrag by rememberUpdatedState(onDrag)
    val description = stringResource(R.string.rdp_toolbar_move)
    val qualityText = stringResource(
        when (quality) {
            RdpStats.Quality.GOOD -> R.string.rdp_quality_good
            RdpStats.Quality.FAIR -> R.string.rdp_quality_fair
            RdpStats.Quality.POOR -> R.string.rdp_quality_poor
            RdpStats.Quality.UNKNOWN -> R.string.rdp_quality_unknown
        },
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .size(width = 56.dp, height = 48.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, amount ->
                    change.consume()
                    currentOnDrag(amount.x, amount.y)
                }
            }
            .semantics { contentDescription = "$description. $qualityText" },
    ) {
        Icon(Icons.Outlined.DragIndicator, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(
            when (quality) {
                RdpStats.Quality.GOOD -> Icons.Outlined.SignalCellularAlt
                RdpStats.Quality.FAIR -> Icons.Outlined.SignalCellularAlt2Bar
                RdpStats.Quality.POOR -> Icons.Outlined.SignalCellularAlt1Bar
                RdpStats.Quality.UNKNOWN -> Icons.Outlined.NetworkCheck
            },
            contentDescription = null,
            tint = when (quality) {
                RdpStats.Quality.GOOD -> QualityGood
                RdpStats.Quality.FAIR -> QualityFair
                RdpStats.Quality.POOR -> MaterialTheme.colorScheme.error
                RdpStats.Quality.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun ToolbarButton(icon: ImageVector, description: String, onClick: () -> Unit, selected: Boolean = false) {
    IconButton(onClick = onClick) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = if (selected) {
                Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(percent = 50)).padding(6.dp)
            } else {
                Modifier
            },
        ) {
            Icon(icon, contentDescription = description)
        }
    }
}

@Composable
private fun ZoomMenu(zoomPercent: Int, actions: RdpToolbarActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolbarButton(Icons.Outlined.ZoomIn, stringResource(R.string.rdp_zoom, zoomPercent), { open = true })
        NexDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                ZoomPreset.FIT to R.string.rdp_zoom_fit,
                ZoomPreset.ONE_TO_ONE to R.string.rdp_zoom_actual,
                ZoomPreset.FILL to R.string.rdp_zoom_fill,
            ).forEach { (preset, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    leadingIcon = { Icon(Icons.Outlined.FitScreen, null) },
                    onClick = {
                        open = false
                        actions.zoom(preset)
                    },
                )
            }
        }
    }
}

@Composable
private fun MoreMenu(state: RdpToolbarState, actions: RdpToolbarActions) {
    var open by remember { mutableStateOf(false) }
    val run: (() -> Unit) -> Unit = { action ->
        open = false
        action()
    }
    // One column is taller than a phone in landscape: it covered the toolbar and left Disconnect below the edge.
    val window = LocalWindowInfo.current.containerDpSize
    val twoColumns = window.height < TWO_COLUMN_MAX_HEIGHT && window.width >= TWO_COLUMN_MIN_WIDTH
    Box {
        ToolbarButton(Icons.Outlined.MoreVert, stringResource(R.string.rdp_more), { open = true })
        NexDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (twoColumns) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.width(IntrinsicSize.Max)) {
                        OrientationRow(state, actions, run)
                        ViewItems(state, actions, run)
                    }
                    VerticalDivider()
                    Column(Modifier.width(IntrinsicSize.Max)) { SessionItems(state, actions, run) }
                }
            } else {
                OrientationItems(state, actions, run)
                HorizontalDivider()
                ViewItems(state, actions, run)
                HorizontalDivider()
                SessionItems(state, actions, run)
            }
        }
    }
}

private val orientations = listOf(
    Triple(RdpOrientation.AUTO, R.string.rdp_orientation_auto, Icons.Outlined.ScreenRotation),
    Triple(RdpOrientation.PORTRAIT, R.string.rdp_orientation_portrait, Icons.Outlined.StayCurrentPortrait),
    Triple(RdpOrientation.LANDSCAPE, R.string.rdp_orientation_landscape, Icons.Outlined.StayCurrentLandscape),
)

@Composable
private fun OrientationItems(state: RdpToolbarState, actions: RdpToolbarActions, run: (() -> Unit) -> Unit) {
    Text(
        stringResource(R.string.rdp_orientation),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
    orientations.forEach { (orientation, label, icon) ->
        CheckItem(stringResource(label), icon, checked = state.orientation == orientation) { run { actions.orientation(orientation) } }
    }
}

/** The three orientations as icons in a single row, where height is scarce. */
@Composable
private fun OrientationRow(state: RdpToolbarState, actions: RdpToolbarActions, run: (() -> Unit) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
        Text(
            stringResource(R.string.rdp_orientation),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        orientations.forEach { (orientation, label, icon) ->
            ToolbarButton(icon, stringResource(label), { run { actions.orientation(orientation) } }, selected = state.orientation == orientation)
        }
    }
}

/** What changes how the desktop is shown and controlled. */
@Composable
private fun ViewItems(state: RdpToolbarState, actions: RdpToolbarActions, run: (() -> Unit) -> Unit) {
    CheckItem(stringResource(R.string.rdp_clipboard_share), Icons.Outlined.ContentPaste, state.clipboardSync) { run(actions::toggleClipboard) }
    CheckItem(stringResource(R.string.rdp_stats), Icons.Outlined.Speed, state.statsShown) { run(actions::toggleStats) }
    CheckItem(stringResource(R.string.rdp_low_bandwidth), Icons.Outlined.DataSaverOn, state.lowBandwidth) { run(actions::toggleLowBandwidth) }
    CheckItem(stringResource(R.string.rdp_full_screen), Icons.Outlined.Fullscreen, state.fullScreen) { run(actions::toggleFullScreen) }
    CheckItem(stringResource(R.string.rdp_mouse_capture), Icons.Outlined.Mouse, state.mouseCaptured) { run(actions::toggleMouseCapture) }
}

/** One-off actions, ending with Disconnect. */
@Composable
private fun SessionItems(state: RdpToolbarState, actions: RdpToolbarActions, run: (() -> Unit) -> Unit) {
    if (state.pictureInPictureSupported) {
        PlainItem(stringResource(R.string.rdp_picture_in_picture), Icons.Outlined.PictureInPictureAlt) { run(actions::pictureInPicture) }
    }
    PlainItem(stringResource(R.string.rdp_ctrl_alt_del), Icons.Outlined.KeyboardCommandKey, monospace = true) { run(actions::ctrlAltDelete) }
    PlainItem(stringResource(R.string.rdp_edit_connection), Icons.Outlined.Edit) { run(actions::editConnection) }
    PlainItem(stringResource(com.nexcontrol.core.ui.R.string.ui_home), Icons.Outlined.Home) { run(actions::home) }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.rdp_disconnect), color = MaterialTheme.colorScheme.error) },
        leadingIcon = { Icon(Icons.Outlined.PowerSettingsNew, null, tint = MaterialTheme.colorScheme.error) },
        onClick = { run(actions::disconnect) },
    )
}

@Composable
private fun CheckItem(label: String, icon: ImageVector, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        trailingIcon = { if (checked) Icon(Icons.Outlined.Check, null) },
        onClick = onClick,
        modifier = Modifier.semantics(mergeDescendants = true) {},
    )
}

@Composable
private fun PlainItem(label: String, icon: ImageVector, monospace: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontFamily = if (monospace) FontFamily.Monospace else null) },
        leadingIcon = { Icon(icon, null) },
        onClick = onClick,
    )
}

/** Live numbers in a corner; drawn without a touch handler so the desktop underneath stays usable. */
@Composable
fun RdpStatsOverlay(stats: RdpStats, modifier: Modifier = Modifier) {
    val unknown = stringResource(R.string.rdp_stats_unknown)
    val rtt = stats.rttMs?.let { stringResource(R.string.rdp_stats_ms, it) } ?: unknown
    val latency = stats.inputLatencyMs?.let { p50 ->
        stats.inputLatencyP90Ms?.let { stringResource(R.string.rdp_stats_ms_p90, p50.toInt(), it.toInt()) }
            ?: stringResource(R.string.rdp_stats_ms, p50.toInt())
    } ?: unknown
    Column(
        modifier
            .background(Color.Black.copy(alpha = STATS_ALPHA), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        val style = MaterialTheme.typography.labelSmall
        val color = Color.White
        Text(stringResource(R.string.rdp_stats_rtt, rtt), style = style, color = color, fontFamily = FontFamily.Monospace)
        Text(stringResource(R.string.rdp_stats_fps, stats.fps, stats.updatesPerSecond), style = style, color = color, fontFamily = FontFamily.Monospace)
        stats.drawMs?.let { Text(stringResource(R.string.rdp_stats_draw, it), style = style, color = color, fontFamily = FontFamily.Monospace) }
        Text(stringResource(R.string.rdp_stats_codec, stats.codec ?: unknown), style = style, color = color, fontFamily = FontFamily.Monospace)
        Text(
            stringResource(R.string.rdp_stats_bandwidth, bitrate(stats.rxKbps), bitrate(stats.txKbps)),
            style = style,
            color = color,
            fontFamily = FontFamily.Monospace,
        )
        Text(stringResource(R.string.rdp_stats_resolution, stats.width, stats.height), style = style, color = color, fontFamily = FontFamily.Monospace)
        Text(stringResource(R.string.rdp_stats_latency, latency), style = style, color = color, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun bitrate(kbps: Int): String =
    if (kbps >= KBPS_PER_MBPS) stringResource(R.string.rdp_stats_mbps, kbps / KBPS_PER_MBPS.toFloat()) else stringResource(R.string.rdp_stats_kbps, kbps)

private val QualityGood = Color(0xFF2E7D32)
private val QualityFair = Color(0xFFF9A825)
private const val TOOLBAR_ALPHA = 0.94f
private val TWO_COLUMN_MAX_HEIGHT = 640.dp
private val TWO_COLUMN_MIN_WIDTH = 560.dp
private const val STATS_ALPHA = 0.6f
private const val KBPS_PER_MBPS = 1000
