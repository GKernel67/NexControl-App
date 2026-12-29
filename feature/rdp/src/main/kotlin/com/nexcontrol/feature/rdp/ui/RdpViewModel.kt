package com.nexcontrol.feature.rdp.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.feature.rdp.input.KeySink
import com.nexcontrol.feature.rdp.input.RdpKeyboard
import com.nexcontrol.feature.rdp.session.RdpSession
import com.nexcontrol.feature.rdp.session.RdpSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Connects the session screen to the process-wide [RdpSessionManager]. The session itself lives in the
 * manager, so a new screen (or a recreated activity) attaches to the running session instead of reconnecting.
 */
@HiltViewModel
class RdpViewModel @Inject constructor(private val manager: RdpSessionManager) : ViewModel() {
    private val _session = MutableStateFlow<RdpSession?>(null)
    val session: StateFlow<RdpSession?> = _session.asStateFlow()

    private val _openError = MutableStateFlow<NexException?>(null)
    val openError: StateFlow<NexException?> = _openError.asStateFlow()

    private var keyboard: Pair<RdpSession, RdpKeyboard>? = null

    /** Whether remote desktop sessions can run here: checking loads the native libraries, off the main thread. */
    sealed interface Availability {
        data object Checking : Availability

        data object Available : Availability

        data class Unavailable(val reason: String) : Availability
    }

    private val _availability = MutableStateFlow<Availability>(Availability.Checking)
    val availability: StateFlow<Availability> = _availability.asStateFlow()

    init {
        viewModelScope.launch {
            val reason = withContext(Dispatchers.IO) { manager.unavailableReason() }
            _availability.value = reason?.let(Availability::Unavailable) ?: Availability.Available
        }
    }

    fun open(connectionId: ConnectionId, widthPx: Int, heightPx: Int) {
        if (_session.value?.connection?.id == connectionId) return
        viewModelScope.launch {
            try {
                _openError.value = null
                _session.value = manager.open(connectionId, widthPx, heightPx)
            } catch (e: Exception) {
                _openError.value = e as? NexException ?: ErrorClassifier.classify(e)
            }
        }
    }

    /** The keyboard state (sticky modifiers, composing text) of [session]; survives view recreation. */
    fun keyboardFor(session: RdpSession): RdpKeyboard =
        keyboard?.takeIf { it.first === session }?.second ?: RdpKeyboard(
            object : KeySink {
                override fun key(virtualKey: Int, down: Boolean) = session.sendKey(virtualKey, down)

                override fun unicode(codeUnit: Char) = session.sendUnicode(codeUnit)
            },
        ).also { keyboard = session to it }

    /** Starts a fresh session from the saved connection, so edits made since the last attempt apply. */
    fun reconnect() = reopen { manager.reopen(it) }

    /** Reconnects with fewer colours and no desktop effects (or back to the connection's settings). */
    fun setLowBandwidth(enabled: Boolean) = reopen { manager.reopen(it, lowBandwidth = enabled) }

    private fun reopen(action: suspend (RdpSession) -> RdpSession) {
        val previous = _session.value ?: return
        viewModelScope.launch {
            try {
                _openError.value = null
                _session.value = action(previous)
            } catch (e: Exception) {
                _openError.value = e as? NexException ?: ErrorClassifier.classify(e)
            }
        }
    }

    /** Ends the session (leaving the screen alone keeps it running in the background). */
    fun disconnect() {
        _session.value?.let(manager::close)
    }
}
