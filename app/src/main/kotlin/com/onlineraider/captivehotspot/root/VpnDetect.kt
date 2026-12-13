package com.onlineraider.captivehotspot.root

/** The VPN's interface and the routing table that holds its default route. */
data class VpnInfo(val tun: String, val table: String)

/** State of the Magisk "VPN Tether" module (narakai/magisk-vpn-tether), if installed. */
data class VpnModule(val installed: Boolean = false, val state: String? = null) {
    val active: Boolean get() = state == "ON" || state == "PARTIAL"
}

/** What the VPN screen shows. */
data class VpnStatus(
    val vpn: VpnInfo? = null,
    val module: VpnModule = VpnModule(),
    /** Some other tool routes all hotspot traffic into a table (module or similar), e.g. "20500 iif wlan1 lookup 1033". */
    val externalRouting: String? = null,
    val routedClients: Int = 0,
    val checked: Boolean = false,
)

/** Read-only probes (plus module on/off) for VPN routing. Everything runs as root. */
object VpnDetect {
    const val MODULE_DIR = "/data/adb/modules/vpn_tether"
    private const val MODULE_SCRIPT = "$MODULE_DIR/vpn-tether.sh"
    private const val MODULE_CONF = "/data/adb/vpn-tether.conf"
    private val devRe = Regex("^(tun|wg|ppp|tap)")
    private val shellSafe = Regex("^[A-Za-z0-9_.:-]{1,32}$")

    /**
     * Finds the VPN: [override] if given, else `TUN` from the module's /data/adb/vpn-tether.conf, else the first
     * tun, wg, ppp or tap interface with an IPv4 default route in its own table (same rule the module uses).
     */
    suspend fun detect(override: String): VpnInfo? {
        val (_, out) = RootShell.run("/system/bin/ip -4 route show table all 2>/dev/null; echo '---'; cat $MODULE_CONF 2>/dev/null")
        val sep = out.indexOf("---")
        val routes = if (sep >= 0) out.subList(0, sep) else out
        val conf = if (sep >= 0) out.subList(sep + 1, out.size) else emptyList()
        var want = override.trim()
        if (want.isEmpty()) {
            want = conf.firstNotNullOfOrNull { Regex("""^\s*TUN\s*=\s*["']?([^"'\s#]*)""").find(it)?.groupValues?.get(1) }.orEmpty()
        }
        for (l in routes) {
            val t = l.trim().split(Regex("\\s+"))
            if (t.size < 5 || t[0] != "default" || t[1] != "dev" || t[3] != "table") continue
            val dev = t[2]
            val ok = if (want.isNotEmpty()) dev == want else devRe.containsMatchIn(dev)
            if (ok && shellSafe.matches(dev) && shellSafe.matches(t[4])) return VpnInfo(dev, t[4])
        }
        return null
    }

    suspend fun module(): VpnModule {
        val (_, out) = RootShell.run(
            "if [ -f $MODULE_SCRIPT ] && [ ! -f $MODULE_DIR/disable ] && [ ! -f $MODULE_DIR/remove ]; then echo installed; sh $MODULE_SCRIPT status 2>/dev/null | head -n 1; fi",
        )
        if (out.firstOrNull() != "installed") return VpnModule()
        return VpnModule(true, out.getOrNull(1)?.trim()?.takeIf { it == "ON" || it == "OFF" || it == "PARTIAL" })
    }

    /** A rule like `20500: from all iif wlan1 lookup 1033`: all hotspot traffic is sent somewhere by someone else. */
    /** Only rules for traffic entering from the hotspot interface [hotspot] count (Android's own iif tun0 rules do not). */
    suspend fun externalRouting(hotspot: String?): String? {
        if (hotspot.isNullOrBlank()) return null
        val (_, out) = RootShell.run("/system/bin/ip rule show 2>/dev/null")
        val re = Regex("""^(\d+):\s+from all iif (\S+) lookup (\S+)""")
        for (l in out) {
            val m = re.find(l.trim()) ?: continue
            val pref = m.groupValues[1].toIntOrNull() ?: continue
            if (m.groupValues[2] != hotspot) continue
            if (pref < 21000) return "${m.groupValues[1]} iif ${m.groupValues[2]} lookup ${m.groupValues[3]}"
        }
        return null
    }

    suspend fun moduleOff(): Boolean = RootShell.run("sh $MODULE_SCRIPT off").first
    suspend fun moduleOn(): Boolean = RootShell.run("sh $MODULE_SCRIPT on").first
}
