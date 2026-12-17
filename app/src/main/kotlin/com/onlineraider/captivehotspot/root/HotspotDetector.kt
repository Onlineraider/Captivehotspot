package com.onlineraider.captivehotspot.root

import com.onlineraider.captivehotspot.data.Hotspot
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Finds the interface that serves the Wi-Fi hotspot. Names differ per vendor (ap0, wlan1, wlan0,
 * swlan0, ...), so nothing is hard-coded: candidates are private IPv4 interfaces that are NOT the
 * upstream (an interface with a default route), ranked by well-known names.
 */
object HotspotDetector {
    private val preferred = listOf("ap0", "swlan0", "softap0", "wlan1", "wlan2", "wlan0", "wigig0", "ncm0", "rndis0", "bt-pan")
    private val ignored = Regex("^(lo|dummy.*|tun.*|ppp.*|rmnet.*|ccmni.*|v4-.*|clat.*|ifb.*|ip6.*|sit.*|p2p-.*|tap.*|wg.*)$")
    private val addrLine = Regex("""^\d+:\s+(\S+)\s+inet\s+(\d+\.\d+\.\d+\.\d+)/(\d+)""")

    /** All candidate hotspot interfaces, best first. */
    suspend fun candidates(): List<Hotspot> {
        return if (RootShell.ensureRoot()) viaRoot() else viaJava()
    }

    suspend fun detect(manual: String?): Hotspot? {
        val list = candidates()
        if (manual != null) list.firstOrNull { it.name == manual }?.let { return it }
        return list.firstOrNull()
    }

    private suspend fun viaRoot(): List<Hotspot> {
        val out = RootShell.lines(
            "ip -o -4 addr show 2>/dev/null; echo '---'; ip -4 route show table all 2>/dev/null | grep '^default'"
        )
        val split = out.indexOf("---")
        val addrs = if (split >= 0) out.subList(0, split) else out
        val routes = if (split >= 0) out.subList(split + 1, out.size) else emptyList()
        val upstream = routes.mapNotNull { Regex("""\bdev\s+(\S+)""").find(it)?.groupValues?.get(1) }.toSet()
        val list = addrs.mapNotNull { line ->
            val m = addrLine.find(line.trim()) ?: return@mapNotNull null
            Hotspot(m.groupValues[1], m.groupValues[2], m.groupValues[3].toInt())
        }
        return rank(list.filter { it.name !in upstream })
    }

    private fun viaJava(): List<Hotspot> {
        val list = mutableListOf<Hotspot>()
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address) {
                        list += Hotspot(ni.name, a.hostAddress ?: continue, ia.networkPrefixLength.toInt())
                    }
                }
            }
        }
        return rank(list)
    }

    private fun rank(list: List<Hotspot>): List<Hotspot> {
        val ok = list.filter { h ->
            !ignored.matches(h.name) && isPrivate(h.ip) && h.prefix in 8..30 && h.name.matches(Regex("^[A-Za-z0-9_.-]{1,15}$"))
        }
        return ok.sortedBy { h ->
            val i = preferred.indexOf(h.name)
            if (i >= 0) i else preferred.size
        }
    }

    private fun isPrivate(ip: String): Boolean {
        val p = ip.split(".").mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }
}
