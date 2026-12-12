package com.onlineraider.captivehotspot.service

import android.content.Context
import com.onlineraider.captivehotspot.CaptiveApp
import com.onlineraider.captivehotspot.root.NetworkRuleManager
import com.onlineraider.captivehotspot.root.OffloadControl
import com.onlineraider.captivehotspot.root.RootShell
import com.onlineraider.captivehotspot.root.RootStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Actions the UI triggers on the portal. */
object PortalController {
    private val g get() = CaptiveApp.graph

    /** Starts the service after making sure root is available. Returns an error message or null. */
    suspend fun start(ctx: Context): String? {
        val rs = RootShell.check()
        if (rs !is RootStatus.Granted) return "Root-Zugriff nicht erteilt. Bitte in Magisk/KernelSU erlauben."
        g.state.value = g.state.value.copy(error = null)
        CaptivePortalService.start(ctx)
        return null
    }

    fun stop(ctx: Context) {
        CaptivePortalService.stop(ctx)
    }

    /** Full cleanup: stop the service, remove all CPH_* rules and restore the offload setting. */
    suspend fun resetAll(ctx: Context): String? {
        if (g.state.value.running) {
            CaptivePortalService.stop(ctx)
            withTimeoutOrNull(15_000) {
                while (g.state.value.running) delay(200)
            }
        }
        if (RootShell.check() !is RootStatus.Granted) return "Root-Zugriff nicht erteilt."
        g.rules.cleanup()
        val (ok, _) = RootShell.run(NetworkRuleManager.cleanupScript())
        OffloadControl.restore(g.settings)
        g.state.value = g.state.value.copy(rulesActive = false, error = null)
        return if (ok) null else "Aufräumen meldete einen Fehler."
    }

    /** Applies a device's manual allow/deny immediately when the portal is running. */
    suspend fun syncDevice(mac: String) {
        val d = g.devices.get(mac) ?: return
        val active = com.onlineraider.captivehotspot.data.Policy.isActive(d, g.settings.value)
        val ip = d.ip
        if (active && ip != null && mac in g.state.value.presentMacs) g.rules.allow(mac, ip) else g.rules.revoke(mac)
    }
}
