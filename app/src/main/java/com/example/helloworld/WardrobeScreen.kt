package com.example.helloworld

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Daily entry's Outfit card: a slot for each kind of clothes showing what you've picked, and under
 * them the open slot's photos, worn longest ago first, with its list of names from the sheet.
 */
@Composable
fun OutfitSection(
    wardrobe: WardrobeViewModel?,
    date: LocalDate,
    entry: DayEntry,
    options: Map<RoutineField, List<String>>,
    tracked: List<RoutineField>,
    left: Int,
    onChange: ((DayEntry) -> DayEntry) -> Unit,
    onManage: () -> Unit,
) {
    val worn = Worn.of(entry)
    val garments = wardrobe?.garments
    val counted = GarmentKind.entries.filter { it.field in tracked }
    // Opens on the first thing still to pick: T-shirt on a day off, shirt on a working day.
    var kind by remember(date, counted) {
        mutableStateOf(counted.firstOrNull { worn[it].isEmpty() } ?: counted.firstOrNull() ?: GarmentKind.SHIRT)
    }

    Section("👕", "Outfit", trailing = { LeftToFill(left) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GarmentKind.entries.forEach { slot ->
                val name = worn[slot]
                val photo = garments?.firstOrNull { it.kind == slot && it.isLinked && it.name.trim().equals(name, ignoreCase = true) }
                OutfitSlot(
                    kind = slot,
                    name = name,
                    photo = photo?.let { wardrobe.photoFile(it) },
                    open = slot == kind,
                    onClick = { kind = slot },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (wardrobe != null && garments != null) {
            if (garments.isEmpty()) AddPhotosPrompt(onManage)
            else key(kind) { PhotoRow(wardrobe, garments, kind, worn[kind], onManage) { garment -> onChange { it.withText(kind.field, garment.name) } } }
        }
        val names = options[kind.field].orEmpty()
        val pick: (String) -> Unit = { name -> onChange { it.withText(kind.field, name) } }
        if (names.isEmpty()) PlainTextField(kind.label, entry.text(kind.field), pick)
        else ChoiceTile(kind.label, entry.text(kind.field), names, pick, Modifier.fillMaxWidth())
    }
}

/** One kind of clothes: the picked photo (or its emoji), and its name. */
@Composable
private fun OutfitSlot(kind: GarmentKind, name: String, photo: File?, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val filled = name.isNotEmpty()
    val edge by animateColorAsState(if (open) colors.primary else Color.Transparent, label = "slot")
    val fill by animateColorAsState(if (filled) colors.primaryContainer else colors.surfaceVariant, label = "slot colour")
    Surface(
        selected = open,
        onClick = onClick,
        shape = TILE_SHAPE,
        color = fill,
        contentColor = if (filled) colors.onPrimaryContainer else colors.onSurfaceVariant,
        border = BorderStroke(2.dp, edge),
        modifier = modifier.semantics { contentDescription = "${kind.label}, ${name.ifEmpty { "nothing picked" }}" },
    ) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                if (photo != null) GarmentImage(photo, Modifier.fillMaxSize())
                else Text(kind.emoji, fontSize = 24.sp, lineHeight = 30.sp, modifier = Modifier.alpha(if (filled) 1f else 0.55f))
            }
            Spacer(Modifier.height(6.dp))
            Text(kind.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(
                text = name.ifEmpty { "Pick" },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(0.75f),
            )
        }
    }
}

/** Until there are photos: what they're for, and where to add them. */
@Composable
private fun AddPhotosPrompt(onManage: () -> Unit) {
    Surface(onClick = onManage, shape = TILE_SHAPE, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("📸", fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Pick what you wear from photos", style = MaterialTheme.typography.titleSmall)
                Text("Add your clothes photos once, instead of Canva", style = MaterialTheme.typography.bodySmall)
            }
            Text("Add", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** [kind]'s photos, worn longest ago first. Tapping one fills its field (save as usual). */
@Composable
private fun PhotoRow(
    wardrobe: WardrobeViewModel,
    garments: List<Garment>,
    kind: GarmentKind,
    picked: String,
    onManage: () -> Unit,
    onPick: (Garment) -> Unit,
) {
    val today = SheetConfig.logicalToday()
    val queue = remember(kind, garments, wardrobe.history) { wardrobe.queue(kind) }
    val unnamed = garments.count { !it.isLinked }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Note(
            text = when {
                queue.isEmpty() -> "No ${kind.plural.lowercase()} with a photo and a name yet"
                unnamed == 1 -> "Worn longest ago first · 1 photo needs a name"
                unnamed > 1 -> "Worn longest ago first · $unnamed photos need a name"
                else -> "Worn longest ago first"
            },
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onManage, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(32.dp)) { Text("Manage") }
    }
    if (queue.isNotEmpty()) {
        val tick = rememberTick()
        LazyRow(
            modifier = Modifier.reachSides(16.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(queue, key = { _, q -> q.garment.id }) { index, q ->
                GarmentCard(
                    file = wardrobe.photoFile(q.garment),
                    selected = q.garment.name.trim().equals(picked, ignoreCase = true),
                    badge = if (index == 0 && q.lastWorn != today) "Next up" else null,
                    caption = WardrobeQueue.lastWornLabel(q.lastWorn, today),
                    width = 86.dp,
                    onClick = {
                        tick()
                        onPick(q.garment)
                    },
                )
            }
        }
    }
}

/** A clothes photo with an optional corner badge, a ✓ when [selected], and a caption under it. */
@Composable
private fun GarmentCard(
    file: File,
    selected: Boolean,
    badge: String?,
    caption: String,
    width: Dp?,
    onClick: () -> Unit,
    title: String? = null,
) {
    val shape = TILE_SHAPE
    Column(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = 2.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = shape,
                )
                .clickable(onClick = onClick),
        ) {
            GarmentImage(file, Modifier.fillMaxSize().padding(6.dp))
            if (badge != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                ) {
                    Text(badge, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Picked", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (title != null) {
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun GarmentImage(file: File, modifier: Modifier = Modifier) {
    val image = OutfitPhotos.remember(file, sizePx = 400)
    if (image != null) {
        Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
    }
}

/**
 * Full-screen clothes manager, opened from Daily entry: add shirt, pant, T-shirt or shorts photos,
 * give each its name from the sheet, delete, and see the Google Drive backup. [options] are the
 * sheet's dropdown choices for each kind.
 */
@Composable
fun WardrobeScreen(
    wardrobe: WardrobeViewModel,
    options: Map<GarmentKind, List<String>>,
    onClose: () -> Unit,
) {
    // Which kind the photo picker is adding; kept if Android recreates the screen meanwhile.
    var addingKind by rememberSaveable { mutableStateOf<GarmentKind?>(null) }
    var choosingKind by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        addingKind?.let { wardrobe.addPhotos(uris, it) }
        addingKind = null
    }
    fun pickPhotos(kind: GarmentKind) {
        addingKind = kind
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val garments = wardrobe.garments.orEmpty()
    val unsorted = garments.filterNot { it.isLinked }
    val today = SheetConfig.logicalToday()
    var editing by remember { mutableStateOf<Garment?>(null) }

    // Dropdown choices, plus anything already used, so nothing named goes missing from the list.
    val names = remember(options, garments, wardrobe.history) {
        GarmentKind.entries.associateWith { kind ->
            choices(
                options[kind].orEmpty(),
                garments.filter { it.kind == kind }.map { it.name } + wardrobe.history.values.map { it[kind] },
            )
        }
    }

    PageFrame(
        header = {
            val counts = GarmentKind.entries.mapNotNull { kind ->
                garments.count { it.kind == kind }.takeIf { it > 0 }?.let { "$it ${kind.plural.lowercase()}" }
            }
            PageHeader(
                title = "Clothes",
                subtitle = counts.joinToString(" · ").ifEmpty { "Worn longest ago first" },
                leading = { HeaderButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClose) },
                actions = {
                    RefreshButton(
                        refreshing = wardrobe.loadingHistory,
                        onRefresh = wardrobe::refresh,
                        label = "Reload what you wore and the Outfit Tracker tab",
                    )
                },
            )
        },
        floating = {
            ExtendedFloatingActionButton(
                onClick = { if (!wardrobe.importing) choosingKind = true },
                icon = {
                    if (wardrobe.importing) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                    } else {
                        Icon(Icons.Default.Add, contentDescription = null)
                    }
                },
                text = { Text(if (wardrobe.importing) "Adding…" else "Add photos") },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
            )
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            if (garments.isEmpty()) {
                item(span = full) {
                    EmptyWardrobe(restoring = wardrobe.restoring, onAdd = ::pickPhotos, onRestore = wardrobe::restore)
                }
            } else {
                item(span = full) { BackupCard(wardrobe) }
            }
            wardrobe.historyError?.let { problem ->
                item(span = full) { ErrorBanner("What you wore couldn't be read from the sheet. $problem") }
            }
            if (unsorted.isNotEmpty()) {
                item(span = full) { GridHeading("Needs a name", "Tap each one to pick its name from your sheet") }
                items(unsorted, key = { it.id }) { garment ->
                    GarmentCard(
                        file = wardrobe.photoFile(garment),
                        selected = false,
                        badge = garment.kind?.emoji ?: "?",
                        caption = garment.kind?.label ?: "What is it?",
                        width = null,
                        onClick = { editing = garment },
                    )
                }
            }
            GarmentKind.entries.forEach { kind ->
                val queue = WardrobeQueue.order(garments, wardrobe.history, kind)
                if (queue.isNotEmpty()) {
                    item(span = full, key = "heading-${kind.name}") {
                        GridHeading("${kind.emoji} ${kind.plural}", "Next up first · today's at the end")
                    }
                    items(queue, key = { it.garment.id }) { q ->
                        GarmentCard(
                            file = wardrobe.photoFile(q.garment),
                            selected = q.lastWorn == today,
                            badge = if (q == queue.first() && q.lastWorn != today) "Next up" else null,
                            caption = WardrobeQueue.lastWornLabel(q.lastWorn, today) + if (q.timesWorn > 0) " · ${q.timesWorn}×" else "",
                            width = null,
                            onClick = { editing = q.garment },
                            title = q.garment.name,
                        )
                    }
                }
            }
        }
    }

    if (choosingKind) {
        AlertDialog(
            onDismissRequest = { choosingKind = false },
            title = { Text("Add photos of…") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Pick them in your Canva queue order. You'll name each one after.")
                    KindButtons { kind ->
                        choosingKind = false
                        pickPhotos(kind)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingKind = false }) { Text("Cancel") } },
        )
    }

    editing?.let { garment ->
        GarmentDialog(
            garment = garment,
            file = wardrobe.photoFile(garment),
            names = names,
            onDismiss = { editing = null },
            onSave = { kind, name ->
                editing = null
                wardrobe.link(garment.id, kind, name)
            },
            onDelete = {
                editing = null
                wardrobe.delete(garment.id)
            },
        )
    }
}

/** A button for each kind, two to a row. */
@Composable
private fun KindButtons(onPick: (GarmentKind) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GarmentKind.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { kind ->
                    FilledTonalButton(onClick = { onPick(kind) }, modifier = Modifier.weight(1f)) {
                        Text("${kind.emoji} ${kind.plural}", maxLines = 1)
                    }
                }
            }
        }
    }
}

/** [first] in their order, then the rest of [extra], without blanks or repeats (ignoring case). */
private fun choices(first: List<String>, extra: List<String>): List<String> {
    val seen = mutableSetOf<String>()
    return (first + extra.sortedBy { it.lowercase() })
        .map { it.trim() }
        .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
}

@Composable
private fun GridHeading(title: String, subtitle: String) {
    Column(Modifier.padding(top = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Note(subtitle)
    }
}

@Composable
private fun EmptyWardrobe(restoring: Boolean, onAdd: (GarmentKind) -> Unit, onRestore: () -> Unit) {
    AppCard(padding = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("📸 Add your clothes photos", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Add each kind of clothes in your Canva queue order. Then tap each photo to pick " +
                    "its name from your sheet, and the queues follow what you actually wear.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KindButtons(onPick = onAdd)
            OutlinedButton(onClick = onRestore, enabled = !restoring) {
                Text(if (restoring) "Restoring…" else "Restore from Outfit Tracker")
            }
        }
    }
}

/** Where the Google Drive backup stands, with Back up now when something's waiting. */
@Composable
private fun BackupCard(wardrobe: WardrobeViewModel) {
    val state = wardrobe.backup
    val waiting = wardrobe.waitingForBackup
    val total = wardrobe.garments.orEmpty().size
    AppCard(
        color = if (state is BackupState.Failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (state is BackupState.Failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (state is BackupState.Failed) "⚠️" else if (waiting == 0 && state is BackupState.Idle) "☁️" else "⏳", fontSize = 20.sp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = when {
                    state is BackupState.Running -> "Syncing with your Outfit Tracker and Google Drive…"
                    state is BackupState.Failed -> "Not synced. ${state.message}"
                    waiting == 0 -> "All $total photos are in your ${OutfitTracker.TAB} tab, with the pictures in your ${WardrobeBackup.FOLDER} folder in Google Drive."
                    else -> "$waiting of $total photos are waiting to back up."
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (state is BackupState.Running) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else if (state is BackupState.Failed || waiting > 0) {
                TextButton(onClick = wardrobe::backUpNow) { Text("Back up now") }
            }
        }
    }
}

/** One photo: what it is, its name from the sheet's dropdown, and Delete. */
@Composable
private fun GarmentDialog(
    garment: Garment,
    file: File,
    names: Map<GarmentKind, List<String>>,
    onDismiss: () -> Unit,
    onSave: (kind: GarmentKind, name: String) -> Unit,
    onDelete: () -> Unit,
) {
    var kind by remember(garment.id) { mutableStateOf(garment.kind) }
    var name by remember(garment.id) { mutableStateOf(garment.name) }
    var confirmingDelete by remember(garment.id) { mutableStateOf(false) }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete this photo?") },
            text = { Text("It's removed from the app, and its copy in your Outfits folder goes to Drive's bin. Your sheet isn't changed.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Keep") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (garment.isLinked) garment.kind?.label ?: "Photo" else "Name this photo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    GarmentImage(file, Modifier.fillMaxSize().padding(6.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GarmentKind.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { option ->
                                AppChip(
                                    text = "${option.emoji} ${option.label}",
                                    selected = kind == option,
                                    onClick = {
                                        if (kind != option) name = ""
                                        kind = option
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                val chosen = kind
                if (chosen != null) {
                    val choices = names[chosen].orEmpty()
                    if (choices.isEmpty()) PlainTextField(chosen.field.label, name) { name = it }
                    else ChoiceTile(chosen.field.label, name, choices, { name = it }, Modifier.fillMaxWidth())
                }
                TextButton(onClick = { confirmingDelete = true }) {
                    Text("Delete photo", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            val chosen = kind
            TextButton(onClick = { if (chosen != null) onSave(chosen, name) }, enabled = chosen != null && name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
