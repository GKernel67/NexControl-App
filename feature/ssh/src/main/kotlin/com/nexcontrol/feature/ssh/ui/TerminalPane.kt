package com.nexcontrol.feature.ssh.ui

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.viewinterop.AndroidView
import com.nexcontrol.core.ui.components.HideKeyboardOnLeave
import com.nexcontrol.feature.ssh.session.TerminalSession
import com.nexcontrol.feature.ssh.terminal.TerminalColorScheme
import com.nexcontrol.feature.ssh.terminal.TerminalView
import com.nexcontrol.feature.ssh.terminal.TerminalViewListener
import com.nexcontrol.protocol.terminal.KeyModifiers
import com.nexcontrol.protocol.terminal.SearchMatch
import com.nexcontrol.protocol.terminal.TerminalKey
import kotlinx.coroutines.launch

/** Handle for the toolbar to drive the embedded [TerminalView]. */
class TerminalController {
    internal var view: TerminalView? = null
    fun sendKey(key: TerminalKey, modifiers: KeyModifiers = KeyModifiers.NONE) = view?.sendKey(key, modifiers)
    fun sendChar(codePoint: Int, modifiers: KeyModifiers = KeyModifiers.NONE) = view?.sendChar(codePoint, modifiers)
    fun showKeyboard() = view?.showKeyboard()
    fun scrollToBottom() = view?.scrollToBottom()
}

@Composable
fun TerminalPane(
    session: TerminalSession,
    controller: TerminalController,
    fontSizeSp: Float,
    searchMatches: List<SearchMatch>,
    activeMatch: SearchMatch?,
    onFontSizeChange: (Float) -> Unit,
    onTyped: () -> Unit,
    onPasteRequested: () -> Unit,
    onCopied: () -> Unit,
    takeSticky: () -> KeyModifiers,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val currentSession by rememberUpdatedState(session)
    val latestOnTyped by rememberUpdatedState(onTyped)
    val latestPaste by rememberUpdatedState(onPasteRequested)
    val latestCopied by rememberUpdatedState(onCopied)
    val latestSticky by rememberUpdatedState(takeSticky)
    val latestFont by rememberUpdatedState(onFontSizeChange)
    var view by remember { mutableStateOf<TerminalView?>(null) }

    val listener = remember {
        object : TerminalViewListener {
            override fun onInput(bytes: ByteArray) = currentSession.send(bytes)
            override fun onTyped(text: String) {
                currentSession.trackTyped(text)
                latestOnTyped()
            }

            override fun onEditingKey(key: TerminalKey, modifiers: KeyModifiers) {
                currentSession.markLineUnreliable()
                latestOnTyped()
            }

            override fun onLineCancelled() {
                currentSession.cancelLine()
                latestOnTyped()
            }

            override fun onGridSizeChanged(columns: Int, rows: Int) = currentSession.resize(columns, rows)
            override fun onFontSizeChanged(sp: Float) = latestFont(sp)
            override fun onCopy(text: String) {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("terminal", text)))
                    latestCopied()
                }
            }

            override fun onPasteRequested() = latestPaste()
            override fun takeStickyModifiers(): KeyModifiers = latestSticky()
        }
    }

    HideKeyboardOnLeave()
    AndroidView(
        modifier = modifier,
        factory = { context ->
            TerminalView(context, listener).also {
                view = it
                controller.view = it
            }
        },
        update = { v ->
            if (v.emulator !== session.emulator) v.emulator = session.emulator
            v.colorScheme = TerminalColorScheme.byId(session.preferences.colorScheme)
            v.backspaceSendsDelete = session.preferences.backspaceSendsDelete
            v.fontSizeSp = fontSizeSp
            v.searchMatches = searchMatches
            v.activeMatch = activeMatch
            controller.view = v
        },
        onRelease = { controller.view = null },
    )

    // Redraw on every screen change; invalidation is coalesced to the display frame rate.
    LaunchedEffect(session, view) {
        val v = view ?: return@LaunchedEffect
        session.screenVersion.collect { v.postInvalidateOnAnimation() }
    }
    LaunchedEffect(session, view) { view?.showKeyboard() }
}
