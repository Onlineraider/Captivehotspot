package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.Voucher
import com.onlineraider.captivehotspot.data.RedeemResult
import com.onlineraider.captivehotspot.data.VoucherCodes
import com.onlineraider.captivehotspot.data.VoucherPlan
import com.onlineraider.captivehotspot.data.VoucherState
import com.onlineraider.captivehotspot.data.walledHosts
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ChoiceRow
import com.onlineraider.captivehotspot.ui.components.DetailSheet
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.SectionHeader
import com.onlineraider.captivehotspot.ui.components.SheetHeader
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.UnitField
import com.onlineraider.captivehotspot.ui.components.UsageMeter
import com.onlineraider.captivehotspot.ui.components.stackedShape
import java.text.DateFormat
import java.util.Date

private fun mbText(mb: Long) = if (mb <= 0) Strings.tr("unbegrenzt") else if (mb >= 1024 && mb % 1024 == 0L) "${mb / 1024} GB" else "$mb MB"
private fun minText(m: Long) = if (m <= 0) Strings.tr("unbegrenzt") else if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
private fun bytesText(b: Long): String {
    val u = listOf("B", "KB", "MB", "GB", "TB"); var x = b.toDouble(); var i = 0
    while (x >= 1024 && i < 4) { x /= 1024; i++ }
    return (if (i == 0) "${b}" else "%.1f".format(x)) + " " + u[i]
}
private fun dateText(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

private fun stateLabel(s: VoucherState) = Strings.tr(
    when (s) {
        VoucherState.UNUSED -> "Unbenutzt"
        VoucherState.ACTIVE -> "Aktiv"
        VoucherState.EXPIRED -> "Abgelaufen"
        VoucherState.USED_UP -> "Aufgebraucht"
        VoucherState.REVOKED -> "Gesperrt"
    },
)

private fun stateIcon(s: VoucherState) = when (s) {
    VoucherState.UNUSED -> Icons.Rounded.ConfirmationNumber
    VoucherState.ACTIVE -> Icons.Rounded.CheckCircle
    VoucherState.EXPIRED -> Icons.Rounded.Timer
    VoucherState.USED_UP -> Icons.Rounded.HourglassTop
    VoucherState.REVOKED -> Icons.Rounded.Block
}

private fun planLine(v: Voucher) = buildString {
    append(mbText(v.dataMb)); append(" · "); append(minText(v.timeMin))
    if (v.validityHours > 0) append(" · ${v.validityHours} h")
    if (v.maxDevices > 1) append(" · ${v.maxDevices} " + Strings.tr("Geräte"))
}

@Composable
fun VouchersScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val all by vm.vouchers.collectAsStateWithLifecycle()
    val adminErr by vm.adminError.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    var create by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<List<Voucher>?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var confirmKey by remember { mutableStateOf<String?>(null) }
    var importKey by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(0) }
    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        android.widget.Toast.makeText(ctx, Strings.tr("Kopiert"), android.widget.Toast.LENGTH_SHORT).show()
    }

    val now = System.currentTimeMillis()
    val sorted = remember(all) { all.sortedByDescending { it.createdAt } }
    val filtered = sorted.filter {
        when (filter) {
            1 -> it.state(now) == VoucherState.ACTIVE
            2 -> it.state(now) == VoucherState.UNUSED
            3 -> it.source == "signed"
            else -> true
        }
    }
    val shown = if (showAll) filtered else filtered.take(30)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = if (s.vouchersEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (s.vouchersEnabled) "Voucher an" else "Voucher aus", style = MaterialTheme.typography.headlineMedium)
                Text(
                    Strings.trf(
                        "%d aktiv · %d unbenutzt · %d gesamt",
                        all.count { it.state(now) == VoucherState.ACTIVE }, all.count { it.state(now) == VoucherState.UNUSED }, all.size,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = { create = true }, modifier = Modifier.fillMaxWidth()) { Text("Codes erstellen") }
                FilledTonalButton(onClick = { check = true }, modifier = Modifier.fillMaxWidth()) { Text("Code prüfen") }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "Voucher-Codes annehmen", "Gäste geben auf der Portalseite einen Code ein",
                Icons.Rounded.ConfirmationNumber, stackedShape(0, 1),
            ) { Switch(checked = s.vouchersEnabled, onCheckedChange = vm::setVouchersEnabled) }
        }

        SectionHeader("Codes")
        if (sorted.isNotEmpty()) {
            ChoiceRow(listOf(Strings.tr("Alle"), Strings.tr("Aktiv"), Strings.tr("Unbenutzt"), Strings.tr("Offline")), filter, { filter = it; showAll = false })
        }
        if (sorted.isEmpty()) {
            Caption("Noch keine Codes. Erstelle welche hier oder über die API.", inset = 4.dp)
        } else if (filtered.isEmpty()) {
            Caption("Keine Codes in dieser Ansicht.", inset = 4.dp)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                shown.forEachIndexed { i, v ->
                    val st = v.state(now)
                    ListRow(
                        VoucherCodes.display(v.code),
                        stateLabel(st) + (if (v.source == "signed") " · " + Strings.tr("Offline-Code") else "") + " · " + planLine(v) + (if (v.note.isNotBlank()) " · ${v.note}" else ""),
                        stateIcon(st), stackedShape(i, shown.size), dimmed = st != VoucherState.ACTIVE && st != VoucherState.UNUSED,
                        onClick = { detail = v.code },
                    )
                }
            }
            if (filtered.size > shown.size) TextButton(onClick = { showAll = true }) { Text(Strings.trf("Alle %d anzeigen", filtered.size)) }
        }

        SectionHeader("Verkauf")
        OutlinedTextField(
            value = s.shopUrl, onValueChange = vm::setShopUrl, singleLine = true,
            label = { Text("Link zum Shop (optional)") }, placeholder = { Text("https://…") },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        )
        Caption("Wird auf der Portalseite als „Code kaufen“ angezeigt. Mit aktiviertem Walled Garden ist er schon vor dem Login erreichbar.", inset = 4.dp)

        SectionHeader("Walled Garden")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "Seiten vor dem Login freigeben", "Gäste erreichen diese Domains schon ohne Code, zum Beispiel deinen Shop",
                Icons.Rounded.ConfirmationNumber, stackedShape(0, 1),
            ) { Switch(checked = s.walledEnabled, onCheckedChange = vm::setWalled) }
        }
        if (s.walledEnabled) {
            OutlinedTextField(
                value = s.walledDomains, onValueChange = vm::setWalledDomains, minLines = 3, maxLines = 8,
                label = { Text("Erlaubte Domains (eine pro Zeile)") }, placeholder = { Text("shop.example.com") },
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { vm.addWalledDomains(listOf("stripe.com", "stripe.network", "stripecdn.com")) }) { Text("+ Stripe") }
                FilledTonalButton(onClick = { vm.addWalledDomains(listOf("paypal.com", "paypalobjects.com")) }) { Text("+ PayPal") }
            }
            val hosts = s.walledHosts()
            Caption(
                if (hosts.isEmpty()) "Noch keine gültige Domain." else Strings.trf("Aktiv: %s", hosts.joinToString(", ")),
                inset = 4.dp,
            )
            Caption(
                "Subdomains sind eingeschlossen, der Shop-Link wird automatisch freigegeben. Zahlungsanbieter laden Skripte von weiteren Domains nach: fehlt eine, hängt die Bezahlseite. Nur IPv4, und nur wenn der Gast das DNS des Hotspots nutzt.",
                inset = 4.dp,
            )
        }

        SectionHeader("Signierte Codes (offline)")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "Signierte Codes annehmen", "Dein Backend erstellt Codes mit dem Schlüssel unten, das Handy prüft sie ohne Verbindung",
                Icons.Rounded.Key, stackedShape(0, 2),
            ) { Switch(checked = s.acceptSignedCodes, onCheckedChange = vm::setAcceptSigned) }
            ListRow(
                "Backend-Schlüssel", s.voucherSecret.take(8) + "…" + s.voucherSecret.takeLast(4) + " · " + Strings.tr("Antippen zum Kopieren"),
                Icons.Rounded.Key, stackedShape(1, 2), onClick = { copy(s.voucherSecret) },
            ) { Row { TextButton(onClick = { importKey = "secret" }) { Text("Import") }; TextButton(onClick = { confirmKey = "secret" }) { Text("Neu") } } }
        }

        SectionHeader("API fürs Backend")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "API einschalten", if (adminErr != null) adminErr.orEmpty() else Strings.trf("Port %d · läuft nur, solange das Portal läuft", s.adminApiPort),
                Icons.Rounded.ConfirmationNumber, stackedShape(0, 2),
            ) { Switch(checked = s.adminApiEnabled, onCheckedChange = vm::setAdminApi) }
            ListRow(
                "API-Schlüssel", s.adminApiKey.take(8) + "…" + s.adminApiKey.takeLast(4) + " · " + Strings.tr("Antippen zum Kopieren"),
                Icons.Rounded.Key, stackedShape(1, 2), onClick = { copy(s.adminApiKey) },
            ) { Row { TextButton(onClick = { importKey = "api" }) { Text("Import") }; TextButton(onClick = { confirmKey = "api" }) { Text("Neu") } } }
        }
        var portText by remember(s.adminApiPort) { mutableStateOf(s.adminApiPort.toString()) }
        UnitField(
            portText, { portText = it; it.toIntOrNull()?.takeIf { p -> p in 1024..65535 }?.let(vm::setAdminPort) },
            "API-Port", "", "8787", isError = portText.toIntOrNull()?.let { it !in 1024..65535 } ?: true,
        )
        Caption(
            "Das Handy ist von außen meist nicht erreichbar. Nutze einen Tunnel oder ein VPN (z. B. Tailscale oder Cloudflare Tunnel) und gib den Port nie als unverschlüsseltes HTTP ins Internet frei. Gäste im Hotspot kommen nicht an die API. Beschreibung: docs/PAID_HOTSPOT.md",
            inset = 4.dp,
        )
    }

    if (create) CreateDialog(
        onDismiss = { create = false },
        onCreate = { plan, count, note -> create = false; created = vm.createVouchers(plan, count, note) },
    )
    created?.let { list ->
        val text = list.joinToString("\n") { VoucherCodes.display(it.code) }
        AlertDialog(
            onDismissRequest = { created = null },
            title = { Text(Strings.trf("%d Codes erstellt", list.size)) },
            text = { SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = { TextButton(onClick = { copy(text); created = null }) { Text("Kopieren") } },
            dismissButton = { TextButton(onClick = { created = null }) { Text("Schließen") } },
        )
    }
    if (check) CheckDialog(vm, all, onDismiss = { check = false }, onOpen = { check = false; detail = it })
    importKey?.let { which ->
        var text by remember(which) { mutableStateOf("") }
        var bad by remember(which) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { importKey = null },
            title = { Text(if (which == "secret") "Backend-Schlüssel importieren" else "API-Schlüssel importieren") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (which == "secret") "Füge den vorhandenen Schlüssel deines Backends ein (64 Hex-Zeichen). Damit bleiben schon verkaufte, noch nicht eingelöste signierte Codes gültig."
                        else "Füge den vorhandenen API-Schlüssel ein (cph_…).",
                    )
                    OutlinedTextField(
                        value = text, onValueChange = { text = it; bad = false }, isError = bad, singleLine = true,
                        label = { Text("Schlüssel") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                    )
                    if (bad) Text("Ungültiger Schlüssel.", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { clipboard.getText()?.text?.let { text = it; bad = false } }) { Text("Aus Zwischenablage einfügen") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = if (which == "secret") vm.importVoucherSecret(text) else vm.importAdminKey(text)
                    if (ok) importKey = null else bad = true
                }) { Text("Importieren") }
            },
            dismissButton = { TextButton(onClick = { importKey = null }) { Text("Abbrechen") } },
        )
    }
    confirmKey?.let { which ->
        AlertDialog(
            onDismissRequest = { confirmKey = null },
            title = { Text("Neuen Schlüssel erzeugen?") },
            text = {
                Text(
                    if (which == "secret") "Alle noch nicht eingelösten signierten Codes, die dein Backend mit dem alten Schlüssel erstellt hat, werden ungültig. Trage den neuen Schlüssel im Backend ein."
                    else "Das Backend braucht danach den neuen API-Schlüssel.",
                )
            },
            confirmButton = { TextButton(onClick = { if (which == "secret") vm.newVoucherSecret() else vm.newAdminKey(); confirmKey = null }) { Text("Erzeugen") } },
            dismissButton = { TextButton(onClick = { confirmKey = null }) { Text("Abbrechen") } },
        )
    }
    detail?.let { code ->
        val v = all.firstOrNull { it.code == code }
        if (v == null) detail = null else VoucherSheet(vm, v, onCopy = ::copy) { detail = null }
    }
}

@Composable
private fun CheckDialog(vm: AppViewModel, all: List<Voucher>, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<RedeemResult?>(null) }
    val now = System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Code prüfen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it; result = null }, singleLine = true,
                    label = { Text("Code") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { clipboard.getText()?.text?.let { text = it; result = vm.checkVoucher(it) } }) { Text("Einfügen") }
                    Button(onClick = { result = vm.checkVoucher(text) }, enabled = text.isNotBlank()) { Text("Prüfen") }
                }
                when (val r = result) {
                    null -> Caption("Der Code wird nur geprüft, nicht eingelöst.", inset = 0.dp)
                    is RedeemResult.Fail -> Text(Strings.tr(r.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                    is RedeemResult.Ok -> {
                        val v = r.voucher
                        val stored = all.any { it.code == v.code }
                        Text(Strings.tr("Gültig"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                        Text(planLine(v))
                        Text(
                            Strings.tr(
                                when {
                                    v.source == "signed" && !stored -> "Offline-Code, noch nicht eingelöst"
                                    v.redeemedAt == 0L -> "Noch nicht eingelöst"
                                    else -> "Bereits in Benutzung"
                                },
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (v.redeemedAt == 0L && v.redeemBy > 0) Text(Strings.tr("Einlösbar bis") + ": " + dateText(v.redeemBy))
                        if (v.expiresAt > 0) Text(Strings.tr("Gültig bis") + ": " + dateText(v.expiresAt))
                        if (v.redeemedAt > 0) Text(Strings.tr("Geräte") + ": ${v.devices.size} / ${v.maxDevices}")
                        if (v.devices.size >= v.maxDevices && v.redeemedAt > 0) Text(Strings.tr("Alle Geräteplätze sind belegt."), color = MaterialTheme.colorScheme.error)
                        if (v.dataMb > 0 && v.redeemedAt > 0) Text(Strings.tr("Datenvolumen") + ": " + bytesText(v.usedBytes) + " / " + mbText(v.dataMb))
                        if (v.timeMin > 0 && v.redeemedAt > 0) Text(Strings.tr("Online-Zeit") + ": " + minText(v.usedSeconds / 60) + " / " + minText(v.timeMin))
                        if (stored) TextButton(onClick = { onOpen(v.code) }) { Text("Details öffnen") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
    )
}

@Composable
private fun CreateDialog(onDismiss: () -> Unit, onCreate: (VoucherPlan, Int, String) -> Unit) {
    var count by remember { mutableStateOf("1") }
    var data by remember { mutableStateOf("1024") }
    var time by remember { mutableStateOf("") }
    var validity by remember { mutableStateOf("24") }
    var devices by remember { mutableStateOf("1") }
    var note by remember { mutableStateOf("") }
    val c = count.toIntOrNull() ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Codes erstellen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UnitField(count, { count = it }, "Anzahl", "", "1", isError = c !in 1..500)
                UnitField(data, { data = it }, "Datenvolumen", "MB", "unbegrenzt")
                UnitField(time, { time = it }, "Online-Zeit", "min", "unbegrenzt")
                UnitField(validity, { validity = it }, "Gültig nach erster Nutzung", "h", "unbegrenzt")
                UnitField(devices, { devices = it }, "Geräte pro Code", "", "1")
                OutlinedTextField(
                    value = note, onValueChange = { note = it.take(80) }, singleLine = true, label = { Text("Notiz (optional)") },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                )
                Caption("Leere Felder bedeuten „unbegrenzt“. Das Kontingent gilt für den ganzen Code, auch bei mehreren Geräten.", inset = 4.dp)
            }
        },
        confirmButton = {
            TextButton(
                enabled = c in 1..500,
                onClick = {
                    onCreate(
                        VoucherPlan(data.toLongOrNull() ?: 0, time.toLongOrNull() ?: 0, validity.toIntOrNull() ?: 0, (devices.toIntOrNull() ?: 1).coerceIn(1, 255)),
                        c, note,
                    )
                },
            ) { Text("Erstellen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun VoucherSheet(vm: AppViewModel, v: Voucher, onCopy: (String) -> Unit, onDismiss: () -> Unit) {
    val now = System.currentTimeMillis()
    val st = v.state(now)
    var confirmDelete by remember(v.code) { mutableStateOf(false) }
    DetailSheet(onDismiss) {
        SheetHeader(stateIcon(st), VoucherCodes.display(v.code), stateLabel(st) + " · " + planLine(v))
        if (v.dataMb > 0) UsageMeter(
            Strings.tr("Datenvolumen"), bytesText(v.usedBytes), mbText(v.dataMb),
            (v.usedBytes.toFloat() / v.dataBytes).coerceIn(0f, 1f), v.usedBytes >= v.dataBytes,
        )
        if (v.timeMin > 0) UsageMeter(
            Strings.tr("Online-Zeit"), minText(v.usedSeconds / 60), minText(v.timeMin),
            (v.usedSeconds.toFloat() / v.timeSeconds).coerceIn(0f, 1f), v.usedSeconds >= v.timeSeconds,
        )
        val lines = buildList {
            add(Strings.tr(if (v.source == "signed") "Offline-Code, bei Einlösung angelegt" else "Erstellt") + ": " + dateText(v.createdAt))
            if (v.redeemedAt > 0) add(Strings.tr("Eingelöst") + ": " + dateText(v.redeemedAt))
            if (v.expiresAt > 0) add(Strings.tr("Gültig bis") + ": " + dateText(v.expiresAt))
            if (v.redeemedAt == 0L && v.redeemBy > 0) add(Strings.tr("Einlösbar bis") + ": " + dateText(v.redeemBy))
            add(Strings.tr("Geräte") + ": ${v.devices.size} / ${v.maxDevices}")
            if (v.note.isNotBlank()) add(Strings.tr("Notiz") + ": " + v.note)
            if (v.ref.isNotBlank()) add("Ref: " + v.ref)
        }
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onCopy(VoucherCodes.display(v.code)) }, modifier = Modifier.weight(1f)) { Text("Kopieren") }
            if (v.revoked) OutlinedButton(onClick = { vm.revokeVoucher(v.code, false) }, modifier = Modifier.weight(1f)) { Text("Entsperren") }
            else OutlinedButton(onClick = { vm.revokeVoucher(v.code, true) }, modifier = Modifier.weight(1f)) { Text("Sperren") }
        }
        TextButton(onClick = { confirmDelete = true }) { Text("Löschen") }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Code löschen?") },
            text = { Text("Verbundene Geräte verlieren den Zugang. Ein gelöschter Code kann nicht wiederhergestellt werden.") },
            confirmButton = { TextButton(onClick = { vm.deleteVoucher(v.code); confirmDelete = false; onDismiss() }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}
