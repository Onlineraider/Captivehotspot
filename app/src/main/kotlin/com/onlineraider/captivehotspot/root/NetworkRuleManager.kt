package com.onlineraider.captivehotspot.root

import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.Hotspot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns every firewall rule of the portal. All rules live in dedicated chains (CPH_*) so cleanup
 * is exact and never touches rules of Android's tethering stack.
 *
 *  nat    PREROUTING -i <if> -> CPH_PRE : [whitelist RETURN...] udp/53 -> REDIRECT dns, tcp/80 -> REDIRECT http
 *  filter FORWARD    -i <if> -> CPH_FWD : [whitelist RETURN...] reject/drop everything else (pre-login)
 *  filter INPUT      -i <if> -> CPH_IN  : accept the portal's own TCP/HTTP and UDP/DNS ports
 *  ip6tables FORWARD -i <if> -> CPH_FWD6: [whitelist (MAC) RETURN...] drop (no IPv6 bypass)
 */
class NetworkRuleManager {
    data class Applied(
        val hotspot: Hotspot,
        val dnsPort: Int,
        val httpPort: Int,
        val httpsBlock: Boolean,
    )

    private val mutex = Mutex()
    private val whitelist = HashMap<String, String>() // mac -> ip currently in the chains
    private var useMac = true
    private val lastBytes = HashMap<String, Long>() // mac -> bytes of the current rule pair at last poll

    // Web filter / log: also send the DNS (and optionally block DoT) of already logged-in clients through us.
    private var dnsRedirect = false
    private var blockDot = false

    @Volatile var applied: Applied? = null
        private set
    @Volatile var lastError: String? = null
        private set

    val isApplied: Boolean get() = applied != null

    private val macRe = Regex("^[0-9a-f]{2}(:[0-9a-f]{2}){5}$")
    private val ipRe = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val ifRe = Regex("^[A-Za-z0-9_.-]{1,15}$")

    suspend fun apply(hs: Hotspot, dnsPort: Int, httpPort: Int, httpsBlock: Boolean): Boolean = mutex.withLock {
        if (!ifRe.matches(hs.name)) {
            lastError = Strings.trf("Ungültiger Interface-Name: %s", hs.name)
            return false
        }
        RootShell.run(cleanupScript())
        whitelist.clear()
        lastBytes.clear()
        applied = null
        val i = hs.name
        val https = if (httpsBlock) "REJECT --reject-with tcp-reset" else "DROP"
        val httpsUdp = if (httpsBlock) "REJECT --reject-with icmp-port-unreachable" else "DROP"
        val script = """
            (
            set -e
            $IPT -t nat -N CPH_PRE
            $IPT -t nat -A CPH_PRE -p udp --dport 53 -j REDIRECT --to-ports $dnsPort
            $IPT -t nat -A CPH_PRE -p tcp --dport 80 -j REDIRECT --to-ports $httpPort
            $IPT -t nat -I PREROUTING 1 -i $i -j CPH_PRE
            $IPT -N CPH_FWD
            $IPT -A CPH_FWD -p tcp --dport 53 -j REJECT --reject-with tcp-reset
            $IPT -A CPH_FWD -p tcp --dport 443 -j $https
            $IPT -A CPH_FWD -p udp --dport 443 -j $httpsUdp
            $IPT -A CPH_FWD -j DROP
            $IPT -I FORWARD 1 -i $i -j CPH_FWD
            $IPT -N CPH_IN
            $IPT -A CPH_IN -p tcp --dport $httpPort -j ACCEPT
            $IPT -A CPH_IN -p udp --dport $dnsPort -j ACCEPT
            $IPT -A CPH_IN -p tcp --dport $dnsPort -j ACCEPT
            $IPT -I INPUT 1 -i $i -j CPH_IN
            $IPT -N CPH_OUT
            $IPT -I FORWARD 1 -o $i -j CPH_OUT
            )
        """.trimIndent()
        val (ok, out) = RootShell.run(script)
        if (!ok) {
            lastError = Strings.trf("iptables-Regeln konnten nicht gesetzt werden: %s", out.takeLast(3).joinToString(" "))
            RootShell.run(cleanupScript())
            return false
        }
        // IPv6: best effort, many kernels lack ip6tables filter support.
        RootShell.run(
            "$IP6T -N CPH_FWD6 2>/dev/null && $IP6T -A CPH_FWD6 -j DROP && $IP6T -I FORWARD 1 -i $i -j CPH_FWD6; true"
        )
        // Probe MAC match support (xt_mac); fall back to IP-only whitelisting if missing.
        val probe = RootShell.run(
            "$IPT -I CPH_FWD 1 -m mac --mac-source 02:00:00:00:00:01 -j RETURN && $IPT -D CPH_FWD -m mac --mac-source 02:00:00:00:00:01 -j RETURN"
        )
        useMac = probe.first
        applied = Applied(hs, dnsPort, httpPort, httpsBlock)
        lastError = null
        true
    }

    /** Whether our jump rules are still the first rule of their parent chains. */
    suspend fun verifyAndFix(): Boolean = mutex.withLock {
        val a = applied ?: return true
        val i = a.hotspot.name
        val (_, out) = RootShell.run(
            "$IPT -t nat -S PREROUTING | sed -n 2p; $IPT -S FORWARD | sed -n 2,3p; $IPT -S INPUT | sed -n 2p"
        )
        val okNat = out.any { it.contains("-j CPH_PRE") }
        val okFwd = out.any { it.contains("-j CPH_FWD") && it.contains("FORWARD") }
        val okOut = out.any { it.contains("-j CPH_OUT") }
        val okIn = out.any { it.contains("-j CPH_IN") }
        if (okNat && okFwd && okOut && okIn) return true
        // Rules were removed or pushed down by the tethering stack: re-insert our jumps first.
        val fix = listOf(
            "while $IPT -t nat -D PREROUTING -i $i -j CPH_PRE 2>/dev/null; do :; done",
            "while $IPT -D FORWARD -i $i -j CPH_FWD 2>/dev/null; do :; done",
            "while $IPT -D INPUT -i $i -j CPH_IN 2>/dev/null; do :; done",
            "while $IPT -D FORWARD -o $i -j CPH_OUT 2>/dev/null; do :; done",
            "$IPT -I FORWARD 1 -o $i -j CPH_OUT",
            "$IPT -t nat -I PREROUTING 1 -i $i -j CPH_PRE",
            "$IPT -I FORWARD 1 -i $i -j CPH_FWD",
            "$IPT -I INPUT 1 -i $i -j CPH_IN",
            "while $IP6T -D FORWARD -i $i -j CPH_FWD6 2>/dev/null; do :; done; $IP6T -I FORWARD 1 -i $i -j CPH_FWD6 2>/dev/null; true",
        )
        val (ok, _) = RootShell.run(fix)
        if (!ok) {
            // chains might be gone entirely -> caller re-applies
            applied = null
        }
        ok
    }

    /** Turns DNS redirection for logged-in clients on/off (web filter or log); re-writes existing rules. */
    suspend fun setDnsRedirect(on: Boolean, blockEncrypted: Boolean) = mutex.withLock {
        val dot = on && blockEncrypted
        if (on == dnsRedirect && dot == blockDot) return@withLock
        dnsRedirect = on
        blockDot = dot
        if (applied == null || whitelist.isEmpty()) return@withLock
        RootShell.run(whitelist.flatMap { (mac, ip) -> revokeCmds(mac, ip) + allowCmds(mac, ip) })
    }

    /** Adds [mac]/[ip] to the whitelist chains. */
    suspend fun allow(mac: String, ip: String): Boolean = mutex.withLock {
        if (applied == null) return false
        val m = mac.lowercase()
        if (!macRe.matches(m) || !ipRe.matches(ip)) return false
        if (whitelist[m] == ip) return true
        val cmds = mutableListOf<String>()
        whitelist[m]?.let { old -> cmds += revokeCmds(m, old) }
        cmds += allowCmds(m, ip)
        val (ok, _) = RootShell.run(cmds)
        if (ok) {
            whitelist[m] = ip
            lastBytes[m] = 0L // fresh rules start counting at zero
        }
        ok
    }

    suspend fun revoke(mac: String): Boolean = mutex.withLock {
        val m = mac.lowercase()
        val ip = whitelist.remove(m) ?: return true
        lastBytes.remove(m)
        if (applied == null) return true
        RootShell.run(revokeCmds(m, ip) + "conntrack -D -s $ip >/dev/null 2>&1; true")
        true
    }

    /** Brings the chains in line with [desired] (mac -> ip). */
    suspend fun sync(desired: Map<String, String>) = mutex.withLock {
        if (applied == null) return@withLock
        val cmds = mutableListOf<String>()
        val newMap = HashMap(whitelist)
        for ((mac, ip) in whitelist) {
            val want = desired[mac]
            if (want == null || want != ip) {
                cmds += revokeCmds(mac, ip)
                if (want == null) cmds += "conntrack -D -s $ip >/dev/null 2>&1; true"
                newMap.remove(mac)
                lastBytes.remove(mac)
            }
        }
        for ((mac, ip) in desired) {
            if (!macRe.matches(mac) || !ipRe.matches(ip)) continue
            if (newMap[mac] != ip) {
                cmds += allowCmds(mac, ip)
                newMap[mac] = ip
                lastBytes[mac] = 0L
            }
        }
        if (cmds.isNotEmpty()) {
            RootShell.run(cmds)
            whitelist.clear()
            whitelist.putAll(newMap)
        }
    }

    fun whitelisted(): Map<String, String> = HashMap(whitelist)

    /** New bytes (up + down) per whitelisted MAC since the previous call, read from iptables counters. */
    suspend fun pollBytes(): Map<String, Long> = mutex.withLock {
        if (applied == null || whitelist.isEmpty()) return@withLock emptyMap()
        val (_, out) = RootShell.run("$IPT -nvxL CPH_FWD; echo '---'; $IPT -nvxL CPH_OUT")
        val sep = out.indexOf("---")
        if (sep < 0) return@withLock emptyMap()
        val perIp = HashMap<String, Long>()
        fun parse(lines: List<String>, srcColumn: Boolean) {
            for (l in lines) {
                val t = l.trim().split(Regex("\\s+"))
                if (t.size < 9 || t[0].toLongOrNull() == null || t[2] != "RETURN") continue
                val ip = if (srcColumn) t[7] else t[8]
                if (!ipRe.matches(ip)) continue
                perIp[ip] = (perIp[ip] ?: 0L) + (t[1].toLongOrNull() ?: 0L)
            }
        }
        parse(out.subList(0, sep), true)
        parse(out.subList(sep + 1, out.size), false)
        val deltas = HashMap<String, Long>()
        for ((mac, ip) in whitelist) {
            val total = perIp[ip] ?: continue
            val last = lastBytes[mac] ?: 0L
            val d = if (total >= last) total - last else total // counter reset -> start over
            lastBytes[mac] = total
            if (d > 0) deltas[mac] = d
        }
        deltas
    }

    /** Removes every rule and chain this app ever created. Safe to call at any time. */
    suspend fun cleanup(): Boolean = mutex.withLock {
        val (ok, _) = RootShell.run(cleanupScript())
        whitelist.clear()
        applied = null
        ok
    }

    private fun allowCmds(mac: String, ip: String): List<String> {
        val m = if (useMac) "-m mac --mac-source $mac" else ""
        val cmds = mutableListOf(
            "$IPT -t nat -C CPH_PRE -s $ip $m -j RETURN 2>/dev/null || $IPT -t nat -I CPH_PRE 1 -s $ip $m -j RETURN",
            "$IPT -C CPH_FWD -s $ip $m -j RETURN 2>/dev/null || $IPT -I CPH_FWD 1 -s $ip $m -j RETURN",
            "$IPT -C CPH_OUT -d $ip -j RETURN 2>/dev/null || $IPT -A CPH_OUT -d $ip -j RETURN",
        )
        if (useMac) {
            cmds += "$IP6T -C CPH_FWD6 -m mac --mac-source $mac -j RETURN 2>/dev/null || $IP6T -I CPH_FWD6 1 -m mac --mac-source $mac -j RETURN 2>/dev/null; true"
        }
        if (dnsRedirect) {
            val dp = applied?.dnsPort ?: 0
            for (proto in listOf("udp", "tcp")) {
                val r = "-s $ip $m -p $proto --dport 53 -j REDIRECT --to-ports $dp"
                cmds += "$IPT -t nat -C CPH_PRE $r 2>/dev/null || $IPT -t nat -I CPH_PRE 1 $r"
            }
            if (blockDot) {
                for ((proto, rej) in listOf("tcp" to "tcp-reset", "udp" to "icmp-port-unreachable")) {
                    val r = "-s $ip $m -p $proto --dport 853 -j REJECT --reject-with $rej"
                    cmds += "$IPT -C CPH_FWD $r 2>/dev/null || $IPT -I CPH_FWD 1 $r"
                }
            }
        }
        return cmds
    }

    private fun revokeCmds(mac: String, ip: String): List<String> {
        val m = if (useMac) "-m mac --mac-source $mac" else ""
        val cmds = mutableListOf(
            "while $IPT -t nat -D CPH_PRE -s $ip $m -j RETURN 2>/dev/null; do :; done",
            "while $IPT -D CPH_FWD -s $ip $m -j RETURN 2>/dev/null; do :; done",
            "while $IPT -D CPH_OUT -d $ip -j RETURN 2>/dev/null; do :; done",
        )
        if (useMac) {
            cmds += "while $IP6T -D CPH_FWD6 -m mac --mac-source $mac -j RETURN 2>/dev/null; do :; done; true"
        }
        val dp = applied?.dnsPort ?: 0
        for (proto in listOf("udp", "tcp")) {
            cmds += "while $IPT -t nat -D CPH_PRE -s $ip $m -p $proto --dport 53 -j REDIRECT --to-ports $dp 2>/dev/null; do :; done"
        }
        cmds += "while $IPT -D CPH_FWD -s $ip $m -p tcp --dport 853 -j REJECT --reject-with tcp-reset 2>/dev/null; do :; done"
        cmds += "while $IPT -D CPH_FWD -s $ip $m -p udp --dport 853 -j REJECT --reject-with icmp-port-unreachable 2>/dev/null; do :; done"
        return cmds
    }

    companion object {
        private const val IPT = "iptables -w"
        private const val IP6T = "ip6tables -w"

        /** Generic cleanup that does not need to know the interface or what was applied. */
        fun cleanupScript(): String {
            fun block(tool: String, table: String, parent: String, chain: String): String {
                val t = if (table.isEmpty()) "" else "-t $table"
                return """
                    $tool $t -S $parent 2>/dev/null | grep -- "-j $chain${'$'}" | sed 's/^-A/-D/' | while read -r r; do $tool $t ${'$'}r 2>/dev/null; done
                    $tool $t -F $chain 2>/dev/null; $tool $t -X $chain 2>/dev/null
                """.trimIndent()
            }
            return listOf(
                block(IPT, "nat", "PREROUTING", "CPH_PRE"),
                block(IPT, "", "FORWARD", "CPH_FWD"),
                block(IPT, "", "INPUT", "CPH_IN"),
                block(IPT, "", "FORWARD", "CPH_OUT"),
                block(IP6T, "", "FORWARD", "CPH_FWD6"),
                "true",
            ).joinToString("\n")
        }
    }
}
