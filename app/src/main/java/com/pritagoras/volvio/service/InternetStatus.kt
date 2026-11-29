package com.pritagoras.volvio.service

/** One connected Wi-Fi network. [id] is the Android `Network` object. */
data class WifiLink(
    val id: Any,
    /** NET_CAPABILITY_VALIDATED: Android checked that Internet really works. */
    val validated: Boolean
)

enum class InternetStatus {
    DISCONNECTED,
    NO_INTERNET,
    ONLINE
}

fun classifyWifi(links: Collection<WifiLink>): InternetStatus = when {
    links.isEmpty() -> InternetStatus.DISCONNECTED
    links.any { it.validated } -> InternetStatus.ONLINE
    else -> InternetStatus.NO_INTERNET
}
