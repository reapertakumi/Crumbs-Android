package io.github.reapertakumi.crumbs

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the editor starts with. */
data class EditorStart(
    /** The bookmark being edited, or null for a new one. */
    val bookmark: Bookmark? = null,
    val url: String = "",
    val name: String = "",
    val description: String = "",
    val folderId: Long? = null,
)

/**
 * The bookmark editor: thumbnail, name, link, folder, tags and description.
 * New bookmarks are filled in from the page while you look at it.
 */
@Composable
fun BookmarkEditor(
    start: EditorStart,
    lib: Library,
    onSave: (Store.Draft) -> Unit,
    onCancel: () -> Unit,
    onOpenExisting: ((Bookmark) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val editing = start.bookmark
    var url by remember { mutableStateOf(editing?.url ?: start.url) }
    var name by remember { mutableStateOf(editing?.name ?: start.name) }
    var desc by remember { mutableStateOf(editing?.description ?: start.description) }
    var folderId by remember { mutableStateOf(editing?.folderId ?: start.folderId) }
    val tags = remember { mutableStateListOf<String>().apply { addAll(editing?.tags.orEmpty()) } }
    var tagInput by remember { mutableStateOf("") }
    var pickFolder by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // a new crumb starts small: link, what was found, folder and tags. Tap what was found for everything else.
    var full by remember { mutableStateOf(editing != null) }
    var filledName by remember { mutableStateOf("") } // filled in from the page, not typed by you
    var filledDesc by remember { mutableStateOf("") }
    var run by remember { mutableIntStateOf(0) }

    // ---- the thumbnail ----
    var thumb: Store.ThumbChange by remember { mutableStateOf(Store.ThumbChange.Keep) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    val candidates = remember { mutableStateListOf<String>() }
    var candidate by remember { mutableIntStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    var fetched by remember { mutableStateOf(false) }
    val madeFiles = remember { ArrayList<String>() }
    var saved by remember { mutableStateOf(false) }

    // pictures made here but not saved are thrown away
    DisposableEffect(Unit) {
        onDispose {
            if (!saved) madeFiles.forEach { Store.dropFile(it) }
            else madeFiles.filter { (thumb as? Store.ThumbChange.File)?.name != it }.forEach { Store.dropFile(it) }
        }
    }

    suspend fun usePicture(bytes: ByteArray?, photo: Boolean): Boolean {
        val jpg = withContext(Dispatchers.Default) { bytes?.let { if (photo) Images.photo(it) else Images.thumb(it) } } ?: return false
        val fname = Store.newPictureName()
        withContext(Dispatchers.IO) { File(Store.pendingDir(c), fname).writeBytes(jpg) }
        madeFiles.add(fname)
        thumb = Store.ThumbChange.File(fname)
        preview = android.graphics.BitmapFactory.decodeByteArray(jpg, 0, jpg.size)?.asImageBitmap()
        return true
    }

    fun showCandidate(i: Int) {
        if (i !in candidates.indices) return
        candidate = i
        busy = true
        val mine = run
        val address = candidates[i]
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { PageMeta.image(c, address) }
            if (mine != run || i != candidate) return@launch // another link or picture was picked meanwhile
            val ok = usePicture(bytes, photo = false)
            if (!ok && i + 1 < candidates.size) { showCandidate(i + 1); return@launch }
            busy = false
        }
    }

    fun address() = url.trim().let { if (it.isNotEmpty() && !it.contains("://")) "https://$it" else it }

    fun fetchPage(fill: Boolean) {
        val u = address()
        if (!Links.isHttp(u)) return
        busy = true
        val mine = ++run
        scope.launch {
            val m = withContext(Dispatchers.IO) { PageMeta.fetch(c, u) }
            if (mine != run) return@launch
            fetched = true
            if (fill) {
                if (name.isBlank() || name == filledName) { name = m.title; filledName = m.title }
                if ((desc.isBlank() || desc == filledDesc) && Prefs.autoDesc(c)) { desc = m.description; filledDesc = m.description }
            }
            candidates.clear()
            candidates.addAll(m.images)
            if (candidates.isNotEmpty() && (editing == null || fill.not())) {
                if (editing == null && fill && !Prefs.autoThumb(c)) { busy = false; return@launch }
                showCandidate(0)
            } else {
                busy = false
                // nothing on the phone: let the Pi try during the sync
                if (editing == null && Prefs.autoThumb(c)) thumb = Store.ThumbChange.Auto
            }
        }
    }

    // a new crumb is filled in from the page, again when you change the link
    if (editing == null) LaunchedEffect(url) {
        val host = Links.host(address())
        if (!host.contains('.') && !host.startsWith("localhost")) return@LaunchedEffect
        if (url != start.url) kotlinx.coroutines.delay(800)
        fetched = false
        fetchPage(fill = true)
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try { c.contentResolver.openInputStream(uri)?.use { Net.readAll(it, 20 shl 20) } } catch (_: Exception) { null }
            }
            run++ // the page's own picture no longer replaces yours
            usePicture(bytes, photo = true)
            busy = false
        }
    }

    val dupe = remember(url) { address().let { if (Links.isHttp(it)) lib.findUrl(it, editing?.id ?: 0) else null } }

    fun save() {
        val u = address()
        if (!Links.isHttp(u) || Links.host(u).isEmpty()) { error = "Enter a web address (https://…)"; return }
        commitTag(tagInput, tags); tagInput = ""
        saved = true
        if (Prefs.rememberFolder(c)) Prefs.p(c).edit().putLong("lastFolder", folderId ?: Prefs.NONE).apply()
        onSave(Store.Draft(name, u, desc, folderId, tags.toList(), thumb, fillMeta = editing == null && !fetched))
    }

    Column(Modifier.fillMaxWidth()) {
    // the header stays put while the form scrolls, so Save is always one tap away
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (editing == null) "Add crumb" else "Edit crumb", style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (onDelete != null) {
            FilledTonalIconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Move to trash") }
            Spacer(Modifier.width(6.dp))
        }
        if (full) Button(onClick = ::save) {
            Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(if (editing == null) "Save" else "Update")
        } else IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "Close") }
    }
    Column(
        Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp)
    ) {
        Spacer(Modifier.size(4.dp))

        val linkField = @Composable {
            OutlinedTextField(url, { url = it; error = "" }, label = { Text("Link") }, singleLine = true,
                isError = error.isNotEmpty(), supportingText = if (error.isNotEmpty()) ({ Text(error) }) else null,
                leadingIcon = { Icon(Ic.Link, null) },
                trailingIcon = if (editing != null) null else ({
                    if (url.isEmpty()) IconButton(onClick = { clipboardLink(c)?.let { url = if (Prefs.cleanLinks(c)) Links.clean(it) else it } }) { Icon(Ic.Paste, "Paste") }
                    else IconButton(onClick = { url = "" }) { Icon(Icons.Filled.Close, "Clear link") }
                }),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth())
        }

        if (!full) {
            linkField()
            if (Links.host(address()).isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).clickable { full = true },
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    preview?.takeIf { thumb != Store.ThumbChange.Remove }?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        ?: if (!busy) Icon(Ic.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) else Unit
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { if (busy) "Looking at the page…" else Links.host(address()) }, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Tap to change the name, picture or description", fontSize = 12.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // thumbnail with its tools
        if (full) Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            val existing = if (editing != null && thumb == Store.ThumbChange.Keep) rememberPic(editing, Pic.THUMB, 720) else null
            val shown = preview ?: existing
            when {
                shown != null && thumb != Store.ThumbChange.Remove ->
                    Image(shown, "Thumbnail", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                thumb == Store.ThumbChange.Auto -> Text("The thumbnail is picked when it syncs", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Icon(Ic.Image, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            if (candidates.size > 1) {
                Row(Modifier.align(Alignment.BottomCenter).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundTool(Icons.Filled.KeyboardArrowLeft, "Previous picture") { showCandidate((candidate - 1 + candidates.size) % candidates.size) }
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) {
                        Text("${candidate + 1} / ${candidates.size}", Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 12.sp)
                    }
                    RoundTool(Icons.Filled.KeyboardArrowRight, "Next picture") { showCandidate((candidate + 1) % candidates.size) }
                }
            }
        }
        if (full) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { fetchPage(fill = false) }) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("From page")
            }
            OutlinedButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Ic.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Photo")
            }
            OutlinedButton(onClick = { run++; busy = false; thumb = Store.ThumbChange.Remove; preview = null; candidates.clear() }) {
                Icon(Icons.Filled.Close, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Remove")
            }
        }

        if (dupe != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Already saved" + lib.folderPath(dupe.folderId).let { if (it.isEmpty()) " (Uncategorized)" else " in $it" },
                        fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (onOpenExisting != null) TextButton(onClick = { onOpenExisting(dupe) }) { Text("Edit that one") }
                }
            }
        }

        if (full) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            Spacer(Modifier.size(8.dp))
            linkField()
        }

        // folder: the ones you used last, and all of them behind More
        Text("Folder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        val first = remember { folderId }
        val quick = remember(lib, folderId) {
            val picked = folderId?.let { lib.folderById[it] }
            val base = (listOfNotNull(first?.let { lib.folderById[it] }) + lib.recentFolders).distinct().take(5)
            if (picked != null && picked !in base) listOf(picked) + base else base
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in quick) PillChip(f.name, f.id == folderId, hexColor(f.color) ?: MaterialTheme.colorScheme.onSurfaceVariant) { folderId = if (folderId == f.id) null else f.id }
            PillChip(if (quick.isEmpty()) "Pick or make a folder" else "More…", false) { pickFolder = true }
        }
        if (folderId == null) Text("No folder: it goes to Uncategorized.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 5.dp))

        // tags
        FlowRow(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in tags) {
                InputChip(selected = false, onClick = { tags.remove(t) }, label = { Text("#$t") },
                    trailingIcon = { Icon(Icons.Filled.Close, "Remove $t", Modifier.size(16.dp)) })
            }
        }
        OutlinedTextField(
            tagInput,
            { v ->
                if (v.endsWith(",") || v.endsWith(" ") && v.trim().isNotEmpty() && v.trim() != tagInput.trim()) {
                    commitTag(v.trimEnd(',', ' '), tags); tagInput = ""
                } else tagInput = v
            },
            label = { Text("Add tags") }, singleLine = true, leadingIcon = { Icon(Ic.Tag, null, Modifier.size(18.dp)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commitTag(tagInput, tags); tagInput = "" }),
            modifier = Modifier.fillMaxWidth(),
        )
        val suggest = remember(tagInput, tags.size, lib) {
            val q = tagInput.trim().removePrefix("#").lowercase()
            lib.tags.map { it.first }.filter { t -> tags.none { it.equals(t, true) } && (q.isEmpty() || t.lowercase().contains(q)) }.take(12)
        }
        if (suggest.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in suggest) SuggestionChip(onClick = { tags.add(t); tagInput = "" }, label = { Text("#$t") })
            }
        }

        if (full) OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, minLines = 2, maxLines = 6,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))

        Button(onClick = ::save, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = 54.dp)) {
            Text(if (editing == null) "Save" else "Update", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    }

    if (pickFolder) {
        FolderPicker(lib, folderId, onPick = { folderId = it; pickFolder = false }, onDismiss = { pickFolder = false })
    }
}

private fun commitTag(raw: String, tags: MutableList<String>) {
    val t = raw.trim().removePrefix("#").trim().take(40)
    if (t.isNotEmpty() && tags.none { it.equals(t, true) }) tags.add(t)
}

@Composable
private fun RoundTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = Modifier.padding(horizontal = 6.dp).size(34.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp)) }
    }
}

/** Pick a folder: search, the tree, Uncategorized, and "Create" for a new one. */
@Composable
fun FolderPicker(
    lib: Library, selected: Long?, onPick: (Long?) -> Unit, onDismiss: () -> Unit,
    title: String = "Folder", allowCreate: Boolean = true, noneLabel: String = "Uncategorized",
) {
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Find or create a folder") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.size(8.dp))
                val rows = remember(q, lib) {
                    if (q.isBlank()) lib.tree
                    else lib.tree.filter { lib.folderPath(it.folder.id).contains(q.trim(), true) }.map { it.copy(depth = 0) }
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    if (allowCreate && q.isNotBlank() && lib.shownFolders.none { it.name.equals(q.trim(), true) }) {
                        item {
                            PickRow(Icons.Filled.Add, null, "Create \"${q.trim()}\"", 0, false) {
                                onPick(Store.createFolder(q.trim(), null).id)
                            }
                        }
                    }
                    if (q.isBlank()) item { PickRow(Ic.Inbox, null, noneLabel, 0, selected == null) { onPick(null) } }
                    items(rows, key = { it.folder.id }) { r ->
                        PickRow(Ic.Folder, hexColor(r.folder.color),
                            if (q.isBlank()) r.folder.name else lib.folderPath(r.folder.id), r.depth, r.folder.id == selected) {
                            onPick(r.folder.id)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun PickRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color?,
    label: String, depth: Int, selected: Boolean, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(start = (8 + depth * 18).dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}
