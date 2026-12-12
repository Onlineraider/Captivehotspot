package com.onlineraider.captivehotspot.portal

import com.onlineraider.captivehotspot.AppGraph
import com.onlineraider.captivehotspot.data.Device
import com.onlineraider.captivehotspot.data.DeviceType
import com.onlineraider.captivehotspot.data.toConfig
import kotlinx.coroutines.runBlocking
import com.onlineraider.captivehotspot.Strings
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** A hotspot client as seen by the portal. [preview] = request from the app itself (loopback). */
data class ClientInfo(val ip: String, val mac: String?, val preview: Boolean, val userAgent: String?, val lang: String = "de")

data class AuthResult(
    val ok: Boolean,
    val error: String? = null,
    val message: String? = null,
    val httpStatus: Int = if (ok) 200 else 400,
    val approved: Boolean = true,
    val authenticated: Boolean = false,
    val retryAfterSec: Int = 0,
)

/**
 * Authentication model (see docs/AUTHENTICATION.md):
 *  - open:     nothing configured -> a click on "Verbinden" is enough
 *  - code:     shared access code
 *  - account:  username + password (PBKDF2 hashed)
 *  - register: client submits its own data (+ optional credentials) which is stored; auto-login if approved
 * A successful check binds the grant to the client's MAC (and current IP) via the firewall whitelist.
 */
class AuthManager(private val g: AppGraph) {
    private class Attempts(var count: Int = 0, var first: Long = 0, var lockedUntil: Long = 0)

    private val attempts = ConcurrentHashMap<String, Attempts>()

    private val reserved = setOf("username", "password", "code")
    private val keyRe = Regex("^[A-Za-z0-9_.-]{1,32}$")

    fun login(client: ClientInfo, p: Map<String, String>): AuthResult {
        val s = g.settings.value
        val cfg = (if (client.preview) g.previewConfig else null) ?: s.toConfig()
        val key = client.mac ?: client.ip
        val now = System.currentTimeMillis()

        if (!client.preview) {
            if (client.mac == null) return fail("unknown_device", "Gerät konnte nicht erkannt werden. Bitte WLAN neu verbinden.", 400)
            val dev = g.devices.get(client.mac)
            if (dev?.blocked == true) return fail("blocked", "Dieses Gerät wurde gesperrt.", 403)
        }
        locked(key, now)?.let { return AuthResult(false, "rate_limited", Strings.trfLang(client.lang, "Zu viele Versuche. Bitte in %d s erneut versuchen.", it), 429, retryAfterSec = it) }

        val code = p["code"].orEmpty()
        val user = p["username"].orEmpty()
        val pass = p["password"].orEmpty()
        val open = !cfg.codeRequired && !cfg.accountsEnabled

        var method: String? = null
        var who: String? = null
        if (open) {
            method = "open"
        } else {
            if (cfg.codeRequired && code.isNotEmpty() && safeEquals(code, s.accessCode)) {
                method = "code"
            } else if (cfg.accountsEnabled && user.isNotEmpty() && pass.isNotEmpty()) {
                val acc = g.accounts.verify(user, pass)
                if (acc != null) {
                    if (acc.blocked) return fail("blocked", "Dieser Benutzer wurde gesperrt.", 403)
                    if (acc.rejected) return fail("rejected", "Dein Antrag wurde abgelehnt.", 403)
                    if (!acc.approved) {
                        return fail(
                            "not_approved",
                            if (acc.isApplication) "Dein Antrag wurde noch nicht angenommen." else "Dein Konto wurde noch nicht freigegeben.",
                            403,
                        )
                    }
                    method = "account"
                    who = acc.username
                    if (!client.preview) g.accounts.touchLogin(acc.id)
                }
            }
        }
        if (method == null) {
            registerFailure(key, now)
            val msg = when {
                cfg.codeRequired && !cfg.accountsEnabled -> "Der Zugangscode ist falsch."
                !cfg.codeRequired && cfg.accountsEnabled -> "Benutzername oder Passwort ist falsch."
                else -> "Zugangsdaten sind falsch."
            }
            return fail("invalid_credentials", msg, 401)
        }
        attempts.remove(key)
        limitError(client, who)?.let { return it }
        if (!client.preview) authenticate(client, method, who)
        return AuthResult(true, authenticated = !client.preview)
    }

    /** Fails with `limit_reached` if the device or username has used up its data/time budget. */
    private fun limitError(client: ClientInfo, user: String?): AuthResult? {
        if (client.preview) return null
        val st = g.limits.statusFor(client.mac, user)
        if (!st.exceeded) return null
        val end = g.limits.periodEndFor(st)
        val loc = if (client.lang == "de") java.util.Locale.GERMAN else java.util.Locale.ENGLISH
        val until = end?.let { Strings.trfLang(client.lang, " Zurückgesetzt am %s.", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, loc).format(java.util.Date(it))) } ?: ""
        return fail("limit_reached", Strings.tr(st.reason.orEmpty(), client.lang) + "." + until, 403)
    }

    /**
     * Application form (Antrag): always reviewed by the admin, even if open registration is off.
     * The record is stored as a pending account; once accepted in the app the applying device is
     * logged in automatically (and username/password, if given, work for login).
     */
    fun apply(client: ClientInfo, p: Map<String, String>): AuthResult {
        val s = g.settings.value
        val cfg = (if (client.preview) g.previewConfig else null) ?: s.toConfig()
        if (!cfg.applicationsEnabled) return fail("applications_disabled", "Anträge sind nicht aktiviert.", 403)
        if (!client.preview) {
            if (client.mac == null) return fail("unknown_device", "Gerät konnte nicht erkannt werden.", 400)
            if (g.devices.get(client.mac)?.blocked == true) return fail("blocked", "Dieses Gerät wurde gesperrt.", 403)
            val existing = g.accounts.applicationFor(client.mac)
            if (existing != null && existing.pending) return fail("already_pending", "Dein Antrag wird bereits geprüft.", 409)
            if (existing != null && existing.approved) return fail("already_approved", "Dein Antrag wurde bereits angenommen.", 409)
        }
        val key = (client.mac ?: client.ip) + "#apply"
        val now = System.currentTimeMillis()
        locked(key, now)?.let { return AuthResult(false, "rate_limited", Strings.trfLang(client.lang, "Zu viele Versuche. Bitte in %d s erneut versuchen.", it), 429, retryAfterSec = it) }
        registerFailure(key, now)

        val username = p["username"]?.trim()?.takeIf { it.isNotEmpty() }
        val password = p["password"]?.takeIf { it.isNotEmpty() }
        if (username != null && (username.length !in 3..64 || username.any { it.isISOControl() })) {
            return fail("bad_username", "Der Benutzername muss 3–64 Zeichen lang sein.", 400)
        }
        if (password != null) {
            if (username == null) return fail("bad_request", "Für ein Passwort wird ein Benutzername benötigt.", 400)
            if (password.length !in 6..128) return fail("bad_password", "Das Passwort muss 6–128 Zeichen lang sein.", 400)
        }
        val fields = collectFields(p)
        if (username == null && fields.isEmpty()) return fail("bad_request", "Bitte Daten angeben.", 400)
        if (username != null && g.accounts.usernameTaken(username)) {
            return fail("username_taken", "Dieser Benutzername ist bereits vergeben.", 409)
        }
        if (client.preview) return AuthResult(true, approved = false, authenticated = false, message = "Vorschau: nichts gespeichert.")
        g.accounts.create(username, password, fields, "application", approved = false, deviceMac = client.mac)
        return AuthResult(true, approved = false, authenticated = false)
    }

    /** "none" | "pending" | "approved" | "rejected" for the applying device. */
    fun applicationState(mac: String?): String {
        val a = mac?.let { g.accounts.applicationFor(it) } ?: return "none"
        return when {
            a.rejected -> "rejected"
            a.approved -> "approved"
            else -> "pending"
        }
    }

    /** An accepted application logs the applying device in; returns true if access was granted. */
    fun grantApplication(client: ClientInfo): Boolean {
        val mac = client.mac ?: return false
        val a = g.accounts.applicationFor(mac) ?: return false
        if (!a.approved || a.blocked || a.lastLogin > 0) return false // grant once; later revokes stay revoked
        val dev = g.devices.get(mac)
        if (dev?.blocked == true) return false
        if (limitError(client, a.username) != null) return false
        authenticate(client, "application", a.username)
        g.accounts.touchLogin(a.id)
        return true
    }

    private fun collectFields(p: Map<String, String>): LinkedHashMap<String, String> {
        val fields = LinkedHashMap<String, String>()
        for ((k, v) in p) {
            if (k in reserved || !keyRe.matches(k)) continue
            val value = v.trim()
            if (value.isEmpty()) continue
            if (fields.size >= 16) break
            fields[k] = value.take(256)
        }
        return fields
    }

    fun register(client: ClientInfo, p: Map<String, String>): AuthResult {
        val s = g.settings.value
        val cfg = (if (client.preview) g.previewConfig else null) ?: s.toConfig()
        if (!cfg.selfRegistration) return fail("registration_disabled", "Registrierung ist nicht aktiviert.", 403)
        if (!client.preview) {
            if (client.mac == null) return fail("unknown_device", "Gerät konnte nicht erkannt werden.", 400)
            if (g.devices.get(client.mac)?.blocked == true) return fail("blocked", "Dieses Gerät wurde gesperrt.", 403)
        }
        val key = (client.mac ?: client.ip) + "#reg"
        val now = System.currentTimeMillis()
        locked(key, now)?.let { return AuthResult(false, "rate_limited", Strings.trfLang(client.lang, "Zu viele Versuche. Bitte in %d s erneut versuchen.", it), 429, retryAfterSec = it) }
        registerFailure(key, now) // every registration counts, to stop mass-creation from one device

        val username = p["username"]?.trim()?.takeIf { it.isNotEmpty() }
        val password = p["password"]?.takeIf { it.isNotEmpty() }
        if (username != null && (username.length !in 3..64 || username.any { it.isISOControl() })) {
            return fail("bad_username", "Der Benutzername muss 3–64 Zeichen lang sein.", 400)
        }
        if (password != null) {
            if (username == null) return fail("bad_request", "Für ein Passwort wird ein Benutzername benötigt.", 400)
            if (password.length !in 6..128) return fail("bad_password", "Das Passwort muss 6–128 Zeichen lang sein.", 400)
        }
        val fields = collectFields(p)
        if (username == null && fields.isEmpty()) return fail("bad_request", "Bitte Daten angeben.", 400)
        if (username != null && g.accounts.usernameTaken(username)) {
            return fail("username_taken", "Dieser Benutzername ist bereits vergeben.", 409)
        }
        val approved = s.autoApproveRegistrations
        if (client.preview) return AuthResult(true, approved = approved, authenticated = false, message = "Vorschau: nichts gespeichert.")
        g.accounts.create(username, password, fields, "portal", approved, client.mac)
        if (approved) {
            limitError(client, username)?.let { return AuthResult(true, approved = true, authenticated = false, message = it.message) }
            authenticate(client, "register", username)
        }
        return AuthResult(true, approved = approved, authenticated = approved)
    }

    fun logout(client: ClientInfo) {
        val mac = client.mac ?: return
        g.devices.update(mac) { it.copy(authenticated = false, authMethod = null, authUser = null) }
        runBlocking { g.rules.revoke(mac) }
    }

    /** Marks the client as logged in and opens the firewall for it immediately. */
    fun authenticate(client: ClientInfo, method: String, user: String?) {
        val mac = client.mac ?: return
        val now = System.currentTimeMillis()
        g.devices.upsert(mac, now) {
            it.copy(ip = client.ip, authenticated = true, authenticatedAt = now, authMethod = method, authUser = user, lastSeen = now)
        }
        runBlocking { g.rules.allow(mac, client.ip) }
    }

    /** Remember the client and guess a name/type from its User-Agent. */
    fun noteClient(client: ClientInfo) {
        val mac = client.mac ?: return
        val now = System.currentTimeMillis()
        val guess = guess(client.userAgent)
        val cur = g.devices.get(mac)
        if (cur != null && cur.ip == client.ip && now - cur.lastSeen < 15_000 && (cur.name != null || guess == null)) return
        g.devices.upsert(mac, now) {
            var d = it.copy(ip = client.ip, lastSeen = now)
            if (d.name == null && guess != null) d = d.copy(name = guess.first, type = guess.second)
            d
        }
    }

    private fun guess(ua: String?): Pair<String, DeviceType>? {
        if (ua == null) return null
        return when {
            ua.contains("iPhone") -> "iPhone" to DeviceType.PHONE
            ua.contains("iPad") -> "iPad" to DeviceType.TABLET
            ua.contains("Macintosh") -> "Mac" to DeviceType.LAPTOP
            ua.contains("Android") && ua.contains("Mobile") -> "Android-Gerät" to DeviceType.PHONE
            ua.contains("Android") -> "Android-Tablet" to DeviceType.TABLET
            ua.contains("Windows") -> "Windows-PC" to DeviceType.LAPTOP
            ua.contains("Linux") || ua.contains("X11") -> "Linux-PC" to DeviceType.LAPTOP
            else -> null
        }
    }

    fun isAuthorized(d: Device?): Boolean = g.canAccess(d)

    private fun fail(error: String, message: String, status: Int) = AuthResult(false, error, message, status)

    private fun safeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun locked(key: String, now: Long): Int? {
        val a = attempts[key] ?: return null
        return if (a.lockedUntil > now) ((a.lockedUntil - now) / 1000 + 1).toInt() else null
    }

    private fun registerFailure(key: String, now: Long) {
        val a = attempts.getOrPut(key) { Attempts() }
        synchronized(a) {
            if (now - a.first > 60_000) {
                a.count = 0
                a.first = now
            }
            a.count++
            if (a.count >= MAX_ATTEMPTS) {
                a.lockedUntil = now + LOCK_MS
                a.count = 0
            }
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 6
        const val LOCK_MS = 60_000L
    }
}
