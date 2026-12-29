package com.nexcontrol.feature.rdp.input

import com.nexcontrol.protocol.freerdp.VirtualKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where keyboard input goes: virtual keys (sent as scancodes) and Unicode code units. */
interface KeySink {
    fun key(virtualKey: Int, down: Boolean)

    /** One UTF-16 code unit as a Unicode keyboard event (press and release). */
    fun unicode(codeUnit: Char)
}

enum class ModifierKey(val virtualKey: Int, val rightKey: Int) {
    CTRL(VirtualKeys.LCONTROL, VirtualKeys.RCONTROL),
    ALT(VirtualKeys.LMENU, VirtualKeys.RMENU),
    SHIFT(VirtualKeys.LSHIFT, VirtualKeys.RSHIFT),
    WIN(VirtualKeys.LWIN, VirtualKeys.RWIN),
}

/** Extra-keys modifier state: one-shot after a tap, locked after a double tap. */
enum class ModifierState { OFF, ONCE, LOCKED }

/**
 * Keyboard input for a remote desktop session.
 *
 * - Soft keyboard text arrives through the view's InputConnection ([commitText], [setComposingText], …).
 *   Text is sent as Unicode keyboard events, one per UTF-16 code unit (emoji become surrogate pairs), so it
 *   does not depend on the server's keyboard layout. Enter and Tab are sent as keys (scancodes).
 * - While an IME composes (word prediction, CJK), only the difference to what was already sent goes out:
 *   committing the composed word never retypes it, and corrections become Backspaces.
 * - With a sticky modifier active, letters/digits are sent as keys so shortcuts such as Ctrl+C, Alt+Tab or
 *   Win+R work.
 * - Hardware keys are tracked while held so [releaseAll] can lift them when focus is lost — no stuck Ctrl.
 */
class RdpKeyboard(private val sink: KeySink, private val clock: () -> Long = System::currentTimeMillis) {
    private val _modifiers = MutableStateFlow(ModifierKey.entries.associateWith { ModifierState.OFF })
    val modifiers: StateFlow<Map<ModifierKey, ModifierState>> = _modifiers.asStateFlow()

    private val lastTap = mutableMapOf<ModifierKey, Long>()
    private val held = linkedSetOf<Int>()
    private var composing = ""

    // --- Extra-keys bar ---

    /** Tap: off → once, once → off, locked → off; a second tap within [DOUBLE_TAP_MS] locks it instead. */
    fun tapModifier(modifier: ModifierKey) {
        val now = clock()
        val state = _modifiers.value.getValue(modifier)
        val doubleTap = now - (lastTap[modifier] ?: Long.MIN_VALUE / 2) <= DOUBLE_TAP_MS
        lastTap[modifier] = now
        val next = when {
            state == ModifierState.ONCE && doubleTap -> ModifierState.LOCKED
            state == ModifierState.OFF -> ModifierState.ONCE
            else -> ModifierState.OFF
        }
        _modifiers.value = _modifiers.value + (modifier to next)
    }

    /** Presses and releases [virtualKey] together with any active modifiers. */
    fun tap(virtualKey: Int) = withModifiers { press(virtualKey) }

    fun ctrlAltDelete() {
        sink.key(VirtualKeys.LCONTROL, true)
        sink.key(VirtualKeys.LMENU, true)
        sink.key(VirtualKeys.DELETE, true)
        sink.key(VirtualKeys.DELETE, false)
        sink.key(VirtualKeys.LMENU, false)
        sink.key(VirtualKeys.LCONTROL, false)
    }

    // --- IME (InputConnection) ---

    fun commitText(text: CharSequence) {
        val committed = text.toString()
        if (composing.isNotEmpty()) {
            replaceComposing(committed)
            composing = ""
        } else {
            type(committed)
        }
    }

    fun setComposingText(text: CharSequence) = replaceComposing(text.toString())

    fun finishComposingText() {
        composing = ""
    }

    fun deleteSurroundingText(beforeLength: Int, afterLength: Int) {
        repeat(beforeLength) { tap(VirtualKeys.BACK) }
        repeat(afterLength) { tap(VirtualKeys.DELETE) }
    }

    /** The IME's action key (Enter on single-line keyboards). */
    fun editorAction() = tap(VirtualKeys.RETURN)

    // --- Key events ---

    /** A key of a physical keyboard, sent as it happens (held keys auto-repeat on the server like a real keyboard). */
    fun hardwareKey(virtualKey: Int, down: Boolean) {
        if (down) held += virtualKey else held -= virtualKey
        sink.key(virtualKey, down)
    }

    /**
     * A non-text key from the soft keyboard or an injected key event (Backspace, Enter, arrows, a shortcut):
     * pressed and released at once, together with the sticky modifiers and any modifier in [meta] that is
     * down according to the event but was never sent as a key of its own.
     */
    fun softKey(virtualKey: Int, meta: Set<ModifierKey> = emptySet()) {
        val missing = meta.filter { it.virtualKey !in held && it.rightKey !in held }
        missing.forEach { sink.key(it.virtualKey, true) }
        tap(virtualKey)
        missing.asReversed().forEach { sink.key(it.virtualKey, false) }
    }

    /** Lifts every key that is held down (focus lost). Sticky modifiers are not held on the server and stay. */
    fun releaseHeldKeys() {
        held.toList().asReversed().forEach { sink.key(it, false) }
        held.clear()
    }

    /** [releaseHeldKeys] and clears the sticky modifiers (app in the background, session closed). */
    fun releaseAll() {
        releaseHeldKeys()
        _modifiers.value = ModifierKey.entries.associateWith { ModifierState.OFF }
    }

    // --- Internals ---

    private fun replaceComposing(text: String) {
        val common = composing.commonPrefixWith(text).length
        repeat(composing.length - common) { tap(VirtualKeys.BACK) }
        if (text.length > common) type(text.substring(common))
        composing = text
    }

    private fun type(text: String) {
        for (c in text) {
            // Checked per character: a one-shot modifier applies to the next character only.
            val active = _modifiers.value.any { it.value != ModifierState.OFF }
            when {
                c == '\n' || c == '\r' -> tap(VirtualKeys.RETURN)
                c == '\t' -> tap(VirtualKeys.TAB)
                active -> {
                    val vk = shortcutKey(c)
                    if (vk != null) withModifiers { press(vk) } else withModifiers { sink.unicode(c) }
                }
                else -> sink.unicode(c)
            }
        }
    }

    private fun press(vk: Int) {
        sink.key(vk, true)
        sink.key(vk, false)
    }

    private inline fun withModifiers(block: () -> Unit) {
        val active = _modifiers.value.filterValues { it != ModifierState.OFF }.keys.toList()
        active.forEach { sink.key(it.virtualKey, true) }
        block()
        active.asReversed().forEach { sink.key(it.virtualKey, false) }
        if (active.isNotEmpty()) {
            _modifiers.value = _modifiers.value.mapValues { (_, s) -> if (s == ModifierState.ONCE) ModifierState.OFF else s }
        }
    }

    private fun shortcutKey(c: Char): Int? = when (c) {
        in 'a'..'z' -> c.uppercaseChar().code
        in 'A'..'Z', in '0'..'9' -> c.code
        ' ' -> VirtualKeys.SPACE
        else -> null
    }

    private companion object {
        const val DOUBLE_TAP_MS = 350L
    }
}
