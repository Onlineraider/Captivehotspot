package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.foundation.layout.height
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.Strings
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.Hotspot
import com.onlineraider.captivehotspot.root.RootStatus
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.pressScale
import com.onlineraider.captivehotspot.ui.components.stackedShape

private val TIMEOUTS = listOf(
    0 to "Kein Limit", 15 to "15 Minuten", 30 to "30 Minuten", 60 to "1 Stunde",
    120 to "2 Stunden", 240 to "4 Stunden", 720 to "12 Stunden", 1440 to "24 Stunden",
)

@Composable
fun SettingsScreen(vm: AppViewModel, onOpenAccounts: () -> Unit, onOpenLimits: () -> Unit, onOpenWebFilter: () -> Unit, onOpenVpn: () -> Unit, onOpenHotspot: () -> Unit, onOpenUpdate: () -> Unit, onOpenVouchers: () -> Unit, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val root by vm.rootStatus.collectAsStateWithLifecycle()
    val portal by vm.portal.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val polled by vm.polledHotspot.collectAsStateWithLifecycle()

    var ifaceDialog by remember { mutableStateOf(false) }
    var timeoutDialog by remember { mutableStateOf(false) }
    var resetDialog by remember { mutableStateOf(false) }

    val hotspot = if (portal.running) portal.hotspot else polled
    val ifaceText = when {
        settings.manualInterface != null -> Strings.trf("%s (manuell)", settings.manualInterface)
        hotspot != null -> Strings.trf("%s (automatisch erkannt)", hotspot.name)
        else -> "Nicht erkannt – Hotspot einschalten"
    }
    val timeoutText = TIMEOUTS.firstOrNull { it.first == settings.sessionTimeoutMin }?.second ?: Strings.trf("%d Min.", settings.sessionTimeoutMin)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SectionHeader("Netzwerk")
            Spacer(Modifier.height(4.dp))
            val n = 6
            ListRow(
                "Root-Zugriff",
                when (val r = root) {
                    is RootStatus.Granted -> Strings.trf("Erteilt (%s)", r.provider)
                    RootStatus.Checking -> "Wird geprüft …"
                    RootStatus.Denied -> "Nicht erteilt – tippen zum erneut Anfragen"
                    RootStatus.Unknown -> "Tippen, um Root-Zugriff zu prüfen"
                },
                Icons.Rounded.Security, stackedShape(0, n), onClick = vm::checkRoot,
            ) {
                Icon(
                    if (root is RootStatus.Granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning, null,
                    tint = if (root is RootStatus.Granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            ListRow("Hotspot-Interface", ifaceText, Icons.Rounded.Wifi, stackedShape(1, n), onClick = { ifaceDialog = true }) {
                Icon(Icons.Rounded.ChevronRight, null)
            }
            ListRow(
                "HTTPS blockieren", "Verbindungen auf Port 443 werden vor dem Login abgelehnt",
                Icons.Rounded.Lock, stackedShape(2, n),
            ) { Switch(checked = settings.httpsBlock, onCheckedChange = vm::setHttpsBlock) }
            ListRow(
                "Tethering-Offload aus", "Verhindert, dass bestehende Verbindungen die Regeln umgehen (Dienst-Start)",
                Icons.Rounded.Speed, stackedShape(3, n),
            ) { Switch(checked = settings.disableOffload, onCheckedChange = vm::setOffload) }
            val ttlProblem by vm.ttlProblem.collectAsStateWithLifecycle()
            val ttlBad = settings.lockTtl && ttlProblem != null
            ListRow(
                "TTL auf 64 sperren",
                if (ttlBad) ttlProblem.orEmpty() else "Hotspot-Verkehr sieht aus wie vom Telefon (gegen Tethering-Erkennung)",
                if (ttlBad) Icons.Rounded.Warning else Icons.Rounded.Timer, stackedShape(4, n),
            ) { Switch(checked = settings.lockTtl, onCheckedChange = vm::setLockTtl) }
            ListRow(
                "Hotspot", "Starten, Name, Passwort, Sicherheit und Band",
                Icons.Rounded.Wifi, stackedShape(5, n), onClick = onOpenHotspot,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SectionHeader("Zugang")
            Spacer(Modifier.height(4.dp))
            val pending = accounts.count { it.pending }
            ListRow(
                "Zugang & Konten",
                Strings.tr("Zugangscode, Konten, Anträge") + if (pending > 0) Strings.trf(" · %d offen", pending) else "",
                Icons.Rounded.Key, stackedShape(0, 3), onClick = onOpenAccounts,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
            ListRow(
                "Limits",
                if (settings.limitDataMb == 0 && settings.limitTimeMin == 0) "Kein Daten- oder Zeitlimit"
                else listOfNotNull(
                    settings.limitDataMb.takeIf { it > 0 }?.let { Strings.trf("%d MB", it) },
                    settings.limitTimeMin.takeIf { it > 0 }?.let { Strings.trf("%d Min.", it) },
                ).joinToString(" · ") + " · ${Strings.tr(settings.limitPeriod.label)}",
                Icons.Rounded.DataUsage, stackedShape(1, 3), onClick = onOpenLimits,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
            ListRow("Sitzungs-Timeout", timeoutText, Icons.Rounded.Timer, stackedShape(2, 3), onClick = { timeoutDialog = true }) {
                Icon(Icons.Rounded.ChevronRight, null)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SectionHeader("Sicherheit")
            Spacer(Modifier.height(4.dp))
            ListRow(
                "Web-Filter & Aktivität",
                when {
                    settings.webFilterEnabled && settings.webLogEnabled -> "Filter und Protokoll aktiv"
                    settings.webFilterEnabled -> "Filter aktiv"
                    settings.webLogEnabled -> "Protokoll aktiv"
                    else -> "Aus"
                },
                Icons.Rounded.Shield, stackedShape(0, 2), onClick = onOpenWebFilter,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
            ListRow(
                "VPN-Weiterleitung",
                if (settings.vpnEnabled) (if (settings.vpnDefault) "An · Standard: VPN" else "An · Standard: direkt") else "Aus",
                Icons.Rounded.VpnKey, stackedShape(1, 2), onClick = onOpenVpn,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SectionHeader("Verkauf")
            Spacer(Modifier.height(4.dp))
            val vcs by vm.vouchers.collectAsStateWithLifecycle()
            ListRow(
                "Vouchers & Bezahl-Hotspot",
                if (settings.vouchersEnabled) Strings.trf("An · %d aktiv", vcs.count { it.state() == com.onlineraider.captivehotspot.data.VoucherState.ACTIVE }) else Strings.tr("Aus"),
                Icons.Rounded.ConfirmationNumber, stackedShape(0, 1), onClick = onOpenVouchers,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SectionHeader("App")
            Spacer(Modifier.height(4.dp))
            val upd by vm.updateUi.collectAsStateWithLifecycle()
            ListRow(
                "Updates",
                if (upd.phase == com.onlineraider.captivehotspot.update.UpdatePhase.AVAILABLE)
                    Strings.trf("Version %s verfügbar", upd.latest?.versionName ?: "")
                else Strings.trf("Version %s", vm.currentVersion.first),
                Icons.Rounded.SystemUpdate, stackedShape(0, 1), onClick = onOpenUpdate,
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }

        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

        val source = remember { MutableInteractionSource() }
        OutlinedButton(
            onClick = { resetDialog = true },
            interactionSource = source,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).pressScale(source),
        ) {
            Icon(Icons.Rounded.RestartAlt, null, Modifier.size(24.dp))
            Spacer(Modifier.size(8.dp))
            Text("iptables-Regeln zurücksetzen")
        }
    }

    if (resetDialog) {
        AlertDialog(
            onDismissRequest = { resetDialog = false },
            title = { Text("Regeln zurücksetzen?") },
            text = { Text("Alle Firewall-Regeln dieser App werden entfernt und das Portal wird beendet. Clients haben danach freien Internetzugriff.") },
            confirmButton = { TextButton(onClick = { resetDialog = false; vm.resetRules() }) { Text("Zurücksetzen") } },
            dismissButton = { TextButton(onClick = { resetDialog = false }) { Text("Abbrechen") } },
        )
    }
    if (timeoutDialog) {
        AlertDialog(
            onDismissRequest = { timeoutDialog = false },
            title = { Text("Sitzungs-Timeout") },
            text = {
                Column {
                    TIMEOUTS.forEach { (min, label) ->
                        ChoiceRow(label, settings.sessionTimeoutMin == min) { vm.setTimeout(min); timeoutDialog = false }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { timeoutDialog = false }) { Text("Schließen") } },
        )
    }
    if (ifaceDialog) {
        var list by remember { mutableStateOf<List<Hotspot>?>(null) }
        LaunchedEffect(Unit) { list = vm.loadInterfaces() }
        AlertDialog(
            onDismissRequest = { ifaceDialog = false },
            title = { Text("Hotspot-Interface") },
            text = {
                Column {
                    ChoiceRow("Automatisch erkennen", settings.manualInterface == null) { vm.setInterface(null); ifaceDialog = false }
                    val l = list
                    when {
                        l == null -> Text("Suche Interfaces …", Modifier.padding(top = 8.dp))
                        l.isEmpty() -> Text(
                            "Keine passenden Interfaces gefunden. Ist der Hotspot an und Root erteilt?",
                            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                        else -> l.forEach { h ->
                            ChoiceRow("${h.name} · ${h.ip}/${h.prefix}", settings.manualInterface == h.name) {
                                vm.setInterface(h.name); ifaceDialog = false
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { ifaceDialog = false }) { Text("Schließen") } },
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}
