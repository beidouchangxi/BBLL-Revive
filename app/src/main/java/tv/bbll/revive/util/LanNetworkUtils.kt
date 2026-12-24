package tv.bbll.revive.util

import java.net.Inet4Address
import java.net.NetworkInterface

object LanNetworkUtils {

    fun resolveLanIpv4(): String {
        val candidates = mutableListOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val ni = ifaces.nextElement()
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isNotEmpty()) {
                            candidates.add(ip)
                        }
                    }
                }
            }
        }
        return candidates.firstOrNull { it.startsWith("192.168.") }
            ?: candidates.firstOrNull { it.startsWith("10.") }
            ?: candidates.firstOrNull { it.startsWith("172.") }
            ?: candidates.firstOrNull().orEmpty()
    }
}
