package com.onlineraider.captivehotspot.ui

import com.onlineraider.captivehotspot.Strings
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.onlineraider.captivehotspot.CaptiveApp
import com.onlineraider.captivehotspot.data.Account
import com.onlineraider.captivehotspot.data.Hotspot
import com.onlineraider.captivehotspot.data.PortalColor
import com.onlineraider.captivehotspot.data.PortalConfig
import com.onlineraider.captivehotspot.data.PortalFiles
import com.onlineraider.captivehotspot.data.PortalMode
import com.onlineraider.captivehotspot.data.toConfig
import com.onlineraider.captivehotspot.root.HotspotControl
import com.onlineraider.captivehotspot.root.HotspotDetector
import com.onlineraider.captivehotspot.root.RootShell
import com.onlineraider.captivehotspot.root.RootStatus
import com.onlineraider.captivehotspot.service.PortalController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** What the design screen edits before "Speichern". */
data class DesignDraft(
    val mode: PortalMode,
    val title: String,
    val greeting: String,
    val color: PortalColor,
    val customTheme: Boolean,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val g = CaptiveApp.graph

    val settings = g.settings.state
    val devices = g.devices.devices
    val accounts = g.accounts.accounts
    val portal = g.state
    val rootStatus: StateFlow<RootStatus> = RootShell.status

    // ------------------------------------------------------------ vouchers
    val vouchers get() = g.vouchers.vouchers
    val adminError get() = g.adminError
    fun setVouchersEnabled(v: Boolean) = g.settings.update { copy(vouchersEnabled = v) }
    fun setAcceptSigned(v: Boolean) = g.settings.update { copy(acceptSignedCodes = v) }
    fun setShopUrl(v: String) = g.settings.update { copy(shopUrl = v.trim().take(300)) }
    fun setWalled(v: Boolean) = g.settings.update { copy(walledEnabled = v) }
    fun setWalledDomains(v: String) = g.settings.update { copy(walledDomains = v.take(2000)) }
    fun addWalledDomains(list: List<String>) = g.settings.update {
        val have = walledDomains.split('\n', ' ', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        copy(walledDomains = (have + list.filter { it !in have }).joinToString("\n"))
    }
    fun setAdminApi(v: Boolean) = g.settings.update { copy(adminApiEnabled = v) }
    fun setAdminPort(v: Int) = g.settings.update { copy(adminApiPort = v) }
    /** Takes over an existing backend key (64 hex characters) so codes made by an existing backend keep working. */
    fun importVoucherSecret(text: String): Boolean {
        val k = text.trim().lowercase()
        if (!Regex("^[0-9a-f]{64}$").matches(k)) return false
        g.settings.update { copy(voucherSecret = k) }
        return true
    }

    fun importAdminKey(text: String): Boolean {
        val k = text.trim()
        if (!Regex("^cph_[0-9a-fA-F]{32,128}$").matches(k)) return false
        g.settings.update { copy(adminApiKey = k) }
        return true
    }

    /** Checks a code without using it up (no device is bound). */
    fun checkVoucher(input: String): com.onlineraider.captivehotspot.data.RedeemResult = g.vouchers.redeem(input, null)

    fun newVoucherSecret() = g.settings.update { copy(voucherSecret = com.onlineraider.captivehotspot.data.VoucherManager.newKey()) }
    fun newAdminKey() = g.settings.update { copy(adminApiKey = com.onlineraider.captivehotspot.data.VoucherManager.newKey("cph_")) }
    fun createVouchers(plan: com.onlineraider.captivehotspot.data.VoucherPlan, count: Int, note: String) =
        g.vouchers.create(plan, count, note)
    fun revokeVoucher(code: String, on: Boolean) { g.vouchers.revoke(code, on) }
    fun deleteVoucher(code: String) { g.vouchers.delete(code) }

    // ------------------------------------------------------------ updates
    val updateUi = kotlinx.coroutines.flow.MutableStateFlow(com.onlineraider.captivehotspot.update.UpdateUi())
    val currentVersion: Pair<String, Long> = com.onlineraider.captivehotspot.update.Updater.current(app)

    init {
        // Ask for root right away so nothing reports "no root" merely because it was never checked.
        viewModelScope.launch { RootShell.ensureRoot() }
        val s = g.settings.value
        if (s.autoUpdateCheck && System.currentTimeMillis() - s.updateLastCheck > 24 * 3600_000L) checkUpdate()
    }

    fun setAutoUpdateCheck(v: Boolean) = g.settings.update { copy(autoUpdateCheck = v) }

    fun checkUpdate() {
        val ph = updateUi.value.phase
        if (ph == com.onlineraider.captivehotspot.update.UpdatePhase.CHECKING || ph == com.onlineraider.captivehotspot.update.UpdatePhase.DOWNLOADING ||
            ph == com.onlineraider.captivehotspot.update.UpdatePhase.INSTALLING) return
        viewModelScope.launch {
            updateUi.value = com.onlineraider.captivehotspot.update.UpdateUi(com.onlineraider.captivehotspot.update.UpdatePhase.CHECKING)
            updateUi.value = try {
                val r = com.onlineraider.captivehotspot.update.Updater.latest()
                g.settings.update { copy(updateLastCheck = System.currentTimeMillis()) }
                if (r != null && com.onlineraider.captivehotspot.update.Updater.isNewer(getApplication(), r))
                    com.onlineraider.captivehotspot.update.UpdateUi(com.onlineraider.captivehotspot.update.UpdatePhase.AVAILABLE, r)
                else com.onlineraider.captivehotspot.update.UpdateUi(com.onlineraider.captivehotspot.update.UpdatePhase.UP_TO_DATE, r)
            } catch (e: Exception) {
                com.onlineraider.captivehotspot.update.UpdateUi(com.onlineraider.captivehotspot.update.UpdatePhase.ERROR, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Downloads the update, stops the portal and installs it with root; the app restarts itself. */
    fun installUpdate() {
        val r = updateUi.value.latest ?: return
        if (updateUi.value.phase != com.onlineraider.captivehotspot.update.UpdatePhase.AVAILABLE &&
            updateUi.value.phase != com.onlineraider.captivehotspot.update.UpdatePhase.ERROR) return
        val U = com.onlineraider.captivehotspot.update.Updater
        val P = com.onlineraider.captivehotspot.update.UpdatePhase.entries
        viewModelScope.launch {
            try {
                if (!RootShell.ensureRoot()) { updateUi.value = com.onlineraider.captivehotspot.update.UpdateUi(P[6], r, error = Strings.tr("Kein Root-Zugriff")); return@launch }
                updateUi.value = com.onlineraider.captivehotspot.update.UpdateUi(P[4], r)
                val f = U.download(getApplication(), r) { p -> updateUi.value = updateUi.value.copy(progress = p) }
                updateUi.value = com.onlineraider.captivehotspot.update.UpdateUi(P[5], r)
                PortalController.stop(getApplication())
                delay(1500)
                val err = U.install(f)
                updateUi.value = com.onlineraider.captivehotspot.update.UpdateUi(P[6], r, error = err.ifBlank { Strings.tr("Die Installation hat nicht geantwortet.") })
            } catch (e: Exception) {
                updateUi.value = com.onlineraider.captivehotspot.update.UpdateUi(P[6], r, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    /** Hotspot detection while the service is not running (the service reports it itself otherwise). */
    val polledHotspot: StateFlow<Hotspot?> = flow {
        while (true) {
            val hs = if (g.state.value.running) null else runCatching { HotspotDetector.detect(g.settings.value.manualInterface) }.getOrNull()
            emit(hs)
            delay(4000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private fun say(msg: String) { _messages.tryEmit(Strings.tr(msg)) }

    // ------------------------------------------------------------ portal

    fun togglePortal() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            if (g.state.value.running) {
                PortalController.stop(ctx)
                if (g.hsStartedByApp) { g.hsStartedByApp = false; HotspotControl.stop() }
            } else {
                val s = g.settings.value
                if (s.hsAutoStart && s.hsSsid.isNotBlank() && RootShell.ensureRoot() && HotspotDetector.detect(s.manualInterface) == null) {
                    hotspotBusy.value = true
                    hotspotMessage.value = null
                    try {
                        val r = HotspotControl.start(s.hsSsid, s.hsSecurity, s.hsPassword, usableBand(s.hsBand), s.manualInterface)
                        if (r.hotspot == null) {
                            val m = r.output.ifBlank { "Der Hotspot wurde nicht gestartet. Dein Gerät unterstützt diese Einstellung vielleicht nicht." }
                            hotspotMessage.value = Strings.tr(m)
                            say(m)
                            return@launch
                        }
                        g.hsStartedByApp = true
                    } finally { hotspotBusy.value = false }
                }
                PortalController.start(ctx)?.let { say(it) }
            }
        }
    }

    fun checkRoot() {
        viewModelScope.launch {
            when (RootShell.check()) {
                is RootStatus.Granted -> say("Root-Zugriff ist erteilt.")
                else -> say("Root-Zugriff wurde nicht erteilt.")
            }
        }
    }

    fun resetRules() {
        viewModelScope.launch {
            val err = PortalController.resetAll(getApplication())
            say(err ?: "Alle Regeln entfernt, Dienst beendet.")
        }
    }

    // ------------------------------------------------------------ devices

    fun setDeviceAllowed(mac: String, allowed: Boolean) {
        val now = System.currentTimeMillis()
        g.devices.update(mac) {
            if (allowed) it.copy(authenticated = true, authenticatedAt = now, authMethod = "manual", authUser = null, blocked = false)
            else it.copy(authenticated = false, authMethod = null, authUser = null)
        }
        viewModelScope.launch(Dispatchers.IO) { PortalController.syncDevice(mac) }
        if (!g.state.value.running) say("Gespeichert – gilt ab dem Start des Portals.")
    }

    fun renameDevice(mac: String, name: String) {
        g.devices.update(mac) { it.copy(name = name.trim().ifEmpty { null }) }
    }

    fun setDeviceBlocked(mac: String, blocked: Boolean) {
        g.devices.update(mac) {
            if (blocked) it.copy(blocked = true, authenticated = false, authMethod = null, authUser = null) else it.copy(blocked = false)
        }
        viewModelScope.launch(Dispatchers.IO) { PortalController.syncDevice(mac) }
    }

    fun forgetDevice(mac: String) {
        viewModelScope.launch(Dispatchers.IO) {
            g.devices.update(mac) { it.copy(authenticated = false) }
            PortalController.syncDevice(mac)
            g.devices.remove(mac)
        }
    }

    // ------------------------------------------------------------ portal design

    /** Validates and stores the design; returns an error message for the UI, or null on success. */
    fun saveDesign(d: DesignDraft): String? {
        if (d.mode == PortalMode.CUSTOM && g.settings.value.customSiteName == null) {
            say("Bitte zuerst eine HTML-Datei oder ein ZIP auswählen.")
            return "site"
        }
        g.settings.update {
            copy(
                mode = d.mode, title = d.title.trim(), greeting = d.greeting.trim(), color = d.color,
                customThemeEnabled = d.customTheme,
            )
        }
        say("Portal-Design gespeichert.")
        return null
    }

    fun importSite(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val r = g.portalFiles.import(uri)) {
                is PortalFiles.ImportResult.Success -> {
                    g.settings.update { copy(customSiteName = r.name, customSiteBytes = r.bytes, customSiteImportedAt = System.currentTimeMillis()) }
                    say(Strings.trf("„%s“ importiert (%d Datei(en)).", r.name, r.files))
                }
                is PortalFiles.ImportResult.Failure -> say(r.message)
            }
        }
    }

    fun removeSite() {
        viewModelScope.launch(Dispatchers.IO) {
            g.portalFiles.remove()
            g.settings.update { copy(customSiteName = null, customSiteBytes = 0, customSiteImportedAt = 0, mode = PortalMode.DEFAULT) }
            say("Eigene Seite entfernt.")
        }
    }

    // preview ---------------------------------------------------------------------------

    fun startPreview(d: DesignDraft): String? {
        val s = g.settings.value
        g.previewConfig = s.copy(mode = d.mode, title = d.title.trim(), greeting = d.greeting.trim(), color = d.color, customThemeEnabled = d.customTheme).toConfig()
        return g.host.acquireWeb()
    }

    fun stopPreview() {
        g.previewConfig = null
        g.host.releaseWeb()
    }

    // ------------------------------------------------------------ settings

    fun setHttpsBlock(v: Boolean) = g.settings.update { copy(httpsBlock = v) }
    fun setTimeout(min: Int) = g.settings.update { copy(sessionTimeoutMin = min) }
    fun setOffload(v: Boolean) = g.settings.update { copy(disableOffload = v) }
    fun setInterface(name: String?) = g.settings.update { copy(manualInterface = name) }

    suspend fun loadInterfaces(): List<Hotspot> = withContext(Dispatchers.IO) {
        runCatching { HotspotDetector.candidates() }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------ accounts

    fun setAccountsEnabled(v: Boolean) = g.settings.update { copy(accountsEnabled = v) }
    fun setSelfRegistration(v: Boolean) = g.settings.update { copy(selfRegistration = v) }
    fun setAutoApprove(v: Boolean) = g.settings.update { copy(autoApproveRegistrations = v) }

    /** Returns an error text or null. */
    fun addAccount(username: String, password: String): String? {
        val u = username.trim()
        if (u.length !in 3..64) return "Benutzername: 3–64 Zeichen."
        if (password.length !in 6..128) return "Passwort: 6–128 Zeichen."
        if (g.accounts.usernameTaken(u)) return "Benutzername ist schon vergeben."
        viewModelScope.launch(Dispatchers.Default) {
            g.accounts.create(u, password)
            say(Strings.trf("Konto „%s“ angelegt.", u))
        }
        return null
    }

    fun setAccountApproved(id: String, approved: Boolean) = g.accounts.setApproved(id, approved)
    fun rejectApplication(id: String) { g.accounts.setRejected(id); say("Antrag abgelehnt.") }
    fun setAccountBlocked(id: String, blocked: Boolean) {
        g.accounts.setBlocked(id, blocked)
        // devices logged in with this username lose access on the next sync
        viewModelScope.launch(Dispatchers.IO) {
            val name = g.accounts.get(id)?.username ?: return@launch
            g.devices.all().filter { it.authUser.equals(name, true) }.forEach { PortalController.syncDevice(it.mac) }
        }
    }
    fun setAccountLimits(id: String, dataMb: Int, timeMin: Int) = g.accounts.setLimits(id, dataMb, timeMin)

    // ------------------------------------------------------------ access code, applications, limits, theme

    /** Saves the access code switch + code. Returns false if the code is too short. */
    fun saveAccessCode(enabled: Boolean, code: String): Boolean {
        if (enabled && code.trim().length < 4) return false
        g.settings.update { copy(codeRequired = enabled, accessCode = code.trim()) }
        say("Zugangscode gespeichert.")
        return true
    }


    fun saveLimits(dataMb: Int, timeMin: Int, period: com.onlineraider.captivehotspot.data.LimitPeriod, customHours: Int, binding: com.onlineraider.captivehotspot.data.LimitBinding) {
        g.settings.update {
            copy(limitDataMb = dataMb, limitTimeMin = timeMin, limitPeriod = period, limitCustomHours = customHours.coerceAtLeast(1), limitBinding = binding)
        }
        say("Limits gespeichert.")
    }

    val usageRecords = g.limits.records

    // ------------------------------------------------------------ VPN routing

    val vpnStatus = g.vpnStatus
    suspend fun probeVpn(): com.onlineraider.captivehotspot.root.VpnStatus = withContext(Dispatchers.IO) {
        val d = com.onlineraider.captivehotspot.root.VpnDetect
        com.onlineraider.captivehotspot.root.VpnStatus(d.detect(g.settings.value.vpnInterface), d.module(), d.externalRouting(g.hotspot?.name ?: polledHotspot.value?.name), 0, true)
    }
    fun setVpnEnabled(on: Boolean) {
        g.settings.update { copy(vpnEnabled = on) }
        if (!on) viewModelScope.launch { g.releaseVpnModule() }
    }
    fun setVpnDefault(on: Boolean) = g.settings.update { copy(vpnDefault = on) }
    // ------------------------------------------------------------ hotspot control
    val hotspotBusy = kotlinx.coroutines.flow.MutableStateFlow(false)
    val hotspotMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    fun setHsSsid(v: String) = g.settings.update { copy(hsSsid = v.take(32)) }
    fun setHsPassword(v: String) = g.settings.update { copy(hsPassword = v.take(63)) }
    fun setHsSecurity(v: com.onlineraider.captivehotspot.data.HotspotSecurity) = g.settings.update { copy(hsSecurity = v) }
    fun setHsAutoStart(v: Boolean) = g.settings.update { copy(hsAutoStart = v) }
    fun setHsBand(v: String) = g.settings.update { copy(hsBand = v) }

    /** A saved 6 GHz choice falls back to Auto on phones without 6 GHz. */
    private fun usableBand(b: String) = if (b == "6" && g.settings.value.hsSixGhz != 1) "any" else b

    /** Briefly starts a 6 GHz hotspot to find out whether this phone can really do it (the hotspot restarts afterwards). */
    fun probeSixGhz() {
        if (hotspotBusy.value) return
        viewModelScope.launch {
            hotspotBusy.value = true
            hotspotMessage.value = null
            try {
                if (!RootShell.ensureRoot()) { hotspotMessage.value = Strings.tr("Kein Root-Zugriff"); return@launch }
                val s = g.settings.value
                val wasRunning = HotspotDetector.detect(s.manualInterface) != null
                if (wasRunning) { HotspotControl.stop(); delay(1500) }
                val ok = HotspotControl.probeSixGhz(s.manualInterface)
                g.settings.update { copy(hsSixGhz = if (ok) 1 else 2, hsBand = if (!ok && hsBand == "6") "any" else hsBand) }
                if (wasRunning) {
                    HotspotControl.start(s.hsSsid, s.hsSecurity, s.hsPassword, usableBand(g.settings.value.hsBand), s.manualInterface)
                }
                say(if (ok) "6 GHz funktioniert auf diesem Gerät." else "6 GHz wird von diesem Gerät nicht unterstützt.")
                if (!ok) hotspotMessage.value = Strings.tr("6 GHz wird von diesem Gerät nicht unterstützt.")
            } finally { hotspotBusy.value = false }
        }
    }

    /** Starts (or restarts) the system hotspot with the saved settings. */
    fun startHotspot() {
        if (hotspotBusy.value) return
        val s = g.settings.value
        viewModelScope.launch {
            hotspotBusy.value = true
            hotspotMessage.value = null
            try {
                if (!RootShell.ensureRoot()) { hotspotMessage.value = Strings.tr("Kein Root-Zugriff"); return@launch }
                if (HotspotDetector.detect(s.manualInterface) != null) { HotspotControl.stop(); delay(1500) }
                val r = HotspotControl.start(s.hsSsid, s.hsSecurity, s.hsPassword, usableBand(s.hsBand), s.manualInterface)
                hotspotMessage.value = when {
                    r.hotspot != null -> null
                    r.output.isBlank() -> Strings.tr("Der Hotspot wurde nicht gestartet. Dein Gerät unterstützt diese Einstellung vielleicht nicht.")
                    else -> Strings.tr(r.output)
                }
            } finally { hotspotBusy.value = false }
        }
    }

    fun stopHotspot() {
        if (hotspotBusy.value) return
        viewModelScope.launch {
            hotspotBusy.value = true
            try {
                val out = HotspotControl.stop()
                delay(1500)
                hotspotMessage.value = if (HotspotDetector.detect(g.settings.value.manualInterface) != null && out.isNotBlank()) out else null
            } finally { hotspotBusy.value = false }
        }
    }

    fun setLockTtl(on: Boolean) = g.settings.update { copy(lockTtl = on) }
    val ttlProblem get() = g.ttlProblem
    fun setVpnKillSwitch(on: Boolean) = g.settings.update { copy(vpnKillSwitch = on) }
    /** Returns false if [name] is not a valid interface name. */
    fun setVpnInterface(name: String): Boolean {
        val n = name.trim()
        if (n.isNotEmpty() && !Regex("^[A-Za-z0-9_.-]{1,15}$").matches(n)) return false
        g.settings.update { copy(vpnInterface = n) }
        return true
    }
    fun setDeviceVpn(mac: String, v: Int) { g.devices.update(mac) { it.copy(vpn = v) } }
    fun setAccountVpn(id: String, v: Int) = g.accounts.setVpn(id, v)
    fun vpnFor(d: com.onlineraider.captivehotspot.data.Device) = g.vpnFor(d)
    fun switchModuleOff() {
        viewModelScope.launch {
            if (com.onlineraider.captivehotspot.root.VpnDetect.moduleOff()) {
                g.settings.vpnModuleWasOn = true
                say("VPN-Tether-Modul ausgeschaltet.")
            } else say("Modul konnte nicht ausgeschaltet werden.")
        }
    }

    // ------------------------------------------------------------ web filter & domain log

    fun setWebLog(on: Boolean) = g.settings.update { copy(webLogEnabled = on) }
    fun setWebFilter(on: Boolean) { g.settings.update { copy(webFilterEnabled = on) }; g.filter.rebuildAsync() }
    fun setLogRetention(days: Int) = g.settings.update { copy(webLogRetentionDays = days) }
    fun setBlockEncryptedDns(on: Boolean) { g.settings.update { copy(blockEncryptedDns = on) }; g.filter.rebuildAsync() }
    fun saveCustomRules(text: String) {
        g.settings.update { copy(customRules = text.trim()) }
        g.filter.rebuildAsync()
        say("Regeln gespeichert.")
    }
    fun addFilterList(name: String, url: String): String? = g.filter.add(name, url)
    fun removeFilterList(id: String) = g.filter.remove(id)
    fun setFilterListEnabled(id: String, on: Boolean) = g.filter.setEnabled(id, on)
    fun updateFilterList(id: String) {
        viewModelScope.launch { say(g.filter.download(id) ?: "Liste aktualisiert.") }
    }
    fun updateAllFilterLists() {
        viewModelScope.launch {
            val errors = g.settings.value.filterLists.filter { it.enabled }.mapNotNull { g.filter.download(it.id) }
            say(if (errors.isEmpty()) "Listen aktualisiert." else errors.first())
        }
    }

    fun webEntries(limit: Int, text: String, blockedOnly: Boolean, mac: String?) = g.webLog.query(limit, text, blockedOnly, mac)
    fun webLogSize() = g.webLog.count()
    fun clearWebLog() { g.webLog.clear(); say("Protokoll gelöscht.") }
    fun deviceName(mac: String): String = g.devices.get(mac)?.displayName ?: mac

    /** Adds `||domain^` (or the exception `@@||domain^`) to the custom rules, replacing the opposite rule. */
    fun setDomainRule(domain: String, block: Boolean) {
        val add = (if (block) "||" else "@@||") + domain + "^"
        val drop = (if (block) "@@||" else "||") + domain + "^"
        val lines = g.settings.value.customRules.lines().map { it.trim() }.filter { it.isNotEmpty() && it != drop && it != add }
        g.settings.update { copy(customRules = (lines + add).joinToString("\n")) }
        g.filter.rebuildAsync()
        say(if (block) Strings.trf("%s wird blockiert.", domain) else Strings.trf("%s ist erlaubt.", domain))
    }
    fun isDomainBlocked(domain: String) = g.filter.isBlocked(domain)

    fun webLogCsv(): String {
        val df = DateFormat.getDateTimeInstance()
        val sb = StringBuilder("time,device,mac,ip,domain,type,blocked\n")
        for (e in g.webLog.all()) {
            sb.append(df.format(Date(e.t)).replace(",", " ")).append(',').append(deviceName(e.mac).replace(",", " ")).append(',')
                .append(e.mac).append(',').append(e.ip).append(',').append(e.domain).append(',').append(e.type).append(',')
                .append(if (e.blocked) "yes" else "no").append('\n')
        }
        return sb.toString()
    }

    fun deviceStatus(d: com.onlineraider.captivehotspot.data.Device): String {
        val now = System.currentTimeMillis()
        val active = com.onlineraider.captivehotspot.data.Policy.isActive(d, g.settings.value, now)
        return when {
            d.blocked -> "Gesperrt"
            active && g.accountBlocked(d) -> "Benutzer gesperrt"
            active && g.limits.exceeded(d, now) -> "Limit erreicht"
            active -> "Authentifiziert"
            else -> "Wartet auf Login"
        }
    }
    fun limitStatus(d: com.onlineraider.captivehotspot.data.Device) = g.limits.status(d)
    fun userLimitStatus(name: String) = g.limits.userStatus(name)
    fun periodEndFor(st: com.onlineraider.captivehotspot.data.LimitManager.Status) = g.limits.periodEndFor(st)
    fun resetUsage(kind: String, name: String) { g.limits.reset(kind, name); say("Nutzung zurückgesetzt.") }
    fun resetAllUsage() { g.limits.resetAll(); say("Alle Zähler zurückgesetzt.") }

    fun setDeviceLimits(mac: String, dataMb: Int, timeMin: Int) {
        g.devices.update(mac) { it.copy(dataLimitMb = dataMb, timeLimitMin = timeMin) }
    }
    fun deleteAccount(id: String) {
        g.accounts.remove(id)
        say("Eintrag gelöscht.")
    }

    fun accountsCsv(list: List<Account>): String {
        fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        val df = DateFormat.getDateTimeInstance()
        val keys = list.flatMap { it.fields.keys }.distinct().sorted()
        val sb = StringBuilder()
        sb.append((listOf("username", "source", "approved", "created", "last_login", "device_mac") + keys).joinToString(",") { q(it) }).append('\n')
        for (a in list) {
            val row = listOf(
                a.username, a.source, a.approved.toString(), df.format(Date(a.createdAt)),
                if (a.lastLogin > 0) df.format(Date(a.lastLogin)) else "", a.deviceMac,
            ) + keys.map { a.fields[it] }
            sb.append(row.joinToString(",") { q(it) }).append('\n')
        }
        return sb.toString()
    }

    val currentConfig: PortalConfig get() = g.settings.value.toConfig()
}
