package com.onlineraider.captivehotspot.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Connected single-select chip group (3dp gaps, 4dp inner corners, 8dp outer corners). */
@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        options.forEachIndexed { i, o ->
            val first = i == 0
            val last = i == options.lastIndex
            val shape = RoundedCornerShape(
                topStart = if (first) 8.dp else 4.dp, bottomStart = if (first) 8.dp else 4.dp,
                topEnd = if (last) 8.dp else 4.dp, bottomEnd = if (last) 8.dp else 4.dp,
            )
            val sel = o == selected
            FilterChip(
                selected = sel,
                onClick = { onSelect(o) },
                label = { Text(label(o)) },
                leadingIcon = if (sel) { { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                shape = shape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            )
        }
    }
}

@Composable
fun NumberField(value: String, onChange: (String) -> Unit, label: String, support: String, modifier: Modifier = Modifier, isError: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter { c -> c.isDigit() }.take(8)) },
        label = { Text(label) },
        supportingText = { Text(support) },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Data/time override inputs side by side: empty = standard, 0 = unlimited. */
@Composable
fun OverrideFields(dataText: String, onData: (String) -> Unit, timeText: String, onTime: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            UnitField(dataText, onData, "Daten", "MB", "Standard", Modifier.weight(1f))
            UnitField(timeText, onTime, "Zeit", "Min.", "Standard", Modifier.weight(1f))
        }
        Caption("Leer = Standard · 0 = unbegrenzt", inset = 4.dp)
    }
}

fun overrideText(v: Int): String = if (v < 0) "" else v.toString()
