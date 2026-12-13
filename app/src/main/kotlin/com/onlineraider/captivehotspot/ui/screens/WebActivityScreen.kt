package com.onlineraider.captivehotspot.ui.screens

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.WebEntry
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.DetailSheet
import com.onlineraider.captivehotspot.ui.components.EmptyState
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.SheetHeader
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.stackedShape
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
fun WebActivityScreen(vm: AppViewModel, onOpenFilter: () -> Unit, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var blockedOnly by rememberSaveable { mutableStateOf(false) }
    var mac by rememberSaveable { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<WebEntry>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<WebEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(query, blockedOnly, mac) {
        while (true) {
            entries = vm.webEntries(300, query, blockedOnly, mac)
            total = vm.webLogSize()
            delay(2000)
        }
    }

    Column(modifier.fillMaxSize()) {
        if (!s.webLogEnabled) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Das Protokoll ist ausgeschaltet. Neue Aufrufe werden nicht aufgezeichnet.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { vm.setWebLog(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Protokoll einschalten") }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Domain suchen") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = blockedOnly, onClick = { blockedOnly = !blockedOnly }, label = { Text("Nur blockierte") })
                FilterChip(selected = mac == null, onClick = { mac = null }, label = { Text("Alle Geräte") })
                devices.forEach { d ->
                    FilterChip(selected = mac == d.mac, onClick = { mac = if (mac == d.mac) null else d.mac }, label = { Text(d.displayName) })
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Strings.trf("%d Einträge", total), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, Strings.tr("Web-Aktivität"))
                            putExtra(Intent.EXTRA_TEXT, vm.webLogCsv())
                        }
                        context.startActivity(Intent.createChooser(send, Strings.tr("CSV exportieren")))
                    },
                    enabled = total > 0,
                ) { Icon(Icons.Rounded.IosShare, Strings.tr("CSV exportieren")) }
                IconButton(onClick = { confirmClear = true }, enabled = total > 0) {
                    Icon(Icons.Rounded.Delete, Strings.tr("Protokoll löschen"), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (entries.isEmpty()) {
            EmptyState("Noch keine Einträge", "Sobald Geräte Websites aufrufen und das Protokoll aktiv ist, erscheinen die Domains hier.")
        } else {
            val tf = DateFormat.getTimeInstance(DateFormat.MEDIUM)
            val dtf = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
            val dayStart = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                itemsIndexed(entries, key = { _, e -> "${e.t}|${e.mac}|${e.domain}" }) { i, e ->
                    ListRow(
                        e.domain,
                        vm.deviceName(e.mac) + " · " + (if (e.t >= dayStart) tf else dtf).format(Date(e.t)),
                        if (e.blocked) Icons.Rounded.Block else Icons.Rounded.Language,
                        stackedShape(i, entries.size), onClick = { selected = e },
                    )
                }
            }
        }
    }

    selected?.let { e ->
        val blocked = vm.isDomainBlocked(e.domain)
        DetailSheet(onDismiss = { selected = null }) {
            SheetHeader(if (e.blocked) Icons.Rounded.Block else Icons.Rounded.Language, e.domain, vm.deviceName(e.mac))
            Text(
                if (e.blocked) "Diese Anfrage wurde blockiert." else "Diese Anfrage wurde zugelassen.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (blocked) {
                FilledTonalButton(onClick = { vm.setDomainRule(e.domain, false); selected = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null); Text("Domain erlauben", Modifier.padding(start = 8.dp))
                }
            } else {
                Button(onClick = { vm.setDomainRule(e.domain, true); selected = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Icon(Icons.Rounded.Block, null); Text("Domain blockieren", Modifier.padding(start = 8.dp))
                }
            }
            if (!s.webFilterEnabled) {
                Text("Hinweis: Der Web-Filter ist ausgeschaltet, Regeln wirken erst nach dem Einschalten.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Protokoll löschen?") },
            text = { Text("Alle gespeicherten Einträge werden entfernt.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { vm.clearWebLog(); confirmClear = false }) { Text("Löschen", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } },
        )
    }
}
