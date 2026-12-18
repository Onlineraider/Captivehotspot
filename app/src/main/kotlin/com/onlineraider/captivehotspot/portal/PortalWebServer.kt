package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.AppGraph
import com.onlineraider.captivehotspot.Ports
import com.onlineraider.captivehotspot.data.PortalConfig
import com.onlineraider.captivehotspot.data.PortalMode
import com.onlineraider.captivehotspot.data.Policy
import com.onlineraider.captivehotspot.data.toConfig
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.FileInputStream

/**
 * The captive portal web server. Unauthenticated clients' port-80 traffic is REDIRECTed here, and
 * their DNS answers every name with the hotspot IP, so this server sees every request they make.
 *
 *  - OS connectivity probes (Android, iOS/macOS, Windows, Firefox, NetworkManager) -> 302 to the portal
 *  - requests for foreign hosts -> 302 to the portal
 *  - portal host            -> built-in page or the imported custom website (static files)
 *  - the /api/ paths         -> JSON API used by the built-in page and by custom pages
 */
class PortalWebServer(private val g: AppGraph, port: Int) : NanoHTTPD(port) {

    private class Status(private val code: Int, private val text: String) : Response.IStatus {
        override fun getRequestStatus() = code
        override fun getDescription() = "$code $text"
    }

    private val ok = Status(200, "OK")
    private val noContent = Status(204, "No Content")
    private val found = Status(302, "Found")

    override fun serve(session: IHTTPSession): Response = try {
        handle(session)
    } catch (e: Exception) {
        text(Status(500, "Internal Server Error"), "text/plain", "Internal error")
    }

    private fun handle(session: IHTTPSession): Response {
        val remote = session.remoteIpAddress?.removePrefix("/")?.substringBefore('%').orEmpty()
        val loopback = remote == "127.0.0.1" || remote == "::1" || remote == "0:0:0:0:0:0:0:1"
        val hs = g.hotspot
        if (!loopback && (hs == null || !hs.contains(remote))) {
            return text(Status(403, "Forbidden"), "text/plain", "Forbidden")
        }
        val path = session.uri.substringBefore('?')
        val host = session.headers["host"]?.substringBefore(':')?.lowercase().orEmpty()
        val ua = session.headers["user-agent"]
        val lang = com.onlineraider.captivehotspot.Strings.clientLang(session.headers["accept-language"])

        val client: ClientInfo = if (loopback) {
            ClientInfo("127.0.0.1", null, true, ua, lang)
        } else {
            val mac = runBlocking { g.macFor(remote) }
            ClientInfo(remote, mac, false, ua, lang)
        }
        if (!client.preview) g.auth.noteClient(client)
        var device = client.mac?.let { g.devices.get(it) }
        var authorized = !client.preview && g.auth.isAuthorized(device)
        if (!authorized && !client.preview && client.mac != null && g.auth.grantApplication(client)) {
            device = g.devices.get(client.mac)
            authorized = g.auth.isAuthorized(device)
        }
        if (authorized && client.mac != null) runBlocking { g.rules.allow(client.mac, client.ip) }

        if (path.startsWith("/api/")) return api(session, client, path, authorized)
        if (path == "/captive-api") return rfc8908(session, client, authorized, loopback)
        probeBody(path)?.let { body ->
            return if (authorized) body else redirectToPortal(session, loopback)
        }
        val hostIsPortal = host.isEmpty() || host == hs?.ip || (loopback && (host == "127.0.0.1" || host == "localhost"))
        if (!hostIsPortal) {
            return if (authorized) text(ok, "text/html; charset=utf-8", PortalPages.connectedPage(lang)) else redirectToPortal(session, loopback)
        }
        if (path == "/favicon.ico") return text(noContent, "text/plain", "")

        val cfg = currentConfig(client)
        if (cfg.mode == PortalMode.CUSTOM && cfg.hasCustomSite && g.portalFiles.hasSite()) {
            val f = g.portalFiles.resolve(path) ?: return text(Status(404, "Not Found"), "text/plain", "Not found")
            val ext = f.name.substringAfterLast('.', "").lowercase()
            if ((ext == "html" || ext == "htm" || ext == "css") && f.length() < 2 * 1024 * 1024) {
                return text(ok, mime(f.name), substitute(f, cfg, lang))
            }
            val resp = newFixedLengthResponse(ok, mime(f.name), FileInputStream(f), f.length())
            noStore(resp)
            return resp
        }
        if (path == "/" || path == "/index.html") {
            return text(ok, "text/html; charset=utf-8", PortalPages.defaultPage(cfg, lang, g.settings.value.webLogEnabled))
        }
        return redirectToPortal(session, loopback)
    }

    // ---------------------------------------------------------------- API

    private fun api(session: IHTTPSession, client: ClientInfo, path: String, authorized: Boolean): Response {
        if (session.method == Method.OPTIONS) return text(noContent, "text/plain", "")
        return when (path) {
            "/api/status" -> json(200, statusJson(client, authorized))
            "/api/login" -> postOnly(session) { p -> authJson(g.auth.login(client, p), client.lang) }
            "/api/register" -> postOnly(session) { p -> authJson(g.auth.register(client, p), client.lang) }
            "/api/usage" -> json(200, JSONObject().put("ok", true).put("usage", usageJson(client)))
            "/api/theme.css" -> text(ok, "text/css; charset=utf-8", themeCss(client))
            "/api/logout" -> postOnly(session) { _ ->
                if (!client.preview) g.auth.logout(client)
                json(200, JSONObject().put("ok", true))
            }
            else -> json(404, JSONObject().put("ok", false).put("error", "not_found"))
        }
    }

    private fun postOnly(session: IHTTPSession, block: (Map<String, String>) -> Response): Response {
        if (session.method != Method.POST) {
            return json(405, JSONObject().put("ok", false).put("error", "method_not_allowed"))
        }
        val len = session.headers["content-length"]?.toLongOrNull() ?: 0L
        if (len > 16 * 1024) return json(413, JSONObject().put("ok", false).put("error", "too_large"))
        val params = try {
            parseParams(session)
        } catch (_: Exception) {
            return json(400, JSONObject().put("ok", false).put("error", "bad_request"))
        }
        return block(params)
    }

    private fun parseParams(session: IHTTPSession): Map<String, String> {
        val files = HashMap<String, String>()
        session.parseBody(files)
        val out = LinkedHashMap<String, String>()
        session.parameters.forEach { (k, v) -> out[k] = v.firstOrNull().orEmpty() }
        val ctype = session.headers["content-type"].orEmpty().lowercase()
        val body = files["postData"]
        if (body != null && ctype.contains("json")) {
            val o = JSONObject(body)
            o.keys().forEach { k ->
                val v = o.opt(k)
                if (v != null && v != JSONObject.NULL && v !is JSONObject && v !is org.json.JSONArray) out[k] = v.toString()
            }
        }
        return out
    }

    private fun authJson(r: AuthResult, lang: String): Response {
        val o = JSONObject().put("ok", r.ok)
        if (r.ok) {
            o.put("authenticated", r.authenticated).put("approved", r.approved)
            r.message?.let { o.put("message", com.onlineraider.captivehotspot.Strings.tr(it, lang)) }
        } else {
            o.put("error", r.error).put("message", r.message?.let { com.onlineraider.captivehotspot.Strings.tr(it, lang) })
            if (r.retryAfterSec > 0) o.put("retryAfter", r.retryAfterSec)
        }
        return json(r.httpStatus, o)
    }

    private fun statusJson(client: ClientInfo, authorized: Boolean): JSONObject {
        val s = g.settings.value
        val cfg = currentConfig(client)
        val dev = client.mac?.let { g.devices.get(it) }
        return JSONObject().apply {
            put("ok", true)
            put("authenticated", authorized)
            put("preview", client.preview)
            put("blocked", dev?.blocked == true)
            put("ip", client.ip)
            put("mac", client.mac ?: JSONObject.NULL)
            put("mode", cfg.mode.name.lowercase())
            put("title", com.onlineraider.captivehotspot.data.PortalDefaults.titleFor(cfg.title, client.lang))
            put("lang", client.lang)
            put("webLog", s.webLogEnabled)
            put("greeting", cfg.greeting)
            put("accent", cfg.color.hex)
            put("methods", PortalPages.methodsJson(cfg))
            put("portalUrl", PortalPages.portalUrl())
            put("registration", g.auth.registrationState(client.mac))
            put("usage", usageJson(client))
            put("timeoutMinutes", s.sessionTimeoutMin)
            val exp = if (authorized && dev != null) Policy.expiresAt(dev, s) else null
            val vch = if (authorized && dev?.authMethod == "voucher") dev.voucher?.let { g.vouchers.get(it) } else null
            put("expiresAt", exp ?: vch?.expiresAt?.takeIf { it > 0 }?.let { it / 1000 } ?: JSONObject.NULL)
            put("voucher", if (vch != null) JSONObject()
                .put("state", vch.state().name.lowercase())
                .put("expiresAt", if (vch.expiresAt > 0) vch.expiresAt / 1000 else JSONObject.NULL)
                .put("code", com.onlineraider.captivehotspot.data.VoucherCodes.display(vch.code))
                .put("devices", vch.devices.size).put("maxDevices", vch.maxDevices) else JSONObject.NULL)
        }
    }

    private fun usageJson(client: ClientInfo): JSONObject {
        val dev = client.mac?.let { g.devices.get(it) }
        val st = g.limits.statusFor(client.mac, dev?.authUser)
        val end = g.limits.periodEndFor(st)
        fun scopeJson(sc: com.onlineraider.captivehotspot.data.LimitManager.Scope) = JSONObject().apply {
            put("scope", sc.kind)
            put("data", if (sc.dataLimit > 0) JSONObject().put("limitBytes", sc.dataLimit).put("usedBytes", sc.dataUsed).put("remainingBytes", maxOf(0L, sc.dataLimit - sc.dataUsed)) else JSONObject.NULL)
            put("time", if (sc.timeLimit > 0) JSONObject().put("limitSeconds", sc.timeLimit).put("usedSeconds", sc.timeUsed).put("remainingSeconds", maxOf(0L, sc.timeLimit - sc.timeUsed)) else JSONObject.NULL)
        }
        return JSONObject().apply {
            put("enabled", st.enabled)
            put("exceeded", st.exceeded)
            put("reason", st.reason ?: JSONObject.NULL)
            put("period", st.period.name.lowercase())
            put("binding", st.binding.name.lowercase())
            put("resetsAt", if (end != null && st.period != com.onlineraider.captivehotspot.data.LimitPeriod.TOTAL) end / 1000 else JSONObject.NULL)
            val d = st.data
            val t = st.time
            put("data", if (d != null) JSONObject().put("limitBytes", d.dataLimit).put("usedBytes", d.dataUsed).put("remainingBytes", maxOf(0L, d.dataLimit - d.dataUsed)) else JSONObject.NULL)
            put("time", if (t != null) JSONObject().put("limitSeconds", t.timeLimit).put("usedSeconds", t.timeUsed).put("remainingSeconds", maxOf(0L, t.timeLimit - t.timeUsed)) else JSONObject.NULL)
            put("scopes", org.json.JSONArray().also { arr -> st.scopes.forEach { arr.put(scopeJson(it)) } })
        }
    }

    private fun themeCss(client: ClientInfo): String {
        val cfg = currentConfig(client)
        val title = com.onlineraider.captivehotspot.data.PortalDefaults.titleFor(cfg.title, client.lang).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
        return ":root{--portal-accent:${cfg.color.hex};--portal-title:\"$title\";}\n"
    }

    /** Fills {{title}}, {{greeting}} and {{accent}} in HTML/CSS of the custom site. */
    private fun substitute(f: java.io.File, cfg: PortalConfig, lang: String): String {
        val raw = f.readText(Charsets.UTF_8)
        return raw
            .replace("{{title}}", PortalPages.esc(com.onlineraider.captivehotspot.data.PortalDefaults.titleFor(cfg.title, lang)))
            .replace("{{greeting}}", PortalPages.esc(cfg.greeting))
            .replace("{{accent}}", cfg.color.hex)
    }

    /** RFC 8908 Captive Portal API (also usable if DHCP option 114 is configured by the user). */
    private fun rfc8908(session: IHTTPSession, client: ClientInfo, authorized: Boolean, loopback: Boolean): Response {
        val o = JSONObject()
        o.put("captive", !authorized)
        if (!authorized) {
            o.put("user-portal-url", portalUrl(session, loopback))
        }
        if (authorized) o.put("venue-info-url", portalUrl(session, loopback)) // status page with the remaining quota
        val s = g.settings.value
        val dev = client.mac?.let { g.devices.get(it) }
        if (authorized && dev != null) {
            val exp = Policy.expiresAt(dev, s)
            if (exp != null) o.put("seconds-remaining", maxOf(0L, exp - System.currentTimeMillis() / 1000))
        }
        return text(ok, "application/captive+json", o.toString()).also { noStore(it) }
    }

    // ---------------------------------------------------------------- helpers

    private fun currentConfig(client: ClientInfo): PortalConfig =
        (if (client.preview) g.previewConfig else null) ?: g.settings.value.toConfig()

    private fun portalUrl(session: IHTTPSession, loopback: Boolean): String {
        val gw = g.hotspot?.ip
        return if (loopback || gw == null) "http://127.0.0.1:${Ports.HTTP}/" else "http://$gw:${Ports.HTTP}/"
    }

    private fun redirectToPortal(session: IHTTPSession, loopback: Boolean): Response {
        val r = text(found, "text/html; charset=utf-8", "<html><body>Redirecting to captive portal…</body></html>")
        r.addHeader("Location", portalUrl(session, loopback))
        noStore(r)
        return r
    }

    /** Success body of well-known connectivity probes; null if [path] is not a probe. */
    private fun probeBody(path: String): Response? = when (path.lowercase()) {
        "/generate_204", "/gen_204" -> text(noContent, "text/plain", "")
        "/hotspot-detect.html", "/library/test/success.html" ->
            text(ok, "text/html", "<HTML><HEAD><TITLE>Success</TITLE></HEAD><BODY>Success</BODY></HTML>")
        "/connecttest.txt" -> text(ok, "text/plain", "Microsoft Connect Test")
        "/ncsi.txt" -> text(ok, "text/plain", "Microsoft NCSI")
        "/redirect" -> text(ok, "text/plain", "")
        "/success.txt" -> text(ok, "text/plain", "success\n")
        "/check_network_status.txt" -> text(ok, "text/plain", "NetworkManager is online\n")
        "/canonical.html" -> text(ok, "text/html", "<html></html>")
        else -> null
    }

    private fun text(status: Response.IStatus, mime: String, body: String): Response {
        val r = newFixedLengthResponse(status, mime, body)
        noStore(r)
        return r
    }

    private fun json(status: Int, o: JSONObject): Response {
        val st = when (status) {
            200 -> ok
            else -> Status(status, "Error")
        }
        return text(st, "application/json; charset=utf-8", o.toString())
    }

    private fun noStore(r: Response) {
        r.addHeader("Cache-Control", "no-store, no-cache, must-revalidate")
        r.addHeader("Pragma", "no-cache")
    }

    private fun mime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "html", "htm" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js", "mjs" -> "application/javascript; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "txt" -> "text/plain; charset=utf-8"
            "mp4" -> "video/mp4"
            else -> "application/octet-stream"
        }
    }
}
