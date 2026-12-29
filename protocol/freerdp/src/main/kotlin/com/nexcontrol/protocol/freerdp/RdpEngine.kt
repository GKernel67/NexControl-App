package com.nexcontrol.protocol.freerdp

import android.view.Surface

/**
 * The protocol engine behind one remote desktop session: [FreeRdpConnection] in the app, a fake in tests.
 * Input methods are called on the UI thread and must not block.
 */
interface RdpEngine {
    /** Applies the connection arguments and starts connecting in the background. */
    fun start(arguments: List<String>): Boolean

    fun disconnect()

    /** Frees the engine (after the session closed); may block until its threads finished. */
    fun release()

    /** Starts drawing into the session view's [surface] (UI thread, from surfaceCreated). */
    fun attachSurface(surface: Surface)

    /** The surface is going away (UI thread, from surfaceDestroyed): returns once nothing draws into it any more. */
    fun detachSurface(surface: Surface)

    /** Stops drawing while the view is not visible; changes are drawn when it is visible again. */
    fun setRenderingPaused(paused: Boolean)

    /** Where the desktop is drawn in the view (zoom and pan); applied on the GPU, nothing is re-decoded. */
    fun setViewTransform(transform: ViewTransform)

    /** The local pointer image drawn over the desktop; null draws none. */
    fun setCursor(shape: PointerShape?)

    /** The local pointer position in desktop pixels, drawn on the next display frame (before the server answers). */
    fun setCursorPosition(x: Float, y: Float)

    fun networkStats(): NetworkStats?

    /** Asks the server to resize the desktop; false if it cannot. */
    fun requestDesktopSize(width: Int, height: Int): Boolean

    fun sendPointer(x: Int, y: Int, flags: Int)

    fun sendKey(virtualKey: Int, down: Boolean)

    /** One UTF-16 code unit as a Unicode keyboard event (press and release). */
    fun sendUnicode(codeUnit: Char)

    fun sendClipboard(text: String)
}
