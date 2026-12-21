// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reports the current local network (Wi-Fi or Ethernet) as an opaque id, or null when the
 * phone has none (e.g. only mobile data). The id changes when the network changes.
 */
class NetworkMonitor(context: Context) {

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    private val _localNetwork = MutableStateFlow<String?>(null)
    val localNetwork: StateFlow<String?> = _localNetwork.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _localNetwork.value = if (caps.isLocal()) network.toString() else null
        }

        override fun onLost(network: Network) {
            if (_localNetwork.value == network.toString()) _localNetwork.value = null
        }
    }

    private var registered = false

    /** Starts watching the default network; safe to call more than once. */
    @Synchronized
    fun start() {
        if (registered) return
        registered = true
        connectivity.activeNetwork?.let { n ->
            if (connectivity.getNetworkCapabilities(n)?.isLocal() == true) _localNetwork.value = n.toString()
        }
        connectivity.registerDefaultNetworkCallback(callback)
    }

    private fun NetworkCapabilities.isLocal() =
        hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}
