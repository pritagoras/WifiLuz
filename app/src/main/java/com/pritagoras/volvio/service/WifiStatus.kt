package com.pritagoras.volvio.service

import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * True if any network uses Wi-Fi, even when it is not the default one
 * (for example, Wi-Fi without internet while mobile data is active).
 */
@Suppress("DEPRECATION")
fun ConnectivityManager.isOnWifi(): Boolean = allNetworks.any { network ->
    getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
}
