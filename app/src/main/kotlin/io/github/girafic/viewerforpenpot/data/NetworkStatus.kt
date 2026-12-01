package io.github.girafic.viewerforpenpot.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the device has a way to the network at all (the iOS app's `NetworkStatus`).
 *
 * "Online" only means a network exists: a server may still be out of reach (a dead Wi-Fi, a
 * stopped devenv), so the offline copies also answer when a request fails for want of a
 * connection ([io.github.girafic.viewerforpenpot.offline.OfflineStore.isConnectivityError]).
 * "Offline" is certain, though: then the app takes what it kept at once, instead of waiting
 * for requests to fail, and draws nothing new, since a board's fonts and images come from the
 * server. Observable by Compose.
 */
class NetworkStatus(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /** `true` until the system says otherwise. */
    var isOnline by mutableStateOf(connectivity?.let(::hasInternet) ?: true)
        private set

    init {
        connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                isOnline = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }

            override fun onLost(network: Network) {
                isOnline = false
            }
        })
    }

    private fun hasInternet(manager: ConnectivityManager): Boolean =
        manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
