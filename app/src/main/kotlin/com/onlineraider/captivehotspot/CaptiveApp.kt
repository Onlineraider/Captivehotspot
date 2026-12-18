package com.onlineraider.captivehotspot

import android.app.Application
import com.onlineraider.captivehotspot.data.AccountRepository
import com.onlineraider.captivehotspot.data.DeviceRepository
import com.onlineraider.captivehotspot.data.Device
import com.onlineraider.captivehotspot.data.Hotspot
import com.onlineraider.captivehotspot.data.LimitManager
import com.onlineraider.captivehotspot.data.Policy
import com.onlineraider.captivehotspot.data.PortalConfig
import com.onlineraider.captivehotspot.data.PortalFiles
import com.onlineraider.captivehotspot.data.SettingsRepository
import com.onlineraider.captivehotspot.portal.AuthManager
import com.onlineraider.captivehotspot.portal.PortalServerHost
import com.onlineraider.captivehotspot.root.ClientScanner
import com.onlineraider.captivehotspot.root.NetworkRuleManager
import com.onlineraider.captivehotspot.root.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object Ports {
    const val HTTP = 8080
    const val DNS = 5300
}

/** Runtime status of the portal, shown on the start screen. */
data class PortalState(
    val running: Boolean = false,
    val hotspot: Hotspot? = null,
    val rulesActive: Boolean = false,
    val error: String? = null,
    val presentMacs: Set<String> = emptySet(),
)

/** Hand-rolled service locator; everything lives in the app process (service + UI share it). */
class AppGraph(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(app)
    val devices = DeviceRepository(File(app.filesDir, "devices.json"), scope)
    val accounts = AccountRepository(File(app.filesDir, "accounts.json"), scope)
    val portalFiles = PortalFiles(app)
    val rules = NetworkRuleManager()
    val limits = LimitManager(this)
    val vouchers = com.onlineraider.captivehotspot.data.VoucherManager(this)
    val auth = AuthManager(this)
    val filter = com.onlineraider.captivehotspot.data.WebFilter(app, settings, scope)
    val webLog = com.onlineraider.captivehotspot.data.WebLog(File(app.filesDir, "weblog.jsonl"), scope)
    val host = PortalServerHost(this)
    val state = MutableStateFlow(PortalState())

    @Volatile var hotspot: Hotspot? = null
    @Volatile var previewConfig: PortalConfig? = null
    val ipToMac = ConcurrentHashMap<String, String>()

    val vpnStatus = MutableStateFlow(com.onlineraider.captivehotspot.root.VpnStatus())
    /** Non-null when the kernel refused the TTL rule (e.g. no xt_TTL). */
    val ttlProblem = MutableStateFlow<String?>(null)
    /** Non-null when the voucher API could not start. */
    val adminError = MutableStateFlow<String?>(null)
    /** True when this app switched the hotspot on, so stopping the portal switches it off again. */
    @Volatile var hsStartedByApp = false

    /**
     * Should this device's traffic go through the VPN? Device setting first, then the setting of the
     * account it is logged in with, then the global default. Always false while the feature is off.
     */
    fun vpnFor(d: Device?): Boolean {
        val s = settings.value
        if (!s.vpnEnabled || d == null) return false
        if (d.vpn >= 0) return d.vpn == 1
        val a = d.authUser?.let { accounts.findByUsername(it) }
        if (a != null && a.vpn >= 0) return a.vpn == 1
        return s.vpnDefault
    }

    /** Switches the Magisk VPN Tether module back on if this app had to switch it off. */
    suspend fun releaseVpnModule() {
        if (settings.vpnModuleWasOn) {
            settings.vpnModuleWasOn = false
            com.onlineraider.captivehotspot.root.VpnDetect.moduleOn()
        }
    }

    /** True if the username bound to this device is blacklisted. */
    fun accountBlocked(d: Device?): Boolean =
        d?.authUser?.let { accounts.findByUsername(it)?.blocked == true } == true

    /**
     * The single source of truth for "may this device use the internet right now": logged in, not
     * expired, neither device nor bound username blacklisted, and no data/time limit exhausted.
     */
    fun canAccess(d: Device?, now: Long = System.currentTimeMillis()): Boolean =
        d != null && Policy.isActive(d, settings.value, now) && !accountBlocked(d) && !limits.exceeded(d, now) &&
            (d.authMethod != "voucher" || vouchers.usable(d.voucher, now))

    /** MAC of a hotspot client by IP, from the neighbour cache or a fresh lookup. */
    suspend fun macFor(ip: String): String? {
        ipToMac[ip]?.let { return it }
        val mac = ClientScanner.lookup(ip) ?: return null
        ipToMac[ip] = mac
        return mac
    }
}

class CaptiveApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RootShell.init()
        graph = AppGraph(this)
    }

    companion object {
        lateinit var graph: AppGraph
            private set
    }
}
