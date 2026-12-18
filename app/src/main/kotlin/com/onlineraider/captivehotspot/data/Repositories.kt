package com.onlineraider.captivehotspot.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import android.util.Base64

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("portal_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<PortalSettings> = _state
    val value: PortalSettings get() = _state.value

    private fun load(): PortalSettings {
        val d = PortalSettings()
        return PortalSettings(
            mode = runCatching { PortalMode.valueOf(prefs.getString("mode", "")!!) }.getOrDefault(d.mode),
            title = prefs.getString("title", d.title)!!,
            greeting = prefs.getString("greeting", d.greeting)!!,
            color = runCatching { PortalColor.valueOf(prefs.getString("color", "")!!) }.getOrDefault(d.color),
            codeRequired = prefs.getBoolean("codeRequired", d.codeRequired),
            accessCode = prefs.getString("accessCode", d.accessCode)!!,
            accountsEnabled = prefs.getBoolean("accountsEnabled", d.accountsEnabled),
            selfRegistration = prefs.getBoolean("selfRegistration", d.selfRegistration),
            autoApproveRegistrations = prefs.getBoolean("autoApprove", d.autoApproveRegistrations),
            httpsBlock = prefs.getBoolean("httpsBlock", d.httpsBlock),
            sessionTimeoutMin = prefs.getInt("timeoutMin", d.sessionTimeoutMin),
            manualInterface = prefs.getString("manualInterface", null),
            disableOffload = prefs.getBoolean("disableOffload", d.disableOffload),
            customSiteName = prefs.getString("customSiteName", null),
            customSiteBytes = prefs.getLong("customSiteBytes", 0L),
            customSiteImportedAt = prefs.getLong("customSiteAt", 0L),
            customThemeEnabled = prefs.getBoolean("customThemeEnabled", d.customThemeEnabled),
            limitDataMb = prefs.getInt("limitDataMb", d.limitDataMb),
            limitTimeMin = prefs.getInt("limitTimeMin", d.limitTimeMin),
            limitPeriod = runCatching { LimitPeriod.valueOf(prefs.getString("limitPeriod", "")!!) }.getOrDefault(d.limitPeriod),
            limitCustomHours = prefs.getInt("limitCustomHours", d.limitCustomHours),
            limitBinding = runCatching { LimitBinding.valueOf(prefs.getString("limitBinding", "")!!) }.getOrDefault(d.limitBinding),
            webLogEnabled = prefs.getBoolean("webLogEnabled", d.webLogEnabled),
            webLogRetentionDays = prefs.getInt("webLogRetentionDays", d.webLogRetentionDays),
            webFilterEnabled = prefs.getBoolean("webFilterEnabled", d.webFilterEnabled),
            blockEncryptedDns = prefs.getBoolean("blockEncryptedDns", d.blockEncryptedDns),
            customRules = prefs.getString("customRules", d.customRules)!!,
            vpnEnabled = prefs.getBoolean("vpnEnabled", d.vpnEnabled),
            vpnDefault = prefs.getBoolean("vpnDefault", d.vpnDefault),
            vpnKillSwitch = prefs.getBoolean("vpnKillSwitch", d.vpnKillSwitch),
            lockTtl = prefs.getBoolean("lockTtl", d.lockTtl),
            vouchersEnabled = prefs.getBoolean("vouchersEnabled", d.vouchersEnabled),
            acceptSignedCodes = prefs.getBoolean("acceptSignedCodes", d.acceptSignedCodes),
            voucherSecret = prefs.getString("voucherSecret", "").orEmpty().ifEmpty { VoucherManager.newKey().also { prefs.edit().putString("voucherSecret", it).apply() } },
            shopUrl = prefs.getString("shopUrl", d.shopUrl).orEmpty(),
            walledEnabled = prefs.getBoolean("walledEnabled", d.walledEnabled),
            walledDomains = prefs.getString("walledDomains", d.walledDomains).orEmpty(),
            adminApiEnabled = prefs.getBoolean("adminApiEnabled", d.adminApiEnabled),
            adminApiPort = prefs.getInt("adminApiPort", d.adminApiPort),
            adminApiKey = prefs.getString("adminApiKey", "").orEmpty().ifEmpty { VoucherManager.newKey("cph_").also { prefs.edit().putString("adminApiKey", it).apply() } },
            hsSixGhz = prefs.getInt("hsSixGhz", d.hsSixGhz),
            autoUpdateCheck = prefs.getBoolean("autoUpdateCheck", d.autoUpdateCheck),
            updateLastCheck = prefs.getLong("updateLastCheck", d.updateLastCheck),
            hsSsid = prefs.getString("hsSsid", d.hsSsid).orEmpty(),
            hsSecurity = runCatching { HotspotSecurity.valueOf(prefs.getString("hsSecurity", "")!!) }.getOrDefault(d.hsSecurity),
            hsAutoStart = prefs.getBoolean("hsAutoStart", d.hsAutoStart),
            hsPassword = prefs.getString("hsPassword", d.hsPassword).orEmpty(),
            hsBand = prefs.getString("hsBand", d.hsBand).orEmpty().ifEmpty { d.hsBand },
            vpnInterface = prefs.getString("vpnInterface", d.vpnInterface)!!,
            filterLists = runCatching {
                val arr = org.json.JSONArray(prefs.getString("filterLists", "[]")!!)
                (0 until arr.length()).map { FilterList.fromJson(arr.getJSONObject(it)) }
            }.getOrDefault(emptyList()),
        )
    }

    @Synchronized
    fun update(change: PortalSettings.() -> PortalSettings) {
        val s = _state.value.change()
        _state.value = s
        prefs.edit()
            .putString("mode", s.mode.name)
            .putString("title", s.title)
            .putString("greeting", s.greeting)
            .putString("color", s.color.name)
            .putBoolean("codeRequired", s.codeRequired)
            .putString("accessCode", s.accessCode)
            .putBoolean("accountsEnabled", s.accountsEnabled)
            .putBoolean("selfRegistration", s.selfRegistration)
            .putBoolean("autoApprove", s.autoApproveRegistrations)
            .putBoolean("httpsBlock", s.httpsBlock)
            .putInt("timeoutMin", s.sessionTimeoutMin)
            .putString("manualInterface", s.manualInterface)
            .putBoolean("disableOffload", s.disableOffload)
            .putString("customSiteName", s.customSiteName)
            .putLong("customSiteBytes", s.customSiteBytes)
            .putLong("customSiteAt", s.customSiteImportedAt)
            .putBoolean("customThemeEnabled", s.customThemeEnabled)
            .putInt("limitDataMb", s.limitDataMb)
            .putInt("limitTimeMin", s.limitTimeMin)
            .putString("limitPeriod", s.limitPeriod.name)
            .putInt("limitCustomHours", s.limitCustomHours)
            .putString("limitBinding", s.limitBinding.name)
            .putBoolean("webLogEnabled", s.webLogEnabled)
            .putInt("webLogRetentionDays", s.webLogRetentionDays)
            .putBoolean("webFilterEnabled", s.webFilterEnabled)
            .putBoolean("blockEncryptedDns", s.blockEncryptedDns)
            .putString("customRules", s.customRules)
            .putBoolean("vpnEnabled", s.vpnEnabled)
            .putBoolean("vpnDefault", s.vpnDefault)
            .putBoolean("vpnKillSwitch", s.vpnKillSwitch)
            .putBoolean("lockTtl", s.lockTtl)
            .putBoolean("vouchersEnabled", s.vouchersEnabled)
            .putBoolean("acceptSignedCodes", s.acceptSignedCodes)
            .putString("voucherSecret", s.voucherSecret)
            .putString("shopUrl", s.shopUrl)
            .putBoolean("walledEnabled", s.walledEnabled)
            .putString("walledDomains", s.walledDomains)
            .putBoolean("adminApiEnabled", s.adminApiEnabled)
            .putInt("adminApiPort", s.adminApiPort)
            .putString("adminApiKey", s.adminApiKey)
            .putInt("hsSixGhz", s.hsSixGhz)
            .putBoolean("autoUpdateCheck", s.autoUpdateCheck)
            .putLong("updateLastCheck", s.updateLastCheck)
            .putString("hsSsid", s.hsSsid)
            .putString("hsSecurity", s.hsSecurity.name)
            .putString("hsPassword", s.hsPassword)
            .putBoolean("hsAutoStart", s.hsAutoStart)
            .putString("hsBand", s.hsBand)
            .putString("vpnInterface", s.vpnInterface)
            .putString("filterLists", org.json.JSONArray(s.filterLists.map { it.toJson() }).toString())
            .apply()
    }

    /** True if this app switched the Magisk "VPN Tether" module off and should switch it on again later. */
    var vpnModuleWasOn: Boolean
        get() = prefs.getBoolean("vpnModuleWasOn", false)
        set(v) { prefs.edit().putBoolean("vpnModuleWasOn", v).apply() }

    /** Persisted so a crash while offload was disabled can still be reverted ("null" = was unset). */
    var offloadBackup: String?
        get() = prefs.getString("offloadBackup", null)
        set(v) { prefs.edit().putString("offloadBackup", v).apply() }
}

class DeviceRepository(file: File, scope: CoroutineScope) {
    private val store = JsonStore(file, scope, { it.mac }, { it.toJson() }, { Device.fromJson(it) })
    val devices: StateFlow<List<Device>> = store.items

    fun get(mac: String): Device? = store.get(mac.lowercase())
    fun all(): List<Device> = store.snapshot()

    fun upsert(mac: String, now: Long = System.currentTimeMillis(), change: (Device) -> Device): Device? {
        val key = mac.lowercase()
        return store.modify(key, create = { Device(mac = key, firstSeen = now, lastSeen = now) }, change = change)
    }

    fun update(mac: String, change: (Device) -> Device): Device? = store.modify(mac.lowercase(), null, change)
    fun remove(mac: String) = store.remove(mac.lowercase())
    fun flush() = store.flush()
}

class AccountRepository(file: File, scope: CoroutineScope) {
    private val store = JsonStore(file, scope, { it.id }, { it.toJson() }, { Account.fromJson(it) })
    val accounts: StateFlow<List<Account>> = store.items

    fun all(): List<Account> = store.snapshot()
    fun get(id: String): Account? = store.get(id)
    fun findByUsername(username: String): Account? =
        store.snapshot().firstOrNull { it.username.equals(username, ignoreCase = true) }

    fun usernameTaken(username: String) = findByUsername(username) != null

    fun create(
        username: String?,
        password: String?,
        fields: Map<String, String> = emptyMap(),
        source: String = "app",
        approved: Boolean = true,
        deviceMac: String? = null,
    ): Account {
        val salt = if (password != null) Passwords.newSalt() else null
        val iterations = if (password != null) Passwords.ITERATIONS else 0
        val hash = if (password != null && salt != null) Passwords.hash(password, salt, iterations) else null
        val acc = Account(
            id = UUID.randomUUID().toString(),
            username = username?.trim()?.takeIf { it.isNotEmpty() },
            salt = salt,
            hash = hash,
            iterations = iterations,
            fields = fields,
            source = source,
            approved = approved,
            createdAt = System.currentTimeMillis(),
            deviceMac = deviceMac,
        )
        store.put(acc)
        return acc
    }

    fun setApproved(id: String, approved: Boolean) {
        store.modify(id, null) { it.copy(approved = approved, rejected = if (approved) false else it.rejected) }
    }

    fun setRejected(id: String) {
        store.modify(id, null) { it.copy(approved = false, rejected = true) }
    }

    fun setBlocked(id: String, blocked: Boolean) {
        store.modify(id, null) { it.copy(blocked = blocked) }
    }

    fun setLimits(id: String, dataMb: Int, timeMin: Int) {
        store.modify(id, null) { it.copy(dataLimitMb = dataMb, timeLimitMin = timeMin) }
    }

    fun setVpn(id: String, vpn: Int) {
        store.modify(id, null) { it.copy(vpn = vpn) }
    }

    /** Latest registration (pending or decided) filed from [mac]. */
    fun applicationFor(mac: String): Account? =
        store.snapshot().filter { it.isApplication && it.deviceMac == mac }.maxByOrNull { it.createdAt }

    fun touchLogin(id: String) {
        store.modify(id, null) { it.copy(lastLogin = System.currentTimeMillis()) }
    }

    fun remove(id: String) = store.remove(id)
    fun flush() = store.flush()

    /** Constant-time-ish verification; returns the account on success. */
    fun verify(username: String, password: String): Account? {
        val acc = findByUsername(username)
        if (acc == null || !acc.canLogin) {
            // burn comparable time so unknown users are not distinguishable by timing
            Passwords.hash(password, DUMMY_SALT, Passwords.ITERATIONS)
            return null
        }
        val calc = Passwords.hash(password, acc.salt!!, acc.iterations)
        return if (MessageDigest.isEqual(calc.toByteArray(), acc.hash!!.toByteArray())) acc else null
    }

    private companion object {
        const val DUMMY_SALT = "AAAAAAAAAAAAAAAAAAAAAA=="
    }
}

object Passwords {
    const val ITERATIONS = 60_000
    private val random = SecureRandom()

    fun newSalt(): String {
        val b = ByteArray(16)
        random.nextBytes(b)
        return Base64.encodeToString(b, Base64.NO_WRAP)
    }

    fun hash(password: String, saltB64: String, iterations: Int): String {
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(key, Base64.NO_WRAP)
    }
}

class UsageRepository(file: File, scope: CoroutineScope) {
    val store = JsonStore(file, scope, { it.key }, { it.toJson() }, { UsageRecord.fromJson(it) })
    val records: StateFlow<List<UsageRecord>> = store.items
}
