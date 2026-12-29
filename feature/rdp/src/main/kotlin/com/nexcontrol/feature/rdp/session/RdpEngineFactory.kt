package com.nexcontrol.feature.rdp.session

import android.content.Context
import com.nexcontrol.protocol.freerdp.FreeRdpConnection
import com.nexcontrol.protocol.freerdp.FreeRdpEvents
import com.nexcontrol.protocol.freerdp.RdpEngine

/** Creates the protocol engine of each session (FreeRDP; tests use a fake that needs no native code). */
interface RdpEngineFactory {
    /** Null when sessions can run on this device; otherwise a technical reason. */
    fun unavailableReason(): String?

    fun create(context: Context, events: FreeRdpEvents): RdpEngine
}

object FreeRdpEngineFactory : RdpEngineFactory {
    override fun unavailableReason(): String? = FreeRdpConnection.unavailableReason()

    override fun create(context: Context, events: FreeRdpEvents): RdpEngine = FreeRdpConnection(context, events)
}
