package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.CaptiveApp
import com.onlineraider.captivehotspot.data.coversHost
import com.onlineraider.captivehotspot.data.walledHosts
import kotlinx.coroutines.runBlocking
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Small DNS server (UDP + TCP) for the hotspot.
 *  - Clients that are not logged in: every A query is answered with the hotspot's own IP (DNS
 *    hijacking), so the browser and the captive-portal probes land on the portal web server.
 *  - Logged-in clients: only reach this server while the web filter or the domain log is enabled
 *    (the firewall redirects their DNS here). Queries are logged, blocked domains get 0.0.0.0 / ::,
 *    everything else is forwarded to an upstream resolver.
 */
class DnsInterceptor(private val port: Int) {
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var tcpSocket: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(16)

    val isRunning: Boolean get() = socket?.isClosed == false

    @Synchronized
    fun start(): Boolean {
        if (isRunning) return true
        return try {
            val s = DatagramSocket(null)
            s.reuseAddress = true
            s.bind(InetSocketAddress(port))
            socket = s
            Thread({ loop(s) }, "cph-dns").apply { isDaemon = true; start() }
            runCatching {
                val t = ServerSocket()
                t.reuseAddress = true
                t.bind(InetSocketAddress(port))
                tcpSocket = t
                Thread({ tcpLoop(t) }, "cph-dns-tcp").apply { isDaemon = true; start() }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        runCatching { tcpSocket?.close() }
        socket = null
        tcpSocket = null
    }

    private fun loop(s: DatagramSocket) {
        val buf = ByteArray(4096)
        while (!s.isClosed) {
            try {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val data = p.data.copyOfRange(0, p.length)
                val src = p.address
                val sport = p.port
                pool.execute {
                    try {
                        val reply = respond(data, src.hostAddress ?: return@execute, false)
                        if (reply != null) s.send(DatagramPacket(reply, reply.size, src, sport))
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
                if (s.isClosed) break
            }
        }
    }

    private fun tcpLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            try {
                val c = ss.accept()
                pool.execute { handleTcp(c) }
            } catch (_: Exception) {
                if (ss.isClosed) break
            }
        }
    }

    private fun handleTcp(c: Socket) {
        try {
            c.use {
                it.soTimeout = 5000
                val ins = DataInputStream(it.getInputStream())
                val out = it.getOutputStream()
                val ip = it.inetAddress.hostAddress ?: return
                while (true) {
                    val len = ins.readUnsignedShort()
                    val q = ByteArray(len)
                    ins.readFully(q)
                    val r = respond(q, ip, true) ?: break
                    out.write(r.size shr 8); out.write(r.size and 0xFF); out.write(r); out.flush()
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Builds the reply for one query from hotspot client [ip], or null to stay silent. */
    private fun respond(query: ByteArray, ip: String, tcp: Boolean): ByteArray? {
        val g = CaptiveApp.graph
        val hs = g.hotspot ?: return null
        if (!hs.contains(ip)) return null // only answer hotspot clients (no open resolver)
        val mac = authorizedMac(ip) ?: return unauthenticated(query, hs.ip, tcp)
        val s = g.settings.value
        if (s.webFilterEnabled || s.webLogEnabled) {
            val q = parseQuestion(query)
            if (q != null) {
                var blocked = false
                var nx = false
                if (s.webFilterEnabled) {
                    if (s.blockEncryptedDns && q.name == "use-application-dns.net") nx = true // tells Firefox/Chrome to skip DoH
                    else blocked = g.filter.isBlocked(q.name)
                }
                if (s.webLogEnabled && (q.type == 1 || q.type == 28 || q.type == 65)) {
                    g.webLog.add(mac, ip, q.name, typeName(q.type), blocked || nx)
                }
                if (nx) return build(query, q, 3, null, 0, 0)
                if (blocked) return sinkhole(query, q)
            }
        }
        val vpn = g.rules.isVpnClient(mac)
        return if (tcp) forwardTcp(query, vpn) else forward(query, vpn)
    }

    /**
     * Client that is not logged in: everything resolves to the portal, except walled-garden domains,
     * which get the real answer and whose addresses are opened in the firewall.
     */
    private fun unauthenticated(query: ByteArray, gatewayIp: String, tcp: Boolean): ByteArray? {
        val g = CaptiveApp.graph
        val s = g.settings.value
        if (s.walledEnabled) {
            val q = parseQuestion(query)
            if (q != null && s.walledHosts().coversHost(q.name)) {
                if (q.type != 1) return build(query, q, 0, null, 0, 0) // IPv4 only, so the firewall rules apply
                val reply = (if (tcp) forwardTcp(query) else forward(query)) ?: return null
                val ips = parseARecords(reply)
                if (ips.isNotEmpty()) runBlocking { g.rules.allowWalled(ips) }
                return reply
            }
        }
        return if (tcp) null else answer(query, gatewayIp)
    }

    /** The phone's VPN network, to send DNS queries of VPN clients through the tunnel (null if none). */
    private fun vpnNetwork(): android.net.Network? = runCatching {
        val cm = CaptiveApp.graph.app.getSystemService(android.net.ConnectivityManager::class.java)
        cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true }
    }.getOrNull()

    /** MAC of [ip] if it may use the internet right now (race: login just happened, rules not yet in place). */
    private fun authorizedMac(ip: String): String? = runBlocking {
        val g = CaptiveApp.graph
        val mac = g.macFor(ip) ?: return@runBlocking null
        val d = g.devices.get(mac) ?: return@runBlocking null
        if (!g.canAccess(d)) return@runBlocking null
        g.rules.allow(mac, ip)
        mac
    }

    private fun forward(query: ByteArray, viaVpn: Boolean = false): ByteArray? {
        val net = if (viaVpn) vpnNetwork() else null
        // VPN client but no VPN network: with the kill switch the lookup must fail instead of leaking
        if (viaVpn && net == null && CaptiveApp.graph.settings.value.vpnKillSwitch) return null
        for (up in UPSTREAMS) {
            try {
                DatagramSocket().use { u ->
                    u.soTimeout = 2000
                    net?.bindSocket(u)
                    u.connect(InetAddress.getByName(up), 53)
                    u.send(DatagramPacket(query, query.size))
                    val b = ByteArray(4096)
                    val r = DatagramPacket(b, b.size)
                    u.receive(r)
                    return b.copyOfRange(0, r.length)
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun forwardTcp(query: ByteArray, viaVpn: Boolean = false): ByteArray? {
        val net = if (viaVpn) vpnNetwork() else null
        if (viaVpn && net == null && CaptiveApp.graph.settings.value.vpnKillSwitch) return null
        for (up in UPSTREAMS) {
            try {
                Socket().use { u ->
                    net?.bindSocket(u)
                    u.connect(InetSocketAddress(up, 53), 2000)
                    u.soTimeout = 3000
                    val out = u.getOutputStream()
                    out.write(query.size shr 8); out.write(query.size and 0xFF); out.write(query); out.flush()
                    val ins = DataInputStream(u.getInputStream())
                    val len = ins.readUnsignedShort()
                    val b = ByteArray(len)
                    ins.readFully(b)
                    return b
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    class Question(val name: String, val type: Int, val qEnd: Int)

    companion object {
        private val UPSTREAMS = listOf("1.1.1.1", "9.9.9.9")

        private fun u16(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)

        private fun skipName(b: ByteArray, start: Int): Int {
            var p = start
            while (p < b.size) {
                val len = b[p].toInt() and 0xFF
                if (len == 0) return p + 1
                if (len and 0xC0 == 0xC0) return p + 2
                p += len + 1
            }
            return b.size
        }

        /** The IPv4 addresses (A records) in a DNS response. */
        fun parseARecords(r: ByteArray): List<String> {
            if (r.size < 12) return emptyList()
            val qd = u16(r, 4)
            val an = u16(r, 6)
            var pos = 12
            repeat(qd) { pos = skipName(r, pos) + 4 }
            val out = ArrayList<String>()
            repeat(an) {
                if (pos >= r.size) return out
                pos = skipName(r, pos)
                if (pos + 10 > r.size) return out
                val type = u16(r, pos)
                val rdlen = u16(r, pos + 8)
                pos += 10
                if (pos + rdlen > r.size) return out
                if (type == 1 && rdlen == 4) out += (0..3).joinToString(".") { (r[pos + it].toInt() and 0xFF).toString() }
                pos += rdlen
            }
            return out
        }

        fun typeName(t: Int) = when (t) { 1 -> "A"; 28 -> "AAAA"; 65 -> "HTTPS"; else -> t.toString() }

        /** Parses the (single) question of a query; null if it is not a plain query. */
        fun parseQuestion(q: ByteArray): Question? {
            if (q.size < 17) return null
            val flags = ((q[2].toInt() and 0xFF) shl 8) or (q[3].toInt() and 0xFF)
            if (flags and 0x8000 != 0) return null // a response, not a query
            val qd = ((q[4].toInt() and 0xFF) shl 8) or (q[5].toInt() and 0xFF)
            if (qd < 1) return null
            var pos = 12
            val name = StringBuilder()
            while (pos < q.size && q[pos].toInt() != 0) {
                val len = q[pos].toInt() and 0xFF
                if (len and 0xC0 != 0 || pos + 1 + len > q.size) return null
                if (name.isNotEmpty()) name.append('.')
                for (i in 1..len) name.append((q[pos + i].toInt() and 0xFF).toChar().lowercaseChar())
                pos += len + 1
            }
            pos += 1 // root label
            if (pos + 4 > q.size) return null
            val qtype = ((q[pos].toInt() and 0xFF) shl 8) or (q[pos + 1].toInt() and 0xFF)
            return Question(name.toString(), qtype, pos + 4)
        }

        /** Builds a reply to [q]: [rdata] of [rtype] as the single answer (or none), with [rcode]. */
        private fun build(q: ByteArray, info: Question, rcode: Int, rdata: ByteArray?, rtype: Int, ttl: Int): ByteArray {
            val flags = ((q[2].toInt() and 0xFF) shl 8) or (q[3].toInt() and 0xFF)
            val out = java.io.ByteArrayOutputStream()
            out.write(q, 0, 2) // id
            val rflags = 0x8000 or (flags and 0x0100) or 0x0080 or (rcode and 0x0F) // QR + RD(copy) + RA
            out.write(rflags shr 8); out.write(rflags and 0xFF)
            out.write(0); out.write(1) // QDCOUNT
            out.write(0); out.write(if (rdata != null) 1 else 0) // ANCOUNT
            out.write(0); out.write(0) // NSCOUNT
            out.write(0); out.write(0) // ARCOUNT
            out.write(q, 12, info.qEnd - 12) // question
            if (rdata != null) {
                out.write(0xC0); out.write(0x0C) // name pointer
                out.write(rtype shr 8); out.write(rtype and 0xFF)
                out.write(0); out.write(1) // CLASS IN
                out.write(ttl ushr 24); out.write((ttl shr 16) and 0xFF); out.write((ttl shr 8) and 0xFF); out.write(ttl and 0xFF)
                out.write(rdata.size shr 8); out.write(rdata.size and 0xFF)
                out.write(rdata)
            }
            return out.toByteArray()
        }

        /** Reply for a blocked domain: 0.0.0.0 for A, :: for AAAA, empty answer for the rest. */
        fun sinkhole(q: ByteArray, info: Question): ByteArray = when (info.type) {
            1 -> build(q, info, 0, ByteArray(4), 1, 60)
            28 -> build(q, info, 0, ByteArray(16), 28, 60)
            else -> build(q, info, 0, null, 0, 0)
        }

        /** Builds the reply for [q]: A -> [gatewayIp], everything else -> empty NOERROR. */
        fun answer(q: ByteArray, gatewayIp: String): ByteArray? {
            val info = parseQuestion(q) ?: return null
            val ipBytes = gatewayIp.split(".").mapNotNull { it.toIntOrNull()?.toByte() }.toByteArray()
            val withA = info.type == 1 && ipBytes.size == 4
            return build(q, info, 0, if (withA) ipBytes else null, 1, 10)
        }
    }
}
