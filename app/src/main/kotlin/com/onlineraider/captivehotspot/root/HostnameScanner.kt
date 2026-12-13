package com.onlineraider.captivehotspot.root

/**
 * Finds the device names clients announce in DHCP (the "hostname" shown in Android's own hotspot list).
 * The DHCP server's state is read from `dumpsys` (and the old dnsmasq lease file); the exact output differs
 * between Android versions, so lines are parsed leniently: any line holding a MAC address and a hostname.
 */
object HostnameScanner {
    private val macRe = Regex("""\b([0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5})\b""")
    private val hostRe = Regex("""hostname\W{1,3}([^\s,;}\])"']+)""", RegexOption.IGNORE_CASE)
    private val okName = Regex("""^[\p{L}\p{N}][\p{L}\p{N}._ '-]{0,62}$""")
    private val bad = setOf("null", "none", "unknown", "android", "localhost", "-", "*")

    suspend fun scan(): Map<String, String> {
        val out = RootShell.lines(
            "dumpsys tethering 2>/dev/null; echo '###'; dumpsys network_stack 2>/dev/null; echo '###'; cat /data/misc/dhcp/dnsmasq.leases 2>/dev/null"
        )
        return parse(out)
    }

    fun parse(lines: List<String>): Map<String, String> {
        val res = LinkedHashMap<String, String>()
        for (raw in lines) {
            val l = raw.trim()
            val mac = macRe.find(l)?.groupValues?.get(1)?.lowercase() ?: continue
            // dnsmasq.leases: "<expiry> <mac> <ip> <hostname|*> <client-id>"
            val dn = l.split(Regex("\\s+"))
            val name = if (dn.size >= 5 && dn[1].equals(mac, true) && dn[0].all { it.isDigit() }) dn[3]
            else hostRe.find(l)?.groupValues?.get(1)
            val n = name?.trim()?.trim('"', '\'') ?: continue
            if (n.lowercase() in bad || !okName.matches(n)) continue
            res[mac] = n
        }
        return res
    }
}
