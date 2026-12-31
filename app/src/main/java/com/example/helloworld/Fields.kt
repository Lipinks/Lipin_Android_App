package com.example.helloworld

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.launch

private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

/** Every field is at least this tall, so ones side by side line up. */
internal val FIELD_HEIGHT = 62.dp

private fun nowToTheMinute(): LocalTime = SheetConfig.clock().toLocalTime().truncatedTo(ChronoUnit.MINUTES)

/** The box behind a field: soft grey while empty, soft teal once it's filled in. */
@Composable
private fun FieldTile(
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    clickLabel: String,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (filled) colors.primaryContainer else colors.surfaceVariant, label = "field")
    val ink by animateColorAsState(if (filled) colors.onPrimaryContainer else colors.onSurfaceVariant, label = "field text")
    Surface(onClick = onClick, shape = TILE_SHAPE, color = fill, contentColor = ink, modifier = modifier.semantics { contentDescription = clickLabel }) {
        content()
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
    val tick = rememberTick()
    FieldTile(
        filled = time != null,
        onClick = {
            if (time == null) {
                tick()
                onTimeChange(nowToTheMinute())
            } else {
                picking = true
            }
        },
        clickLabel = if (time == null) "$label, empty. Tap to fill in the time now" else "$label, ${time.format(TIME_FORMAT)}. Tap to change",
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.heightIn(min = FIELD_HEIGHT).padding(start = 14.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                FieldLabel(label)
                Text(
                    text = time?.format(TIME_FORMAT) ?: "Tap for now",
                    style = if (time != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    // With very large text AM/PM may need its own line; never cut it off.
                    maxLines = 2,
                )
            }
            if (time != null) {
                IconButton(
                    onClick = {
                        tick()
                        onTimeChange(null)
                    },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Clear $label",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Icon(
                    LipinIcons.Clock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(end = 10.dp).size(20.dp),
                )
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

@Composable
private fun FieldLabel(label: String) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.8f), maxLines = 2)
}

/** Two time boxes side by side, for example Lunch from / Lunch to. */
@Composable
fun TimePair(
    from: RoutineField,
    to: RoutineField,
    entry: DayEntry,
    onChange: ((DayEntry) -> DayEntry) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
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

/** A yes/no tile for the TRUE/FALSE columns. */
@Composable
fun ToggleTile(
    emoji: String,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (checked) colors.primaryContainer else colors.surfaceVariant, label = "toggle")
    val ink by animateColorAsState(if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant, label = "toggle text")
    val tick = rememberTick()
    Surface(
        checked = checked,
        onCheckedChange = {
            tick()
            onCheckedChange(it)
        },
        shape = TILE_SHAPE,
        color = fill,
        contentColor = ink,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 54.dp).padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The emoji keeps its size when text is set larger, leaving the room to the label.
            Text(emoji, fontSize = with(LocalDensity.current) { 20.dp.toSp() })
            Spacer(Modifier.width(7.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            TickCircle(checked, size = 20.dp)
        }
    }
}

/** A sand clock and the tick in its lower half, drawn in a 24 by 32 box. */
private const val HOURGLASS = "M5,3V7.5C5,12 10.2,13.4 10.2,16C10.2,18.6 5,20 5,24.5V29H19V24.5C19,20 13.8,18.6 13.8,16C13.8,13.4 19,12 19,7.5V3Z"
private const val HOURGLASS_ENDS = "M3,2.5H21M3,29.5H21"
private const val HOURGLASS_TICK = "M8.7,24.3l2.4,2.4l4.3,-4.6"

/** A checkbox shaped like a sand clock: an empty outline, or filled with a tick. [description] is only read out. */
@Composable
fun HourglassCheckbox(description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val line by animateColorAsState(if (checked) colors.primary else colors.outline, label = "sand clock")
    val fill by animateColorAsState(if (checked) colors.primary else colors.surfaceVariant, label = "sand clock fill")
    val mark by animateColorAsState(if (checked) colors.onPrimary else Color.Transparent, label = "sand clock tick")
    val (glass, ends, check) = remember { listOf(HOURGLASS, HOURGLASS_ENDS, HOURGLASS_TICK).map { PathParser().parsePathString(it).toPath() } }
    val tick = rememberTick()
    Box(
        modifier = modifier
            .size(width = 56.dp, height = FIELD_HEIGHT)
            .clip(TILE_SHAPE)
            .toggleable(checked, role = Role.Checkbox) {
                tick()
                onCheckedChange(it)
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 36.dp, height = 48.dp)) {
            fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            scale(size.width / 24f, size.height / 32f, pivot = Offset.Zero) {
                drawPath(glass, fill)
                drawPath(glass, line, style = stroke(1.6f))
                drawPath(ends, line, style = stroke(2.4f))
                drawPath(check, mark, style = stroke(2f))
            }
        }
    }
}

/** A few short choices fit on the page; more open in a list. */
private fun fitsAsChips(options: List<String>) = options.size <= 5 && options.all { it.trim().length <= 16 }

/**
 * One choice from the sheet's own dropdown list for that cell, so a new shirt added in the sheet
 * shows up here too. A short list is chips, one tap each (tap again to clear); a longer one opens
 * from the bottom. Without a list it's a plain text box.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    if (fitsAsChips(options)) {
        // What the sheet has now, even if it's no longer in the dropdown.
        val shown = options + listOfNotNull(value.takeIf { v -> v.isNotBlank() && options.none { it.trim().equals(v.trim(), ignoreCase = true) } })
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Note(label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.forEach { option ->
                    val selected = option.trim().equals(value.trim(), ignoreCase = true)
                    AppChip(option.trim(), selected, onClick = { onValueChange(if (selected) "" else option) })
                }
            }
        }
        return
    }
    ChoiceTile(label, value, options, onValueChange, Modifier.fillMaxWidth())
}

/** A field that opens its choices in a list from the bottom of the screen. */
@Composable
fun ChoiceTile(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var choosing by remember { mutableStateOf(false) }
    val filled = value.isNotBlank()
    FieldTile(
        filled = filled,
        onClick = { choosing = true },
        clickLabel = if (filled) "$label, ${value.trim()}. Tap to change" else "$label, empty. Tap to choose",
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.heightIn(min = FIELD_HEIGHT).padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                FieldLabel(label)
                Text(
                    text = value.trim().ifEmpty { "Choose" },
                    style = if (filled) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
    if (choosing) {
        OptionSheet(label, value, options, onDismiss = { choosing = false }, onPick = onValueChange)
    }
}

/** A date that opens a calendar, with × to clear it. [text] is the date as shown, or "". */
@Composable
fun DateTile(label: String, text: String, onClick: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val filled = text.isNotBlank()
    FieldTile(
        filled = filled,
        onClick = onClick,
        clickLabel = if (filled) "$label, $text. Tap to change" else "$label, empty. Tap to choose",
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.heightIn(min = FIELD_HEIGHT).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                FieldLabel(label)
                Text(
                    text = text.ifBlank { "Choose" },
                    style = if (filled) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (filled) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Default.Close, contentDescription = "Clear $label", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** The choices for one field, in a sheet your thumb can reach. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionSheet(
    title: String,
    value: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val tick = rememberTick()
    fun pick(option: String) {
        tick()
        onPick(option)
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (value.isNotBlank()) TextButton(onClick = { pick("") }) { Text("Clear") }
        }
        LazyColumn(
            modifier = Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        ) {
            items(options) { option ->
                val selected = option.trim().equals(value.trim(), ignoreCase = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(TILE_SHAPE)
                        .clickable(role = Role.RadioButton) { pick(option) }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = option.trim(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) Icon(Icons.Default.Check, contentDescription = "Chosen", tint = MaterialTheme.colorScheme.primary)
                }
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

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Note(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (optionLabels + others).forEach { item ->
                AppChip(item, MultiChoice.contains(value, item), onClick = { toggle(item) }, showBox = true)
            }
            AppChip("+ Other", selected = false, onClick = { addingOther = true })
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
            AppTextField(
                value = text,
                onValueChange = { text = it.replace(",", "") }, // a comma would split it into two values
                placeholder = "For example: Sick leave",
                singleLine = true,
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

/** A text box that looks like the other fields, with an outline only while you type in it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    prefix: String? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
) {
    val colors = MaterialTheme.colorScheme
    // The save button comes up with your first letter; keep the box in view above it.
    val view = remember { BringIntoViewRequester() }
    var typingHere by remember { mutableStateOf(false) }
    val covered = LocalCovered.current
    LaunchedEffect(typingHere, covered) {
        if (typingHere && covered > 0.dp) {
            withFrameNanos {} // once the page has its new size
            view.bringIntoView()
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = colors.onSurfaceVariant.copy(alpha = 0.8f)) } },
        prefix = prefix?.let { { Text(it, style = textStyle) } },
        singleLine = singleLine,
        minLines = minLines,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        shape = TILE_SHAPE,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = colors.surfaceVariant,
            focusedContainerColor = colors.surface,
            unfocusedBorderColor = Color.Transparent,
            unfocusedLabelColor = colors.onSurfaceVariant,
        ),
        modifier = modifier.fillMaxWidth().bringIntoViewRequester(view).onFocusChanged { typingHere = it.isFocused },
    )
}

@Composable
fun PlainTextField(label: String, value: String, onValueChange: (String) -> Unit) {
    LabelledTextField(label, value, onValueChange)
}

/** The remarks box. */
@Composable
fun RemarksField(text: String, onTextChange: (String) -> Unit) {
    LabelledTextField(RoutineField.REMARKS.label, text, onTextChange, minLines = 2)
}

/** A text box with its name above it, so the name never sits on the box's edge. */
@Composable
fun LabelledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    prefix: String? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Note(label)
        AppTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            prefix = prefix,
            singleLine = singleLine,
            minLines = minLines,
            keyboardOptions = keyboardOptions,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

/** "Lunch 45 min", shown once both times are filled. */
@Composable
fun DurationNote(label: String, from: LocalTime?, to: LocalTime?) {
    AnimatedVisibility(visible = from != null && to != null) {
        if (from == null || to == null) return@AnimatedVisibility
        var minutes = Duration.between(from, to).toMinutes().toInt()
        if (minutes < 0) minutes += 24 * 60
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp)) {
            Icon(LipinIcons.Clock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = "$label ${formatDuration(minutes)}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
