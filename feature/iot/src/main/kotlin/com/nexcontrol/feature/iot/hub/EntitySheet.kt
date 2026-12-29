package com.nexcontrol.feature.iot.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.ui.components.ChoiceChips
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.ExpandableSection
import com.nexcontrol.core.ui.components.NexBottomSheet
import com.nexcontrol.core.ui.components.SwitchRow
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.core.ui.util.relativeTime
import com.nexcontrol.feature.iot.R
import com.nexcontrol.protocol.iot.homeassistant.HaAction
import com.nexcontrol.protocol.iot.homeassistant.HaActions
import com.nexcontrol.protocol.iot.homeassistant.HaDomains
import com.nexcontrol.protocol.iot.homeassistant.HaEntity
import com.nexcontrol.protocol.iot.homeassistant.getClimateControls
import com.nexcontrol.protocol.iot.homeassistant.getColorTemperature
import com.nexcontrol.protocol.iot.homeassistant.getCoverControls
import com.nexcontrol.protocol.iot.homeassistant.getFanSpeed
import com.nexcontrol.protocol.iot.homeassistant.getFanSteps
import com.nexcontrol.protocol.iot.homeassistant.getLightBrightness
import com.nexcontrol.protocol.iot.homeassistant.getMediaControls
import com.nexcontrol.protocol.iot.homeassistant.getNumberRange
import com.nexcontrol.protocol.iot.homeassistant.isActive
import com.nexcontrol.protocol.iot.homeassistant.supportsLightBrightness
import com.nexcontrol.protocol.iot.homeassistant.supportsLightColor
import com.nexcontrol.protocol.iot.homeassistant.tapAction
import kotlin.math.roundToInt

/**
 * Full controls for one entity, per domain, in a bottom sheet. [onAction] sends a Home Assistant action, with the
 * state to show until the server confirms (null when no guess is sensible, like a brightness change).
 */
@Composable
fun EntitySheet(
    entity: HaEntity,
    imported: Device?,
    onAction: (HaAction, String?) -> Unit,
    onImport: () -> Unit,
    onRemoveImport: (Device) -> Unit,
    onDismiss: () -> Unit,
) {
    NexBottomSheet(onDismiss = onDismiss, title = entity.friendlyName, subtitle = listOf(entity.friendlyState(), stringResource(R.string.iot_last_changed, relativeTime(entity.lastChanged))).filter { it.isNotBlank() }.joinToString(" · ")) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (!entity.isUnavailable) Controls(entity, onAction)
            if (imported == null) {
                OutlinedButton(onClick = onImport, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.padding(end = Spacing.sm))
                    Text(stringResource(R.string.iot_add_device))
                }
            } else {
                OutlinedButton(onClick = { onRemoveImport(imported) }, modifier = Modifier.heightIn(min = Spacing.touchTarget)) {
                    Icon(Icons.Outlined.BookmarkRemove, contentDescription = null, modifier = Modifier.padding(end = Spacing.sm))
                    Text(stringResource(R.string.iot_remove_device))
                }
            }
            Attributes(entity)
        }
    }
}

@Composable
private fun Controls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    when (entity.domain) {
        HaDomains.LIGHT -> LightControls(entity, onAction)
        HaDomains.FAN -> FanControls(entity, onAction)
        HaDomains.COVER -> CoverControls(entity, onAction)
        HaDomains.CLIMATE -> ClimateControls(entity, onAction)
        HaDomains.LOCK -> LockControls(entity, onAction)
        HaDomains.MEDIA_PLAYER -> MediaControls(entity, onAction)
        HaDomains.VACUUM -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(onClick = { onAction(HaActions.vacuum(entity, run = true), null) }) { Text(stringResource(R.string.iot_start)) }
            OutlinedButton(onClick = { onAction(HaActions.vacuum(entity, run = false), null) }) { Text(stringResource(R.string.iot_return_dock)) }
        }
        HaDomains.NUMBER, HaDomains.INPUT_NUMBER -> entity.getNumberRange()?.let { (range, step) ->
            ValueSlider(
                label = stringResource(R.string.iot_value),
                value = range.value,
                range = range.min..range.max,
                steps = ((range.max - range.min) / step).roundToInt().minus(1).coerceIn(0, MAX_SLIDER_STEPS),
                valueText = { formatNumber(it.toDouble(), entity.string("unit_of_measurement")) },
            ) { onAction(HaActions.setNumber(entity, it), null) }
        }
        HaDomains.SCENE, HaDomains.SCRIPT -> Button(onClick = { entity.tapAction()?.let { onAction(it, null) } }) { Text(stringResource(R.string.iot_run)) }
        HaDomains.BUTTON, HaDomains.INPUT_BUTTON -> Button(onClick = { entity.tapAction()?.let { onAction(it, null) } }) { Text(stringResource(R.string.iot_press)) }
        else -> if (entity.domain in HaDomains.TOGGLE) PowerRow(entity, onAction)
    }
}

@Composable
private fun PowerRow(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    SwitchRow(stringResource(R.string.iot_power), entity.isActive(), { on -> onAction(HaActions.setOn(entity, on), if (on) "on" else "off") })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LightControls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    PowerRow(entity, onAction)
    if (entity.supportsLightBrightness()) {
        ValueSlider(
            label = stringResource(R.string.iot_brightness),
            value = entity.getLightBrightness()?.value ?: 0f,
            range = 1f..PERCENT,
            valueText = { "${it.roundToInt()} %" },
        ) { onAction(HaActions.lightBrightness(entity, it), "on") }
    }
    entity.getColorTemperature()?.let { ct ->
        ValueSlider(
            label = stringResource(R.string.iot_color_temp),
            value = ct.current,
            range = ct.min..ct.max,
            // Outside colour-temperature mode the light has no temperature to show; dragging switches it to one.
            valueText = { value ->
                if (!ct.inUse && value == ct.current) "—" else if (ct.isKelvin) "${value.roundToInt()} K" else "${(MIRED_FACTOR / value).roundToInt()} K"
            },
        ) { onAction(HaActions.lightColorTemperature(entity, it, ct.isKelvin), "on") }
    }
    if (entity.supportsLightColor()) {
        Text(stringResource(R.string.iot_color), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            COLOR_PRESETS.forEach { preset ->
                val description = stringResource(R.string.iot_color_preset, stringResource(preset.name))
                Box(
                    Modifier
                        .size(Spacing.touchTarget)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .padding(4.dp)
                        .background(preset.color, CircleShape)
                        .clickable(role = Role.Button) { onAction(HaActions.lightRgb(entity, preset.r, preset.g, preset.b), "on") }
                        .semantics { contentDescription = description },
                )
            }
        }
    }
}

@Composable
private fun FanControls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    PowerRow(entity, onAction)
    val levels = entity.getFanSteps() ?: return
    val current = if (entity.state == "off") 0 else ((entity.getFanSpeed()?.value ?: 0f) / PERCENT * levels).roundToInt()
    ChoiceChips(
        label = stringResource(R.string.iot_speed),
        options = (0..levels).toList(),
        selected = current,
        optionLabel = { if (it == 0) stringResource(R.string.iot_speed_off) else "$it" },
        onSelect = { level ->
            onAction(if (level == 0) HaActions.turnOff(entity) else HaActions.fanPercentage(entity, level * PERCENT / levels), if (level == 0) "off" else "on")
        },
    )
}

@Composable
private fun CoverControls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    val controls = entity.getCoverControls() ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        OutlinedButton(onClick = { onAction(HaActions.coverOpen(entity), "opening") }, enabled = controls.supportsOpen) { Text(stringResource(R.string.iot_open)) }
        OutlinedButton(onClick = { onAction(HaActions.coverStop(entity), null) }, enabled = controls.supportsStop) { Text(stringResource(R.string.iot_stop)) }
        OutlinedButton(onClick = { onAction(HaActions.coverClose(entity), "closing") }, enabled = controls.supportsClose) { Text(stringResource(R.string.iot_close)) }
    }
    val position = controls.position
    if (controls.supportsSetPosition && position != null) {
        ValueSlider(stringResource(R.string.iot_position), position.value, 0f..PERCENT, valueText = { "${it.roundToInt()} %" }) {
            onAction(HaActions.coverPosition(entity, it), null)
        }
    }
}

@Composable
private fun ClimateControls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    val climate = entity.getClimateControls() ?: return
    if (climate.hvacModes.isNotEmpty()) {
        ChoiceChips(
            label = stringResource(R.string.iot_mode),
            options = climate.hvacModes,
            selected = entity.state,
            optionLabel = { hvacLabel(it) },
            onSelect = { onAction(HaActions.climateHvacMode(entity, it), it) },
        )
    }
    val target = climate.targetTemperature
    if (climate.supportsTargetTemperature && target != null) {
        val step = climate.targetTemperatureStep ?: if (entity.string("temperature_unit") == "°F") 1f else HALF
        val min = climate.minTemperature ?: Float.MIN_VALUE
        val max = climate.maxTemperature ?: Float.MAX_VALUE
        val unit = entity.temperatureUnit()
        Text(stringResource(R.string.iot_target_temp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            FilledTonalIconButton(onClick = { onAction(HaActions.climateTemperature(entity, (target - step).coerceIn(min, max)), null) }, enabled = target > min) {
                Icon(Icons.Filled.Remove, stringResource(R.string.iot_temp_down))
            }
            Text(formatNumber(target.toDouble(), unit), style = MaterialTheme.typography.headlineMedium)
            FilledTonalIconButton(onClick = { onAction(HaActions.climateTemperature(entity, (target + step).coerceIn(min, max)), null) }, enabled = target < max) {
                Icon(Icons.Outlined.Add, stringResource(R.string.iot_temp_up))
            }
        }
    }
}

@Composable
private fun LockControls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    var confirmUnlock by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Button(onClick = { onAction(HaActions.lock(entity, true), "locking") }, enabled = entity.state != "locked") { Text(stringResource(R.string.iot_lock)) }
        OutlinedButton(onClick = { confirmUnlock = true }, enabled = entity.state != "unlocked") { Text(stringResource(R.string.iot_unlock)) }
    }
    if (confirmUnlock) {
        // Unlocking a door is not something a stray tap should do.
        ConfirmationDialog(
            title = stringResource(R.string.iot_unlock_confirm_title, entity.friendlyName),
            message = stringResource(R.string.iot_unlock_confirm_message),
            confirmLabel = stringResource(R.string.iot_unlock),
            onConfirm = {
                confirmUnlock = false
                onAction(HaActions.lock(entity, false), "unlocking")
            },
            onDismiss = { confirmUnlock = false },
        )
    }
}

@Composable
private fun MediaControls(entity: HaEntity, onAction: (HaAction, String?) -> Unit) {
    val media = entity.getMediaControls() ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        FilledTonalIconButton(onClick = { onAction(HaActions.mediaPrevious(entity), null) }, enabled = media.supportsPreviousTrack) {
            Icon(Icons.Outlined.SkipPrevious, stringResource(R.string.iot_previous))
        }
        FilledTonalIconButton(onClick = { onAction(HaActions.mediaPlayPause(entity), null) }, enabled = media.supportsPlay || media.supportsPause) {
            Icon(Icons.Outlined.PlayArrow, stringResource(R.string.iot_play_pause))
        }
        FilledTonalIconButton(onClick = { onAction(HaActions.mediaNext(entity), null) }, enabled = media.supportsNextTrack) {
            Icon(Icons.Outlined.SkipNext, stringResource(R.string.iot_next))
        }
        if (media.supportsVolumeMute) {
            IconToggleButton(checked = media.isVolumeMuted, onCheckedChange = { onAction(HaActions.mediaMute(entity, it), null) }) {
                Icon(
                    if (media.isVolumeMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                    stringResource(R.string.iot_mute),
                )
            }
        }
    }
    media.volume?.let { volume ->
        ValueSlider(stringResource(R.string.iot_volume), volume.value, 0f..PERCENT, valueText = { "${it.roundToInt()} %" }) {
            onAction(HaActions.mediaVolume(entity, it), null)
        }
    }
}

/** A slider that follows the entity, lets the user drag freely and sends once, on release. */
@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    valueText: (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(value) }
    val shown = if (dragging) local else value.coerceIn(range)
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText(shown), style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = shown,
            onValueChange = {
                dragging = true
                local = it
            },
            onValueChangeFinished = {
                dragging = false
                onCommit(local)
            },
            valueRange = range,
            steps = steps,
        )
    }
}

@Composable
private fun Attributes(entity: HaEntity) {
    var expanded by remember { mutableStateOf(false) }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    ExpandableSection(stringResource(R.string.iot_attributes), entity.entityId, expanded, { expanded = it }) {
        Text(entity.entityId, style = CodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        entity.attributes.entries.sortedBy { it.key }.forEach { (key, value) ->
            Text("$key: $value", style = CodeTextStyle, maxLines = 3)
        }
    }
}

private class ColorPreset(val name: Int, val r: Int, val g: Int, val b: Int) {
    val color get() = Color(r, g, b)
}

private val COLOR_PRESETS = listOf(
    ColorPreset(R.string.iot_color_white, 255, 244, 229),
    ColorPreset(R.string.iot_color_red, 255, 59, 48),
    ColorPreset(R.string.iot_color_orange, 255, 149, 0),
    ColorPreset(R.string.iot_color_yellow, 255, 214, 10),
    ColorPreset(R.string.iot_color_green, 52, 199, 89),
    ColorPreset(R.string.iot_color_cyan, 50, 173, 230),
    ColorPreset(R.string.iot_color_blue, 10, 132, 255),
    ColorPreset(R.string.iot_color_purple, 175, 82, 222),
)

private const val PERCENT = 100f
private const val HALF = 0.5f
private const val MIRED_FACTOR = 1_000_000f
private const val MAX_SLIDER_STEPS = 100
