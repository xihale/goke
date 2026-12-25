package app.goke.http

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

internal data class NetworkInterfaceSnapshot(
    val name: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
    val isVirtual: Boolean,
    val addresses: List<InetAddress>,
)

internal fun selectLanIpv4(interfaces: Sequence<NetworkInterfaceSnapshot>): String? {
    var fallback: String? = null
    for (iface in interfaces) {
        if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
        val name = iface.name.lowercase()
        for (addr in iface.addresses) {
            if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                val ip = addr.hostAddress ?: continue
                if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap")) {
                    return ip
                }
                if (fallback == null) fallback = ip
            }
        }
    }
    return fallback
}

internal fun detectLanIpv4(): String? =
    runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
        selectLanIpv4(
            sequence {
                while (ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    val isUp = iface.isUp
                    val isLoopback = iface.isLoopback
                    val isVirtual = iface.isVirtual
                    val addrs =
                        if (!isUp || isLoopback || isVirtual) {
                            emptyList()
                        } else {
                            iface.inetAddresses.toList()
                        }
                    yield(
                        NetworkInterfaceSnapshot(
                            name = iface.name,
                            isUp = isUp,
                            isLoopback = isLoopback,
                            isVirtual = isVirtual,
                            addresses = addrs,
                        ),
                    )
                }
            },
        )
    }.getOrNull()
