package com.onlineraider.captivehotspot

import android.app.Application
import com.onlineraider.captivehotspot.data.AccountRepository
import com.onlineraider.captivehotspot.data.DeviceRepository
import com.onlineraider.captivehotspot.data.Hotspot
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
    val auth = AuthManager(this)
    val host = PortalServerHost(this)
    val state = MutableStateFlow(PortalState())

    @Volatile var hotspot: Hotspot? = null
    @Volatile var previewConfig: PortalConfig? = null
    val ipToMac = ConcurrentHashMap<String, String>()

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
