package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ChoiceRow
import com.onlineraider.captivehotspot.ui.components.indexToVpn
import com.onlineraider.captivehotspot.ui.components.vpnToIndex
import com.onlineraider.captivehotspot.ui.components.DetailSheet
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.SheetHeader
import com.onlineraider.captivehotspot.ui.components.UsageBlock
import com.onlineraider.captivehotspot.Strings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.Device
import com.onlineraider.captivehotspot.data.Policy
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.EmptyState
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.deviceIcon
import com.onlineraider.captivehotspot.ui.components.OverrideFields
import com.onlineraider.captivehotspot.ui.components.overrideText
import com.onlineraider.captivehotspot.ui.components.stackedShape
import com.onlineraider.captivehotspot.ui.parseOverride
import com.onlineraider.captivehotspot.ui.usageSummary
import java.text.DateFormat
import java.util.Date

@Composable
fun DevicesScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val portal by vm.portal.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val usage by vm.usageRecords.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<String?>(null) }

    val sorted = devices.sortedWith(
        compareByDescending<Device> { it.mac in portal.presentMacs }.thenByDescending { it.lastSeen }
    )

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!portal.running) {
            Text(
                "Das Portal läuft nicht. Änderungen werden gespeichert und gelten ab dem Start.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (sorted.isEmpty()) {
            EmptyState("Keine Geräte", "Verbundene Clients werden hier mit MAC- und IP-Adresse aufgelistet, sobald das Portal läuft.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sorted.forEachIndexed { i, d ->
                    val online = d.mac in portal.presentMacs
                    val ipText = (if (online) d.ip ?: "–" else Strings.tr("offline")) +
                        vm.deviceStatus(d).also { usage.size }.let { st -> if (st == "Authentifiziert" || st == "Wartet auf Login") "" else " · ${Strings.tr(st)}" } +
                        (if (settings.vpnEnabled && vm.vpnFor(d)) " · VPN" else "")
                    ListRow(
                        headline = d.displayName,
                        supporting = "${d.mac}${if (d.privateMac) " (" + Strings.tr("zufällig") + ")" else ""} · $ipText",
                        icon = deviceIcon(d.type),
                        shape = stackedShape(i, sorted.size),
                        dimmed = !online,
                        onClick = { selected = d.mac },
                        trailing = {
                            Switch(
                                checked = Policy.isActive(d, settings),
                                onCheckedChange = { vm.setDeviceAllowed(d.mac, it) },
                                enabled = !d.blocked,
                            )
                        },
                    )
                }
            }
        }
    }

    val dev = devices.firstOrNull { it.mac == selected }
    if (dev != null) DeviceSheet(vm, dev) { selected = null }
}

@Composable
private fun DeviceSheet(vm: AppViewModel, d: Device, onDismiss: () -> Unit) {
    var name by remember(d.mac) { mutableStateOf(d.name.orEmpty()) }
    var dataText by remember(d.mac) { mutableStateOf(overrideText(d.dataLimitMb)) }
    var timeText by remember(d.mac) { mutableStateOf(overrideText(d.timeLimitMin)) }
    var vpnSel by remember(d.mac) { mutableStateOf(d.vpn) }
    val vpnOn = vm.settings.collectAsStateWithLifecycle().value.vpnEnabled
    val st = vm.limitStatus(d)
    val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    DetailSheet(onDismiss) {
        SheetHeader(deviceIcon(d.type), d.displayName, "${d.mac} · ${d.ip ?: "–"}")
        OutlinedTextField(
            value = name, onValueChange = { name = it }, label = { Text("Name") },
            singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        )
        SectionHeader("Nutzung", inset = 4.dp)
        UsageBlock(st)
        SectionHeader("Eigene Limits", inset = 4.dp)
        OverrideFields(dataText, { dataText = it }, timeText, { timeText = it })
        TextButton(onClick = { vm.resetUsage("mac", d.mac) }) { Text("Nutzung zurücksetzen") }
        if (vpnOn) {
            SectionHeader("Verbindung", inset = 4.dp)
            ChoiceRow(listOf("Standard", "VPN", "Direkt"), vpnToIndex(vpnSel), { vpnSel = indexToVpn(it) })
        }
        ListRow("Sperren", "Dauerhaft kein Zugriff (Blacklist)", Icons.Rounded.Block, stackedShape(0, 1)) {
            Switch(checked = d.blocked, onCheckedChange = { vm.setDeviceBlocked(d.mac, it) })
        }
        Caption(
            Strings.trf("Zuerst gesehen: %s\nZuletzt gesehen: %s", df.format(Date(d.firstSeen)), df.format(Date(d.lastSeen))) +
                (d.authMethod?.let { Strings.trf("\nLogin: %s", it) + (d.authUser?.let { u -> " ($u)" } ?: "") } ?: ""),
            inset = 4.dp,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.forgetDevice(d.mac); onDismiss() }) {
                Text("Vergessen", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    vm.renameDevice(d.mac, name)
                    if (vpnSel != d.vpn) vm.setDeviceVpn(d.mac, vpnSel)
                    val dd = parseOverride(dataText)
                    val tt = parseOverride(timeText)
                    if (dd != null && tt != null) vm.setDeviceLimits(d.mac, dd, tt)
                    onDismiss()
                },
                modifier = Modifier.heightIn(min = 56.dp),
            ) { Text("Speichern") }
        }
    }
}
