package com.onlineraider.captivehotspot.ui.screens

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
import androidx.compose.material3.Text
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
import com.onlineraider.captivehotspot.ui.components.stackedShape
import java.text.DateFormat
import java.util.Date

@Composable
fun DevicesScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val portal by vm.portal.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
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
                    val ipText = if (online) d.ip ?: "–" else "offline"
                    ListRow(
                        headline = d.displayName,
                        supporting = "${d.mac} · $ipText",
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
    if (dev != null) DeviceDialog(vm, dev) { selected = null }
}

@Composable
private fun DeviceDialog(vm: AppViewModel, d: Device, onDismiss: () -> Unit) {
    var name by remember(d.mac) { mutableStateOf(d.name.orEmpty()) }
    val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(d.displayName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, label = { Text("Name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text("MAC: ${d.mac}\nIP: ${d.ip ?: "–"}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Zuerst gesehen: ${df.format(Date(d.firstSeen))}\nZuletzt gesehen: ${df.format(Date(d.lastSeen))}" +
                        (d.authMethod?.let { "\nLogin: $it" + (d.authUser?.let { u -> " ($u)" } ?: "") } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Dauerhaft sperren", Modifier.weight(1f))
                    Switch(checked = d.blocked, onCheckedChange = { vm.setDeviceBlocked(d.mac, it) })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.renameDevice(d.mac, name); onDismiss() }) { Text("Speichern") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.forgetDevice(d.mac); onDismiss() }) { Text("Vergessen") }
                TextButton(onClick = onDismiss) { Text("Abbrechen") }
            }
        },
    )
}
