package com.onlineraider.captivehotspot.root

import com.onlineraider.captivehotspot.data.Hotspot
import com.onlineraider.captivehotspot.data.HotspotSecurity
import kotlinx.coroutines.delay

/** Result of a start attempt: the hotspot interface if it came up, else the system's output for the user. */
data class HotspotStartResult(val hotspot: Hotspot?, val output: String)

/**
 * Starts/stops the Wi-Fi hotspot through Android's `cmd wifi start-softap` shell command (needs root).
 * Which security types/bands work depends on the device; Android answers with an error if it does not
 * support one, and we report that text.
 */
object HotspotControl {
    private const val CMD = "/system/bin/cmd"
    private val bands = setOf("2", "5", "6", "any", "bridged")

    /** True if the phone reports 6 GHz Wi-Fi support (Wi-Fi 6E, Android 11+). */
    fun sixGhzSupported(ctx: android.content.Context): Boolean =
        android.os.Build.VERSION.SDK_INT >= 30 && runCatching {
            (ctx.applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager).is6GHzBandSupported
        }.getOrDefault(false)

    /** Full report of the last start/test attempt (command with the password hidden, device info, output, system log) for bug reports. */
    val debug = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    private suspend fun report(cmdShown: String, output: String, started: Boolean, usage: String = "") {
        val log = if (started) "" else RootShell.lines(
            "logcat -d -t 400 2>/dev/null | grep -iE 'softap|WifiService|hostapd|SoftApManager|country' | tail -25"
        ).joinToString("\n")
        debug.value = buildString {
            appendLine("Captive Hotspot hotspot report")
            appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (${android.os.Build.DEVICE}), Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
            appendLine("Command: $cmdShown")
            appendLine("Interface came up: $started")
            appendLine("Output:")
            appendLine(output.ifBlank { "(empty)" })
            if (usage.isNotBlank()) { appendLine("Usage:"); appendLine(usage) }
            if (log.isNotBlank()) { appendLine("Log:"); appendLine(log) }
        }.take(6000)
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    fun validate(ssid: String, sec: HotspotSecurity, pass: String, band: String): String? = when {
        ssid.isBlank() || ssid.toByteArray().size > 32 -> "Name: 1–32 Zeichen"
        sec.needsPassword && (pass.length < 8 || pass.length > 63) -> "Passwort: 8–63 Zeichen"
        band !in bands -> "Ungültiges Band"
        else -> null
    }

    /** The usage text Android prints for start-softap (differs per version; used to find channel/frequency options). */
    private suspend fun usage(): String =
        RootShell.lines("$CMD wifi help 2>&1 | grep -i -A10 'start-softap'").joinToString("\n").trim()

    /**
     * In some regions (e.g. Germany) a plain "-b 6" is refused because 6 GHz is only allowed on part of the band
     * (5945–6425 MHz). If this Android version offers a channel/frequency option, 6 GHz is retried with a channel
     * inside that range (channel 37 = 6135 MHz, a preferred scanning channel).
     */
    private fun sixGhzExtras(usage: String): List<String> {
        val c = Regex("""(-[a-zA-Z])\s*<?\s*(?:channel|chan)\b""", RegexOption.IGNORE_CASE).find(usage)?.groupValues?.get(1)
        val f = Regex("""(-[a-zA-Z])\s*<?\s*(?:freq|frequency|mhz)""", RegexOption.IGNORE_CASE).find(usage)?.groupValues?.get(1)
        return listOfNotNull(c?.let { "$it 37" }, f?.let { "$it 6135" })
    }

    private suspend fun attempt(args: String, manualIface: String?, seconds: Int): Pair<Hotspot?, String> {
        val (_, out) = RootShell.run("$CMD wifi start-softap $args 2>&1")
        val text = out.joinToString("\n").trim()
        repeat(seconds) {
            delay(1000)
            HotspotDetector.detect(manualIface)?.let { return it to text }
        }
        return null to text
    }

    /**
     * 6 GHz: first with an explicit channel inside the range that is allowed in Europe (channel 37 = 6135 MHz, 80 MHz wide).
     * That is what works where automatic channel selection is refused (confirmed on a Pixel with region DE:
     * `-b 6 -w 80 -f 6135`). Then plain `-b 6`, then whatever channel/frequency option this Android's usage text offers.
     * Returns the hotspot (or null), the last output and the extra arguments of the last attempt.
     */
    private suspend fun startSix(base: String, manualIface: String?, seconds: Int): Triple<Hotspot?, String, String> {
        var text = ""
        var last = ""
        var tried = 0
        suspend fun go(extra: String): Hotspot? {
            if (tried++ > 0) { RootShell.run("$CMD wifi stop-softap 2>&1"); delay(1500) }
            val r = attempt(if (extra.isEmpty()) base else "$base $extra", manualIface, seconds)
            text = r.second; last = extra
            return r.first
        }
        go("-w 80 -f 6135")?.let { return Triple(it, text, last) }
        go("-f 6135")?.let { return Triple(it, text, last) }
        go("")?.let { return Triple(it, text, last) }
        val u = usage()
        for (extra in sixGhzExtras(u)) go(extra)?.let { return Triple(it, text, last) }
        return Triple(null, text + (if (u.isNotBlank()) "\n\nUsage:\n$u" else ""), last)
    }

    suspend fun start(ssid: String, sec: HotspotSecurity, pass: String, band: String, manualIface: String?): HotspotStartResult {
        validate(ssid, sec, pass, band)?.let { return HotspotStartResult(null, it) }
        val pw = if (sec.needsPassword) " ${q(pass)}" else ""
        val base = "${q(ssid)} ${sec.arg}$pw -b $band"
        val shownBase = "${q(ssid)} ${sec.arg}${if (sec.needsPassword) " '***'" else ""} -b $band"
        val hs: Hotspot?
        val text: String
        var shown = "cmd wifi start-softap $shownBase"
        if (band == "6") {
            val r = startSix(base, manualIface, 10)
            hs = r.first; text = r.second
            if (r.third.isNotEmpty()) shown += " ${r.third}"
        } else {
            val r = attempt(base, manualIface, 10)
            hs = r.first; text = r.second
        }
        report(shown, text, hs != null)
        return HotspotStartResult(hs, text)
    }

    /** Tries a short 6 GHz (WPA3) test hotspot. True only if it really comes up. The hotspot is stopped again afterwards. */
    suspend fun probeSixGhz(manualIface: String?): Boolean {
        val base = "${q("cph-6ghz-test")} wpa3 ${q("probe-12345678")} -b 6"
        val r = startSix(base, manualIface, 8)
        val shown = "cmd wifi start-softap 'cph-6ghz-test' wpa3 '***' -b 6 ${r.third} (6 GHz test)".replace("  ", " ")
        report(shown, r.second, r.first != null)
        RootShell.run("$CMD wifi stop-softap 2>&1")
        delay(1500)
        return r.first != null
    }

    suspend fun stop(): String =
        RootShell.run("$CMD wifi stop-softap 2>&1").second.joinToString("\n").trim()
}
