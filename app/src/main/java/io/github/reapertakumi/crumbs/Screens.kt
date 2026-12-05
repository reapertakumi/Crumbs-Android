package io.github.reapertakumi.crumbs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Every folder as a tree, with counts. Tap to open, long-press for more. */
@Composable
fun FoldersScreen(lib: Library, onOpen: (Folder) -> Unit, onMenu: (Folder) -> Unit, onUncategorized: () -> Unit, onNew: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onNew) { Icon(Ic.NewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("New folder") }
            }
        }
        item {
            FolderTile(Ic.Inbox, null, "Uncategorized", lib.counts[null] ?: 0, 0, false, onUncategorized, null)
        }
        items(lib.tree, key = { it.folder.id }) { r ->
            val total = remember(lib, r.folder.id) { lib.withSubfolders(r.folder.id).sumOf { lib.counts[it] ?: 0 } }
            FolderTile(Ic.Folder, hexColor(r.folder.color), r.folder.name, total, r.depth, r.folder.pending,
                { onOpen(r.folder) }, { onMenu(r.folder) })
        }
        if (lib.tree.isEmpty()) item {
            Text("No folders yet. Folders you make here appear in Crumbs after the next sync.", fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun FolderTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color?, name: String, count: Int, depth: Int,
    pending: Boolean, onClick: () -> Unit, onMenu: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = (depth * 20).dp, bottom = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background((tint ?: MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Ui.plural(count, "crumb", "crumbs") + if (pending) " · waiting to sync" else "", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Filled.Edit, "Edit folder", Modifier.size(18.dp)) }
    }
}

/** Every tag with how many crumbs have it. */
@Composable
fun TagsScreen(lib: Library, onOpen: (String) -> Unit) {
    if (lib.tags.isEmpty()) {
        Text("No tags yet. Add tags when you save or edit a crumb.", fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((t, n) in lib.tags) {
                    val col = hexColor(lib.tagColors[t])
                    Surface(onClick = { onOpen(t) }, shape = RoundedCornerShape(10.dp),
                        color = col?.copy(alpha = 0.16f) ?: MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("#$t", color = col ?: MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(8.dp))
                            Text("$n", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** The trash: restore, delete for good, or empty it. */
@Composable
fun TrashScreen(lib: Library) {
    var confirmEmpty by remember { mutableStateOf(false) }
    val items = remember(lib) { lib.trash.sortedByDescending { it.deleted } }
    val style = CardStyle(showTags = false, showDesc = false, showSite = true, showFavicon = true, thumbPx = 240, tagColors = lib.tagColors)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                Text("Crumbs in the trash are deleted for good after ${lib.trashDays} days.", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Empty") }
            }
        }
        if (items.isEmpty()) item {
            Text("The trash is empty.", modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(items, key = { it.id }) { b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ListRow(b, style, "", false, {}, {}, {}, {}) }
            }
            Row(Modifier.fillMaxWidth().padding(start = 128.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Store.restore(listOf(b.id)) }) {
                    Icon(Ic.Restore, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Restore")
                }
                TextButton(onClick = { Store.deleteForever(listOf(b.id)) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty the trash?") },
            text = { Text(Ui.plural(items.size, "crumb is", "crumbs are") + " deleted for good, on the phone and in Crumbs. This can't be undone.") },
            confirmButton = { TextButton(onClick = { Store.emptyTrash(); confirmEmpty = false }) { Text("Delete for good", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun FolderMenu(f: Folder, onDismiss: () -> Unit, onOpen: () -> Unit, onEdit: () -> Unit, onNewSub: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(f.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            MenuRow(Ic.FolderOpen, "Open", onOpen)
            MenuRow(Icons.Filled.Edit, "Rename, color or move", onEdit)
            MenuRow(Ic.NewFolder, "New subfolder", onNewSub)
            MenuRow(Icons.Filled.Delete, "Delete folder") { confirm = true }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete \"${f.name}\"?") },
            text = { Text("Its crumbs and subfolders move up to the folder above. No crumbs are deleted.") },
            confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

/** New folder, or rename / recolor / move one. */
@Composable
fun FolderDialog(lib: Library, f: Folder?, parent0: Long?, onDismiss: () -> Unit, onSave: (String, Long?, String) -> Unit) {
    var name by remember { mutableStateOf(f?.name.orEmpty()) }
    var color by remember { mutableStateOf(f?.color.orEmpty()) }
    var parent by remember { mutableStateOf(parent0) }
    var pickParent by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (f == null) "New folder" else "Edit folder") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Color", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (hex in FolderColors) {
                        val col = hexColor(hex)
                        Box(
                            Modifier.size(30.dp).clip(CircleShape)
                                .background(col ?: MaterialTheme.colorScheme.surfaceVariant)
                                .border(BorderStroke(if (color == hex) 3.dp else 1.dp,
                                    if (color == hex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline), CircleShape)
                                .clickable { color = hex },
                            contentAlignment = Alignment.Center,
                        ) { if (color == hex) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = if (col == null) MaterialTheme.colorScheme.onSurface else Color.White) }
                    }
                }
                Text("Inside", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                OutlinedButton(onClick = { pickParent = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Ic.Folder, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(lib.folderPath(parent).ifEmpty { "Top level" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name, parent, color) }) { Text(if (f == null) "Create" else "Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickParent) {
        // a folder can't go inside itself
        val blocked = f?.let { lib.withSubfolders(it.id) }.orEmpty()
        val lib2 = lib.copy(folders = lib.folders.filter { it.id !in blocked })
        FolderPicker(lib2, parent, title = "Put it inside", allowCreate = false, noneLabel = "Top level",
            onPick = { parent = it; pickParent = false }, onDismiss = { pickParent = false })
    }
}
