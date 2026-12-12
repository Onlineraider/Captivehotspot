package com.onlineraider.captivehotspot.root

/** Reads the kernel neighbour table (ARP) of the hotspot interface to find connected clients. */
object ClientScanner {
    data class Neighbour(val ip: String, val mac: String, val state: String)

    private val line = Regex("""^(\d+\.\d+\.\d+\.\d+)\s+.*?lladdr\s+([0-9a-fA-F:]{17})\s+(?:\S+\s+)*?([A-Z]+)\s*$""")
    private val sh = Regex("^[A-Za-z0-9_.-]{1,15}$")

    /**
     * Lists clients; stale entries are probed with a quick ping first so clients that have left
     * disappear (FAILED) and present ones become REACHABLE.
     */
    suspend fun scan(iface: String): List<Neighbour> {
        if (!sh.matches(iface)) return emptyList()
        val script = """
            ip -4 neigh show dev $iface 2>/dev/null
            echo '---'
            for i in ${'$'}(ip -4 neigh show dev $iface 2>/dev/null | grep -E 'STALE|DELAY|PROBE' | cut -d' ' -f1); do
              ping -c 1 -W 1 ${'$'}i >/dev/null 2>&1 &
            done
            wait
            ip -4 neigh show dev $iface 2>/dev/null
        """.trimIndent()
        val out = RootShell.lines(script)
        val idx = out.indexOf("---")
        val after = if (idx >= 0) out.subList(idx + 1, out.size) else out
        // Wait lines (job control noise) are ignored by the regex.
        return after.mapNotNull { parse(it) }
            .filter { it.state != "FAILED" && it.state != "INCOMPLETE" }
    }

    /** Resolves a single client IP to its MAC. */
    suspend fun lookup(ip: String): String? {
        if (!Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(ip)) return null
        return RootShell.lines("ip -4 neigh show $ip 2>/dev/null").mapNotNull { parse(it) }
            .firstOrNull { it.state != "FAILED" && it.state != "INCOMPLETE" }?.mac
    }

    fun parse(raw: String): Neighbour? {
        val m = line.find(raw.trim()) ?: return null
        return Neighbour(m.groupValues[1], m.groupValues[2].lowercase(), m.groupValues[3])
    }
}
