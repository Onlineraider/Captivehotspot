package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.CaptiveApp
import kotlinx.coroutines.runBlocking
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * Minimal UDP DNS server. Every unauthenticated client's port-53 traffic is REDIRECTed here and
 * every A query is answered with the hotspot's own IP (DNS hijacking), so the client's browser
 * and its captive-portal probes land on the portal web server. AAAA/other types get an empty
 * NOERROR answer to keep clients on IPv4.
 */
class DnsInterceptor(private val port: Int) {
    @Volatile private var socket: DatagramSocket? = null
    private var thread: Thread? = null
    private val pool = Executors.newFixedThreadPool(4)

    val isRunning: Boolean get() = socket?.isClosed == false

    @Synchronized
    fun start(): Boolean {
        if (isRunning) return true
        return try {
            val s = DatagramSocket(null)
            s.reuseAddress = true
            s.bind(InetSocketAddress(port))
            socket = s
            thread = Thread({ loop(s) }, "cph-dns").apply { isDaemon = true; start() }
            true
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        thread = null
    }

    private fun loop(s: DatagramSocket) {
        val buf = ByteArray(1500)
        while (!s.isClosed) {
            try {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val data = p.data.copyOfRange(0, p.length)
                val src = p.address
                val port = p.port
                pool.execute { handle(s, data, src, port) }
            } catch (_: Exception) {
                if (s.isClosed) break
            }
        }
    }

    private fun handle(s: DatagramSocket, query: ByteArray, src: InetAddress, srcPort: Int) {
        try {
            val g = CaptiveApp.graph
            val hs = g.hotspot ?: return
            val ip = src.hostAddress ?: return
            if (!hs.contains(ip)) return // only answer hotspot clients (no open resolver)
            val reply = if (clientAuthorized(ip)) forward(query) else answer(query, hs.ip)
            if (reply != null) s.send(DatagramPacket(reply, reply.size, src, srcPort))
        } catch (_: Exception) {
        }
    }

    /** Race: client just logged in, its rules are not in place yet -> resolve for real. */
    private fun clientAuthorized(ip: String): Boolean = runBlocking {
        val g = CaptiveApp.graph
        val mac = g.macFor(ip) ?: return@runBlocking false
        val d = g.devices.get(mac) ?: return@runBlocking false
        val ok = com.onlineraider.captivehotspot.data.Policy.isActive(d, g.settings.value)
        if (ok) g.rules.allow(mac, ip)
        ok
    }

    private fun forward(query: ByteArray): ByteArray? = try {
        DatagramSocket().use { u ->
            u.soTimeout = 2000
            u.connect(InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)), 53)
            u.send(DatagramPacket(query, query.size))
            val b = ByteArray(1500)
            val r = DatagramPacket(b, b.size)
            u.receive(r)
            b.copyOfRange(0, r.length)
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        /** Builds the reply for [q]: A -> [gatewayIp], everything else -> empty NOERROR. */
        fun answer(q: ByteArray, gatewayIp: String): ByteArray? {
            if (q.size < 17) return null
            val flags = ((q[2].toInt() and 0xFF) shl 8) or (q[3].toInt() and 0xFF)
            if (flags and 0x8000 != 0) return null // a response, not a query
            val qd = ((q[4].toInt() and 0xFF) shl 8) or (q[5].toInt() and 0xFF)
            if (qd < 1) return null
            var pos = 12
            while (pos < q.size && q[pos].toInt() != 0) {
                val len = q[pos].toInt() and 0xFF
                if (len and 0xC0 != 0) return null
                pos += len + 1
            }
            pos += 1 // root label
            if (pos + 4 > q.size) return null
            val qtype = ((q[pos].toInt() and 0xFF) shl 8) or (q[pos + 1].toInt() and 0xFF)
            val qEnd = pos + 4
            val ipBytes = gatewayIp.split(".").mapNotNull { it.toIntOrNull()?.toByte() }
            val withA = qtype == 1 && ipBytes.size == 4
            val out = java.io.ByteArrayOutputStream()
            out.write(q, 0, 2) // id
            val rd = flags and 0x0100
            val rflags = 0x8000 or rd or 0x0080 // QR + RD(copy) + RA
            out.write(rflags shr 8); out.write(rflags and 0xFF)
            out.write(0); out.write(1) // QDCOUNT
            out.write(0); out.write(if (withA) 1 else 0) // ANCOUNT
            out.write(0); out.write(0) // NSCOUNT
            out.write(0); out.write(0) // ARCOUNT
            out.write(q, 12, qEnd - 12) // question
            if (withA) {
                out.write(0xC0); out.write(0x0C) // name pointer
                out.write(0); out.write(1) // TYPE A
                out.write(0); out.write(1) // CLASS IN
                out.write(0); out.write(0); out.write(0); out.write(10) // TTL 10s
                out.write(0); out.write(4)
                ipBytes.forEach { out.write(it.toInt() and 0xFF) }
            }
            return out.toByteArray()
        }
    }
}
