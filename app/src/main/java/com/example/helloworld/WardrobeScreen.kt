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
 * The top of Daily entry's Outfit card: your outfits as photos, worn longest ago first. Tapping
 * one fills Shirt and Pant below (save as usual). [shirt] and [pant] are what's in the form now.
 */
@Composable
fun OutfitPicker(
    wardrobe: WardrobeViewModel,
    shirt: String,
    pant: String,
    onPick: (Outfit) -> Unit,
    onManage: () -> Unit,
) {
    val outfits = wardrobe.outfits ?: return
    if (outfits.isEmpty()) {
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
                    Text("Pick your outfit from photos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Add your outfit photos once, instead of Canva",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Add", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        return
    }

    val queue = remember(outfits, wardrobe.history) { wardrobe.queue() }
    val unlinked = outfits.count { !it.isLinked }
    val today = SheetConfig.logicalToday()
    val worn = Worn(shirt, pant)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Worn longest ago first",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onManage) { Text("Manage") }
        }
        if (queue.isEmpty()) {
            Text(
                text = "Give each outfit its shirt and pant in Manage to pick it here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(queue, key = { _, q -> q.outfit.id }) { index, q ->
                    OutfitCard(
                        file = wardrobe.photoFile(q.outfit),
                        selected = q.outfit.matches(worn),
                        badge = if (index == 0 && q.lastWorn != today) "Next up" else null,
                        caption = WardrobeQueue.lastWornLabel(q.lastWorn, today),
                        width = 92.dp,
                        onClick = { onPick(q.outfit) },
                    )
                }
            }
        }
        if (unlinked > 0 && queue.isNotEmpty()) {
            Text(
                text = "$unlinked more need a shirt and pant (Manage)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** An outfit photo with an optional corner badge, a ✓ when [selected], and a caption under it. */
@Composable
private fun OutfitCard(
    file: File,
    selected: Boolean,
    badge: String?,
    caption: String,
    width: Dp?,
    onClick: () -> Unit,
    details: (@Composable () -> Unit)? = null,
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
            OutfitImage(file, Modifier.fillMaxSize().padding(4.dp))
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
        details?.invoke()
        Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun OutfitImage(file: File, modifier: Modifier = Modifier) {
    val image = OutfitPhotos.remember(file, sizePx = 400)
    if (image != null) {
        Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
    }
}

/**
 * Full-screen outfit manager, opened from Daily entry: add photos, give each its Shirt and
 * Pant, delete, and see the Google Drive backup. [shirtOptions] and [pantOptions] are the
 * sheet's dropdown choices.
 */
@Composable
fun WardrobeScreen(
    wardrobe: WardrobeViewModel,
    shirtOptions: List<String>,
    pantOptions: List<String>,
    onClose: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { wardrobe.messages.collect { snackbar.showSnackbar(it) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        wardrobe.addPhotos(uris)
    }
    fun pickPhotos() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    val outfits = wardrobe.outfits.orEmpty()
    val queue = remember(outfits, wardrobe.history) { wardrobe.queue() }
    val needsLink = outfits.filterNot { it.isLinked }
    val today = SheetConfig.logicalToday()
    var editing by remember { mutableStateOf<Outfit?>(null) }

    // Dropdown choices, plus anything already used, so nothing linked goes missing from the list.
    val shirts = remember(shirtOptions, outfits, wardrobe.history) {
        choices(shirtOptions, outfits.map { it.shirt } + wardrobe.history.values.map { it.shirt })
    }
    val pants = remember(pantOptions, outfits, wardrobe.history) {
        choices(pantOptions, outfits.map { it.pant } + wardrobe.history.values.map { it.pant })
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
                    Text("👕 Outfits", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        text = "${outfits.size} photos · worn longest ago first",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
                if (wardrobe.loadingHistory) {
                    CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = wardrobe::loadHistory) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload what you wore from the sheet", tint = Color.White)
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (!wardrobe.importing) pickPhotos() },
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
            columns = GridCells.Adaptive(104.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            if (outfits.isEmpty()) {
                item(span = full) {
                    EmptyWardrobe(restoring = wardrobe.restoring, onAdd = ::pickPhotos, onRestore = wardrobe::restore)
                }
            } else {
                item(span = full) { BackupCard(wardrobe) }
            }
            wardrobe.historyError?.let { problem ->
                item(span = full) { ErrorBanner("Couldn't read what you wore from the sheet. $problem") }
            }
            if (needsLink.isNotEmpty()) {
                item(span = full) { GridHeading("Needs a shirt and pant", "Tap each one to link it") }
                items(needsLink, key = { it.id }) { outfit ->
                    OutfitCard(
                        file = wardrobe.photoFile(outfit),
                        selected = false,
                        badge = "Link",
                        caption = "Not linked yet",
                        width = null,
                        onClick = { editing = outfit },
                    )
                }
            }
            if (queue.isNotEmpty()) {
                item(span = full) { GridHeading("Queue", "Next up first · today's at the end") }
                items(queue, key = { it.outfit.id }) { q ->
                    OutfitCard(
                        file = wardrobe.photoFile(q.outfit),
                        selected = q.lastWorn == today,
                        badge = if (q == queue.first() && q.lastWorn != today) "Next up" else null,
                        caption = WardrobeQueue.lastWornLabel(q.lastWorn, today) + if (q.timesWorn > 0) " · ${q.timesWorn}×" else "",
                        width = null,
                        onClick = { editing = q.outfit },
                        details = {
                            Text(q.outfit.shirt, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(q.outfit.pant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                    )
                }
            }
        }
    }

    editing?.let { outfit ->
        OutfitDialog(
            outfit = outfit,
            file = wardrobe.photoFile(outfit),
            shirtOptions = shirts,
            pantOptions = pants,
            onDismiss = { editing = null },
            onSave = { shirt, pant ->
                editing = null
                wardrobe.link(outfit.id, shirt, pant)
            },
            onDelete = {
                editing = null
                wardrobe.delete(outfit.id)
            },
        )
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
private fun EmptyWardrobe(restoring: Boolean, onAdd: () -> Unit, onRestore: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("📸 Add your outfit photos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "Pick them in your Canva queue order. Then tap each one to give it its shirt and pant " +
                    "from your sheet, and the queue follows what you actually wear.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onAdd) { Text("Add photos") }
                OutlinedButton(onClick = onRestore, enabled = !restoring) {
                    Text(if (restoring) "Restoring…" else "Restore from Drive")
                }
            }
        }
    }
}

/** Where the Google Drive backup stands, with Back up now when something's waiting. */
@Composable
private fun BackupCard(wardrobe: WardrobeViewModel) {
    val state = wardrobe.backup
    val waiting = wardrobe.waitingForBackup
    val total = wardrobe.outfits.orEmpty().size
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
                    state is BackupState.Running -> "Backing up to Google Drive…"
                    state is BackupState.Failed -> "Not backed up. ${state.message}"
                    waiting == 0 -> "All $total photos are backed up to Google Drive (${WardrobeBackup.FOLDER})."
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

/** One outfit: its photo, its Shirt and Pant, and Delete. */
@Composable
private fun OutfitDialog(
    outfit: Outfit,
    file: File,
    shirtOptions: List<String>,
    pantOptions: List<String>,
    onDismiss: () -> Unit,
    onSave: (shirt: String, pant: String) -> Unit,
    onDelete: () -> Unit,
) {
    var shirt by remember(outfit.id) { mutableStateOf(outfit.shirt) }
    var pant by remember(outfit.id) { mutableStateOf(outfit.pant) }
    var confirmingDelete by remember(outfit.id) { mutableStateOf(false) }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete this outfit?") },
            text = { Text("Its photo is removed from the app, and its copy in your Outfits folder goes to Drive's bin. Your sheet isn't changed.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Keep") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (outfit.isLinked) "Outfit" else "Link this outfit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    OutfitImage(file, Modifier.fillMaxSize().padding(6.dp))
                }
                ChoiceField(label = RoutineField.SHIRT.label, value = shirt, options = shirtOptions, onValueChange = { shirt = it })
                ChoiceField(label = RoutineField.PANT.label, value = pant, options = pantOptions, onValueChange = { pant = it })
                TextButton(onClick = { confirmingDelete = true }) {
                    Text("Delete outfit", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(shirt, pant) }, enabled = shirt.isNotBlank() && pant.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
