package com.nexcontrol.core.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

enum class Transport { WIFI, CELLULAR, ETHERNET, VPN, OTHER, NONE }

data class NetworkStatus(val online: Boolean, val transport: Transport, val metered: Boolean) {
    companion object { val Offline = NetworkStatus(false, Transport.NONE, false) }
}

/** Observes the default network so UIs can explain failures ("You're offline") before trying. */
@Singleton
class NetworkMonitor @Inject constructor(@ApplicationContext context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob())

    val status: StateFlow<NetworkStatus> = callbackFlow {
        fun publish(capabilities: NetworkCapabilities?) {
            trySend(capabilities?.toStatus() ?: NetworkStatus.Offline)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = publish(capabilities)
            override fun onLost(network: Network) = publish(null)
        }
        publish(connectivity.getNetworkCapabilities(connectivity.activeNetwork))
        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), current())

    fun current(): NetworkStatus =
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.toStatus() ?: NetworkStatus.Offline

    private fun NetworkCapabilities.toStatus(): NetworkStatus {
        val transport = when {
            hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
            hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
            hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
            hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
            else -> Transport.OTHER
        }
        return NetworkStatus(
            online = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            transport = transport,
            metered = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        )
    }

    private companion object { const val STOP_TIMEOUT = 5_000L }
}
