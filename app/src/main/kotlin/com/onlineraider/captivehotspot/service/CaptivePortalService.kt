package com.onlineraider.captivehotspot.service

import com.onlineraider.captivehotspot.Strings
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.onlineraider.captivehotspot.CaptiveApp
import com.onlineraider.captivehotspot.MainActivity
import com.onlineraider.captivehotspot.Ports
import com.onlineraider.captivehotspot.R
import com.onlineraider.captivehotspot.data.Policy
import com.onlineraider.captivehotspot.root.ClientScanner
import com.onlineraider.captivehotspot.root.HostnameScanner
import com.onlineraider.captivehotspot.root.HotspotDetector
import com.onlineraider.captivehotspot.root.NetworkRuleManager
import com.onlineraider.captivehotspot.root.OffloadControl
import com.onlineraider.captivehotspot.root.RootShell
import com.onlineraider.captivehotspot.root.RootStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps the portal running while the hotspot is on: detects the hotspot interface, installs the
 * iptables chains, runs the DNS/HTTP servers, tracks clients and syncs the whitelist. When the
 * hotspot goes away or the service stops, every rule is removed again.
 */
class CaptivePortalService : Service() {
    private val g get() = CaptiveApp.graph
    private var job: Job? = null
    private var lastNotifText = ""
    private var lastTick = 0L
    private var offloadForced = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        enterForeground(notification("Portal startet …"))
        if (job?.isActive != true) {
            g.state.value = g.state.value.copy(running = true, error = null)
            job = g.scope.launch { runPortal() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    private fun shutdown() {
        val j = job
        g.scope.launch {
            j?.cancelAndJoin()
            job = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun runPortal() {
        try {
            val rs = RootShell.check()
            if (rs !is RootStatus.Granted) {
                fail("Root-Zugriff nicht erteilt. Bitte in Magisk/KernelSU erlauben.")
                return
            }
            if (g.settings.value.disableOffload) OffloadControl.disable(g.settings)
            g.filter.rebuild()
            val err = g.host.acquireWeb()
            if (err != null) {
                fail(err)
                return
            }
            if (!g.host.startDns()) {
                g.host.releaseWeb()
                fail(Strings.trf("DNS-Server konnte nicht starten (Port %d belegt?).", Ports.DNS))
                return
            }
            try {
                var lastVerify = 0L
                while (currentCoroutineContext().isActive) {
                    try {
                        lastVerify = tick(lastVerify)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        g.state.value = g.state.value.copy(error = Strings.trf("Fehler: %s", e.message ?: ""))
                    }
                    delay(3000)
                }
            } finally {
                g.host.stopDns(); g.host.syncAdmin(false, 0); g.adminError.value = null
                g.host.releaseWeb()
            }
        } finally {
            withContext(NonCancellable) {
                g.rules.cleanup()
                RootShell.run(NetworkRuleManager.cleanupScript())
                g.ttlProblem.value = null
                g.releaseVpnModule()
                g.vpnStatus.value = com.onlineraider.captivehotspot.root.VpnStatus()
                OffloadControl.restore(g.settings)
                g.hotspot = null
                g.ipToMac.clear()
                g.devices.flush()
                g.webLog.flush()
                g.accounts.flush()
                g.limits.flush()
                lastTick = 0L
                offloadForced = false
                g.state.value = com.onlineraider.captivehotspot.PortalState(running = false, error = g.state.value.error)
            }
        }
    }

    private suspend fun fail(message: String) {
        g.state.value = g.state.value.copy(running = false, error = Strings.tr(message))
        // keep the error visible; the finally block in runPortal() cleans up
        withContext(NonCancellable) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    }

    private var lastHostScan = 0L

    private suspend fun tick(lastVerifyIn: Long): Long {
        var lastVerify = lastVerifyIn
        val s = g.settings.value
        val hs = HotspotDetector.detect(s.manualInterface)
        g.hotspot = hs
        if (hs == null) {
            if (g.rules.isApplied) g.rules.cleanup()
            g.ipToMac.clear()
            g.state.value = g.state.value.copy(hotspot = null, rulesActive = false, presentMacs = emptySet(), error = null)
            updateNotification("Wartet auf den Hotspot …")
            return lastVerify
        }
        val a = g.rules.applied
        if (a == null || a.hotspot != hs || a.httpsBlock != s.httpsBlock) {
            if (!g.rules.apply(hs, Ports.DNS, Ports.HTTP, s.httpsBlock)) {
                g.state.value = g.state.value.copy(hotspot = hs, rulesActive = false, error = g.rules.lastError)
                updateNotification("Fehler: Regeln nicht aktiv")
                return lastVerify
            }
            lastVerify = System.currentTimeMillis()
        } else if (System.currentTimeMillis() - lastVerify > 10_000) {
            lastVerify = System.currentTimeMillis()
            if (!g.rules.verifyAndFix()) {
                g.rules.apply(hs, Ports.DNS, Ports.HTTP, s.httpsBlock)
            }
        }
        if (!s.walledEnabled) g.rules.pruneWalled(0, all = true) else g.rules.pruneWalled(2 * 3600_000L)
        g.ttlProblem.value = g.rules.syncTtl(s.lockTtl, hs.name)
        val scan = ClientScanner.scan(hs.name)
        g.ipToMac.clear()
        scan.forEach { g.ipToMac[it.ip] = it.mac }
        val now = System.currentTimeMillis()
        for (n in scan) {
            val cur = g.devices.get(n.mac)
            if (cur == null || cur.ip != n.ip || now - cur.lastSeen > 15_000) {
                g.devices.upsert(n.mac, now) { it.copy(ip = n.ip, lastSeen = now) }
            }
        }
        // Device names from DHCP (what Android's own hotspot list shows), every ~20 s
        if (scan.isNotEmpty() && now - lastHostScan > 20_000) {
            lastHostScan = now
            for ((mac, h) in HostnameScanner.scan()) {
                if (g.devices.get(mac)?.hostname != h) g.devices.update(mac) { it.copy(hostname = h) }
            }
        }
        g.adminError.value = g.host.syncAdmin(s.adminApiEnabled, s.adminApiPort)
        // session timeouts
        for (d in g.devices.all()) {
            if (d.authenticated && d.authMethod == "voucher" && !g.vouchers.usable(d.voucher, now)) {
                g.devices.update(d.mac) { it.copy(authenticated = false, authMethod = null, authUser = null, voucher = null) }
                continue
            }
            if (d.authenticated && Policy.expired(d, s, now)) {
                g.devices.update(d.mac) { it.copy(authenticated = false, authMethod = null, authUser = null) }
            }
        }
        // Web filter / domain log: send logged-in clients' DNS through our server only while needed.
        g.rules.setDnsRedirect(s.webFilterEnabled || s.webLogEnabled, s.webFilterEnabled && s.blockEncryptedDns)
        g.filter.autoUpdate(now)
        if (s.webLogEnabled) g.webLog.prune(s.webLogRetentionDays, now)
        val ipByMac = scan.associate { it.mac to it.ip }
        val desired = HashMap<String, String>()
        for (d in g.devices.all()) {
            val ip = ipByMac[d.mac] ?: continue
            if (g.canAccess(d, now)) desired[d.mac] = ip
        }
        // Limits: count the traffic of the rules that were active until now, then (re)evaluate.
        val dt = if (lastTick == 0L) 0L else ((now - lastTick) / 1000).coerceIn(0, 10)
        lastTick = now
        val deltas = g.rules.pollBytes()
        g.limits.account(g.rules.whitelisted().keys.filter { it in ipByMac }.toSet(), deltas, dt, now)
        val desired2 = HashMap<String, String>()
        for ((mac, ip) in desired) {
            val d = g.devices.get(mac) ?: continue
            if (g.canAccess(d, now)) desired2[mac] = ip
        }
        g.rules.sync(desired2)
        syncVpn(s, desired2, now)
        if (s.limitDataMb > 0 && !offloadForced && !s.disableOffload) {
            // byte counters only see traffic that is not offloaded to hardware/eBPF
            offloadForced = true
            OffloadControl.disable(g.settings)
        }

        val present = scan.map { it.mac }.toSet()
        val waiting = present.count { it !in desired2 }
        g.state.value = g.state.value.copy(
            hotspot = hs, rulesActive = g.rules.isApplied, presentMacs = present, error = null,
        )
        updateNotification(Strings.trf("%d Geräte verbunden · %d warten auf Login", present.size, waiting))
        return lastVerify
    }

    private var lastModuleCheck = 0L
    private var moduleInfo = com.onlineraider.captivehotspot.root.VpnModule()
    private var externalRouting: String? = null

    /** Per-client VPN routing; also keeps the Magisk "VPN Tether" module from routing everybody into the VPN. */
    private suspend fun syncVpn(s: com.onlineraider.captivehotspot.data.PortalSettings, desired: Map<String, String>, now: Long) {
        if (!s.vpnEnabled) {
            if (g.rules.hasVpnRules) g.rules.syncVpn(emptyMap(), null, false)
            g.releaseVpnModule()
            if (g.vpnStatus.value.checked) g.vpnStatus.value = com.onlineraider.captivehotspot.root.VpnStatus()
            return
        }
        val info = com.onlineraider.captivehotspot.root.VpnDetect.detect(s.vpnInterface)
        if (now - lastModuleCheck > 15_000) {
            lastModuleCheck = now
            moduleInfo = com.onlineraider.captivehotspot.root.VpnDetect.module()
            if (moduleInfo.active && com.onlineraider.captivehotspot.root.VpnDetect.moduleOff()) {
                g.settings.vpnModuleWasOn = true
                moduleInfo = com.onlineraider.captivehotspot.root.VpnDetect.module()
            }
            externalRouting = com.onlineraider.captivehotspot.root.VpnDetect.externalRouting(g.hotspot?.name)
        }
        val want = desired.filter { (mac, _) -> g.vpnFor(g.devices.get(mac)) }
        g.rules.syncVpn(want, info, s.vpnKillSwitch)
        g.vpnStatus.value = com.onlineraider.captivehotspot.root.VpnStatus(info, moduleInfo, externalRouting, want.size, true)
    }

    private fun updateNotification(text: String) {
        if (text == lastNotifText) return
        lastNotifText = text
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Captive Portal", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, CaptivePortalService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_portal)
            .setContentTitle(Strings.tr("Captive Portal läuft"))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, Strings.tr("Stoppen"), stop)
            .build()
    }

    private fun enterForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    companion object {
        const val ACTION_STOP = "com.onlineraider.captivehotspot.STOP"
        private const val CHANNEL = "portal"
        private const val NOTIF_ID = 1

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, CaptivePortalService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, CaptivePortalService::class.java).setAction(ACTION_STOP))
        }
    }
}
