package com.pritagoras.volvio.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper

fun NetworkCapabilities.toWifiLink(id: Any) = WifiLink(
    id = id,
    validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
)

/** Wi-Fi only: mobile data never reaches the callback. */
fun wifiNetworkRequest(): NetworkRequest = NetworkRequest.Builder()
    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
    .build()

/**
 * Event-driven view of the Wi-Fi networks: no polling, timers or wake locks.
 * [onChange] runs on the main thread. It reads no network names.
 */
class WifiLinkMonitor(
    context: Context,
    private val onChange: (links: List<WifiLink>) -> Unit
) {
    private val connectivityManager = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val links = LinkedHashMap<Network, WifiLink>()
    private var started = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // From Android 8 onCapabilitiesChanged always follows; before that, ask once.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return
                put(network, capabilities.toWifiLink(network))
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            put(network, capabilities.toWifiLink(network))
        }

        override fun onLost(network: Network) {
            mainHandler.post {
                if (started && links.remove(network) != null) onChange(links.values.toList())
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        onChange(emptyList())
        runCatching { connectivityManager.registerNetworkCallback(wifiNetworkRequest(), callback) }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        links.clear()
    }

    private fun put(network: Network, link: WifiLink) {
        mainHandler.post {
            // Signal strength changes also arrive here; ignore updates that change nothing.
            if (started && links.put(network, link) != link) onChange(links.values.toList())
        }
    }
}
