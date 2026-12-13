package com.onlineraider.captivehotspot.ui.screens

import com.onlineraider.captivehotspot.Strings
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.Device
import com.onlineraider.captivehotspot.data.Policy
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.EmptyState
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.deviceIcon
import com.onlineraider.captivehotspot.ui.components.pressScale
import com.onlineraider.captivehotspot.ui.components.stackedShape

@Composable
fun StartScreen(vm: AppViewModel, onToggle: () -> Unit, onOpenDevices: () -> Unit, modifier: Modifier = Modifier) {
    val portal by vm.portal.collectAsStateWithLifecycle()
    val polled by vm.polledHotspot.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val usage by vm.usageRecords.collectAsStateWithLifecycle()

    val hotspot = if (portal.running) portal.hotspot else polled
    val present = devices.filter { it.mac in portal.presentMacs }
    val waiting = present.count { !Policy.isActive(it, settings) }
    val recent = devices.sortedByDescending { it.lastSeen }.take(5)

    val busy by vm.hotspotBusy.collectAsStateWithLifecycle()
    val hsMsg by vm.hotspotMessage.collectAsStateWithLifecycle()
    val autoHotspot = settings.hsAutoStart && settings.hsSsid.isNotBlank()
    val (headline, body) = when {
        busy -> "Hotspot wird gestartet …" to "Das kann ein paar Sekunden dauern."
        hsMsg != null && !portal.running -> "Hotspot nicht gestartet" to hsMsg!!
        portal.error != null && !portal.running -> "Fehler" to portal.error!!
        portal.error != null -> "Hotspot aktiv" to portal.error!!
        hotspot != null && portal.running -> {
            "Hotspot aktiv" to buildString {
                append(if (present.size == 1) Strings.tr("1 Gerät verbunden") else Strings.trf("%d Geräte verbunden", present.size))
                append(" · ")
                append(if (waiting == 1) Strings.tr("1 wartet auf Login") else Strings.trf("%d warten auf Login", waiting))
            }
        }
        hotspot != null -> "Hotspot aktiv" to "Portal ist aus – Clients haben freien Zugriff. Tippe auf „Portal starten“."
        portal.running -> "Hotspot nicht aktiv" to "Das Portal wartet auf den Hotspot …"
        autoHotspot -> "Hotspot nicht aktiv" to "Tippe auf „Hotspot & Portal starten“. Name und Sicherheit stellst du unter Einstellungen → Hotspot ein."
        else -> "Hotspot nicht aktiv" to "Schalte den Android-Hotspot ein, um das Portal zu nutzen. Oder richte unter Einstellungen → Hotspot einen Namen ein, dann startet die App ihn selbst."
    }
    val isError = portal.error != null || (hsMsg != null && !portal.running)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(headline, style = MaterialTheme.typography.titleMedium)
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                hotspot?.let {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        Strings.trf("Interface %s · %s", it.name, it.ip),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val source = remember { MutableInteractionSource() }
        val btnModifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).pressScale(source)
        if (portal.running) {
            FilledTonalButton(onClick = onToggle, modifier = btnModifier, interactionSource = source, enabled = !busy) {
                Icon(Icons.Rounded.StopCircle, null, Modifier.size(24.dp))
                Spacer(Modifier.size(8.dp))
                Text("Beenden", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Button(onClick = onToggle, modifier = btnModifier, interactionSource = source, enabled = !busy) {
                Icon(Icons.Rounded.PowerSettingsNew, null, Modifier.size(24.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (autoHotspot) "Hotspot & Portal starten" else "Portal starten", style = MaterialTheme.typography.labelLarge)
            }
        }

        Text("Zuletzt verbunden", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())

        if (recent.isEmpty()) {
            EmptyState("Noch keine Geräte", "Sobald sich ein Gerät mit deinem Hotspot verbindet und das Portal läuft, erscheint es hier.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                recent.forEachIndexed { i, d ->
                    val status = vm.deviceStatus(d).also { usage.size }
                    ListRow(
                        headline = d.displayName,
                        supporting = "${d.mac} · ${Strings.tr(status)}",
                        icon = deviceIcon(d.type),
                        shape = stackedShape(i, recent.size),
                        onClick = onOpenDevices,
                        trailing = {
                            Icon(
                                when (status) {
                                    "Authentifiziert" -> Icons.Rounded.CheckCircle
                                    "Gesperrt", "Benutzer gesperrt", "Limit erreicht" -> Icons.Rounded.Block
                                    else -> Icons.Rounded.Lock
                                },
                                null,
                                tint = if (status == "Authentifiziert") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }
        }
        Spacer(Modifier.size(8.dp))
    }
}
