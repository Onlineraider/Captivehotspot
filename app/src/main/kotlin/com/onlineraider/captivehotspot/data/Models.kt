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

enum class LimitPeriod(val label: String) {
    DAILY("Täglich"), WEEKLY("Wöchentlich"), MONTHLY("Monatlich"), CUSTOM("Eigener Zeitraum"), TOTAL("Gesamt")
}

/** Hotspot security as understood by `cmd wifi start-softap`. */
enum class HotspotSecurity(val arg: String, val label: String, val needsPassword: Boolean) {
    WPA2("wpa2", "WPA2", true),
    WPA3_TRANSITION("wpa3_transition", "WPA2/WPA3", true),
    WPA3("wpa3", "WPA3", true),
    OWE_TRANSITION("owe_transition", "Enhanced Open (+ open)", false),
    OWE("owe", "Enhanced Open (OWE)", false),
    OPEN("open", "Offen", false),
}

/** What a limit is counted against. */
enum class LimitBinding(val label: String) { MAC("Gerät (MAC)"), USER("Benutzername"), BOTH("Beides") }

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
    val customThemeEnabled: Boolean = true, // custom sites may use title/greeting/accent (placeholders + API)
    val limitDataMb: Int = 0,          // 0 = unlimited
    val limitTimeMin: Int = 0,         // 0 = unlimited
    val limitPeriod: LimitPeriod = LimitPeriod.DAILY,
    val limitCustomHours: Int = 24,
    val limitBinding: LimitBinding = LimitBinding.MAC,
    val webLogEnabled: Boolean = false,      // log the domains guests look up
    val webLogRetentionDays: Int = 7,
    val webFilterEnabled: Boolean = false,   // block domains from filter lists / custom rules
    val blockEncryptedDns: Boolean = true,   // keep clients from bypassing the filter via DoT/DoH
    val customRules: String = "",
    val filterLists: List<FilterList> = emptyList(),
    val hsSsid: String = "",                 // hotspot name used by the Hotspot screen
    val hsSecurity: HotspotSecurity = HotspotSecurity.WPA2,
    val hsPassword: String = "",
    val hsAutoStart: Boolean = true,         // "Start" on the home screen also switches the hotspot on
    val hsBand: String = "2",                // 2, 5, 6, any, bridged
    val autoUpdateCheck: Boolean = true,     // look for a new version when the app opens (at most once a day)
    val updateLastCheck: Long = 0L,
    val hsSixGhz: Int = 0,                   // 0 = not tested, 1 = a 6 GHz test hotspot started, 2 = it did not
    val vouchersEnabled: Boolean = false,    // guests can enter prepaid voucher codes
    val acceptSignedCodes: Boolean = true,   // codes made by the backend with the shared key are accepted offline
    val voucherSecret: String = "",          // hex, shared with the backend that signs codes
    val shopUrl: String = "",                // where guests can buy a code (shown on the portal)
    val walledEnabled: Boolean = false,      // walled garden: some sites are reachable before login
    val walledDomains: String = "",          // one domain per line (subdomains included)
    val adminApiEnabled: Boolean = false,    // REST API for creating/inspecting vouchers (see docs/PAID_HOTSPOT.md)
    val adminApiPort: Int = 8787,
    val adminApiKey: String = "",
    val lockTtl: Boolean = false,            // set TTL/hop limit of hotspot traffic to 64 (hides tethering from carriers)
    val vpnEnabled: Boolean = false,         // route hotspot clients through the phone's VPN (per client)
    val vpnDefault: Boolean = true,          // clients without their own setting use the VPN
    val vpnKillSwitch: Boolean = true,       // VPN clients get no internet while the VPN is down
    val vpnInterface: String = "",           // empty = auto-detect (tun*/wg*/ppp*/tap*)
)

/** A subscribed filter list (Adblock/uBlock syntax or hosts file), stored on disk by [id]. */
data class FilterList(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val updatedAt: Long = 0L,
    val ruleCount: Int = 0,
    val error: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url).put("enabled", enabled)
        .put("updatedAt", updatedAt).put("ruleCount", ruleCount).put("error", error ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = FilterList(
            o.getString("id"), o.getString("name"), o.getString("url"), o.optBoolean("enabled", true),
            o.optLong("updatedAt"), o.optInt("ruleCount"), if (o.isNull("error")) null else o.optString("error"),
        )
    }
}

/** The subset of settings that decides what clients see; also used for live previews. */
data class PortalConfig(
    val mode: PortalMode,
    val title: String,
    val greeting: String,
    val color: PortalColor,
    val codeRequired: Boolean,
    val accountsEnabled: Boolean,
    val selfRegistration: Boolean,
    val approvalRequired: Boolean,
    val hasCustomSite: Boolean,
    val vouchers: Boolean = false,
    val shopUrl: String = "",
)

/** Standard look used when a custom site does not take the app's title/greeting/theme. */
object PortalDefaults {
    const val TITLE = "Willkommen im WLAN"

    /** The configured title, or the (translated) standard title when blank/unchanged. */
    fun titleFor(title: String, lang: String): String =
        if (title.isBlank() || title == TITLE) com.onlineraider.captivehotspot.Strings.tr(TITLE, lang) else title
    val COLOR = PortalColor.LILA
}

fun PortalSettings.toConfig(): PortalConfig {
    val themed = mode != PortalMode.CUSTOM || customThemeEnabled
    return toConfigRaw().let {
        if (themed) it else it.copy(title = PortalDefaults.TITLE, greeting = "", color = PortalDefaults.COLOR)
    }
}

private fun PortalSettings.toConfigRaw() = PortalConfig(
    mode = mode,
    title = title,
    greeting = greeting,
    color = color,
    codeRequired = codeRequired && accessCode.isNotBlank(),
    accountsEnabled = accountsEnabled,
    selfRegistration = selfRegistration,
    approvalRequired = selfRegistration && !autoApproveRegistrations,
    hasCustomSite = customSiteName != null,
    vouchers = vouchersEnabled,
    shopUrl = shopUrl.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty(),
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
    val dataLimitMb: Int = -1, // -1 = use global default, 0 = unlimited
    val timeLimitMin: Int = -1,
    val vpn: Int = -1,         // -1 = inherit, 0 = direct, 1 = through the VPN
    val hostname: String? = null, // name the device announces via DHCP
    val autoName: String? = null, // guess from the browser's User-Agent
    val voucher: String? = null,  // voucher code this device is logged in with
) {
    /** Name set by the admin > DHCP hostname > browser guess. */
    val displayName: String get() =
        name?.takeIf { it.isNotBlank() } ?: hostname ?: autoName ?: "Unbekanntes Gerät"

    /** Randomized ("private") MAC: the locally administered bit is set. Such a MAC can change. */
    val privateMac: Boolean get() = mac.length >= 2 && ((mac.substring(0, 2).toIntOrNull(16) ?: 0) and 2) != 0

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
        put("dataLimitMb", dataLimitMb)
        put("timeLimitMin", timeLimitMin)
        put("vpn", vpn)
        put("hostname", hostname ?: JSONObject.NULL)
        put("autoName", autoName ?: JSONObject.NULL)
        put("voucher", voucher ?: JSONObject.NULL)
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
                dataLimitMb = o.optInt("dataLimitMb", -1),
                timeLimitMin = o.optInt("timeLimitMin", -1),
                vpn = o.optInt("vpn", -1),
                hostname = o.optStringOrNull("hostname"),
                autoName = o.optStringOrNull("autoName"),
                voucher = o.optStringOrNull("voucher"),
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
    val blocked: Boolean = false,    // blacklist: no access for anyone using this username
    val rejected: Boolean = false,   // application was declined
    val dataLimitMb: Int = -1,
    val timeLimitMin: Int = -1,
    val vpn: Int = -1,         // -1 = inherit, 0 = direct, 1 = through the VPN
) {
    val isApplication: Boolean get() = source == "application" || source == "portal"
    val pending: Boolean get() = !approved && !rejected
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
        put("blocked", blocked)
        put("rejected", rejected)
        put("dataLimitMb", dataLimitMb)
        put("timeLimitMin", timeLimitMin)
        put("vpn", vpn)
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
                blocked = o.optBoolean("blocked"),
                rejected = o.optBoolean("rejected"),
                dataLimitMb = o.optInt("dataLimitMb", -1),
                timeLimitMin = o.optInt("timeLimitMin", -1),
                vpn = o.optInt("vpn", -1),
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
        s.sessionTimeoutMin > 0 && d.authMethod != "manual" && d.authMethod != "application" && d.authMethod != "voucher" && d.authenticatedAt > 0 &&
            now - d.authenticatedAt > s.sessionTimeoutMin * 60_000L

    fun isActive(d: Device, s: PortalSettings, now: Long = System.currentTimeMillis()): Boolean =
        d.authenticated && !d.blocked && !expired(d, s, now)

    /** Epoch seconds when the session ends, or null if it never does. */
    fun expiresAt(d: Device, s: PortalSettings): Long? =
        if (s.sessionTimeoutMin > 0 && d.authMethod != "manual" && d.authMethod != "application" && d.authMethod != "voucher" && d.authenticatedAt > 0)
            (d.authenticatedAt + s.sessionTimeoutMin * 60_000L) / 1000 else null
}

/** Accumulated usage of one subject ("mac:aa:bb:.." or "user:name") in the current period. */
data class UsageRecord(val key: String, val periodStart: Long, val bytes: Long, val seconds: Long) {
    fun toJson(): JSONObject = JSONObject().put("key", key).put("periodStart", periodStart).put("bytes", bytes).put("seconds", seconds)

    companion object {
        fun fromJson(o: JSONObject): UsageRecord? {
            val k = o.optString("key")
            return if (k.isEmpty()) null else UsageRecord(k, o.optLong("periodStart"), o.optLong("bytes"), o.optLong("seconds"))
        }
    }
}


private val walledRe = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

/** Domains that guests may reach before logging in: the configured list plus the host of the shop link. */
fun PortalSettings.walledHosts(): List<String> {
    val out = LinkedHashSet<String>()
    walledDomains.split('\n', ' ', ',', ';', '\t').forEach { raw ->
        var t = raw.trim().lowercase().removePrefix("https://").removePrefix("http://")
        t = t.substringBefore('/').substringBefore(':').removePrefix("*.").trim('.')
        if (walledRe.matches(t)) out += t
    }
    val shop = shopUrl.trim().lowercase()
    if (shop.startsWith("http://") || shop.startsWith("https://")) {
        val h = shop.substringAfter("://").substringBefore('/').substringBefore(':').trim('.')
        if (walledRe.matches(h)) out += h
    }
    return out.toList()
}

fun List<String>.coversHost(name: String): Boolean {
    val n = name.lowercase().trim('.')
    return any { n == it || n.endsWith(".$it") }
}
