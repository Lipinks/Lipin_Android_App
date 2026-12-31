package com.example.helloworld

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PURCHASE_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** The first day you can pick as a purchase date. */
private val FIRST_PURCHASE = LocalDate.of(2010, 1, 1)

/**
 * The form for a new piece of clothing, or for changing one: its photo, what it is, and every
 * detail in the Outfit Tracker tab. [listed] are the names in the sheet's dropdown lists.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClothesEditor(draft: ClothesDraft, wardrobe: WardrobeViewModel, listed: Map<GarmentKind, List<String>>) {
    val garments = wardrobe.garments.orEmpty()
    val onChange = wardrobe::updateDraft
    var discarding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) wardrobe.pickPhoto(uri)
    }
    BackHandler(enabled = draft.isDirty) { discarding = true }

    @Composable
    fun DetailField(
        detail: Detail,
        label: String,
        modifier: Modifier = Modifier,
        placeholder: String? = null,
        showChoices: Boolean = false,
        keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    ) = SuggestField(
        label = label,
        value = draft.detail(detail),
        suggestions = remember(garments, draft.kind) { DetailSuggestions.of(garments, draft.kind, detail) },
        onChange = { text -> onChange { it.with(detail, text) } },
        modifier = modifier,
        placeholder = placeholder,
        showChoices = showChoices,
        // The keyboard's key goes to the next box, and closes it at the last one.
        keyboard = keyboard.copy(imeAction = if (detail == Detail.CONDITION) ImeAction.Done else ImeAction.Next),
    )

    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader(
            title = if (draft.isNew) "Add clothes" else draft.original?.name?.ifBlank { null } ?: "Name this photo",
            subtitle = draft.original?.let { wornSummary(it, wardrobe) },
            leading = {
                HeaderButton(Icons.Default.Close, "Close without saving", { if (draft.isDirty) discarding = true else wardrobe.closeDraft() })
            },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SCREEN_SIDE, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PhotoPicker(draft, wardrobe) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GarmentKind.entries.forEach { kind ->
                            AppChip(
                                text = "${kind.emoji} ${kind.label}",
                                selected = draft.kind == kind,
                                // A name belongs to one kind's list, so another kind needs its own.
                                onClick = { onChange { if (it.kind == kind) it else it.copy(kind = kind, name = if (it.isNew) it.name else "") } },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            Section("🎨", "Look") {
                DetailField(Detail.BRAND, "Brand", placeholder = "For example: Lucido", keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                DetailField(Detail.COLOR, "Color", placeholder = "For example: Sky Blue", keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                DetailField(Detail.PATTERN, "Pattern / wordings", placeholder = "For example: Checked")
                DetailField(Detail.MATERIAL, "Material", placeholder = "For example: Cotton")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Note("Sleeve")
                    val sleeve = draft.detail(Detail.SLEEVE)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices(DetailSuggestions.of(garments, draft.kind, Detail.SLEEVE), listOf(sleeve)).forEach { option ->
                            val selected = option.equals(sleeve.trim(), ignoreCase = true)
                            AppChip(option, selected, onClick = { onChange { it.with(Detail.SLEEVE, if (selected) "" else option) } })
                        }
                    }
                }
            }

            NameCard(draft, garments, listed) { name -> onChange { it.copy(name = name) } }

            Section("📏", "Size") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                    DetailField(Detail.SIZE, "Number", Modifier.weight(1f), placeholder = "40", keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    DetailField(Detail.SIZE_LETTER, "Letter", Modifier.weight(1f), placeholder = "L", keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                }
            }

            Section("🧾", "Purchase and condition") {
                val bought = draft.detail(Detail.PURCHASED)
                DateTile(
                    label = "Purchase date",
                    text = Detail.isoDate(bought)?.format(PURCHASE_DATE) ?: bought,
                    onClick = { pickingDate = true },
                    onClear = { onChange { it.with(Detail.PURCHASED, "") } },
                )
                DetailField(Detail.CONDITION, "Condition", placeholder = "For example: Fading, or a bit short", showChoices = true)
            }

            SwitchRow(
                emoji = "🔁",
                title = "In the queue",
                subtitle = "Daily entry offers it when you pick what to wear",
                checked = draft.detail(Detail.IN_QUEUE) != Detail.NO,
                onCheckedChange = { on -> onChange { it.with(Detail.IN_QUEUE, if (on) "" else Detail.NO) } },
            )

            if (!draft.isNew) {
                TextButton(onClick = { deleting = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Delete from my clothes", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Box(Modifier.navigationBarsPadding().padding(horizontal = SCREEN_SIDE, vertical = 10.dp)) {
            SaveButton(saving = false, text = if (draft.isNew) "Add to my clothes" else "Save changes", onSave = { wardrobe.saveDraft(listed) })
        }
    }

    if (discarding) {
        DiscardDialog(
            text = if (draft.isNew) "These clothes haven't been added yet." else "Your changes to these clothes aren't saved yet.",
            onKeep = { discarding = false },
            onDiscard = {
                discarding = false
                wardrobe.closeDraft()
            },
        )
    }
    if (pickingDate) {
        val today = SheetConfig.calendarToday()
        CalendarDialog(
            current = Detail.isoDate(draft.detail(Detail.PURCHASED)) ?: today,
            onDismiss = { pickingDate = false },
            onPick = { picked ->
                pickingDate = false
                onChange { it.with(Detail.PURCHASED, picked.toString()) }
            },
            confirmLabel = "OK",
            days = FIRST_PURCHASE..today,
        )
    }
    val original = draft.original
    if (deleting && original != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete these clothes?") },
            text = {
                Text(
                    "Its row leaves the Outfit Tracker, and its photo goes to Drive's bin. The days you wore it and " +
                        "your dropdown lists don't change. To keep it but stop seeing it, take it out of the queue instead.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = false
                        wardrobe.delete(original.id)
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Keep") } },
        )
    }
}

/** "Worn 12× this year · 4 days ago". */
private fun wornSummary(garment: Garment, wardrobe: WardrobeViewModel): String? {
    val kind = garment.kind ?: return null
    val worn = WardrobeQueue.order(listOf(garment), wardrobe.history, kind).firstOrNull() ?: return null
    if (worn.lastWorn == null) return "Not worn yet"
    // The days go back into last year, so the queue is right in January; the count is this year's.
    val year = SheetConfig.thisYear
    val times = WardrobeQueue.order(listOf(garment), wardrobe.history.filterKeys { it.year == year }, kind).firstOrNull()?.timesWorn ?: 0
    return "Worn $times× this year · ${WardrobeQueue.lastWornLabel(worn.lastWorn, SheetConfig.logicalToday()).lowercase()}"
}

/** The photo; tap it to pick one, or to replace it. */
@Composable
private fun PhotoPicker(draft: ClothesDraft, wardrobe: WardrobeViewModel, onPick: () -> Unit) {
    val photo = wardrobe.photoFile(draft.photo)
    val action = if (photo == null) "Add photo" else "Change photo"
    Surface(
        onClick = onPick,
        enabled = !wardrobe.importing,
        shape = TILE_SHAPE,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(138.dp).height(184.dp).semantics { contentDescription = action },
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                wardrobe.importing -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                photo == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("📷", fontSize = 28.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(action, style = MaterialTheme.typography.labelLarge)
                }
                else -> {
                    GarmentImage(photo, Modifier.fillMaxSize().padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = 34.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        shape = CHIP_SHAPE,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp),
                    ) {
                        Text("Change", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                    }
                }
            }
        }
    }
}

/**
 * Its name in the sheet. A new piece's name is made from its details until you type your own; it
 * can also take a name that's in the sheet's list but has no clothes here yet. Clothes you already
 * have keep to the list, so the days you wore them still match.
 */
@Composable
private fun NameCard(draft: ClothesDraft, garments: List<Garment>, listed: Map<GarmentKind, List<String>>, onName: (String) -> Unit) {
    val kind = draft.kind
    val names = listed[kind].orEmpty()
    Section("🏷️", "Name") {
        if (!draft.isNew && names.isNotEmpty()) {
            ChoiceTile("Name in your ${kind?.label} list", draft.shownName, names, onName, Modifier.fillMaxWidth())
            return@Section
        }
        LabelledTextField(
            label = if (kind == null) "As it'll appear in your list" else "As it'll appear in your ${kind.label} list",
            value = draft.shownName,
            onValueChange = onName,
            placeholder = ClothesDraft.suggestedName(draft.details).ifEmpty { "For example: Blue checked - Lucido" },
        )
        val taken = garments.filter { it.kind == kind }.map { it.name.trim().lowercase() }.toSet()
        val free = names.filter { it.trim().lowercase() !in taken }
        if (free.isNotEmpty()) {
            Note("Already in the list, without clothes here")
            ChipRow(free, draft.shownName, Modifier.reachSides(16.dp), PaddingValues(horizontal = 16.dp)) { onName(it) }
        }
    }
}

/**
 * A text box with [suggestions] as chips above it, where the keyboard doesn't cover
 * them. They're always there with [showChoices], otherwise only while you're in the box.
 */
@Composable
private fun SuggestField(
    label: String,
    value: String,
    suggestions: List<String>,
    onChange: (String) -> Unit,
    modifier: Modifier,
    placeholder: String?,
    showChoices: Boolean,
    keyboard: KeyboardOptions,
) {
    var focused by remember { mutableStateOf(false) }
    val typed = value.trim()
    // Typing narrows them down, until you've picked one.
    val shown = if (typed.isEmpty() || suggestions.any { it.equals(typed, ignoreCase = true) }) suggestions
    else suggestions.filter { it.contains(typed, ignoreCase = true) }.ifEmpty { if (showChoices) suggestions else emptyList() }
    Column(modifier.onFocusChanged { focused = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Note(label)
        if (shown.isNotEmpty() && (showChoices || focused)) {
            val edge = if (showChoices) 16.dp else 0.dp // the full-width rows run to the card's edge
            ChipRow(shown, typed, Modifier.reachSides(edge), PaddingValues(horizontal = edge)) { option -> onChange(if (option.equals(typed, ignoreCase = true)) "" else option) }
        }
        AppTextField(
            value = value,
            onValueChange = onChange,
            placeholder = placeholder,
            singleLine = true,
            keyboardOptions = keyboard,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun ChipRow(
    options: List<String>,
    chosen: String,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
    onPick: (String) -> Unit,
) {
    LazyRow(modifier, contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options, key = { it }) { option ->
            AppChip(option.trim(), selected = option.trim().equals(chosen.trim(), ignoreCase = true), onClick = { onPick(option.trim()) })
        }
    }
}
