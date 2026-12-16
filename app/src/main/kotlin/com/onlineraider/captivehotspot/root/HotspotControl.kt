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

    private suspend fun report(cmdShown: String, output: String, started: Boolean) {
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

    suspend fun start(ssid: String, sec: HotspotSecurity, pass: String, band: String, manualIface: String?): HotspotStartResult {
        validate(ssid, sec, pass, band)?.let { return HotspotStartResult(null, it) }
        val pw = if (sec.needsPassword) " ${q(pass)}" else ""
        val (_, out) = RootShell.run("$CMD wifi start-softap ${q(ssid)} ${sec.arg}$pw -b $band 2>&1")
        val text = out.joinToString("\n").trim()
        val shown = "cmd wifi start-softap ${q(ssid)} ${sec.arg}${if (sec.needsPassword) " '***'" else ""} -b $band"
        // The command's wording differs between Android versions: judge by whether the interface appears.
        repeat(10) {
            delay(1000)
            HotspotDetector.detect(manualIface)?.let { report(shown, text, true); return HotspotStartResult(it, text) }
        }
        report(shown, text, false)
        return HotspotStartResult(null, text)
    }

    /** Tries a short 6 GHz (WPA3) test hotspot. True only if it really comes up. The hotspot is stopped again afterwards. */
    suspend fun probeSixGhz(manualIface: String?): Boolean {
        val (_, o) = RootShell.run("$CMD wifi start-softap ${q("cph-6ghz-test")} wpa3 ${q("probe-12345678")} -b 6 2>&1")
        var ok = false
        repeat(8) {
            if (ok) return@repeat
            delay(1000)
            ok = HotspotDetector.detect(manualIface) != null
        }
        report("cmd wifi start-softap 'cph-6ghz-test' wpa3 '***' -b 6 (6 GHz test)", o.joinToString("\n").trim(), ok)
        RootShell.run("$CMD wifi stop-softap 2>&1")
        delay(1500)
        return ok
    }

    suspend fun stop(): String =
        RootShell.run("$CMD wifi stop-softap 2>&1").second.joinToString("\n").trim()
}
