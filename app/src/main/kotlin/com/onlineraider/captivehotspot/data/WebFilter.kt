package com.onlineraider.captivehotspot.data

import android.content.Context
import com.onlineraider.captivehotspot.Strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Domain rules parsed from filter lists: blocked suffixes and exceptions (exceptions always win). */
class DomainRules(val blocked: HashSet<String> = HashSet(), val allowed: HashSet<String> = HashSet()) {
    /** True if [domain] (or a parent domain) is blocked and no exception matches it or a parent. */
    fun isBlocked(domain: String): Boolean {
        var s = domain
        var hit = false
        while (true) {
            if (s in allowed) return false
            if (s in blocked) hit = true
            val i = s.indexOf('.')
            if (i < 0) break
            s = s.substring(i + 1)
        }
        return hit
    }
}

/**
 * Parses the parts of Adblock/uBlock Origin filter syntax and hosts files that make sense on DNS
 * level: `||example.com^`, `@@||example.com^`, `0.0.0.0 example.com` and plain domain lines.
 * Cosmetic filters (`##`), URL paths, wildcards, regex and rules with type options are ignored,
 * because a DNS filter only ever sees host names.
 */
object FilterParser {
    private val domainRe = Regex("^[a-z0-9]([a-z0-9_-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9_-]*[a-z0-9])?)*\\.[a-z0-9-]{2,}$")
    private val okOptions = setOf("important", "third-party", "3p", "all")
    private val hostIps = setOf("0.0.0.0", "127.0.0.1", "::", "::1", "0")
    private val ignoredHosts = setOf("localhost", "localhost.localdomain", "broadcasthost", "local")

    fun validDomain(d: String): Boolean =
        d.length in 4..253 && domainRe.matches(d) && d.substringAfterLast('.').any { it.isLetter() }

    fun parseLine(raw: String, into: DomainRules) {
        var l = raw.trim()
        if (l.isEmpty()) return
        val c = l[0]
        if (c == '!' || c == '[' || c == '#') return
        if ("##" in l || "#@#" in l || "#?#" in l || "#$#" in l || "#%#" in l) return
        var exception = false
        if (l.startsWith("@@")) { exception = true; l = l.substring(2) }
        val dollar = l.indexOf('$')
        if (dollar >= 0) {
            val opts = l.substring(dollar + 1).lowercase().split(',')
            if (!opts.all { it in okOptions }) return
            l = l.substring(0, dollar)
        }
        if (l.startsWith("||")) {
            val d = l.substring(2).removeSuffix("|").removeSuffix("^").lowercase()
            if (validDomain(d)) (if (exception) into.allowed else into.blocked).add(d)
            return
        }
        if (exception) return
        val t = l.split(Regex("\\s+"))
        if (t.size >= 2 && t[0] in hostIps) {
            for (i in 1 until t.size) {
                if (t[i].startsWith("#")) break
                val d = t[i].lowercase()
                if (d !in ignoredHosts && validDomain(d)) into.blocked.add(d)
            }
        } else if (t.size == 1) {
            val d = t[0].lowercase().removePrefix("*.")
            if (validDomain(d)) into.blocked.add(d)
        }
    }

    fun parse(lines: Sequence<String>, into: DomainRules = DomainRules()): DomainRules {
        for (line in lines) parseLine(line, into)
        return into
    }
}

/** Manages filter lists (download, parse) and the in-memory engine the DNS server asks. */
class WebFilter(context: Context, private val settings: SettingsRepository, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "filters").apply { mkdirs() }
    private val mutex = Mutex()
    @Volatile private var engine = DomainRules()
    @Volatile private var lastAutoCheck = 0L

    fun isBlocked(domain: String): Boolean = engine.isBlocked(domain)

    /** Rebuilds the rule sets from enabled lists + custom rules (+ built-in encrypted-DNS hosts). */
    fun rebuildAsync() { scope.launch(Dispatchers.Default) { rebuild() } }

    suspend fun rebuild() = mutex.withLock {
        withContext(Dispatchers.Default) {
            val s = settings.value
            val rules = DomainRules()
            for (l in s.filterLists) {
                if (!l.enabled) continue
                val f = File(dir, l.id + ".txt")
                if (f.exists()) runCatching { f.useLines { FilterParser.parse(it, rules) } }
            }
            FilterParser.parse(s.customRules.lineSequence(), rules)
            if (s.blockEncryptedDns) rules.blocked.addAll(ENCRYPTED_DNS_HOSTS)
            engine = rules
        }
    }

    /** Downloads one list; returns an error message or null. Updates the stored metadata. */
    suspend fun download(id: String): String? = withContext(Dispatchers.IO) {
        val l = settings.value.filterLists.firstOrNull { it.id == id } ?: return@withContext null
        var err: String? = null
        var count = l.ruleCount
        var at = l.updatedAt
        try {
            require(l.url.startsWith("https://")) { "https" }
            val c = URL(l.url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "CaptiveHotspot/1.0")
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val tmp = File(dir, "$id.tmp")
            var size = 0L
            c.inputStream.use { ins -> tmp.outputStream().use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    size += n
                    if (size > MAX_BYTES) error("too large")
                    out.write(buf, 0, n)
                }
            } }
            val rules = tmp.useLines { FilterParser.parse(it) }
            count = rules.blocked.size + rules.allowed.size
            if (count == 0) { tmp.delete(); error("no rules") }
            tmp.renameTo(File(dir, "$id.txt"))
            at = System.currentTimeMillis()
        } catch (e: Exception) {
            err = Strings.trf("Download fehlgeschlagen: %s", e.message ?: e.javaClass.simpleName)
        }
        settings.update { copy(filterLists = filterLists.map { if (it.id == id) it.copy(updatedAt = at, ruleCount = count, error = err) else it }) }
        rebuild()
        err
    }

    fun add(name: String, url: String): String? {
        val u = url.trim()
        if (!u.startsWith("https://") || u.length > 500) return Strings.tr("Bitte eine https://-Adresse angeben.")
        if (settings.value.filterLists.any { it.url == u }) return Strings.tr("Diese Liste ist bereits eingetragen.")
        val n = name.trim().ifEmpty { u.removePrefix("https://").substringBefore('/') }
        val id = UUID.randomUUID().toString().take(8)
        settings.update { copy(filterLists = filterLists + FilterList(id, n.take(60), u)) }
        scope.launch { download(id) }
        return null
    }

    fun remove(id: String) {
        settings.update { copy(filterLists = filterLists.filter { it.id != id }) }
        File(dir, "$id.txt").delete()
        rebuildAsync()
    }

    fun setEnabled(id: String, on: Boolean) {
        settings.update { copy(filterLists = filterLists.map { if (it.id == id) it.copy(enabled = on) else it }) }
        rebuildAsync()
    }

    /** Called regularly while the portal runs: refreshes lists older than a week. */
    fun autoUpdate(now: Long = System.currentTimeMillis()) {
        if (now - lastAutoCheck < 6 * 3600_000L) return
        lastAutoCheck = now
        val s = settings.value
        if (!s.webFilterEnabled) return
        for (l in s.filterLists) {
            if (l.enabled && now - l.updatedAt > 7 * 86_400_000L) scope.launch { download(l.id) }
        }
    }

    companion object {
        private const val MAX_BYTES = 40L * 1024 * 1024

        val PRESETS = listOf(
            "AdGuard DNS filter" to "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
            "StevenBlack Unified Hosts" to "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            "EasyPrivacy" to "https://easylist.to/easylist/easyprivacy.txt",
            "EasyList" to "https://easylist.to/easylist/easylist.txt",
        )

        /** Well-known DNS-over-HTTPS/TLS hosts; blocking them keeps clients on the filtered resolver. */
        val ENCRYPTED_DNS_HOSTS = listOf(
            "dns.google", "dns64.dns.google", "cloudflare-dns.com", "mozilla.cloudflare-dns.com", "chrome.cloudflare-dns.com",
            "one.one.one.one", "1dot1dot1dot1.cloudflare-dns.com", "dns.cloudflare.com", "dns.quad9.net", "dns9.quad9.net",
            "dns10.quad9.net", "dns11.quad9.net", "doh.opendns.com", "dns.adguard.com", "dns.adguard-dns.com",
            "doh.cleanbrowsing.org", "dns.nextdns.io", "doh.dns.sb", "dns.sb", "doh.mullvad.net", "dns.mullvad.net",
            "doh.libredns.gr", "ordns.he.net", "dns.digitale-gesellschaft.ch", "doh.pub", "dns.alidns.com",
            "dns.twnic.tw", "doh.applied-privacy.net", "doh.li", "dnsforge.de", "dns.controld.com",
        )
    }
}
