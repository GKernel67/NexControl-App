package com.nexcontrol.core.domain

import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.NexException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject

/** Result of a TCP reachability check: either a connect latency or a classified error. */
sealed interface ProbeResult {
    data class Reachable(val latencyMillis: Long, val resolvedAddress: String) : ProbeResult
    data class Unreachable(val error: NexException) : ProbeResult
}

/**
 * Opens (and immediately closes) a TCP connection. Used by "Test connection" in editors and by
 * server-status monitoring; it does not authenticate or send protocol data.
 */
class NetworkProbe @Inject constructor() {
    suspend fun probe(host: String, port: Int, timeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS): ProbeResult =
        withContext(Dispatchers.IO) {
            val start = System.nanoTime()
            try {
                Socket().use { socket ->
                    val address = InetSocketAddress(host, port)
                    socket.connect(address, timeoutMillis)
                    ProbeResult.Reachable((System.nanoTime() - start) / NANOS_PER_MILLI, address.address?.hostAddress ?: host)
                }
            } catch (e: Exception) {
                ProbeResult.Unreachable(ErrorClassifier.classify(e, host))
            }
        }

    private companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 5_000
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
