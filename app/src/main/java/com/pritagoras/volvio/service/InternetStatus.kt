package com.pritagoras.volvio.service

/** What Android reports about one connected Wi-Fi network. [id] is the `Network` object. */
data class WifiLink(
    val id: Any,
    /** NET_CAPABILITY_INTERNET: the network claims to provide Internet. */
    val hasInternet: Boolean,
    /** NET_CAPABILITY_VALIDATED: Android checked that Internet really works. */
    val validated: Boolean,
    /** NET_CAPABILITY_CAPTIVE_PORTAL: a sign-in page is in the way. */
    val captivePortal: Boolean
)

enum class InternetStatus {
    UNKNOWN,
    WIFI_OFF,
    DISCONNECTED,
    /** Connected to a network that does not offer Internet at all. */
    LOCAL_ONLY,
    /** Not validated yet; it may be a momentary gap. */
    CHECKING,
    NO_INTERNET,
    UNSTABLE,
    CAPTIVE_PORTAL,
    ONLINE
}

/** The network that matters: a working one first, then a portal, then a broken one. */
fun selectLink(links: Collection<WifiLink>, preferredId: Any? = null): WifiLink? =
    links.firstOrNull { it.validated }
        ?: links.firstOrNull { it.captivePortal }
        ?: links.firstOrNull { it.hasInternet && it.id == preferredId }
        ?: links.firstOrNull { it.hasInternet }
        ?: links.firstOrNull()

/** Status of a single snapshot, without any history. */
fun classifyWifi(wifiEnabled: Boolean, links: Collection<WifiLink>): InternetStatus {
    val link = selectLink(links)
    return when {
        link == null -> if (wifiEnabled) InternetStatus.DISCONNECTED else InternetStatus.WIFI_OFF
        link.validated -> InternetStatus.ONLINE
        link.captivePortal -> InternetStatus.CAPTIVE_PORTAL
        link.hasInternet -> InternetStatus.NO_INTERNET
        else -> InternetStatus.LOCAL_ONLY
    }
}
