package com.onlineraider.captivehotspot.ui.screens

import com.onlineraider.captivehotspot.Strings
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ChoiceRow
import com.onlineraider.captivehotspot.ui.components.indexToVpn
import com.onlineraider.captivehotspot.ui.components.vpnToIndex
import com.onlineraider.captivehotspot.ui.components.DetailSheet
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.SheetHeader
import com.onlineraider.captivehotspot.ui.components.UsageBlock
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.Account
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.EmptyState
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.OverrideFields
import com.onlineraider.captivehotspot.ui.components.overrideText
import com.onlineraider.captivehotspot.ui.components.stackedShape
import com.onlineraider.captivehotspot.ui.fmtDateTime
import com.onlineraider.captivehotspot.ui.parseOverride
import com.onlineraider.captivehotspot.ui.usageSummary

/** "Zugang & Konten": sign-in methods, accounts, applications (Anträge). */
@Composable
fun AccountsScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val usage by vm.usageRecords.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var addDialog by remember { mutableStateOf(false) }
    var codeDialog by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    val pending = accounts.count { it.pending }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pending > 0) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.HourglassTop, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(
                        if (pending == 1) Strings.tr("1 Bewerbung wartet auf Entscheidung") else Strings.trf("%d Bewerbungen warten auf Entscheidung", pending),
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }

        SectionHeader("Anmeldung")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val n = 4
            ListRow(
                "Zugangscode",
                if (settings.codeRequired) Strings.trf("Aktiv · %s", settings.accessCode) else "Aus",
                Icons.Rounded.Key, stackedShape(0, n), onClick = { codeDialog = true },
            ) { Icon(Icons.Rounded.ChevronRight, null) }
            ListRow("Benutzerkonten", "Login mit Benutzername und Passwort", Icons.Rounded.Groups, stackedShape(1, n)) {
                Switch(checked = settings.accountsEnabled, onCheckedChange = vm::setAccountsEnabled)
            }
            ListRow("Registrierung", "Gäste können sich selbst registrieren", Icons.Rounded.PersonAdd, stackedShape(2, n)) {
                Switch(checked = settings.selfRegistration, onCheckedChange = vm::setSelfRegistration)
            }
            ListRow(
                "Automatisch freigeben", "Aus: Gäste schreiben einen Bewerbungstext, du entscheidest", Icons.Rounded.TaskAlt, stackedShape(3, n),
                dimmed = !settings.selfRegistration,
            ) { Switch(checked = settings.autoApproveRegistrations, onCheckedChange = vm::setAutoApprove, enabled = settings.selfRegistration) }
        }

        SectionHeader(
            if (accounts.isEmpty()) "Konten" else Strings.trf("Konten (%d)", accounts.size),
            trailing = {
                IconButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, Strings.tr("Captive-Portal Zugangsdaten"))
                            putExtra(Intent.EXTRA_TEXT, vm.accountsCsv(accounts))
                        }
                        context.startActivity(Intent.createChooser(send, Strings.tr("CSV exportieren")))
                    },
                    enabled = accounts.isNotEmpty(),
                ) { Icon(Icons.Rounded.IosShare, Strings.tr("CSV exportieren")) }
                FilledTonalButton(onClick = { addDialog = true }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Text("Anlegen", Modifier.padding(start = 8.dp))
                }
            },
        )
        if (accounts.isEmpty()) {
            EmptyState("Noch keine Einträge", "Lege Konten an oder erlaube Registrierung und Anträge über das Portal.")
        } else {
            val sorted = accounts.sortedWith(compareByDescending<Account> { it.pending }.thenByDescending { it.createdAt })
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sorted.forEachIndexed { i, a ->
                    ListRow(
                        headline = a.username ?: a.fields["name"] ?: a.fields["email"] ?: a.fields.values.firstOrNull() ?: "Eintrag",
                        supporting = statusLine(a) + (a.fields["message"]?.takeIf { a.pending }?.let { "\n" + it.take(80) } ?: ""),
                        icon = accountIcon(a),
                        shape = stackedShape(i, sorted.size),
                        onClick = { detail = a.id },
                        trailing = { Switch(checked = a.approved, onCheckedChange = { vm.setAccountApproved(a.id, it) }) },
                    )
                }
            }
        }
    }

    if (addDialog) AddAccountDialog(vm) { addDialog = false }
    if (codeDialog) AccessCodeDialog(vm, settings.codeRequired, settings.accessCode) { codeDialog = false }
    val acc = accounts.firstOrNull { it.id == detail }
    if (acc != null) {
        @Suppress("UNUSED_VARIABLE") val tick = usage // recompose when counters change
        AccountSheet(vm, acc) { detail = null }
    }
}

private fun accountIcon(a: Account) = when {
    a.blocked -> Icons.Rounded.Block
    a.pending -> Icons.Rounded.HourglassTop
    a.source == "app" -> Icons.Rounded.Key
    else -> Icons.Rounded.PersonAdd
}

private fun statusLine(a: Account): String {
    val src = Strings.tr(
        when (a.source) {
            "portal" -> "Registrierung"
            "application" -> "Registrierung"
            else -> "App"
        },
    )
    val st = when {
        a.blocked -> " · " + Strings.tr("gesperrt")
        a.rejected -> " · " + Strings.tr("abgelehnt")
        !a.approved -> " · " + Strings.tr("wartet auf Entscheidung")
        else -> ""
    }
    return src + st
}

@Composable
private fun AccessCodeDialog(vm: AppViewModel, enabled: Boolean, current: String, onDismiss: () -> Unit) {
    var on by remember { mutableStateOf(enabled) }
    var code by remember { mutableStateOf(current) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zugangscode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Code erforderlich", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = on, onCheckedChange = { on = it; if (!it) error = false })
                }
                OutlinedTextField(
                    value = code, onValueChange = { code = it; error = false }, label = { Text("Zugangscode") },
                    enabled = on, isError = error, singleLine = true,
                    supportingText = { Text(if (error) "Mindestens 4 Zeichen erforderlich" else "Wird Clients vor dem Login abgefragt") },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (vm.saveAccessCode(on, code)) onDismiss() else error = true }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun AddAccountDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Konto anlegen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(user, { user = it }, label = { Text("Benutzername") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                OutlinedTextField(
                    pass, { pass = it }, label = { Text("Passwort") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val e = vm.addAccount(user, pass)
                if (e == null) onDismiss() else error = e
            }) { Text("Anlegen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun AccountSheet(vm: AppViewModel, a: Account, onDismiss: () -> Unit) {
    var confirm by remember(a.id) { mutableStateOf(false) }
    var dataText by remember(a.id) { mutableStateOf(overrideText(a.dataLimitMb)) }
    var timeText by remember(a.id) { mutableStateOf(overrideText(a.timeLimitMin)) }
    val st = a.username?.let { vm.userLimitStatus(it) }
    var vpnSel by remember(a.id) { mutableStateOf(a.vpn) }
    val vpnOn = vm.settings.collectAsStateWithLifecycle().value.vpnEnabled
    DetailSheet(onDismiss) {
        SheetHeader(accountIcon(a), a.username ?: "Eintrag", statusLine(a))
        a.fields["message"]?.let { msg ->
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Bewerbungstext", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(msg, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (a.pending) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.setAccountApproved(a.id, true); onDismiss() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Annehmen") }
                FilledTonalButton(onClick = { vm.rejectApplication(a.id); onDismiss() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Ablehnen") }
            }
        }
        if (a.username != null) {
            SectionHeader("Nutzung", inset = 4.dp)
            UsageBlock(st)
            SectionHeader("Eigene Limits", inset = 4.dp)
            OverrideFields(dataText, { dataText = it }, timeText, { timeText = it })
            TextButton(onClick = { vm.resetUsage("user", a.username) }) { Text("Nutzung zurücksetzen") }
        }
        if (vpnOn && a.username != null) {
            SectionHeader("Verbindung", inset = 4.dp)
            ChoiceRow(listOf("Standard", "VPN", "Direkt"), vpnToIndex(vpnSel), { vpnSel = indexToVpn(it) })
        }
        ListRow("Sperren", "Kein Zugriff, auch nicht über andere Geräte", Icons.Rounded.Block, stackedShape(0, 1)) {
            Switch(checked = a.blocked, onCheckedChange = { vm.setAccountBlocked(a.id, it) })
        }
        val lines = buildList {
            add(Strings.trf("Erstellt: %s", fmtDateTime(a.createdAt)))
            a.deviceMac?.let { add(Strings.trf("Gerät: %s", it)) }
            a.fields.filterKeys { it != "message" }.forEach { (k, v) -> add("$k: $v") }
        }
        Caption(lines.joinToString("\n"), inset = 4.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (confirm) { vm.deleteAccount(a.id); onDismiss() } else confirm = true }) {
                Text(if (confirm) "Wirklich löschen?" else "Löschen", color = MaterialTheme.colorScheme.error)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    val d = parseOverride(dataText)
                    val t = parseOverride(timeText)
                    if (d != null && t != null) vm.setAccountLimits(a.id, d, t)
                    if (vpnSel != a.vpn) vm.setAccountVpn(a.id, vpnSel)
                    onDismiss()
                },
                modifier = Modifier.heightIn(min = 56.dp),
            ) { Text("Speichern") }
        }
    }
}
