package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.LimitBinding
import com.onlineraider.captivehotspot.data.LimitPeriod
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.UnitField
import com.onlineraider.captivehotspot.ui.fmtBytes
import com.onlineraider.captivehotspot.ui.fmtDuration

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LimitsScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var data by rememberSaveable { mutableStateOf(s.limitDataMb.toString()) }
    var time by rememberSaveable { mutableStateOf(s.limitTimeMin.toString()) }
    var hours by rememberSaveable { mutableStateOf(s.limitCustomHours.toString()) }
    var period by rememberSaveable { mutableStateOf(s.limitPeriod) }
    var binding by rememberSaveable { mutableStateOf(s.limitBinding) }
    var invalid by rememberSaveable { mutableStateOf(false) }

    val d = data.toIntOrNull() ?: 0
    val t = time.toIntOrNull() ?: 0
    val summary = listOfNotNull(
        d.takeIf { it > 0 }?.let { fmtBytes(it * 1024L * 1024L) },
        t.takeIf { it > 0 }?.let { fmtDuration(it * 60L) },
    ).joinToString(" · ").ifEmpty { "Unbegrenzt" }

    Column(modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Summary
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Standard-Limit pro Client", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(summary, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(
                        Strings.tr(period.label) + " · " + Strings.tr(binding.label),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            SectionHeader("Kontingent")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UnitField(data, { data = it; invalid = false }, "Daten", "MB", "0", Modifier.weight(1f), isError = invalid && data.toIntOrNull() == null)
                UnitField(time, { time = it; invalid = false }, "Zeit", "Min.", "0", Modifier.weight(1f), isError = invalid && time.toIntOrNull() == null)
            }
            Caption("0 = unbegrenzt. Daten zählen Upload und Download, Zeit läuft solange ein Client angemeldet und verbunden ist.", inset = 4.dp)

            SectionHeader("Zeitraum")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                LimitPeriod.entries.forEach { p ->
                    FilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.label) })
                }
            }
            if (period == LimitPeriod.CUSTOM) {
                UnitField(hours, { hours = it; invalid = false }, "Länge", "Std.", "24", Modifier.fillMaxWidth(), isError = invalid && (hours.toIntOrNull() ?: 0) < 1)
            }
            Caption(
                when (period) {
                    LimitPeriod.DAILY -> "Zähler starten täglich um 00:00 Uhr neu."
                    LimitPeriod.WEEKLY -> "Zähler starten jeden Montag um 00:00 Uhr neu."
                    LimitPeriod.MONTHLY -> "Zähler starten am 1. jedes Monats neu."
                    LimitPeriod.CUSTOM -> "Der Zeitraum beginnt mit der ersten Nutzung des Clients."
                    LimitPeriod.TOTAL -> "Zähler werden nie automatisch zurückgesetzt."
                },
                inset = 4.dp,
            )

            SectionHeader("Gezählt pro")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                LimitBinding.entries.forEachIndexed { i, b ->
                    SegmentedButton(
                        selected = b == binding,
                        onClick = { binding = b },
                        shape = SegmentedButtonDefaults.itemShape(i, LimitBinding.entries.size),
                        label = { Text(b.label, maxLines = 1) },
                    )
                }
            }
            Caption(
                when (binding) {
                    LimitBinding.MAC -> "Jedes Gerät hat sein eigenes Kontingent."
                    LimitBinding.USER -> "Ein Kontingent pro Benutzername, auch über mehrere Geräte."
                    LimitBinding.BOTH -> "Gerät und Benutzername zählen getrennt – ist eines voll, ist der Zugriff gesperrt."
                },
                inset = 4.dp,
            )

            Caption(
                "Gesperrte Geräte und Benutzer haben nie Zugriff. Datenlimits nutzen iptables-Zähler, dafür wird das Tethering-Offload automatisch deaktiviert.",
                inset = 4.dp, modifier = Modifier.padding(top = 8.dp),
            )
            TextButton(onClick = vm::resetAllUsage) {
                Text("Alle Zähler zurücksetzen", color = MaterialTheme.colorScheme.error)
            }
        }

        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val h = hours.toIntOrNull() ?: s.limitCustomHours
                    val dd = data.toIntOrNull()
                    val tt = time.toIntOrNull()
                    if (dd == null || tt == null || h < 1) invalid = true else vm.saveLimits(dd, tt, period, h, binding)
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp),
            ) { Text("Speichern") }
        }
    }
}
