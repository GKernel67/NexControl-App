package com.nexcontrol.feature.rdp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.ui.theme.MonoFontFamily
import com.nexcontrol.feature.rdp.R
import com.nexcontrol.feature.rdp.input.ModifierKey
import com.nexcontrol.feature.rdp.input.ModifierState
import com.nexcontrol.feature.rdp.input.RdpKeyboard
import com.nexcontrol.protocol.freerdp.VirtualKeys

/**
 * Keys a phone keyboard lacks (same look as the SSH extra-keys bar). Ctrl, Alt, Shift and Win are sticky:
 * a tap applies them to the next key (from this bar or the soft keyboard), a double tap locks them until
 * tapped again. "Fn" switches to the second page with F1–F12.
 */
@Composable
fun RdpExtraKeys(keyboard: RdpKeyboard, modifier: Modifier = Modifier) {
    val modifiers by keyboard.modifiers.collectAsStateWithLifecycle()
    var functionPage by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 2.dp, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            KeyButton(stringResource(R.string.rdp_key_fn), stringResource(R.string.rdp_key_fn_description), selected = functionPage) {
                functionPage = !functionPage
            }
            if (!functionPage) {
                KeyButton(stringResource(R.string.rdp_key_esc)) { keyboard.tap(VirtualKeys.ESCAPE) }
                KeyButton(stringResource(R.string.rdp_key_tab)) { keyboard.tap(VirtualKeys.TAB) }
            }
            ModifierButtons(keyboard, modifiers)
            if (functionPage) {
                (1..FUNCTION_KEYS).forEach { n -> KeyButton("F$n") { keyboard.tap(VirtualKeys.function(n)) } }
                KeyButton(stringResource(R.string.rdp_key_ins)) { keyboard.tap(VirtualKeys.INSERT) }
                KeyButton(stringResource(R.string.rdp_key_prtsc)) { keyboard.tap(VirtualKeys.SNAPSHOT) }
            } else {
                IconKey(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.rdp_key_left)) { keyboard.tap(VirtualKeys.LEFT) }
                IconKey(Icons.Filled.KeyboardArrowUp, stringResource(R.string.rdp_key_up)) { keyboard.tap(VirtualKeys.UP) }
                IconKey(Icons.Filled.KeyboardArrowDown, stringResource(R.string.rdp_key_down)) { keyboard.tap(VirtualKeys.DOWN) }
                IconKey(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.rdp_key_right)) { keyboard.tap(VirtualKeys.RIGHT) }
                KeyButton(stringResource(R.string.rdp_key_home)) { keyboard.tap(VirtualKeys.HOME) }
                KeyButton(stringResource(R.string.rdp_key_end)) { keyboard.tap(VirtualKeys.END) }
                KeyButton(stringResource(R.string.rdp_key_pgup)) { keyboard.tap(VirtualKeys.PRIOR) }
                KeyButton(stringResource(R.string.rdp_key_pgdn)) { keyboard.tap(VirtualKeys.NEXT) }
                KeyButton(stringResource(R.string.rdp_key_del)) { keyboard.tap(VirtualKeys.DELETE) }
                KeyButton(stringResource(R.string.rdp_ctrl_alt_del)) { keyboard.ctrlAltDelete() }
            }
        }
    }
}

@Composable
private fun ModifierButtons(keyboard: RdpKeyboard, modifiers: Map<ModifierKey, ModifierState>) {
    listOf(
        ModifierKey.CTRL to R.string.rdp_key_ctrl,
        ModifierKey.ALT to R.string.rdp_key_alt,
        ModifierKey.SHIFT to R.string.rdp_key_shift,
        ModifierKey.WIN to R.string.rdp_key_win,
    ).forEach { (key, label) ->
        val state = modifiers[key] ?: ModifierState.OFF
        val name = stringResource(label)
        val stateText = stringResource(
            when (state) {
                ModifierState.OFF -> R.string.rdp_key_state_off
                ModifierState.ONCE -> R.string.rdp_key_state_once
                ModifierState.LOCKED -> R.string.rdp_key_state_locked
            },
        )
        KeySurface(name, selected = state != ModifierState.OFF, stateText = stateText, onClick = { keyboard.tapModifier(key) }) {
            Text(if (state == ModifierState.LOCKED) "$name•" else name, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun KeyButton(label: String, description: String = label, selected: Boolean = false, onClick: () -> Unit) {
    KeySurface(description, selected, onClick = onClick) {
        Text(label, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun IconKey(icon: ImageVector, description: String, onClick: () -> Unit) {
    KeySurface(description, selected = false, onClick = onClick) { Icon(icon, contentDescription = null) }
}

@Composable
private fun KeySurface(
    description: String,
    selected: Boolean,
    stateText: String? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = description
                role = Role.Button
                this.selected = selected
                if (stateText != null) stateDescription = stateText
            },
    ) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), contentAlignment = Alignment.Center) { content() }
    }
}

private const val FUNCTION_KEYS = 12
