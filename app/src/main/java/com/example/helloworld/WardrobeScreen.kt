package com.example.helloworld

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/**
 * The top of Daily entry's Outfit card: a row of photos for each kind you've added (shirts, pants,
 * T-shirts, shorts), each worn longest ago first. Tapping one fills its field below (save as
 * usual). [current] is what's in the form now.
 */
@Composable
fun OutfitPicker(
    wardrobe: WardrobeViewModel,
    current: Worn,
    onPick: (Garment) -> Unit,
    onManage: () -> Unit,
) {
    val garments = wardrobe.garments ?: return
    if (garments.isEmpty()) {
        Surface(
            onClick = onManage,
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📸", fontSize = 22.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pick what you wear from photos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Add your clothes photos once, instead of Canva",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Add", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        return
    }

    val today = SheetConfig.logicalToday()
    val unsorted = garments.count { !it.isLinked }
    // Only the kinds you have photos of, so the card stays short until you add T-shirts or shorts.
    val kinds = GarmentKind.entries.filter { kind -> garments.any { it.kind == kind } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (kinds.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Say what each photo is in Manage",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onManage) { Text("Manage") }
            }
        }
        kinds.forEachIndexed { i, kind ->
            val queue = remember(kind, garments, wardrobe.history) { wardrobe.queue(kind) }
            val picked = current[kind]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${kind.emoji} ${kind.plural} · worn longest ago first",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (i == 0) TextButton(onClick = onManage) { Text("Manage") }
            }
            if (queue.isEmpty()) {
                Text(
                    text = "No ${kind.plural} with a name yet. Name them in Manage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(queue, key = { _, q -> q.garment.id }) { index, q ->
                        GarmentCard(
                            file = wardrobe.photoFile(q.garment),
                            selected = q.garment.name.trim().equals(picked, ignoreCase = true),
                            badge = if (index == 0 && q.lastWorn != today) "Next up" else null,
                            caption = WardrobeQueue.lastWornLabel(q.lastWorn, today),
                            width = 84.dp,
                            onClick = { onPick(q.garment) },
                        )
                    }
                }
            }
        }
        if (unsorted > 0) {
            Text(
                text = "$unsorted more photos need a name (Manage)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
    val shape = RoundedCornerShape(14.dp)
    Column(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape = shape,
                )
                .clickable(onClick = onClick),
        ) {
            GarmentImage(file, Modifier.fillMaxSize().padding(4.dp))
            if (badge != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(bottomEnd = 10.dp),
                    modifier = Modifier.align(Alignment.TopStart),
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
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { wardrobe.messages.collect { snackbar.showSnackbar(it) } }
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

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(HeaderGradient))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text("👕 Clothes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                    val counts = GarmentKind.entries.mapNotNull { kind ->
                        garments.count { it.kind == kind }.takeIf { it > 0 }?.let { "$it ${kind.plural.lowercase()}" }
                    }
                    Text(
                        text = counts.joinToString(" · ").ifEmpty { "Worn longest ago first" },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
                if (wardrobe.loadingHistory) {
                    CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = wardrobe::refresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload what you wore and the Outfit Tracker tab", tint = Color.White)
                    }
                }
            }
        },
        floatingActionButton = {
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
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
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
                item(span = full) { ErrorBanner("Couldn't read what you wore from the sheet. $problem") }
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
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyWardrobe(restoring: Boolean, onAdd: (GarmentKind) -> Unit, onRestore: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("📸 Add your clothes photos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (state is BackupState.Failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (state is BackupState.Failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
        shadowElevation = 1.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (state is BackupState.Failed) "⚠️" else if (waiting == 0 && state is BackupState.Idle) "☁️" else "⏳", fontSize = 20.sp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = when {
                    state is BackupState.Running -> "Syncing with your Outfit Tracker and Google Drive…"
                    state is BackupState.Failed -> "Not synced. ${state.message}"
                    waiting == 0 -> "All $total photos are in your ${OutfitTracker.TAB} tab, with the pictures in your ${WardrobeBackup.FOLDER} folder in Google Drive."
                    else -> "$waiting of $total photos are waiting to back up."
                },
                style = MaterialTheme.typography.bodyMedium,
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
                Column {
                    GarmentKind.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { option ->
                                FilterChip(
                                    selected = kind == option,
                                    onClick = {
                                        if (kind != option) name = ""
                                        kind = option
                                    },
                                    label = { Text("${option.emoji} ${option.label}") },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                val chosen = kind
                if (chosen != null) {
                    ChoiceField(
                        label = chosen.field.label,
                        value = name,
                        options = names[chosen].orEmpty(),
                        onValueChange = { name = it },
                    )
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
