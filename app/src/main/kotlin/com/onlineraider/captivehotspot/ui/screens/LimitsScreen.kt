package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.LimitBinding
import com.onlineraider.captivehotspot.data.LimitPeriod
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.ChipRow
import com.onlineraider.captivehotspot.ui.components.NumberField

@Composable
fun LimitsScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var data by rememberSaveable { mutableStateOf(s.limitDataMb.toString()) }
    var time by rememberSaveable { mutableStateOf(s.limitTimeMin.toString()) }
    var hours by rememberSaveable { mutableStateOf(s.limitCustomHours.toString()) }
    var period by rememberSaveable { mutableStateOf(s.limitPeriod) }
    var binding by rememberSaveable { mutableStateOf(s.limitBinding) }
    var invalid by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Standard-Limits für alle Clients. Einzelne Geräte und Konten können eigene Werte bekommen (Geräte-/Konto-Details).",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        NumberField(data, { data = it; invalid = false }, "Datenlimit (MB)", "0 = unbegrenzt · Upload + Download", isError = invalid && data.toIntOrNull() == null)
        NumberField(time, { time = it; invalid = false }, "Zeitlimit (Minuten)", "0 = unbegrenzt · Zeit, in der ein Client angemeldet und verbunden ist", isError = invalid && time.toIntOrNull() == null)

        Text("Zeitraum", style = MaterialTheme.typography.titleSmall)
        ChipRow(LimitPeriod.entries, period, { it.label }) { period = it }
        if (period == LimitPeriod.CUSTOM) {
            NumberField(hours, { hours = it; invalid = false }, "Länge des Zeitraums (Stunden)", "Beginnt mit der ersten Nutzung des Clients", isError = invalid && (hours.toIntOrNull() ?: 0) < 1)
        }
        Text(
            when (period) {
                LimitPeriod.DAILY -> "Zähler werden täglich um 00:00 Uhr zurückgesetzt."
                LimitPeriod.WEEKLY -> "Zähler werden jeden Montag um 00:00 Uhr zurückgesetzt."
                LimitPeriod.MONTHLY -> "Zähler werden am 1. jedes Monats zurückgesetzt."
                LimitPeriod.CUSTOM -> "Zähler laufen im eigenen Zeitraum ab der ersten Nutzung."
                LimitPeriod.TOTAL -> "Zähler werden nie automatisch zurückgesetzt (nur manuell)."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("Gezählt pro", style = MaterialTheme.typography.titleSmall)
        ChipRow(LimitBinding.entries, binding, { it.label }) { binding = it }
        Text(
            when (binding) {
                LimitBinding.MAC -> "Jedes Gerät hat sein eigenes Kontingent (MAC-Adresse)."
                LimitBinding.USER -> "Ein Kontingent pro Benutzername, auch über mehrere Geräte. Ohne Benutzername (Code/Offen) zählt das Gerät."
                LimitBinding.BOTH -> "Gerät und Benutzername werden getrennt gezählt – ist eines davon aufgebraucht, gibt es keinen Zugriff."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Gesperrte Geräte (MAC) und gesperrte Benutzernamen haben unabhängig von Limits nie Zugriff. " +
                "Datenlimits nutzen iptables-Zähler; deshalb wird das Tethering-Offload beim Start automatisch deaktiviert.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Button(
            onClick = {
                val d = data.toIntOrNull()
                val t = time.toIntOrNull()
                val h = hours.toIntOrNull() ?: s.limitCustomHours
                if (d == null || t == null || h < 1) invalid = true else vm.saveLimits(d, t, period, h, binding)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text("Speichern") }
        OutlinedButton(onClick = vm::resetAllUsage, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text("Alle Zähler zurücksetzen")
        }
    }
}
