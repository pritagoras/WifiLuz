package com.pritagoras.volvio.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

fun NetworkCapabilities.toWifiLink(id: Any) = WifiLink(
    id = id,
    hasInternet = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
    validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
    captivePortal = hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
)

/**
 * Event-driven view of the Wi-Fi networks (no polling). [onChange] runs on the main thread.
 * It reads no network names and needs no location permission.
 */
class WifiLinkMonitor(
    context: Context,
    private val onChange: (wifiEnabled: Boolean, links: List<WifiLink>) -> Unit
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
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
                if (started && links.remove(network) != null) emit()
            }
        }
    }

    private val wifiStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (started) emit()
        }
    }

    fun start() {
        if (started) return
        started = true
        ContextCompat.registerReceiver(
            appContext,
            wifiStateReceiver,
            IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching { connectivityManager.registerNetworkCallback(request, callback) }
        emit()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        runCatching { appContext.unregisterReceiver(wifiStateReceiver) }
        links.clear()
    }

    private fun put(network: Network, link: WifiLink) {
        mainHandler.post {
            // Signal strength changes also arrive here; ignore updates that change nothing.
            if (started && links.put(network, link) != link) emit()
        }
    }

    private fun emit() {
        val enabled = wifiManager.isWifiEnabled
        if (!enabled) links.clear()
        onChange(enabled, links.values.toList())
    }
}
