package com.onlineraider.captivehotspot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.components.Caption
import com.onlineraider.captivehotspot.ui.components.ListRow
import com.onlineraider.captivehotspot.ui.components.Text
import com.onlineraider.captivehotspot.ui.components.stackedShape
import com.onlineraider.captivehotspot.update.UpdatePhase

@Composable
fun UpdateScreen(vm: AppViewModel, modifier: Modifier = Modifier) {
    val u by vm.updateUi.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val available = u.phase == UpdatePhase.AVAILABLE || (u.phase == UpdatePhase.ERROR && u.latest != null)
    val working = u.phase == UpdatePhase.CHECKING || u.phase == UpdatePhase.DOWNLOADING || u.phase == UpdatePhase.INSTALLING

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = when {
                u.phase == UpdatePhase.ERROR -> MaterialTheme.colorScheme.errorContainer
                available -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (u.phase) {
                        UpdatePhase.AVAILABLE -> Strings.trf("Version %s verfügbar", u.latest?.versionName ?: "")
                        UpdatePhase.CHECKING -> "Suche nach Updates …"
                        UpdatePhase.DOWNLOADING -> "Lade herunter …"
                        UpdatePhase.INSTALLING -> "Installiere …"
                        UpdatePhase.UP_TO_DATE -> "Aktuell"
                        UpdatePhase.ERROR -> "Update fehlgeschlagen"
                        UpdatePhase.IDLE -> Strings.trf("Version %s", vm.currentVersion.first)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    when (u.phase) {
                        UpdatePhase.ERROR -> u.error.orEmpty()
                        UpdatePhase.UP_TO_DATE -> Strings.trf("Du nutzt die neueste Version (%s).", vm.currentVersion.first)
                        UpdatePhase.INSTALLING -> "Das Portal wird beendet, die App startet danach von selbst neu."
                        else -> Strings.trf("Installiert: Version %s (Build %d)", vm.currentVersion.first, vm.currentVersion.second)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (u.phase == UpdatePhase.DOWNLOADING) LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
                if (u.phase == UpdatePhase.INSTALLING) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (available) {
                    Button(onClick = vm::installUpdate, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                        Text(if (u.phase == UpdatePhase.ERROR) "Erneut versuchen" else "Herunterladen & installieren")
                    }
                }
                OutlinedButton(onClick = vm::checkUpdate, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                    Text("Nach Updates suchen")
                }
            }
        }

        u.latest?.takeIf { available && it.notes.isNotBlank() }?.let {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Neu in dieser Version", style = MaterialTheme.typography.titleSmall)
                    Text(it.notes.take(800), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ListRow(
                "Automatisch suchen", "Beim Öffnen der App, höchstens einmal am Tag",
                Icons.Rounded.SystemUpdate, stackedShape(0, 1),
            ) { Switch(checked = s.autoUpdateCheck, onCheckedChange = vm::setAutoUpdateCheck) }
        }
        Caption(
            "Updates kommen aus den GitHub-Releases von Onlineraider/Captivehotspot und werden mit Root installiert. " +
                "Android installiert nur Updates, die mit demselben Schlüssel signiert sind wie die laufende App – " +
                "wechselst du zwischen Debug- und Release-Build, muss einmal neu installiert werden.",
            inset = 4.dp,
        )
    }
}
