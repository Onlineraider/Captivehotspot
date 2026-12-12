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
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.AlertDialog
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

/** "Zugang & Konten": access code, accounts, registration, applications (Anträge) and the record list. */
@Composable
fun AccountsScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val usage by vm.usageRecords.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var addDialog by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }

    var codeOn by rememberSaveable { mutableStateOf(settings.codeRequired) }
    var code by rememberSaveable { mutableStateOf(settings.accessCode) }
    var codeError by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Zugangscode", style = MaterialTheme.typography.titleSmall)
        SwitchLine("Zugangscode erforderlich", "Clients müssen vor dem Login einen gemeinsamen Code eingeben", codeOn) {
            codeOn = it
            if (!it) codeError = false
        }
        OutlinedTextField(
            value = code, onValueChange = { code = it; codeError = false }, label = { Text("Zugangscode") },
            enabled = codeOn, isError = codeError, singleLine = true,
            supportingText = { Text(if (codeError) "Mindestens 4 Zeichen erforderlich" else "Wird Clients vor dem Login abgefragt") },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { codeError = !vm.saveAccessCode(codeOn, code) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text("Code speichern") }

        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

        Text("Konten & Registrierung", style = MaterialTheme.typography.titleSmall)
        SwitchLine("Benutzerkonten aktivieren", "Clients können sich mit Benutzername und Passwort anmelden", settings.accountsEnabled, vm::setAccountsEnabled)
        SwitchLine("Registrierung über Portal erlauben", "Clients (bzw. deine Seite) dürfen über /api/register Daten und Zugangsdaten speichern", settings.selfRegistration, vm::setSelfRegistration)
        SwitchLine("Registrierungen automatisch freigeben", "Aus: Du gibst jede Registrierung hier manuell frei", settings.autoApproveRegistrations, vm::setAutoApprove)
        SwitchLine("Anträge erlauben", "Antragsformular (/api/apply): Du musst jeden Antrag annehmen – auch wenn Registrierung aus ist", settings.applicationsEnabled, vm::setApplicationsEnabled)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { addDialog = true }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Konto anlegen") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_SUBJECT, Strings.tr("Captive-Portal Zugangsdaten"))
                        putExtra(Intent.EXTRA_TEXT, vm.accountsCsv(accounts))
                    }
                    context.startActivity(Intent.createChooser(send, Strings.tr("CSV exportieren")))
                },
                enabled = accounts.isNotEmpty(),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) { Text("Exportieren (CSV)") }
        }

        if (accounts.isEmpty()) {
            EmptyState("Noch keine Einträge", "Lege Konten an, erlaube Registrierung oder Anträge über das Portal.")
        } else {
            val sorted = accounts.sortedWith(compareByDescending<Account> { it.pending }.thenByDescending { it.createdAt })
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sorted.forEachIndexed { i, a ->
                    ListRow(
                        headline = a.username ?: a.fields["name"] ?: a.fields["email"] ?: a.fields.values.firstOrNull() ?: "Eintrag",
                        supporting = statusLine(a),
                        icon = when {
                            a.blocked -> Icons.Rounded.Block
                            a.pending -> Icons.Rounded.HourglassTop
                            a.source == "app" -> Icons.Rounded.Key
                            else -> Icons.Rounded.PersonAdd
                        },
                        shape = stackedShape(i, sorted.size),
                        onClick = { detail = a.id },
                        trailing = { Switch(checked = a.approved, onCheckedChange = { vm.setAccountApproved(a.id, it) }) },
                    )
                }
            }
        }
    }

    if (addDialog) AddAccountDialog(vm) { addDialog = false }
    val acc = accounts.firstOrNull { it.id == detail }
    if (acc != null) {
        @Suppress("UNUSED_VARIABLE") val tick = usage // recompose when counters change
        AccountDetail(vm, acc) { detail = null }
    }
}

private fun statusLine(a: Account): String {
    val src = when (a.source) {
        "portal" -> "Registrierung"
        "application" -> "Antrag"
        else -> "App"
    }
    val st = when {
        a.blocked -> " · gesperrt"
        a.rejected -> " · abgelehnt"
        !a.approved -> " · wartet auf Entscheidung"
        else -> ""
    }
    return src + st
}

@Composable
private fun SwitchLine(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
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
private fun AccountDetail(vm: AppViewModel, a: Account, onDismiss: () -> Unit) {
    var confirm by remember(a.id) { mutableStateOf(false) }
    var dataText by remember(a.id) { mutableStateOf(overrideText(a.dataLimitMb)) }
    var timeText by remember(a.id) { mutableStateOf(overrideText(a.timeLimitMin)) }
    val st = a.username?.let { vm.userLimitStatus(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(a.username ?: "Eintrag") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val lines = buildList {
                    add(Strings.trf("Quelle: %s", Strings.tr(statusLine(a))))
                    add(Strings.trf("Erstellt: %s", fmtDateTime(a.createdAt)))
                    a.deviceMac?.let { add(Strings.trf("Gerät: %s", it)) }
                    a.fields.forEach { (k, v) -> add("$k: $v") }
                }
                Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodyMedium)
                if (a.pending) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.setAccountApproved(a.id, true); onDismiss() }, modifier = Modifier.weight(1f)) { Text("Annehmen") }
                        OutlinedButton(onClick = { vm.rejectApplication(a.id); onDismiss() }, modifier = Modifier.weight(1f)) { Text("Ablehnen") }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Gesperrt (Blacklist)")
                        Text("Kein Zugriff – auch nicht über andere Geräte", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = a.blocked, onCheckedChange = { vm.setAccountBlocked(a.id, it) })
                }
                if (a.username != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Limits für diesen Benutzer", style = MaterialTheme.typography.titleSmall)
                    st?.let { s -> usageSummary(s)?.let { Text(it, style = MaterialTheme.typography.bodySmall) } }
                    OverrideFields(dataText, { dataText = it }, timeText, { timeText = it })
                    TextButton(onClick = { vm.resetUsage("user", a.username) }) { Text("Nutzung zurücksetzen") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val d = parseOverride(dataText)
                val t = parseOverride(timeText)
                if (d != null && t != null) vm.setAccountLimits(a.id, d, t)
                onDismiss()
            }) { Text("Speichern") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { if (confirm) { vm.deleteAccount(a.id); onDismiss() } else confirm = true }) {
                    Text(if (confirm) "Wirklich löschen?" else "Löschen", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Schließen") }
            }
        },
    )
}
