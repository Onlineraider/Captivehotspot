package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.FilterList
import com.onlineraider.captivehotspot.data.WebFilter
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.stackedShape
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebFilterScreen(vm: AppViewModel, onOpenActivity: () -> Unit, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var retentionDialog by remember { mutableStateOf(false) }
    var rulesDialog by remember { mutableStateOf(false) }
    var addDialog by remember { mutableStateOf(false) }
    var listDialog by remember { mutableStateOf<String?>(null) }

    val ruleCount = s.filterLists.filter { it.enabled }.sumOf { it.ruleCount } +
        s.customRules.lines().count { it.isNotBlank() && !it.trim().startsWith("!") }
    val active = s.webFilterEnabled || s.webLogEnabled

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val on = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when {
                        s.webFilterEnabled -> "Filter aktiv"
                        s.webLogEnabled -> "Nur Protokoll"
                        else -> "Aus"
                    },
                    style = MaterialTheme.typography.displaySmall, color = on,
                )
                Text(
                    if (s.webFilterEnabled) Strings.trf("%d Regeln aus %d Listen und eigenen Regeln", ruleCount, s.filterLists.count { it.enabled })
                    else "Aktiviere den Filter, um Werbung, Tracker und unerwünschte Seiten zu blockieren.",
                    style = MaterialTheme.typography.bodyLarge, color = on,
                )
            }
        }

        SectionHeader("Allgemein")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val n = 4
            ListRow("Web-Filter", "Domains aus den Listen blockieren", Icons.Rounded.Shield, stackedShape(0, n)) {
                Switch(checked = s.webFilterEnabled, onCheckedChange = vm::setWebFilter)
            }
            ListRow("Domains protokollieren", "Zeigt, welche Websites Geräte aufrufen", Icons.Rounded.History, stackedShape(1, n)) {
                Switch(checked = s.webLogEnabled, onCheckedChange = vm::setWebLog)
            }
            ListRow(
                "Aufbewahrung", if (s.webLogRetentionDays == 1) Strings.tr("1 Tag") else Strings.trf("%d Tage", s.webLogRetentionDays),
                Icons.Rounded.Timer, stackedShape(2, n), dimmed = !s.webLogEnabled,
                onClick = { retentionDialog = true },
            ) { Icon(Icons.Rounded.ChevronRight, null) }
            ListRow(
                "Verschlüsseltes DNS blockieren", "Verhindert das Umgehen per DoH/DoT",
                Icons.Rounded.Lock, stackedShape(3, n), dimmed = !s.webFilterEnabled,
            ) { Switch(checked = s.blockEncryptedDns, onCheckedChange = vm::setBlockEncryptedDns, enabled = s.webFilterEnabled) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow("Web-Aktivität", "Aufgerufene Domains ansehen", Icons.Rounded.ListAlt, stackedShape(0, 1), onClick = onOpenActivity) {
                Icon(Icons.Rounded.ChevronRight, null)
            }
        }

        SectionHeader(
            "Filterlisten",
            trailing = {
                IconButton(onClick = vm::updateAllFilterLists, enabled = s.filterLists.isNotEmpty()) {
                    Icon(Icons.Rounded.Refresh, Strings.tr("Alle aktualisieren"))
                }
                FilledTonalButton(onClick = { addDialog = true }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Text("Hinzufügen", Modifier.padding(start = 8.dp))
                }
            },
        )
        val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
        if (s.filterLists.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                s.filterLists.forEachIndexed { i, l ->
                    ListRow(
                        l.name,
                        l.error ?: when {
                            l.updatedAt == 0L -> Strings.tr("Wird geladen …")
                            else -> Strings.trf("%d Regeln · %s", l.ruleCount, df.format(Date(l.updatedAt)))
                        },
                        Icons.Rounded.ListAlt, stackedShape(i, s.filterLists.size), onClick = { listDialog = l.id },
                    ) { Switch(checked = l.enabled, onCheckedChange = { vm.setFilterListEnabled(l.id, it) }) }
                }
            }
        }
        val missing = WebFilter.PRESETS.filter { p -> s.filterLists.none { it.url == p.second } }
        if (missing.isNotEmpty()) {
            Caption(if (s.filterLists.isEmpty()) "Empfohlene Listen:" else "Weitere Listen:", inset = 4.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                missing.forEach { (name, url) ->
                    AssistChip(onClick = { vm.addFilterList(name, url) }, label = { Text(name) }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) })
                }
            }
        }

        SectionHeader("Eigene Regeln")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val n = s.customRules.lines().count { it.isNotBlank() && !it.trim().startsWith("!") }
            ListRow(
                "Eigene Regeln", if (n == 0) "Keine" else Strings.trf("%d Regeln", n),
                Icons.Rounded.EditNote, stackedShape(0, 1), onClick = { rulesDialog = true },
            ) { Icon(Icons.Rounded.ChevronRight, null) }
        }

        Caption(
            "Der Filter arbeitet auf DNS-Ebene: Er blockiert ganze Domains (||beispiel.de^, Ausnahmen mit @@, Hosts-Dateien). " +
                "URL-Pfade, Regex und Element-Regeln (##) von uBlock Origin werden ignoriert. " +
                "Bei HTTPS sind nur Domains sichtbar, keine Inhalte.",
            inset = 4.dp, modifier = Modifier.padding(top = 4.dp),
        )
        Caption(
            "Das Protokollieren von Aktivität kann Informationspflichten auslösen. Das Portal weist Gäste auf das Protokoll hin; die rechtliche Verantwortung liegt bei dir.",
            inset = 4.dp,
        )
    }

    if (retentionDialog) {
        AlertDialog(
            onDismissRequest = { retentionDialog = false },
            title = { Text("Aufbewahrung") },
            text = {
                Column {
                    listOf(1, 7, 30).forEach { d ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = s.webLogRetentionDays == d, onClick = { vm.setLogRetention(d); retentionDialog = false })
                            Text(if (d == 1) "1 Tag" else Strings.trf("%d Tage", d))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { retentionDialog = false }) { Text("Schließen") } },
        )
    }
    if (rulesDialog) {
        var text by remember { mutableStateOf(s.customRules) }
        AlertDialog(
            onDismissRequest = { rulesDialog = false },
            title = { Text("Eigene Regeln") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, minLines = 6, maxLines = 10,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                    )
                    Caption("Eine Regel pro Zeile:\n||ads.example.com^   blockieren\n@@||example.com^   erlauben\n! Kommentar", inset = 0.dp)
                }
            },
            confirmButton = { TextButton(onClick = { vm.saveCustomRules(text); rulesDialog = false }) { Text("Speichern") } },
            dismissButton = { TextButton(onClick = { rulesDialog = false }) { Text("Abbrechen") } },
        )
    }
    if (addDialog) AddListDialog(vm) { addDialog = false }
    val sel = s.filterLists.firstOrNull { it.id == listDialog }
    if (sel != null) ListDialog(vm, sel) { listDialog = null }
}

@Composable
private fun AddListDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filterliste hinzufügen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                OutlinedTextField(
                    url, { url = it; error = null }, label = { Text("Adresse (https)") }, singleLine = true,
                    isError = error != null, supportingText = { Text(error ?: "Adblock-/uBlock-Liste oder Hosts-Datei") },
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val e = vm.addFilterList(name, url)
                if (e == null) onDismiss() else error = e
            }) { Text("Hinzufügen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun ListDialog(vm: AppViewModel, l: FilterList, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(l.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(l.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (l.error != null) Text(l.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = { vm.updateFilterList(l.id); onDismiss() }) { Text("Aktualisieren") } },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.removeFilterList(l.id); onDismiss() }) { Text("Entfernen", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Schließen") }
            }
        },
    )
}
