package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.AppGraph
import com.onlineraider.captivehotspot.Ports
import fi.iki.elonen.NanoHTTPD

/** Owns the portal web server and DNS interceptor; the web server is ref-counted (service + preview). */
class PortalServerHost(private val g: AppGraph) {
    private var web: PortalWebServer? = null
    private var webRefs = 0
    private val dns = DnsInterceptor(Ports.DNS)

    /** Returns null on success or an error message. */
    @Synchronized
    fun acquireWeb(): String? {
        if (web == null) {
            val s = PortalWebServer(g, Ports.HTTP)
            try {
                s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                web = s
            } catch (e: Exception) {
                return Strings.trf("HTTP-Server konnte nicht starten (Port %d belegt?): %s", Ports.HTTP, e.message ?: "")
            }
        }
        webRefs++
        return null
    }

    @Synchronized
    fun releaseWeb() {
        if (webRefs > 0) webRefs--
        if (webRefs == 0) {
            runCatching { web?.stop() }
            web = null
        }
    }

    val webRunning: Boolean @Synchronized get() = web != null

    fun startDns(): Boolean = dns.start()
    fun stopDns() = dns.stop()
    val dnsRunning: Boolean get() = dns.isRunning
}
