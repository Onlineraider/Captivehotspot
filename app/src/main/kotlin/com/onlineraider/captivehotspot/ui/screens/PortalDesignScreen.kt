package com.onlineraider.captivehotspot.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onlineraider.captivehotspot.data.PortalColor
import com.onlineraider.captivehotspot.data.PortalMode
import com.onlineraider.captivehotspot.ui.AppViewModel
import com.onlineraider.captivehotspot.ui.DesignDraft
import java.text.DateFormat
import java.util.Date

private val HTML_TYPES = arrayOf("text/html", "text/plain", "application/xhtml+xml", "application/octet-stream")
private val ZIP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
private val ALL_TYPES = arrayOf("text/html", "application/zip", "application/x-zip-compressed", "application/octet-stream", "text/plain")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PortalDesignScreen(vm: AppViewModel, onPreview: (DesignDraft) -> Unit, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var mode by rememberSaveable { mutableStateOf(settings.mode) }
    var title by rememberSaveable { mutableStateOf(settings.title) }
    var greeting by rememberSaveable { mutableStateOf(settings.greeting) }
    var color by rememberSaveable { mutableStateOf(settings.color) }
    var codeRequired by rememberSaveable { mutableStateOf(settings.codeRequired) }
    var code by rememberSaveable { mutableStateOf(settings.accessCode) }
    var codeError by rememberSaveable { mutableStateOf(false) }
    var modeMenu by remember { mutableStateOf(false) }
    var splitMenu by remember { mutableStateOf(false) }

    fun draft() = DesignDraft(mode, title, greeting, color, codeRequired, code)

    val pickAny = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importSite) }

    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ExposedDropdownMenuBox(expanded = modeMenu, onExpandedChange = { modeMenu = it }) {
            OutlinedTextField(
                value = if (mode == PortalMode.DEFAULT) "Default" else "Custom Website",
                onValueChange = {},
                readOnly = true,
                label = { Text("Captive-Portal-Website") },
                leadingIcon = { Icon(Icons.Rounded.Wifi, null) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modeMenu) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                DropdownMenuItem(text = { Text("Default") }, onClick = { mode = PortalMode.DEFAULT; modeMenu = false })
                DropdownMenuItem(text = { Text("Custom Website") }, onClick = { mode = PortalMode.CUSTOM; modeMenu = false })
            }
        }

        if (mode == PortalMode.DEFAULT) {
            OutlinedTextField(
                value = title, onValueChange = { title = it }, label = { Text("Portal-Titel") },
                supportingText = { Text("z. B. „Willkommen im Café-WLAN“") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = greeting, onValueChange = { greeting = it }, label = { Text("Begrüßungstext") },
                supportingText = { Text("Wird auf der Portal-Seite angezeigt") },
                minLines = 1, maxLines = 4, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
            val colors = PortalColor.entries
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
            ) {
                colors.forEachIndexed { i, c ->
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) 8.dp else 4.dp, bottomStart = if (i == 0) 8.dp else 4.dp,
                        topEnd = if (i == colors.lastIndex) 8.dp else 4.dp, bottomEnd = if (i == colors.lastIndex) 8.dp else 4.dp,
                    )
                    FilterChip(
                        selected = color == c,
                        onClick = { color = c },
                        label = { Text(c.label) },
                        leadingIcon = if (color == c) { { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                        shape = shape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }
            }
        } else {
            // Custom website: pick an HTML file or a ZIP.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Box {
                    SplitButtonLayout(
                        leadingButton = {
                            SplitButtonDefaults.LeadingButton(
                                onClick = { pickAny.launch(ALL_TYPES) },
                                modifier = Modifier.heightIn(min = SplitButtonDefaults.MediumContainerHeight),
                                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(SplitButtonDefaults.MediumContainerHeight),
                            ) {
                                Icon(Icons.Rounded.AddBox, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                                Spacer(Modifier.size(8.dp))
                                Text("Auswählen")
                            }
                        },
                        trailingButton = {
                            SplitButtonDefaults.TrailingButton(
                                checked = splitMenu,
                                onCheckedChange = { splitMenu = it },
                                modifier = Modifier.heightIn(min = SplitButtonDefaults.MediumContainerHeight),
                                contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(SplitButtonDefaults.MediumContainerHeight),
                            ) {
                                val rotation by animateFloatAsState(if (splitMenu) 180f else 0f, label = "arrow")
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown, "Mehr Optionen",
                                    Modifier.size(SplitButtonDefaults.TrailingIconSize).graphicsLayer { rotationZ = rotation },
                                )
                            }
                        },
                    )
                    DropdownMenu(expanded = splitMenu, onDismissRequest = { splitMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("HTML-Datei auswählen") },
                            leadingIcon = { Icon(Icons.Rounded.Code, null) },
                            onClick = { splitMenu = false; pickAny.launch(HTML_TYPES) },
                        )
                        DropdownMenuItem(
                            text = { Text("ZIP-Archiv auswählen") },
                            leadingIcon = { Icon(Icons.Rounded.FolderZip, null) },
                            onClick = { splitMenu = false; pickAny.launch(ZIP_TYPES) },
                        )
                        DropdownMenuItem(
                            text = { Text("Beispielvorlage teilen") },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = {
                                splitMenu = false
                                val sample = runCatching {
                                    context.assets.open("sample-portal.html").bufferedReader().use { it.readText() }
                                }.getOrDefault("")
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Captive-Portal-Vorlage (index.html)")
                                    putExtra(Intent.EXTRA_TEXT, sample)
                                }
                                context.startActivity(Intent.createChooser(send, "Vorlage teilen"))
                            },
                        )
                    }
                }
            }
            if (settings.customSiteName != null) {
                val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(settings.customSiteName!!, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${settings.customSiteBytes / 1024} KB · importiert ${df.format(Date(settings.customSiteImportedAt))}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = vm::removeSite) { Icon(Icons.Rounded.Delete, "Entfernen") }
                }
            } else {
                Text(
                    "Noch keine Seite ausgewählt. Wähle eine index.html oder ein ZIP mit index.html.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Deine Seite meldet Clients über /api/login, /api/register und /api/status an (siehe docs/AUTHENTICATION.md).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Zugangscode erforderlich", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = codeRequired, onCheckedChange = { codeRequired = it; if (!it) codeError = false })
        }
        OutlinedTextField(
            value = code, onValueChange = { code = it; codeError = false }, label = { Text("Zugangscode") },
            enabled = codeRequired, isError = codeError, singleLine = true,
            supportingText = { Text(if (codeError) "Mindestens 4 Zeichen erforderlich" else "Wird Clients vor dem Login abgefragt") },
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            OutlinedButton(
                onClick = { onPreview(draft()) },
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 8.dp, bottomEnd = 8.dp),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) { Text("Vorschau") }
            Button(
                onClick = {
                    val err = vm.saveDesign(draft())
                    codeError = err == "code"
                },
                shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 28.dp, bottomEnd = 28.dp),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) { Text("Speichern") }
        }
    }
}
