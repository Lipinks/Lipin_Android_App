package com.example.helloworld

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What [QuickRemarksSection] can do to the list; the expense view model saves each change. */
class QuickRemarkActions(
    val add: (text: String) -> Unit,
    val edit: (old: String, text: String) -> Unit,
    val delete: (item: String) -> Unit,
    val restore: (item: String, index: Int) -> Unit,
)

/** The dialog that's open: adding a new quick action ([editing] null) or changing one. */
private data class OpenDialog(val editing: String?, val initial: String)

/**
 * Quick actions under Remarks: tap one to fill Remarks with it, hold one to edit or delete it,
 * and + to add your own. [items] is null until the saved list has been read.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickRemarksSection(
    items: List<String>?,
    remarks: String,
    snackbar: SnackbarHostState,
    onPick: (String) -> Unit,
    actions: QuickRemarkActions,
) {
    if (items == null) return
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<OpenDialog?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = if (items.isEmpty()) "Quick actions" else "Quick actions · hold one to edit or delete",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                QuickRemarkChip(
                    text = item,
                    selected = QuickRemarks.clean(remarks) == item,
                    onClick = { onPick(item) },
                    onEdit = { dialog = OpenDialog(editing = item, initial = item) },
                    onDelete = {
                        val index = items.indexOf(item)
                        actions.delete(item)
                        scope.launch {
                            val result = snackbar.showSnackbar(
                                message = "Deleted “$item”",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Short,
                            )
                            if (result == SnackbarResult.ActionPerformed) actions.restore(item, index)
                        }
                    },
                )
            }
            AddChip(showLabel = items.isEmpty()) {
                // Start from what's typed in Remarks, when that isn't a quick action yet.
                val typed = QuickRemarks.clean(remarks)?.takeIf { QuickRemarks.problem(items, it) == null }
                dialog = OpenDialog(editing = null, initial = typed.orEmpty())
            }
        }
    }

    dialog?.let { open ->
        key(open) {
            QuickRemarkDialog(
                editing = open.editing,
                initial = open.initial,
                items = items,
                onDismiss = { dialog = null },
                onConfirm = { text ->
                    dialog = null
                    if (open.editing == null) actions.add(text) else actions.edit(open.editing, text)
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class) // combinedClickable, for the long press
@Composable
private fun QuickRemarkChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(8.dp)
    Box {
        Surface(
            shape = shape,
            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .clip(shape)
                .combinedClickable(
                    onClickLabel = "Fill remarks",
                    onLongClickLabel = "Edit or delete",
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                    onClick = onClick,
                ),
        ) {
            Row(
                modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onDelete()
                },
            )
        }
    }
}

/** The + chip. With no quick actions left it also says what it does. */
@Composable
private fun AddChip(showLabel: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = if (showLabel) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Add,
                contentDescription = if (showLabel) null else "Add quick action",
                modifier = Modifier.size(18.dp),
            )
            if (showLabel) {
                Spacer(Modifier.width(6.dp))
                Text("Add quick action", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun QuickRemarkDialog(
    editing: String?,
    initial: String,
    items: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, selection = TextRange(initial.length))) }
    val problem = QuickRemarks.problem(items, value.text, replacing = editing)
    // Only complain about duplicates; an empty box just keeps the button off.
    val shownProblem = problem?.takeIf { value.text.isNotBlank() }
    val focus = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "New quick action" else "Edit quick action") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text("For example: Tea") },
                singleLine = true,
                isError = shownProblem != null,
                supportingText = shownProblem?.let { message -> { Text(message) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (problem == null) onConfirm(value.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.text) }, enabled = problem == null) {
                Text(if (editing == null) "Add" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
