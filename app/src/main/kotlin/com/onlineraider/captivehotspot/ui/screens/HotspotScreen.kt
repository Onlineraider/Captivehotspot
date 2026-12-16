package com.onlineraider.captivehotspot.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.HotspotSecurity
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ChoiceRow
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.stackedShape


@Composable
fun HotspotScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val portal by vm.portal.collectAsStateWithLifecycle()
    val polled by vm.polledHotspot.collectAsStateWithLifecycle()
    val busy by vm.hotspotBusy.collectAsStateWithLifecycle()
    val msg by vm.hotspotMessage.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val sixMaybe = remember { com.onlineraider.captivehotspot.root.HotspotControl.sixGhzSupported(ctx) }
    val six = s.hsSixGhz == 1
    var testDialog by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val debug by com.onlineraider.captivehotspot.root.HotspotControl.debug.collectAsStateWithLifecycle()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val bands = remember(six) { if (six) listOf("2", "5", "6", "any") else listOf("2", "5", "any") }
    val bandLabels = remember(six) { if (six) listOf("2,4 GHz", "5 GHz", "6 GHz", "Auto") else listOf("2,4 GHz", "5 GHz", "Auto") }
    // A saved 6 GHz choice is meaningless on a phone without 6 GHz: fall back to Auto.
    androidx.compose.runtime.LaunchedEffect(six, s.hsBand) { if (!six && s.hsBand == "6") vm.setHsBand("any") }
    var secDialog by remember { mutableStateOf(false) }
    val running = (if (portal.running) portal.hotspot else polled) != null
    val iface = (if (portal.running) portal.hotspot else polled)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val on = if (running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (running) "Hotspot an" else "Hotspot aus", style = MaterialTheme.typography.displaySmall, color = on)
                Text(
                    if (running && iface != null) "${iface.name} · ${iface.ip}" else "Nutzt die Einstellungen unten.",
                    style = MaterialTheme.typography.bodyLarge, color = on,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = vm::startHotspot, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (busy) "Bitte warten …" else if (running) "Mit diesen Einstellungen neu starten" else "Hotspot starten")
                    }
                    if (running) OutlinedButton(onClick = vm::stopHotspot, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Stoppen") }
                }
            }
        }

        msg?.let {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val full = debug ?: it
                    val lines = it.lines().map { l -> l.trim() }.filter { l -> l.isNotEmpty() }
                    val summary = (lines.firstOrNull { l -> Regex("exception|error|fail|unsupported|not supported|invalid|nicht", RegexOption.IGNORE_CASE).containsMatchIn(l) } ?: lines.firstOrNull().orEmpty()).take(160)
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(full))
                            android.widget.Toast.makeText(ctx, Strings.tr("Kopiert"), android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text("Fehler kopieren") }
                        if (lines.size > 1 || full.length > summary.length) {
                            TextButton(onClick = { details = !details }) { Text(if (details) "Details ausblenden" else "Details anzeigen") }
                        }
                    }
                    run {
                        if (details) {
                            Text(
                                full.take(2500), style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                    TextButton(onClick = {
                        val i = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { ctx.startActivity(i) }.onFailure {
                            runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }) { Text("System-Hotspot-Einstellungen öffnen") }
                }
            }
        }

        SectionHeader("Netzwerk")
        OutlinedTextField(
            value = s.hsSsid, onValueChange = vm::setHsSsid, singleLine = true,
            label = { Text("Name des Hotspots") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "Sicherheit", Strings.tr(s.hsSecurity.label), Icons.Rounded.Lock, stackedShape(0, 1), onClick = { secDialog = true },
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }
        if (s.hsSecurity.needsPassword) {
            OutlinedTextField(
                value = s.hsPassword, onValueChange = vm::setHsPassword, singleLine = true,
                label = { Text("Passwort (8–63 Zeichen)") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "Mit dem Portal starten", "„Hotspot & Portal starten“ auf der Startseite schaltet auch den Hotspot ein",
                Icons.Rounded.PowerSettingsNew, stackedShape(0, 1),
            ) { Switch(checked = s.hsAutoStart, onCheckedChange = vm::setHsAutoStart) }
        }

        SectionHeader("Band")
        ChoiceRow(bandLabels, bands.indexOf(s.hsBand).coerceAtLeast(0), { vm.setHsBand(bands[it]) })
        if (sixMaybe && s.hsSixGhz == 0) {
            TextButton(onClick = { testDialog = true }, enabled = !busy) { Text("6 GHz testen") }
        } else if (s.hsSixGhz == 2) {
            Caption("6 GHz wird von diesem Gerät nicht unterstützt. Manche Geräte erlauben es je nach Region nicht.", inset = 4.dp)
            TextButton(onClick = { testDialog = true }, enabled = !busy) { Text("6 GHz erneut testen") }
        }
        if (six && s.hsBand == "6" && s.hsSecurity !in listOf(HotspotSecurity.WPA3, HotspotSecurity.OWE)) {
            Caption("6 GHz erlaubt nur WPA3 oder Enhanced Open (OWE). Wähle eine dieser Sicherheiten.", inset = 4.dp)
        }

        Caption(
            "Die Einstellungen werden über den Android-Befehl „cmd wifi start-softap“ gesetzt (Root). " +
                "Welche Sicherheit und welche Bänder gehen, bestimmt dein Gerät: Enhanced Open (OWE) braucht Android 13+ und Unterstützung von Chip und Hersteller – " +
                "wird es nicht unterstützt, lässt sich das nicht erzwingen, und Android meldet einen Fehler. 5 GHz ist nicht überall und nicht in jedem Land erlaubt; 6 GHz wird nur angezeigt, wenn dein Gerät es meldet.",
            inset = 4.dp,
        )
    }

    if (testDialog) {
        AlertDialog(
            onDismissRequest = { testDialog = false },
            title = { Text("6 GHz testen") },
            text = { Text("Die App startet kurz einen Test-Hotspot auf 6 GHz. Ein laufender Hotspot wird dafür kurz neu gestartet, verbundene Geräte verlieren die Verbindung für einen Moment.") },
            confirmButton = { TextButton(onClick = { testDialog = false; vm.probeSixGhz() }) { Text("Testen") } },
            dismissButton = { TextButton(onClick = { testDialog = false }) { Text("Abbrechen") } },
        )
    }

    if (secDialog) {
        AlertDialog(
            onDismissRequest = { secDialog = false },
            title = { Text("Sicherheit") },
            text = {
                Column {
                    HotspotSecurity.entries.forEach { sec ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = sec == s.hsSecurity, onClick = { vm.setHsSecurity(sec); secDialog = false })
                            Text(sec.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { secDialog = false }) { Text("Abbrechen") } },
        )
    }
}
