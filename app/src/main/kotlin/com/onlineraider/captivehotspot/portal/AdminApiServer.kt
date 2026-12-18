package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.AppGraph
import com.onlineraider.captivehotspot.data.VoucherPlan
import com.onlineraider.captivehotspot.data.VoucherState
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * REST API for a backend (shop, payment webhook) to create and inspect vouchers. Needs `Authorization: Bearer <key>`.
 * It listens on all interfaces except that hotspot clients are refused; reach it through a tunnel or VPN
 * (Tailscale, Cloudflare Tunnel, WireGuard), never by exposing the port to the internet as plain HTTP.
 * See docs/PAID_HOTSPOT.md.
 */
class AdminApiServer(private val g: AppGraph, port: Int) : NanoHTTPD(port) {
    private class St(private val c: Int, private val t: String) : Response.IStatus {
        override fun getRequestStatus() = c
        override fun getDescription() = "$c $t"
    }

    private class Fails(var count: Int = 0, var first: Long = 0)
    private val fails = ConcurrentHashMap<String, Fails>()

    override fun serve(session: IHTTPSession): Response = try {
        handle(session)
    } catch (e: Exception) {
        err(500, "internal_error", "Internal error")
    }

    private fun handle(session: IHTTPSession): Response {
        val remote = session.remoteIpAddress?.removePrefix("/")?.substringBefore('%').orEmpty()
        val hs = g.hotspot
        if (hs != null && hs.contains(remote)) return err(403, "forbidden", "Not available from the hotspot")
        val s = g.settings.value
        if (!s.adminApiEnabled) return err(503, "disabled", "API is disabled")

        val now = System.currentTimeMillis()
        val f = fails.getOrPut(remote) { Fails() }
        synchronized(f) {
            if (now - f.first > 60_000) { f.count = 0; f.first = now }
            if (f.count >= 10) return err(429, "rate_limited", "Too many failed attempts")
        }
        val auth = session.headers["authorization"].orEmpty()
        val key = auth.removePrefix("Bearer ").removePrefix("bearer ").trim()
        if (!auth.startsWith("Bearer ", true) || !MessageDigest.isEqual(key.toByteArray(), s.adminApiKey.toByteArray())) {
            synchronized(f) { f.count++ }
            return err(401, "unauthorized", "Missing or wrong API key")
        }

        val path = session.uri.substringBefore('?').trimEnd('/')
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.firstOrNull() != "v1") return err(404, "not_found", "Unknown path")
        val m = session.method
        return when {
            parts.size == 2 && parts[1] == "status" && m == Method.GET -> status()
            parts.size == 2 && parts[1] == "vouchers" && m == Method.POST -> create(session)
            parts.size == 2 && parts[1] == "vouchers" && m == Method.GET -> list(session)
            parts.size == 3 && parts[1] == "vouchers" && m == Method.GET -> one(parts[2])
            parts.size == 3 && parts[1] == "vouchers" && m == Method.DELETE -> delete(parts[2])
            parts.size == 4 && parts[1] == "vouchers" && parts[3] == "revoke" && m == Method.POST -> revoke(parts[2], true)
            parts.size == 4 && parts[1] == "vouchers" && parts[3] == "restore" && m == Method.POST -> revoke(parts[2], false)
            else -> err(404, "not_found", "Unknown path")
        }
    }

    private fun status(): Response {
        val now = System.currentTimeMillis()
        val all = g.vouchers.all()
        val counts = JSONObject()
        VoucherState.entries.forEach { st -> counts.put(st.name.lowercase(), all.count { it.state(now) == st }) }
        return ok(JSONObject().put("ok", true).put("hotspotRunning", g.hotspot != null).put("vouchers", counts)
            .put("signedCodes", g.settings.value.acceptSignedCodes))
    }

    private fun create(session: IHTTPSession): Response {
        val len = session.headers["content-length"]?.toLongOrNull() ?: 0L
        if (len > 16 * 1024) return err(413, "too_large", "Body too large")
        val files = HashMap<String, String>()
        session.parseBody(files)
        val o = try { JSONObject(files["postData"].orEmpty().ifBlank { "{}" }) } catch (_: Exception) { return err(400, "bad_json", "Body must be JSON") }
        val count = o.optInt("count", 1)
        if (count !in 1..500) return err(400, "bad_request", "count must be 1..500")
        val dataMb = o.optLong("dataMb", 0); val timeMin = o.optLong("timeMin", 0)
        val validity = o.optInt("validityHours", 0); val devices = o.optInt("maxDevices", 1)
        if (dataMb < 0 || timeMin < 0 || validity < 0 || devices !in 1..255) return err(400, "bad_request", "Invalid plan values")
        val redeemBy = when {
            o.has("redeemBy") -> o.optLong("redeemBy") * 1000
            o.has("redeemByHours") -> System.currentTimeMillis() + o.optLong("redeemByHours") * 3_600_000L
            else -> 0L
        }
        val ref = o.optString("ref")
        val existing = if (ref.isNotBlank()) g.vouchers.byRef(ref) else emptyList()
        val list = g.vouchers.create(VoucherPlan(dataMb, timeMin, validity, devices), count, o.optString("note"), ref, "api", redeemBy)
        val arr = JSONArray(); list.forEach { arr.put(it.toApi()) }
        return json(if (existing.isNotEmpty()) 200 else 201, JSONObject().put("ok", true).put("idempotent", existing.isNotEmpty()).put("vouchers", arr))
    }

    private fun list(session: IHTTPSession): Response {
        val ref = session.parameters["ref"]?.firstOrNull()
        val state = session.parameters["state"]?.firstOrNull()?.lowercase()
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        g.vouchers.all().asSequence()
            .filter { ref == null || it.ref == ref }
            .filter { state == null || it.state(now).name.lowercase() == state }
            .sortedByDescending { it.createdAt }.take(500).forEach { arr.put(it.toApi(now)) }
        return ok(JSONObject().put("ok", true).put("vouchers", arr))
    }

    private fun one(code: String): Response {
        val v = g.vouchers.get(code) ?: return err(404, "not_found", "Unknown code")
        return ok(JSONObject().put("ok", true).put("voucher", v.toApi()))
    }

    private fun revoke(code: String, on: Boolean): Response {
        val v = g.vouchers.revoke(code, on) ?: return err(404, "not_found", "Unknown code")
        return ok(JSONObject().put("ok", true).put("voucher", v.toApi()))
    }

    private fun delete(code: String): Response {
        if (g.vouchers.get(code) == null) return err(404, "not_found", "Unknown code")
        g.vouchers.delete(code)
        return ok(JSONObject().put("ok", true))
    }

    private fun ok(o: JSONObject) = json(200, o)
    private fun err(status: Int, code: String, msg: String) = json(status, JSONObject().put("ok", false).put("error", code).put("message", msg))
    private fun json(status: Int, o: JSONObject): Response {
        val r = newFixedLengthResponse(St(status, "Status"), "application/json; charset=utf-8", o.toString())
        r.addHeader("Cache-Control", "no-store")
        return r
    }
}
