package com.example.helloworld

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val FIELD_SHAPE = RoundedCornerShape(16.dp)

private fun nowToTheMinute(): LocalTime = LocalTime.now().truncatedTo(ChronoUnit.MINUTES)

/** A card with an emoji badge and a title, holding one group of fields. */
@Composable
fun Section(emoji: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 20.sp)
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

/**
 * A time box. Tapping it while empty fills in the current time. Tapping it again opens a
 * clock to pick a different time. The × clears it.
 */
@Composable
fun TimeField(
    label: String,
    time: LocalTime?,
    onTimeChange: (LocalTime?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    val filled = time != null
    Surface(
        onClick = { if (time == null) onTimeChange(nowToTheMinute()) else picking = true },
        shape = FIELD_SHAPE,
        color = if (filled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (filled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(
                    text = time?.format(TIME_FORMAT) ?: "Tap for now",
                    style = if (filled) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.alpha(if (filled) 1f else 0.7f),
                )
            }
            if (time != null) {
                IconButton(onClick = { onTimeChange(null) }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear $label")
                }
            } else {
                Spacer(Modifier.height(48.dp))
            }
        }
    }
    if (picking && time != null) {
        TimePickerDialog(
            title = label,
            initial = time,
            onDismiss = { picking = false },
            onPick = {
                picking = false
                onTimeChange(it)
            },
        )
    }
}

/** Two time boxes side by side, for example Lunch from / Lunch to. */
@Composable
fun TimePair(
    from: RoutineField,
    to: RoutineField,
    entry: DayEntry,
    onChange: ((DayEntry) -> DayEntry) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TimeField(from.label, entry.time(from), { t -> onChange { it.withTime(from, t) } }, Modifier.weight(1f))
        TimeField(to.label, entry.time(to), { t -> onChange { it.withTime(to, t) } }, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text("OK") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(nowToTheMinute()) }) { Text("Now") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** A big yes/no tile for the TRUE/FALSE columns. */
@Composable
fun ToggleTile(
    emoji: String,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shape = FIELD_SHAPE,
        color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(emoji, fontSize = 28.sp)
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                text = if (checked) "Yes ✓" else "No",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.alpha(0.85f),
            )
        }
    }
}

/**
 * A dropdown filled from the sheet's own dropdown list for that cell, so a new shirt
 * added in the sheet shows up here too. Without a list it is a plain text box.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
) {
    if (options.isEmpty()) {
        PlainTextField(label, value, onValueChange)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = value.trim(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder = { Text("Choose…") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = FIELD_SHAPE,
            singleLine = true,
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (value.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text("Clear", color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        onValueChange("")
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.trim()) },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

/**
 * Tap chips to pick several values, like the sheet's multi-select dropdown. Values that
 * aren't in the dropdown (for example "Sick leave") are kept, and "+ Other" adds new ones.
 *
 * [onChange] gets a change to apply to the field's latest value, so quick taps in a row all count.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiChoiceField(
    label: String,
    value: String,
    options: List<String>,
    onChange: (change: (String) -> String) -> Unit,
) {
    val picked = MultiChoice.split(value)
    val optionLabels = options.map { it.trim() }.distinctBy { it.lowercase() }
    val others = picked.filter { pick -> optionLabels.none { it.equals(pick, ignoreCase = true) } }
    var addingOther by remember { mutableStateOf(false) }

    fun toggle(item: String) = onChange { current -> MultiChoice.toggle(current, item, options) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (optionLabels + others).forEach { item ->
                val selected = MultiChoice.contains(value, item)
                FilterChip(
                    selected = selected,
                    onClick = { toggle(item) },
                    label = { Text(item) },
                    // Always the same size, ticked or not, so ticking one never moves the chips
                    // after it (which made the next tap land on a different chip).
                    leadingIcon = {
                        if (selected) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
                        } else {
                            Box(
                                Modifier
                                    .size(FilterChipDefaults.IconSize)
                                    .padding(2.dp)
                                    .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                            )
                        }
                    },
                )
            }
            AssistChip(onClick = { addingOther = true }, label = { Text("+ Other") })
        }
    }

    if (addingOther) {
        AddOtherDialog(
            title = "Add to $label",
            onDismiss = { addingOther = false },
            onAdd = { text ->
                addingOther = false
                val item = text.trim()
                if (item.isNotEmpty()) onChange { current -> if (MultiChoice.contains(current, item)) current else MultiChoice.toggle(current, item, options) }
            },
        )
    }
}

@Composable
private fun AddOtherDialog(title: String, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.replace(",", "") }, // a comma would split it into two values
                placeholder = { Text("For example: Sick leave") },
                singleLine = true,
                shape = FIELD_SHAPE,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text) }, enabled = text.isNotBlank()) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun PlainTextField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        shape = FIELD_SHAPE,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The remarks box. */
@Composable
fun RemarksField(text: String, onTextChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onTextChange,
        label = { Text(RoutineField.REMARKS.label) },
        minLines = 2,
        shape = FIELD_SHAPE,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** "⏱ Lunch: 45 min", shown once both times are filled. */
@Composable
fun DurationNote(label: String, from: LocalTime?, to: LocalTime?) {
    if (from == null || to == null) return
    var minutes = Duration.between(from, to).toMinutes()
    if (minutes < 0) minutes += 24 * 60
    val text = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${"%02d".format(minutes % 60)} min"
    Text(
        text = "⏱ $label: $text",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}
