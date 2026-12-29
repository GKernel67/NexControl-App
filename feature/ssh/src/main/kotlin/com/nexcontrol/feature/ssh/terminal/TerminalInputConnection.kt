package com.nexcontrol.feature.ssh.terminal

import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection

/**
 * Bridges the soft keyboard to the terminal. Text is forwarded as soon as the IME commits it; the
 * editable buffer is only used transiently for composing (e.g. CJK input) and is then cleared, so the
 * keyboard never holds a copy of what was typed.
 */
internal class TerminalInputConnection(private val view: TerminalView) : BaseInputConnection(view, true) {

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        super.commitText(text, newCursorPosition)
        flush()
        return true
    }

    override fun finishComposingText(): Boolean {
        super.finishComposingText()
        flush()
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val editable = editable
        if (editable != null && editable.isNotEmpty()) return super.deleteSurroundingText(beforeLength, afterLength)
        // Nothing composed locally: the user is deleting characters on the remote line.
        repeat(beforeLength.coerceAtLeast(1)) { view.sendBackspaceFromIme() }
        return true
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) view.handleKey(event.keyCode, event)
        return true
    }

    private fun flush() {
        val editable = editable ?: return
        val text = editable.toString()
        if (text.isNotEmpty()) {
            editable.clear()
            view.onImeText(text)
        }
    }
}
