package com.onlineraider.captivehotspot.data

import org.json.JSONObject

enum class PortalMode { DEFAULT, CUSTOM }

enum class PortalColor(val label: String, val hex: String) {
    LILA("Lila", "#6750A4"),
    BLAU("Blau", "#1565C0"),
    GRUEN("Grün", "#2E7D32"),
    KORALLE("Koralle", "#E0584B"),
}

enum class DeviceType { PHONE, TABLET, LAPTOP, OTHER }

data class PortalSettings(
    val mode: PortalMode = PortalMode.DEFAULT,
    val title: String = "",
    val greeting: String = "",
    val color: PortalColor = PortalColor.LILA,
    val codeRequired: Boolean = false,
    val accessCode: String = "",
    val accountsEnabled: Boolean = false,
    val selfRegistration: Boolean = false,
    val autoApproveRegistrations: Boolean = true,
    val httpsBlock: Boolean = true,
    val sessionTimeoutMin: Int = 0,
    val manualInterface: String? = null,
    val disableOffload: Boolean = false,
    val customSiteName: String? = null,
    val customSiteBytes: Long = 0L,
    val customSiteImportedAt: Long = 0L,
)

/** The subset of settings that decides what clients see; also used for live previews. */
data class PortalConfig(
    val mode: PortalMode,
    val title: String,
    val greeting: String,
    val color: PortalColor,
    val codeRequired: Boolean,
    val accountsEnabled: Boolean,
    val selfRegistration: Boolean,
    val hasCustomSite: Boolean,
)

fun PortalSettings.toConfig() = PortalConfig(
    mode = mode,
    title = title,
    greeting = greeting,
    color = color,
    codeRequired = codeRequired && accessCode.isNotBlank(),
    accountsEnabled = accountsEnabled,
    selfRegistration = selfRegistration,
    hasCustomSite = customSiteName != null,
)

data class Device(
    val mac: String,
    val ip: String? = null,
    val name: String? = null,
    val type: DeviceType = DeviceType.OTHER,
    val authenticated: Boolean = false,
    val authenticatedAt: Long = 0L,
    val authMethod: String? = null,
    val authUser: String? = null,
    val blocked: Boolean = false,
    val firstSeen: Long = 0L,
    val lastSeen: Long = 0L,
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: "Unbekanntes Gerät"

    fun toJson(): JSONObject = JSONObject().apply {
        put("mac", mac)
        put("ip", ip ?: JSONObject.NULL)
        put("name", name ?: JSONObject.NULL)
        put("type", type.name)
        put("authenticated", authenticated)
        put("authenticatedAt", authenticatedAt)
        put("authMethod", authMethod ?: JSONObject.NULL)
        put("authUser", authUser ?: JSONObject.NULL)
        put("blocked", blocked)
        put("firstSeen", firstSeen)
        put("lastSeen", lastSeen)
    }

    companion object {
        fun fromJson(o: JSONObject): Device? {
            val mac = o.optString("mac").lowercase()
            if (mac.isEmpty()) return null
            return Device(
                mac = mac,
                ip = o.optStringOrNull("ip"),
                name = o.optStringOrNull("name"),
                type = runCatching { DeviceType.valueOf(o.optString("type")) }.getOrDefault(DeviceType.OTHER),
                authenticated = o.optBoolean("authenticated"),
                authenticatedAt = o.optLong("authenticatedAt"),
                authMethod = o.optStringOrNull("authMethod"),
                authUser = o.optStringOrNull("authUser"),
                blocked = o.optBoolean("blocked"),
                firstSeen = o.optLong("firstSeen"),
                lastSeen = o.optLong("lastSeen"),
            )
        }
    }
}

/** A portal credential record: a login account and/or data collected by a custom portal page. */
data class Account(
    val id: String,
    val username: String?,
    val salt: String?,
    val hash: String?,
    val iterations: Int = 0,
    val fields: Map<String, String> = emptyMap(),
    val source: String = "app", // "app" | "portal"
    val approved: Boolean = true,
    val createdAt: Long = 0L,
    val lastLogin: Long = 0L,
    val deviceMac: String? = null,
) {
    val canLogin: Boolean get() = !username.isNullOrBlank() && !hash.isNullOrBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("username", username ?: JSONObject.NULL)
        put("salt", salt ?: JSONObject.NULL)
        put("hash", hash ?: JSONObject.NULL)
        put("iterations", iterations)
        put("fields", JSONObject(fields))
        put("source", source)
        put("approved", approved)
        put("createdAt", createdAt)
        put("lastLogin", lastLogin)
        put("deviceMac", deviceMac ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject): Account? {
            val id = o.optString("id")
            if (id.isEmpty()) return null
            val f = HashMap<String, String>()
            o.optJSONObject("fields")?.let { fo ->
                fo.keys().forEach { k -> f[k] = fo.optString(k) }
            }
            return Account(
                id = id,
                username = o.optStringOrNull("username"),
                salt = o.optStringOrNull("salt"),
                hash = o.optStringOrNull("hash"),
                iterations = o.optInt("iterations"),
                fields = f,
                source = o.optString("source", "app"),
                approved = o.optBoolean("approved", true),
                createdAt = o.optLong("createdAt"),
                lastLogin = o.optLong("lastLogin"),
                deviceMac = o.optStringOrNull("deviceMac"),
            )
        }
    }
}

fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key) || !has(key)) null else optString(key).takeIf { it.isNotEmpty() }

/** The Wi-Fi hotspot interface as detected on the device. */
data class Hotspot(val name: String, val ip: String, val prefix: Int) {
    private val ipInt = ipToInt(ip)
    private val mask = if (prefix <= 0) 0 else (-1 shl (32 - prefix))

    fun contains(addr: String): Boolean {
        val a = ipToInt(addr) ?: return false
        val me = ipInt ?: return false
        return (a and mask) == (me and mask)
    }

    companion object {
        fun ipToInt(s: String): Int? {
            val p = s.split(".")
            if (p.size != 4) return null
            var r = 0
            for (x in p) {
                val v = x.toIntOrNull() ?: return null
                if (v !in 0..255) return null
                r = (r shl 8) or v
            }
            return r
        }
    }
}

/** Rules for when a device counts as logged in. */
object Policy {
    fun expired(d: Device, s: PortalSettings, now: Long): Boolean =
        s.sessionTimeoutMin > 0 && d.authMethod != "manual" && d.authenticatedAt > 0 &&
            now - d.authenticatedAt > s.sessionTimeoutMin * 60_000L

    fun isActive(d: Device, s: PortalSettings, now: Long = System.currentTimeMillis()): Boolean =
        d.authenticated && !d.blocked && !expired(d, s, now)

    /** Epoch seconds when the session ends, or null if it never does. */
    fun expiresAt(d: Device, s: PortalSettings): Long? =
        if (s.sessionTimeoutMin > 0 && d.authMethod != "manual" && d.authenticatedAt > 0)
            (d.authenticatedAt + s.sessionTimeoutMin * 60_000L) / 1000 else null
}
