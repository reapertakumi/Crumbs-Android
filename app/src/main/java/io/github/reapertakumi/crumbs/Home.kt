package io.github.reapertakumi.crumbs

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

enum class Tab { HOME, FOLDERS, TAGS, TRASH, SETTINGS }

/** What the bookmark list shows. */
sealed interface Filter {
    data object All : Filter
    data object Uncategorized : Filter
    data class InFolder(val id: Long) : Filter
    data class WithTag(val tag: String) : Filter
}

/** The app once the server is set up: drawer, list, tabs and sheets. */
@Composable
fun CrumbsAppUi(activity: MainActivity) {
    val c = LocalContext.current
    val ready by Store.ready.collectAsState()
    var configured by remember { mutableStateOf(Prefs.configured(c) && signedIn(c)) }
    if (!configured) {
        LoginScreen(onDone = { configured = true; Sync.now(c) })
        return
    }
    if (!ready) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    Main(activity, onSignedOut = { configured = false })
}

@Composable
private fun Main(activity: MainActivity, onSignedOut: () -> Unit) {
    val c = LocalContext.current
    val lib by Store.lib.collectAsState()
    val look by Look.state.collectAsState()
    val status by Sync.status.collectAsState()
    val pendingAction by activity.action.collectAsState()
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val snack = remember { SnackbarHostState() }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var filter by remember { mutableStateOf<Filter>(Filter.All) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var editor by remember { mutableStateOf<EditorStart?>(null) }
    var menuFor by remember { mutableStateOf<Bookmark?>(null) }
    var moveIds by remember { mutableStateOf<Set<Long>?>(null) }
    var tagIds by remember { mutableStateOf<Set<Long>?>(null) }
    var addDialog by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<Folder?>(null) }
    var folderEdit by remember { mutableStateOf<Pair<Folder?, Long?>?>(null) } // (folder to edit, parent for a new one)

    LaunchedEffect(status.running) { if (!status.running) refreshing = false }
    LaunchedEffect(pendingAction) {
        when (pendingAction) {
            "ADD" -> addDialog = true
            "SYNC" -> { refreshing = true; Sync.now(c) }
            "SETTINGS" -> tab = Tab.SETTINGS
        }
        activity.action.value = null
    }

    fun trashWithUndo(ids: Set<Long>) {
        Store.trash(ids)
        selected = emptySet()
        scope.launch {
            val r = snack.showSnackbar(Ui.plural(ids.size, "crumb", "crumbs") + " moved to the trash", "Undo",
                duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) Store.restore(ids)
        }
    }

    fun show(f: Filter) {
        filter = f
        tab = Tab.HOME
        selected = emptySet()
        scope.launch { drawer.close() }
    }

    BackHandler(enabled = selected.isNotEmpty() || drawer.isOpen || searching || tab != Tab.HOME || filter != Filter.All) {
        when {
            selected.isNotEmpty() -> selected = emptySet()
            drawer.isOpen -> scope.launch { drawer.close() }
            searching -> { searching = false; query = "" }
            tab != Tab.HOME -> tab = Tab.HOME
            else -> filter = Filter.All
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = selected.isEmpty(),
        drawerContent = {
            DrawerContent(lib, look, status, filter, tab,
                onFilter = ::show,
                onTab = { tab = it; scope.launch { drawer.close() } },
                onFolderMenu = { folderMenu = it },
                onNewFolder = { folderEdit = null to null; scope.launch { drawer.close() } })
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snack) },
            topBar = {
                if (selected.isNotEmpty()) {
                    SelectionBar(selected.size,
                        onClose = { selected = emptySet() },
                        onAll = { selected = visible(lib, filter, query, look).map { it.id }.toSet() },
                        onMove = { moveIds = selected },
                        onTag = { tagIds = selected },
                        onTrash = { trashWithUndo(selected) })
                } else when (tab) {
                    Tab.HOME -> HomeBar(
                        title = titleOf(filter, lib), searching = searching, query = query,
                        look = look, status = status,
                        onMenu = { scope.launch { drawer.open() } },
                        onSearch = { searching = it; if (!it) query = "" },
                        onQuery = { query = it },
                        onView = { v -> Look.set(c) { it.copy(view = v) } },
                        onSort = { s -> Look.set(c) { it.copy(sort = s) } },
                        onSync = { refreshing = true; Sync.now(c) },
                    )
                    else -> TopAppBar(
                        title = { Text(when (tab) { Tab.FOLDERS -> "Folders"; Tab.TAGS -> "Tags"; Tab.TRASH -> "Trash"; else -> "Settings" }) },
                        navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") } },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                }
            },
            bottomBar = {
                if (look.bottomBar && selected.isEmpty()) BottomTabs(look, tab) { t ->
                    if (t == Tab.HOME && tab == Tab.HOME) filter = Filter.All
                    tab = t
                }
            },
            floatingActionButton = {
                if (tab == Tab.HOME && selected.isEmpty()) {
                    FloatingActionButton(onClick = { addDialog = true }, containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(Icons.Filled.Add, "Add crumb") }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    Tab.HOME -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true; Sync.now(c) }) {
                        BookmarkList(
                            lib, look, filter, query, selected, status,
                            onOpen = { b ->
                                if (selected.isNotEmpty()) selected = selected.toggle(b.id) else openLink(c, b.url)
                            },
                            onSelect = { b -> selected = selected.toggle(b.id) },
                            onMenu = { menuFor = it },
                            onTag = { show(Filter.WithTag(it)) },
                            onFilter = { filter = it },
                            onStatus = { if (status.signedOut || status.locked) tab = Tab.SETTINGS else { refreshing = true; Sync.now(c) } },
                        )
                    }
                    Tab.FOLDERS -> FoldersScreen(lib, onOpen = { show(Filter.InFolder(it.id)) }, onMenu = { folderMenu = it },
                        onUncategorized = { show(Filter.Uncategorized) }, onNew = { folderEdit = null to null })
                    Tab.TAGS -> TagsScreen(lib, onOpen = { show(Filter.WithTag(it)) })
                    Tab.TRASH -> TrashScreen(lib)
                    Tab.SETTINGS -> SettingsScreen(onSignedOut = onSignedOut)
                }
            }
        }
    }

    // ---- sheets and dialogs ----

    menuFor?.let { b ->
        BookmarkMenu(b, lib,
            onDismiss = { menuFor = null },
            onEdit = { editor = EditorStart(bookmark = b); menuFor = null },
            onMove = { moveIds = setOf(b.id); menuFor = null },
            onSelect = { selected = setOf(b.id); menuFor = null },
            onTrash = { trashWithUndo(setOf(b.id)); menuFor = null })
    }

    editor?.let { start ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { editor = null }, sheetState = sheet,
            containerColor = MaterialTheme.colorScheme.surface) {
            Box(Modifier.imePadding()) {
                BookmarkEditor(
                    start, lib,
                    onSave = { d ->
                        val b = start.bookmark
                        if (b == null) Store.add(d) else Store.edit(b.id, d)
                        editor = null
                    },
                    onCancel = { editor = null },
                    onOpenExisting = { editor = EditorStart(bookmark = it) },
                    onDelete = start.bookmark?.let { b -> { trashWithUndo(setOf(b.id)); editor = null } },
                )
            }
        }
    }

    moveIds?.let { ids ->
        val current = lib.bookmarks.firstOrNull { it.id in ids }?.folderId
        FolderPicker(lib, if (ids.size == 1) current else -1, title = "Move " + Ui.plural(ids.size, "crumb", "crumbs"),
            onPick = { f -> Store.move(ids, f); moveIds = null; selected = emptySet() },
            onDismiss = { moveIds = null })
    }

    tagIds?.let { ids ->
        TagDialog(lib, onDismiss = { tagIds = null }) { t -> Store.addTag(ids, t); tagIds = null; selected = emptySet() }
    }

    if (addDialog) {
        AddDialog(onDismiss = { addDialog = false }) { url ->
            addDialog = false
            val folder = (filter as? Filter.InFolder)?.id ?: Prefs.lastFolder(c).takeIf { it > 0 && Prefs.rememberFolder(c) }
            editor = EditorStart(url = url, folderId = folder?.takeIf { lib.folderById.containsKey(it) })
        }
    }

    folderMenu?.let { f ->
        FolderMenu(f, onDismiss = { folderMenu = null },
            onOpen = { show(Filter.InFolder(f.id)); folderMenu = null },
            onEdit = { folderEdit = f to f.parentId; folderMenu = null },
            onNewSub = { folderEdit = null to f.id; folderMenu = null },
            onDelete = {
                Store.deleteFolder(f.id)
                if (filter == Filter.InFolder(f.id)) filter = Filter.All
                folderMenu = null
            })
    }

    folderEdit?.let { (f, parent) ->
        FolderDialog(lib, f, parent, onDismiss = { folderEdit = null }) { name, p, color ->
            if (f == null) Store.createFolder(name, p, color) else Store.editFolder(f.id, name, p, color)
            folderEdit = null
        }
    }

    LaunchedEffect(status.notes) {
        if (status.notes.isNotEmpty()) Toast.makeText(c, status.notes.take(3).joinToString("\n"), Toast.LENGTH_LONG).show()
    }
}

private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

private fun titleOf(f: Filter, lib: Library) = when (f) {
    Filter.All -> "All crumbs"
    Filter.Uncategorized -> "Uncategorized"
    is Filter.InFolder -> lib.folderById[f.id]?.name ?: "Folder"
    is Filter.WithTag -> "#" + f.tag
}

/** The bookmarks the list shows, filtered and sorted. */
fun visible(lib: Library, filter: Filter, query: String, look: Look): List<Bookmark> {
    val folders: Set<Long>? = (filter as? Filter.InFolder)?.let { if (look.subfolders) lib.withSubfolders(it.id) else setOf(it.id) }
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val list = lib.live.filter { b ->
        when (filter) {
            Filter.All -> true
            Filter.Uncategorized -> b.folderId == null || !lib.folderById.containsKey(b.folderId)
            is Filter.InFolder -> b.folderId != null && b.folderId in folders!!
            is Filter.WithTag -> b.tags.any { it.equals(filter.tag, true) }
        } && (words.isEmpty() || words.all { w ->
            b.name.contains(w, true) || b.url.contains(w, true) || b.description.contains(w, true) ||
                b.tags.any { it.contains(w.removePrefix("#"), true) }
        })
    }
    return when (look.sort) {
        "old" -> list.sortedWith(compareBy({ it.created }, { it.id }))
        "az" -> list.sortedBy { it.title.lowercase() }
        "updated" -> list.sortedByDescending { maxOf(it.updated, it.editedAt) }
        "site" -> list.sortedWith(compareBy({ it.host }, { it.title.lowercase() }))
        else -> list.sortedWith(compareByDescending<Bookmark> { it.created }.thenByDescending { it.id })
    }
}

// ---- the list ----

@Composable
private fun BookmarkList(
    lib: Library, look: Look, filter: Filter, query: String, selected: Set<Long>, status: Sync.Status,
    onOpen: (Bookmark) -> Unit, onSelect: (Bookmark) -> Unit, onMenu: (Bookmark) -> Unit,
    onTag: (String) -> Unit, onFilter: (Filter) -> Unit, onStatus: () -> Unit,
) {
    val items = remember(lib, filter, query, look.sort, look.subfolders) { visible(lib, filter, query, look) }
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp
    val cols = when (look.view) { "dense" -> GridCells.Adaptive(104.dp); "list" -> GridCells.Adaptive(340.dp); else -> GridCells.Adaptive(158.dp) }
    val thumbPx = with(density) {
        when (look.view) {
            "dense" -> (width / maxOf(1, width / 104)).dp.roundToPx()
            "list" -> 112.dp.roundToPx()
            else -> (width / maxOf(1, width / 158)).dp.roundToPx()
        }
    }
    val style = remember(look, thumbPx, lib.tagColors) {
        CardStyle(look.showTags, look.showDesc, look.showSite, look.showFavicon, thumbPx, lib.tagColors)
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(filter, query) { grid.scrollToItem(0) }
    val spacing = if (look.view == "list") 2.dp else if (look.view == "dense") 8.dp else 10.dp

    LazyVerticalGrid(
        columns = cols, state = grid,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (status.message.isNotEmpty() && (!status.reached || status.locked || status.signedOut)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "status", contentType = "status") { StatusBanner(status, onStatus) }
        }
        // subfolders of the folder you're in, as chips
        val sub = when (filter) {
            Filter.All -> lib.tree.filter { it.depth == 0 }.map { it.folder }
            is Filter.InFolder -> lib.shownFolders.filter { it.parentId == filter.id }.sortedBy { it.position }
            else -> emptyList()
        }
        if (sub.isNotEmpty() && query.isBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "folders", contentType = "folders") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(sub, key = { it.id }) { f ->
                        FilterChip(selected = false, onClick = { onFilter(Filter.InFolder(f.id)) },
                            label = { Text(f.name, maxLines = 1) },
                            leadingIcon = { Icon(Ic.Folder, null, Modifier.size(18.dp), tint = hexColor(f.color) ?: MaterialTheme.colorScheme.onSurfaceVariant) })
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "count", contentType = "count") {
            Text(
                Ui.plural(items.size, "crumb", "crumbs") + if (query.isNotBlank()) " found" else "",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
        if (items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "empty", contentType = "empty") { Empty(query.isNotBlank()) }
        }
        items(items, key = { it.id }, contentType = { look.view }) { b ->
            val sel = b.id in selected
            when (look.view) {
                "list" -> ListRow(b, style, if (filter is Filter.InFolder) "" else lib.folderById[b.folderId ?: 0]?.name.orEmpty(), sel,
                    { onOpen(b) }, { onSelect(b) }, { onMenu(b) }, onTag)
                "dense" -> DenseCard(b, style, sel, { onOpen(b) }, { onSelect(b) })
                else -> GridCard(b, style, sel, { onOpen(b) }, { onSelect(b) }, { onMenu(b) }, onTag)
            }
        }
    }
}

@Composable
private fun Empty(search: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (search) Icons.Filled.Search else Ic.Bookmarks, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(if (search) "Nothing found" else "No crumbs here yet", style = MaterialTheme.typography.titleMedium)
        Text(if (search) "Try other words." else "Tap + or share a link to Crumbs from any app.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

@Composable
private fun StatusBanner(s: Sync.Status, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (s.locked) Icons.Filled.Lock else if (s.signedOut) Icons.Filled.Warning else Ic.CloudOff, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(s.message, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(if (s.locked || s.signedOut) "Fix" else "Retry", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
}

// ---- bars ----

@Composable
private fun HomeBar(
    title: String, searching: Boolean, query: String, look: Look, status: Sync.Status,
    onMenu: () -> Unit, onSearch: (Boolean) -> Unit, onQuery: (String) -> Unit,
    onView: (String) -> Unit, onSort: (String) -> Unit, onSync: () -> Unit,
) {
    var sortMenu by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        navigationIcon = {
            if (searching) IconButton(onClick = { onSearch(false) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") }
            else IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, "Folders and tags") }
        },
        title = {
            if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                TextField(
                    query, onQuery, placeholder = { Text("Search crumbs") }, singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Clear") } },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            } else {
                Column {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    val sub = when {
                        status.running -> "Syncing…"
                        !status.reached -> "Offline"
                        else -> ""
                    }
                    if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        actions = {
            if (!searching) IconButton(onClick = { onSearch(true) }) { Icon(Icons.Filled.Search, "Search") }
            val next = when (look.view) { "grid" -> "list"; "list" -> "dense"; else -> "grid" }
            IconButton(onClick = { onView(next) }) {
                Icon(when (look.view) { "list" -> Ic.ListView; "dense" -> Ic.Dense; else -> Ic.Grid }, "View: ${look.view}, tap for $next")
            }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.MoreVert, "Sort and more") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    for ((k, label) in listOf("new" to "Newest first", "old" to "Oldest first", "az" to "Name A–Z",
                        "updated" to "Recently changed", "site" to "By site")) {
                        DropdownMenuItem(text = { Text(label, fontWeight = if (look.sort == k) FontWeight.Bold else FontWeight.Normal) },
                            leadingIcon = { if (look.sort == k) Icon(Ic.Sort, null) }, onClick = { onSort(k); sortMenu = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Sync now") }, leadingIcon = { Icon(Ic.Sync, null) }, onClick = { onSync(); sortMenu = false })
                    val c = LocalContext.current
                    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    DropdownMenuItem(
                        text = { Text(if (isDark) "Light mode" else "Dark mode") },
                        leadingIcon = { Icon(if (isDark) Ic.LightMode else Ic.DarkMode, null) },
                        onClick = { Look.set(c) { it.copy(dark = if (isDark) "light" else "dark") }; sortMenu = false },
                    )
                }
            }
        },
    )
}

@Composable
private fun SelectionBar(n: Int, onClose: () -> Unit, onAll: () -> Unit, onMove: () -> Unit, onTag: () -> Unit, onTrash: () -> Unit) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cancel selection") } },
        title = { Text("$n selected") },
        actions = {
            IconButton(onClick = onAll) { Icon(Ic.SelectAll, "Select all") }
            IconButton(onClick = onMove) { Icon(Ic.Move, "Move to folder") }
            IconButton(onClick = onTag) { Icon(Ic.Tag, "Add a tag") }
            IconButton(onClick = onTrash) { Icon(Icons.Filled.Delete, "Move to trash") }
        },
    )
}

@Composable
private fun BottomTabs(look: Look, tab: Tab, onTab: (Tab) -> Unit) {
    val tabs = buildList {
        add(Triple(Tab.HOME, "Crumbs", Icons.Filled.Home))
        if (look.tabFolders) add(Triple(Tab.FOLDERS, "Folders", Ic.Folder))
        if (look.tabTags) add(Triple(Tab.TAGS, "Tags", Ic.Tag))
        if (look.tabTrash) add(Triple(Tab.TRASH, "Trash", Icons.Filled.Delete))
        if (look.tabSettings) add(Triple(Tab.SETTINGS, "Settings", Icons.Filled.Settings))
    }
    if (tabs.size < 2) return
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
        for ((t, label, icon) in tabs) {
            NavigationBarItem(selected = tab == t, onClick = { onTab(t) }, icon = { Icon(icon, null) }, label = { Text(label) })
        }
    }
}

// ---- the drawer ----

@Composable
private fun DrawerContent(
    lib: Library, look: Look, status: Sync.Status, filter: Filter, tab: Tab,
    onFilter: (Filter) -> Unit, onTab: (Tab) -> Unit, onFolderMenu: (Folder) -> Unit, onNewFolder: () -> Unit,
) {
    val c = LocalContext.current
    var open by rememberSaveable { mutableStateOf(setOf<Long>()) }
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surface, windowInsets = WindowInsets(0)) {
        androidx.compose.foundation.lazy.LazyColumn(Modifier.statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            item {
                Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Crumbs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            listOf(Prefs.user(c), if (status.running) "syncing…" else if (!status.reached) "offline" else "synced " + Ui.ago(status.lastOk))
                                .filter { it.isNotEmpty() }.joinToString(" · "),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                DrawerRow(Ic.Bookmarks, null, "All crumbs", lib.live.size, tab == Tab.HOME && filter == Filter.All) { onFilter(Filter.All) }
                DrawerRow(Ic.Inbox, null, "Uncategorized", lib.counts[null] ?: 0, filter == Filter.Uncategorized) { onFilter(Filter.Uncategorized) }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Folders", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = onNewFolder, modifier = Modifier.size(32.dp)) { Icon(Ic.NewFolder, "New folder", Modifier.size(20.dp)) }
                }
            }
            // the tree, with subfolders folded away until you open them
            val rows = ArrayList<FolderRow>()
            var hideBelow = Int.MAX_VALUE
            for (r in lib.tree) {
                if (r.depth > hideBelow) continue
                hideBelow = if (r.hasKids && r.folder.id !in open) r.depth else Int.MAX_VALUE
                rows.add(r)
            }
            items(rows.size, key = { rows[it].folder.id }) { i ->
                val r = rows[i]
                val f = r.folder
                val total = remember(lib, f.id) { lib.withSubfolders(f.id).sumOf { lib.counts[it] ?: 0 } }
                FolderDrawerRow(f, r.depth, r.hasKids, f.id in open, total, filter == Filter.InFolder(f.id) && tab == Tab.HOME,
                    onClick = { onFilter(Filter.InFolder(f.id)) },
                    onToggle = { open = if (f.id in open) open - f.id else open + f.id },
                    onLong = { onFolderMenu(f) })
            }
            if (look.drawerTags && lib.tags.isNotEmpty()) {
                item {
                    Text("Tags", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
                }
                items(lib.tags.take(40), key = { "tag:" + it.first }) { (t, n) ->
                    DrawerRow(Ic.Tag, hexColor(lib.tagColors[t]), t, n, filter == Filter.WithTag(t)) { onFilter(Filter.WithTag(t)) }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                DrawerRow(Icons.Filled.Delete, null, "Trash", lib.trash.size, tab == Tab.TRASH) { onTab(Tab.TRASH) }
                DrawerRow(Icons.Filled.Settings, null, "Settings", null, tab == Tab.SETTINGS) { onTab(Tab.SETTINGS) }
            }
        }
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, tint: Color?, label: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        icon = { Icon(icon, null, Modifier.size(22.dp), tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant) },
        badge = { if (count != null) Text("$count", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        selected = selected, onClick = onClick, modifier = Modifier.height(46.dp),
    )
}

@Composable
private fun FolderDrawerRow(
    f: Folder, depth: Int, hasKids: Boolean, isOpen: Boolean, count: Int, selected: Boolean,
    onClick: () -> Unit, onToggle: () -> Unit, onLong: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(start = (depth * 16).dp)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(22.dp))
            .androidx_combined(onClick, onLong),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clickable(enabled = hasKids, onClick = onToggle), contentAlignment = Alignment.Center) {
            if (hasKids) Icon(Ic.Expand, if (isOpen) "Fold" else "Unfold",
                Modifier.size(18.dp).then(if (isOpen) Modifier.rotate90() else Modifier), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (isOpen) Ic.FolderOpen else Ic.Folder, null, Modifier.size(20.dp), tint = hexColor(f.color) ?: MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (f.pending) Icon(Ic.Sync, "Waiting to sync", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$count", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, end = 16.dp))
    }
}

private fun Modifier.androidx_combined(onClick: () -> Unit, onLong: () -> Unit) =
    this.then(Modifier.clip(RoundedCornerShape(22.dp)).combinedClickable(onClick = onClick, onLongClick = onLong))

private fun Modifier.rotate90() = this.then(Modifier.graphicsLayer(rotationZ = 90f))

// ---- small sheets and dialogs ----

@Composable
private fun BookmarkMenu(
    b: Bookmark, lib: Library, onDismiss: () -> Unit,
    onEdit: () -> Unit, onMove: () -> Unit, onSelect: () -> Unit, onTrash: () -> Unit,
) {
    val c = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
                Text(b.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(b.url, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val path = lib.folderPath(b.folderId)
                Text((path.ifEmpty { "Uncategorized" }) + if (b.pending) " · waiting to sync" else "", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (b.error.isNotEmpty()) Text(b.error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            MenuRow(Ic.OpenIn, "Open") { openLink(c, b.url); onDismiss() }
            MenuRow(Icons.Filled.Edit, "Edit", onEdit)
            MenuRow(Icons.Filled.Share, "Share") { shareLink(c, b); onDismiss() }
            MenuRow(Ic.Copy, "Copy link") { copyLink(c, b.url); onDismiss() }
            MenuRow(Ic.Move, "Move to folder", onMove)
            MenuRow(Ic.SelectAll, "Select", onSelect)
            MenuRow(Icons.Filled.Delete, "Move to trash", onTrash)
        }
    }
}

@Composable
fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, fontSize = 16.sp)
    }
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onGo: (String) -> Unit) {
    val c = LocalContext.current
    var url by remember { mutableStateOf(clipboardLink(c) ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add crumb") },
        text = {
            OutlinedTextField(url, { url = it }, label = { Text("Link") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    IconButton(onClick = { clipboardLink(c)?.let { url = it } }) { Icon(Ic.Paste, "Paste") }
                }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(enabled = url.isNotBlank(), onClick = {
                val u = Links.find(url) ?: url.trim()
                onGo(if (Prefs.cleanLinks(c)) Links.clean(u) else u)
            }) { Text("Next") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TagDialog(lib: Library, onDismiss: () -> Unit, onTag: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a tag") },
        text = {
            Column {
                OutlinedTextField(t, { t = it }, singleLine = true, placeholder = { Text("tag") }, modifier = Modifier.fillMaxWidth())
                val suggest = lib.tags.map { it.first }.filter { t.isBlank() || it.contains(t.trim(), true) }.take(8)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                    items(suggest) { s -> FilterChip(false, { onTag(s) }, label = { Text("#$s") }) }
                }
            }
        },
        confirmButton = { TextButton(enabled = t.isNotBlank(), onClick = { onTag(t.trim().removePrefix("#")) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
