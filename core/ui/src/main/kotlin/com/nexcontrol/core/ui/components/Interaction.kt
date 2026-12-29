package com.nexcontrol.core.ui.components

import android.content.ClipData
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.nexcontrol.core.ui.R
import com.nexcontrol.core.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A tappable surface that dips slightly while pressed (skipped under reduced motion). Used for tiles and
 * cards; rows keep the standard ripple only.
 */
@Composable
fun PressableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduced) PRESSED_SCALE else 1f,
        animationSpec = if (reduced) snap() else spring(stiffness = PRESS_STIFFNESS),
        label = "press scale",
    )
    Surface(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        shape = shape,
        color = color,
        contentColor = contentColor,
        border = border,
        interactionSource = interaction,
        content = content,
    )
}

/** Named haptic moments so screens stay consistent: long-press menus, toggles, confirmations. */
@Stable
class Haptics internal constructor(private val feedback: HapticFeedback) {
    fun longPress() = feedback.performHapticFeedback(HapticFeedbackType.LongPress)
    fun toggle(on: Boolean) = feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    fun confirm() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)
    fun reject() = feedback.performHapticFeedback(HapticFeedbackType.Reject)
}

@Composable
fun rememberHaptics(): Haptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { Haptics(feedback) }
}

/**
 * Copies [text] and confirms in place: the icon turns into a check for a moment and TalkBack hears
 * "<what> copied". [what] names the value ("Public key", "Fingerprint").
 */
@Composable
fun CopyButton(text: String, what: String, modifier: Modifier = Modifier, sensitive: Boolean = false) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MS)
            copied = false
        }
    }
    val copiedLabel = stringResource(R.string.ui_copied_item, what)
    IconButton(
        onClick = {
            scope.launch {
                val clip = ClipData.newPlainText(what, text)
                if (sensitive) clip.description.extras = android.os.PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
                clipboard.setClipEntry(ClipEntry(clip))
                haptics.confirm()
                copied = true
            }
        },
        modifier = modifier.semantics {
            if (copied) {
                stateDescription = copiedLabel
                liveRegion = LiveRegionMode.Polite
            }
        },
    ) {
        Crossfade(targetState = copied, animationSpec = if (reduced) snap() else tween(COPY_FADE_MS), label = "copy") { done ->
            if (done) {
                Icon(Icons.Filled.Check, contentDescription = copiedLabel, tint = MaterialTheme.colorScheme.primary)
            } else {
                Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.ui_copy_item, what))
            }
        }
    }
}

/** `ClipDescription.EXTRA_IS_SENSITIVE` (API 33); keeps secrets out of the clipboard preview. */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
private const val PRESSED_SCALE = 0.96f
private const val PRESS_STIFFNESS = 800f
private const val COPIED_MS = 1_600L
private const val COPY_FADE_MS = 150
