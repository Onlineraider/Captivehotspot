package com.onlineraider.captivehotspot.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.Account
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.EmptyState
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.stackedShape

@Composable
fun AccountsScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var addDialog by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SwitchLine("Benutzerkonten aktivieren", "Clients können sich mit Benutzername und Passwort anmelden", settings.accountsEnabled, vm::setAccountsEnabled)
        SwitchLine("Registrierung über Portal erlauben", "Clients (bzw. deine eigene Seite) dürfen über /api/register Daten und Zugangsdaten speichern", settings.selfRegistration, vm::setSelfRegistration)
        SwitchLine("Registrierungen automatisch freigeben", "Aus: Du gibst jeden Eintrag hier manuell frei", settings.autoApproveRegistrations, vm::setAutoApprove)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { addDialog = true },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) { Text("Konto anlegen") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_SUBJECT, "Captive-Portal Zugangsdaten")
                        putExtra(Intent.EXTRA_TEXT, vm.accountsCsv(accounts))
                    }
                    context.startActivity(Intent.createChooser(send, "CSV exportieren"))
                },
                enabled = accounts.isNotEmpty(),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) { Text("Exportieren (CSV)") }
        }

        if (accounts.isEmpty()) {
            EmptyState("Noch keine Einträge", "Lege Konten an oder erlaube die Registrierung über das Portal.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                accounts.sortedByDescending { it.createdAt }.forEachIndexed { i, a ->
                    ListRow(
                        headline = a.username ?: a.fields["email"] ?: a.fields.values.firstOrNull() ?: "Eintrag",
                        supporting = (if (a.source == "portal") "Portal" else "App") + if (a.approved) "" else " · wartet auf Freigabe",
                        icon = if (a.source == "portal") Icons.Rounded.PersonAdd else Icons.Rounded.Key,
                        shape = stackedShape(i, accounts.size),
                        onClick = { detail = a.id },
                        trailing = { Switch(checked = a.approved, onCheckedChange = { vm.setAccountApproved(a.id, it) }) },
                    )
                }
            }
        }
    }

    if (addDialog) AddAccountDialog(vm) { addDialog = false }
    val acc = accounts.firstOrNull { it.id == detail }
    if (acc != null) AccountDetail(acc, onDelete = { vm.deleteAccount(acc.id); detail = null }) { detail = null }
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
private fun AccountDetail(a: Account, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(a.username ?: "Eintrag") },
        text = {
            val lines = buildList {
                add("Quelle: ${if (a.source == "portal") "Portal-Registrierung" else "App"}")
                a.deviceMac?.let { add("Gerät: $it") }
                a.fields.forEach { (k, v) -> add("$k: $v") }
            }
            Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodyMedium)
        },
        confirmButton = {
            TextButton(onClick = { if (confirm) onDelete() else confirm = true }) {
                Text(if (confirm) "Wirklich löschen?" else "Löschen", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
    )
}
