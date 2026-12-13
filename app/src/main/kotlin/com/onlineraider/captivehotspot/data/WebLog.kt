package com.onlineraider.captivehotspot.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** One DNS lookup made by a hotspot client. */
data class WebEntry(val t: Long, val mac: String, val ip: String, val domain: String, val type: String, val blocked: Boolean)

/**
 * Domain log of the hotspot clients (DNS lookups, so host names only – no URLs, no content).
 * Kept in memory (newest last) and appended to a JSON-lines file; old entries are pruned by retention.
 */
class WebLog(private val file: File, private val scope: CoroutineScope) {
    private val lock = Any()
    private val buf = ArrayDeque<WebEntry>()
    private val pending = ArrayList<String>()
    private val recent = HashMap<String, Long>()
    private var flushQueued = false
    private var lastPrune = 0L

    init {
        runCatching {
            if (file.exists()) {
                file.useLines { lines ->
                    for (l in lines) runCatching {
                        val o = JSONObject(l)
                        buf.addLast(WebEntry(o.getLong("t"), o.getString("m"), o.getString("i"), o.getString("d"), o.getString("q"), o.optInt("b") == 1))
                    }
                }
                while (buf.size > MAX_ENTRIES) buf.removeFirst()
            }
        }
    }

    fun add(mac: String, ip: String, domain: String, type: String, blocked: Boolean, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val key = "$mac|$domain"
            val last = recent[key]
            if (last != null && now - last < 10_000) return
            recent[key] = now
            if (recent.size > 5000) recent.entries.removeAll { now - it.value > 10_000 }
            val e = WebEntry(now, mac, ip, domain, type, blocked)
            buf.addLast(e)
            while (buf.size > MAX_ENTRIES) buf.removeFirst()
            pending += JSONObject().put("t", now).put("m", mac).put("i", ip).put("d", domain).put("q", type).put("b", if (blocked) 1 else 0).toString()
            if (!flushQueued) {
                flushQueued = true
                scope.launch { delay(3000); flush() }
            }
        }
    }

    fun flush() {
        val lines = synchronized(lock) { flushQueued = false; val c = ArrayList(pending); pending.clear(); c }
        if (lines.isEmpty()) return
        runCatching { file.appendText(lines.joinToString("\n", postfix = "\n")) }
    }

    /** Newest first. */
    fun query(limit: Int, text: String, blockedOnly: Boolean, mac: String?): List<WebEntry> {
        val q = text.trim().lowercase()
        val out = ArrayList<WebEntry>()
        synchronized(lock) {
            var i = buf.size - 1
            while (i >= 0 && out.size < limit) {
                val e = buf[i--]
                if (blockedOnly && !e.blocked) continue
                if (mac != null && e.mac != mac) continue
                if (q.isNotEmpty() && q !in e.domain) continue
                out += e
            }
        }
        return out
    }

    fun count(): Int = synchronized(lock) { buf.size }

    fun all(): List<WebEntry> = synchronized(lock) { buf.toList() }

    fun clear() {
        synchronized(lock) { buf.clear(); pending.clear(); recent.clear() }
        runCatching { file.delete() }
    }

    /** Drops entries older than [days] and rewrites the file (at most hourly). */
    fun prune(days: Int, now: Long = System.currentTimeMillis()) {
        if (now - lastPrune < 3600_000L) return
        lastPrune = now
        val cutoff = now - days * 86_400_000L
        val keep = synchronized(lock) {
            var changed = false
            while (buf.isNotEmpty() && buf.first().t < cutoff) { buf.removeFirst(); changed = true }
            if (changed) buf.toList() else null
        } ?: return
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(keep.joinToString("") {
                JSONObject().put("t", it.t).put("m", it.mac).put("i", it.ip).put("d", it.domain).put("q", it.type).put("b", if (it.blocked) 1 else 0).toString() + "\n"
            })
            tmp.renameTo(file)
        }
    }

    companion object { const val MAX_ENTRIES = 20_000 }
}
