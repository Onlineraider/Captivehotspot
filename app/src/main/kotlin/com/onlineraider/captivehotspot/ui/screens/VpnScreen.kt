package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.root.VpnStatus
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ChoiceRow
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.stackedShape
import kotlinx.coroutines.delay

@Composable
fun VpnScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val portal by vm.portal.collectAsStateWithLifecycle()
    val live by vm.vpnStatus.collectAsStateWithLifecycle()
    var probed by remember { mutableStateOf(VpnStatus()) }
    var ifaceDialog by remember { mutableStateOf(false) }

    // While the portal runs it reports the status itself; otherwise probe every few seconds.
    LaunchedEffect(portal.running, s.vpnInterface) {
        while (true) {
            if (!(portal.running && live.checked)) probed = vm.probeVpn()
            delay(4000)
        }
    }
    val st = if (portal.running && live.checked) live else probed
    val vpnUp = st.vpn != null

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = when {
                s.vpnEnabled && vpnUp -> MaterialTheme.colorScheme.primaryContainer
                s.vpnEnabled -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            val on = when {
                s.vpnEnabled && vpnUp -> MaterialTheme.colorScheme.onPrimaryContainer
                s.vpnEnabled -> MaterialTheme.colorScheme.onErrorContainer
                else -> MaterialTheme.colorScheme.onSurface
            }
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when {
                        !s.vpnEnabled -> "Aus"
                        vpnUp -> Strings.trf("VPN aktiv · %s", st.vpn?.tun ?: "")
                        else -> "Kein VPN erkannt"
                    },
                    style = MaterialTheme.typography.displaySmall, color = on,
                )
                Text(
                    when {
                        !s.vpnEnabled -> "Leite Hotspot-Clients pro Gerät oder Benutzer durch das VPN des Handys."
                        vpnUp && st.routedClients == 1 -> "1 Client nutzt das VPN"
                        vpnUp -> Strings.trf("%d Clients nutzen das VPN", st.routedClients)
                        s.vpnKillSwitch -> "Clients mit VPN-Einstellung haben solange kein Internet (Kill-Switch)."
                        else -> "Clients nutzen vorübergehend die normale Verbindung."
                    },
                    style = MaterialTheme.typography.bodyLarge, color = on,
                )
            }
        }

        SectionHeader("Allgemein")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val n = 3
            ListRow("VPN für Hotspot-Clients", "Pro Gerät oder Benutzer wählbar", Icons.Rounded.VpnKey, stackedShape(0, n)) {
                Switch(checked = s.vpnEnabled, onCheckedChange = vm::setVpnEnabled)
            }
            ListRow(
                "Kill-Switch", "Ohne VPN kein Internet statt direkter Verbindung",
                Icons.Rounded.Shield, stackedShape(1, n), dimmed = !s.vpnEnabled,
            ) { Switch(checked = s.vpnKillSwitch, onCheckedChange = vm::setVpnKillSwitch, enabled = s.vpnEnabled) }
            ListRow(
                "VPN-Interface", s.vpnInterface.ifBlank { Strings.tr("Automatisch") } + (st.vpn?.let { " · ${it.tun}" } ?: ""),
                Icons.Rounded.Lan, stackedShape(2, n), dimmed = !s.vpnEnabled, onClick = { ifaceDialog = true },
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }

        if (s.vpnEnabled) {
            SectionHeader("Standard für Clients")
            ChoiceRow(listOf("Direkt", "VPN"), if (s.vpnDefault) 1 else 0, { vm.setVpnDefault(it == 1) })
            Caption("Gilt für Geräte und Benutzer ohne eigene Einstellung. Pro Gerät (Geräte → antippen) oder Konto (Zugang & Konten → antippen) änderbar. Reihenfolge: Gerät vor Konto vor Standard.", inset = 4.dp)
        }

        if (st.module.installed) {
            SectionHeader("Magisk-Modul „VPN Tether“")
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Strings.trf("Erkannt · %s", Strings.tr(
                                when (st.module.state) { "ON" -> "an"; "PARTIAL" -> "teilweise aktiv"; else -> "aus" },
                            )),
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                        )
                        if (st.module.active) {
                            FilledTonalButton(onClick = vm::switchModuleOff) { Text("Ausschalten") }
                        }
                    }
                    Text(
                        if (s.vpnEnabled) "Das Modul leitet alle Clients ins VPN und würde die Auswahl hier überschreiben. Die App schaltet es deshalb ab, solange diese Funktion an ist, und wieder ein, wenn du sie ausschaltest. Den Action-Button bitte nicht benutzen."
                        else "Solange diese Funktion aus ist, bleibt das Modul unberührt und funktioniert wie gewohnt neben dem Portal.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (s.vpnEnabled && st.externalRouting != null) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Text(
                        Strings.trf("Ein anderes Tool leitet den gesamten Hotspot-Verkehr um (ip rule %s). Das überschreibt die Auswahl pro Client.", st.externalRouting ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }

        Caption(
            "Das Handy braucht ein aktives VPN (App mit tun-Schnittstelle, z. B. WireGuard, OpenVPN, sing-box). DNS-Abfragen und IPv4-Verkehr der VPN-Clients laufen durch den Tunnel, IPv6 wird für sie blockiert. Prüfe, ob dein VPN-Anbieter das Teilen der Verbindung erlaubt.",
            inset = 4.dp,
        )
    }

    if (ifaceDialog) {
        var name by remember { mutableStateOf(s.vpnInterface) }
        var bad by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { ifaceDialog = false },
            title = { Text("VPN-Interface") },
            text = {
                OutlinedTextField(
                    name, { name = it; bad = false }, singleLine = true, isError = bad, label = { Text("Name, z. B. tun0") },
                    supportingText = { Text(if (bad) "Ungültiger Name" else "Leer = automatisch erkennen") },
                    shape = RoundedCornerShape(16.dp),
                )
            },
            confirmButton = { TextButton(onClick = { if (vm.setVpnInterface(name)) ifaceDialog = false else bad = true }) { Text("Speichern") } },
            dismissButton = { TextButton(onClick = { ifaceDialog = false }) { Text("Abbrechen") } },
        )
    }
}
