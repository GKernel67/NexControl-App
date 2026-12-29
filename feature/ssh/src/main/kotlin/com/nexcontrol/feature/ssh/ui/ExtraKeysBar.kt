package com.nexcontrol.feature.ssh.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Keyboard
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
import androidx.compose.ui.unit.dp
import com.nexcontrol.core.ui.theme.MonoFontFamily
import com.nexcontrol.feature.ssh.R
import com.nexcontrol.protocol.terminal.KeyModifiers
import com.nexcontrol.protocol.terminal.TerminalKey

/**
 * Keys a phone keyboard lacks. Ctrl/Alt are one-shot (tap) or locked (long press); the next key
 * from either this bar or the soft keyboard is combined with them.
 */
@Composable
fun ExtraKeysBar(
    controller: TerminalController,
    sticky: StickyModifiers,
    onToggleCtrl: (lock: Boolean) -> Unit,
    onToggleAlt: (lock: Boolean) -> Unit,
    takeSticky: () -> KeyModifiers,
    onPaste: () -> Unit,
) {
    var showFunctionKeys by rememberSaveable { mutableStateOf(false) }
    fun key(k: TerminalKey) = controller.sendKey(k, takeSticky())
    fun char(c: Char) = controller.sendChar(c.code, takeSticky())

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth()) {
            if (showFunctionKeys) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(
                        TerminalKey.F1, TerminalKey.F2, TerminalKey.F3, TerminalKey.F4, TerminalKey.F5, TerminalKey.F6,
                        TerminalKey.F7, TerminalKey.F8, TerminalKey.F9, TerminalKey.F10, TerminalKey.F11, TerminalKey.F12,
                    ).forEach { f -> KeyButton(f.name, f.name) { key(f) } }
                    KeyButton(stringResource(R.string.key_ins), stringResource(R.string.key_ins)) { key(TerminalKey.INSERT) }
                    KeyButton(stringResource(R.string.key_del), stringResource(R.string.key_del)) { key(TerminalKey.DELETE) }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                KeyButton(stringResource(R.string.key_esc), stringResource(R.string.key_esc)) { key(TerminalKey.ESCAPE) }
                KeyButton(stringResource(R.string.key_tab), stringResource(R.string.key_tab)) { key(TerminalKey.TAB) }
                ModifierButton(stringResource(R.string.key_ctrl), sticky.ctrl, sticky.ctrlLocked, onToggleCtrl)
                ModifierButton(stringResource(R.string.key_alt), sticky.alt, sticky.altLocked, onToggleAlt)
                IconKey(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.key_left)) { key(TerminalKey.LEFT) }
                IconKey(Icons.Filled.KeyboardArrowUp, stringResource(R.string.key_up)) { key(TerminalKey.UP) }
                IconKey(Icons.Filled.KeyboardArrowDown, stringResource(R.string.key_down)) { key(TerminalKey.DOWN) }
                IconKey(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.key_right)) { key(TerminalKey.RIGHT) }
                KeyButton("^C", stringResource(R.string.key_ctrl_c)) { controller.sendChar('c'.code, KeyModifiers(ctrl = true)) }
                KeyButton("^D", stringResource(R.string.key_ctrl_d)) { controller.sendChar('d'.code, KeyModifiers(ctrl = true)) }
                KeyButton("^Z", stringResource(R.string.key_ctrl_z)) { controller.sendChar('z'.code, KeyModifiers(ctrl = true)) }
                listOf('-', '/', '|', '~', '_', '*', '$', '>', '&').forEach { c -> KeyButton(c.toString(), c.toString()) { char(c) } }
                KeyButton(stringResource(R.string.key_home), stringResource(R.string.key_home)) { key(TerminalKey.HOME) }
                KeyButton(stringResource(R.string.key_end), stringResource(R.string.key_end)) { key(TerminalKey.END) }
                KeyButton(stringResource(R.string.key_pgup), stringResource(R.string.key_pgup)) { key(TerminalKey.PAGE_UP) }
                KeyButton(stringResource(R.string.key_pgdn), stringResource(R.string.key_pgdn)) { key(TerminalKey.PAGE_DOWN) }
                KeyButton(stringResource(R.string.key_fn), stringResource(R.string.key_fn), selected = showFunctionKeys) { showFunctionKeys = !showFunctionKeys }
                IconKey(Icons.Outlined.ContentPaste, stringResource(R.string.ssh_action_paste), onPaste)
                IconKey(Icons.Outlined.Keyboard, stringResource(R.string.ssh_action_keyboard)) { controller.showKeyboard() }
            }
        }
    }
}

@Composable
private fun KeyButton(label: String, description: String, selected: Boolean = false, onClick: () -> Unit) {
    KeySurface(selected = selected, description = description, onClick = onClick, onLongClick = null) {
        Text(label, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun IconKey(icon: ImageVector, description: String, onClick: () -> Unit) {
    KeySurface(selected = false, description = description, onClick = onClick, onLongClick = null) {
        Icon(icon, contentDescription = null)
    }
}

@Composable
private fun ModifierButton(label: String, active: Boolean, locked: Boolean, onToggle: (lock: Boolean) -> Unit) {
    val state = if (active || locked) stringResource(R.string.key_modifier_on, label) else label
    KeySurface(selected = active || locked, description = state, onClick = { onToggle(false) }, onLongClick = { onToggle(true) }) {
        Text(if (locked) "$label•" else label, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeySurface(
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .heightIn(min = 44.dp)
            .widthIn(min = 44.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                contentDescription = description
                role = Role.Button
                this.selected = selected
            },
    ) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), contentAlignment = Alignment.Center) { content() }
    }
}
