package io.github.reapertakumi.crumbs

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

enum class Tab { HOME, FOLDERS, TAGS, TRASH, SETTINGS }

/** What the bookmark list shows. */
sealed interface Filter {
    data object All : Filter
    data object Uncategorized : Filter
    data object Favorites : Filter
    data object Broken : Filter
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
    var navSheet by remember { mutableStateOf(false) }
    var toTop by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<Folder?>(null) }
    var folderEdit by remember { mutableStateOf<Pair<Folder?, Long?>?>(null) } // (folder to edit, parent for a new one)

    /** Opens the editor for a new crumb, with the link from the clipboard if there is one. */
    fun add() {
        val folder = (filter as? Filter.InFolder)?.id ?: Prefs.lastFolder(c).takeIf { it > 0 && Prefs.rememberFolder(c) }
        val link = clipboardLink(c)?.takeIf { lib.findUrl(it) == null }.orEmpty()
        editor = EditorStart(url = if (Prefs.cleanLinks(c)) Links.clean(link) else link, folderId = folder?.takeIf { lib.folderById.containsKey(it) })
    }

    LaunchedEffect(status.running) { if (!status.running) refreshing = false }
    LaunchedEffect(pendingAction) {
        when (pendingAction) {
            "ADD" -> add()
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
        navSheet = false
        scope.launch { drawer.close() }
    }
    fun go(t: Tab) {
        tab = t
        selected = emptySet()
        navSheet = false
        scope.launch { drawer.close() }
    }
    val hasDrawer = look.layout == "compact" || look.layout == "menu"

    BackHandler(enabled = selected.isNotEmpty() || drawer.isOpen || searching || query.isNotEmpty() || tab != Tab.HOME || filter != Filter.All) {
        when {
            selected.isNotEmpty() -> selected = emptySet()
            drawer.isOpen -> scope.launch { drawer.close() }
            tab == Tab.TRASH && look.layout == "bar" -> tab = Tab.SETTINGS
            tab != Tab.HOME -> tab = Tab.HOME
            searching || query.isNotEmpty() -> { searching = false; query = "" }
            else -> filter = Filter.All
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = (hasDrawer && selected.isEmpty()) || drawer.isOpen,
        drawerContent = {
            if (hasDrawer) ModalDrawerSheet(drawerContainerColor = LocalSkin.current.side, drawerContentColor = LocalSkin.current.sideFg, windowInsets = WindowInsets(0)) {
                NavList(lib, look, status, filter, tab, sheet = false, onFilter = ::show, onTab = ::go, onFolderMenu = { folderMenu = it },
                    onNewFolder = { folderEdit = null to null; scope.launch { drawer.close() } })
            }
            // without a width, "closed" and "open" are the same place, and the menu would show after changing the layout
            else Spacer(Modifier.width(300.dp).fillMaxHeight())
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
                } else if (tab != Tab.HOME) {
                    TopStrip {
                        if (hasDrawer) IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
                        else if (look.layout == "dock" || tab == Tab.TRASH) BackButton("Back") { tab = if (look.layout == "bar") Tab.SETTINGS else Tab.HOME }
                        BarTitle(when (tab) {
                            Tab.FOLDERS -> "Folders"; Tab.TAGS -> "Tags"; Tab.TRASH -> "Trash"
                            else -> if (look.layout == "bar") "You" else "Settings"
                        }, status)
                        if (tab == Tab.FOLDERS) IconButton(onClick = { folderEdit = null to null }) { Icon(Ic.NewFolder, "New folder") }
                    }
                } else {
                    val more: @Composable () -> Unit = {
                        MoreMenu(look, (filter as? Filter.InFolder)?.let { lib.folderById[it.id] }, onFolder = { folderMenu = it },
                            onSync = { refreshing = true; Sync.now(c) })
                    }
                    val openMenu = { scope.launch { drawer.open() }; Unit }
                    if (searching) TopStrip {
                        BackButton("Close search") { searching = false; query = "" }
                        SearchBox(query, { query = it }, Modifier.weight(1f).padding(end = 8.dp), hint = hint(filter, lib), focus = true)
                    } else when (look.layout) {
                        "dock" -> TopStrip(below = { FilterChips(lib, filter, ::show) }) {
                            Spacer(Modifier.width(8.dp)); Logo(30)
                            BarTitle("Crumbs", status)
                            more()
                            Avatar { go(Tab.SETTINGS) }
                        }
                        "compact" -> TopStrip {
                            IconButton(onClick = openMenu) { Icon(Icons.Filled.Menu, "Menu") }
                            Logo(28)
                            BarTitle("", status)
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                            more()
                        }
                        "menu" -> TopStrip(below = {
                            SearchBox(query, { query = it }, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp), hint = hint(filter, lib))
                        }) {
                            IconButton(onClick = openMenu) { Icon(Icons.Filled.Menu, "Menu") }
                            Logo(28)
                            BarTitle("Crumbs", status)
                            more()
                            SolidAdd(::add)
                            Spacer(Modifier.width(2.dp))
                        }
                        else -> TopStrip {
                            if (filter == Filter.All) { Spacer(Modifier.width(8.dp)); Logo(30) } else BackButton("Back to Home") { filter = Filter.All }
                            BarTitle(if (filter == Filter.All) "Crumbs" else titleOf(filter, lib), status)
                            more()
                        }
                    }
                }
            },
            bottomBar = {
                if (selected.isEmpty()) Column(if (look.layout == "bar" || (look.layout == "dock" && tab == Tab.HOME)) Modifier else Modifier.navigationBarsPadding()) {
                    UpdateBar()
                    if (look.layout == "bar") BottomBar(tab, searching,
                        onHome = { if (tab == Tab.HOME) { filter = Filter.All; if (!searching && query.isEmpty()) toTop++ }; searching = false; query = ""; tab = Tab.HOME },
                        onFolders = { tab = Tab.FOLDERS }, onAdd = ::add,
                        onSearch = { tab = Tab.HOME; searching = true }, onYou = { tab = Tab.SETTINGS })
                    else if (look.layout == "dock" && tab == Tab.HOME) Dock(query, hint(filter, lib), { query = it }, onMenu = { navSheet = true }, onAdd = ::add)
                }
            },
            floatingActionButton = {
                if (tab == Tab.HOME && selected.isEmpty() && look.layout == "compact") {
                    FloatingActionButton(onClick = ::add, containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(Icons.Filled.Add, "Add crumb") }
                }
            },
            contentWindowInsets = WindowInsets.navigationBars,
        ) { pad ->
            // lists run on behind the bar at the bottom and end above it
            val bottom = pad.calculateBottomPadding() + 16.dp
            Box(Modifier.padding(top = pad.calculateTopPadding()).fillMaxSize()) {
                when (tab) {
                    Tab.HOME -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true; Sync.now(c) }) {
                        BookmarkList(
                            lib, look, filter, query, selected, status, toTop, bottom + if (look.layout == "compact") 72.dp else 0.dp,
                            onOpen = { b ->
                                if (selected.isNotEmpty()) selected = selected.toggle(b.id) else openLink(c, b.url)
                            },
                            onSelect = { b -> selected = selected.toggle(b.id) },
                            onMenu = { menuFor = it },
                            onTag = { show(Filter.WithTag(it)) },
                            onFilter = { filter = it },
                            onFolders = { if (look.layout == "bar") tab = Tab.FOLDERS else if (hasDrawer) scope.launch { drawer.open() } else navSheet = true },
                            onStatus = { if (status.signedOut || status.locked) tab = Tab.SETTINGS else { refreshing = true; Sync.now(c) } },
                            onStar = { Store.star(listOf(it.id), !it.pinned) },
                            onMove = { moveIds = setOf(it.id) },
                            onTrash = { trashWithUndo(setOf(it.id)) },
                        )
                    }
                    Tab.FOLDERS, Tab.TAGS -> FoldersScreen(lib, bottom, tags = tab == Tab.TAGS, onTags = { tab = if (it) Tab.TAGS else Tab.FOLDERS },
                        onFilter = ::show, onMenu = { folderMenu = it })
                    Tab.TRASH -> TrashScreen(lib, bottom)
                    Tab.SETTINGS -> SettingsScreen(bottom, onSignedOut = onSignedOut) {
                        if (look.layout == "bar") YouCard(lib, status, onTrash = { tab = Tab.TRASH }, onBroken = { show(Filter.Broken) }, onFavorites = { show(Filter.Favorites) })
                    }
                }
            }
        }
    }

    // ---- sheets and dialogs ----

    if (navSheet) ModalBottomSheet(onDismissRequest = { navSheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LocalSkin.current.side, contentColor = LocalSkin.current.sideFg) {
        NavList(lib, look, status, filter, tab, sheet = true, onFilter = ::show, onTab = ::go, onFolderMenu = { folderMenu = it },
            onNewFolder = { folderEdit = null to null; navSheet = false })
    }

    AskForNotifications()

    menuFor?.let { b ->
        BookmarkMenu(b, lib,
            onDismiss = { menuFor = null },
            onEdit = { editor = EditorStart(bookmark = b); menuFor = null },
            onMove = { moveIds = setOf(b.id); menuFor = null },
            onSelect = { selected = setOf(b.id); menuFor = null },
            onStar = { Store.star(listOf(b.id), !b.pinned); menuFor = null },
            onTrash = { trashWithUndo(setOf(b.id)); menuFor = null })
    }

    editor?.let { start ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { editor = null }, sheetState = sheet,
            containerColor = MaterialTheme.colorScheme.surface) {
            Box(Modifier.imePadding()) { androidx.compose.runtime.key(start) {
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
            } }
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
    Filter.All -> "Home"
    Filter.Uncategorized -> "Uncategorized"
    Filter.Favorites -> "Favorites"
    Filter.Broken -> "Broken links"
    is Filter.InFolder -> lib.folderById[f.id]?.name ?: "Folder"
    is Filter.WithTag -> "#" + f.tag
}

private fun hint(f: Filter, lib: Library) = if (f == Filter.All) "Search crumbs" else "Search in " + titleOf(f, lib)

/** The bookmarks the list shows, filtered and sorted. */
fun visible(lib: Library, filter: Filter, query: String, look: Look): List<Bookmark> {
    val folders: Set<Long>? = (filter as? Filter.InFolder)?.let { if (look.subfolders) lib.withSubfolders(it.id) else setOf(it.id) }
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val list = lib.live.filter { b ->
        when (filter) {
            Filter.All -> true
            Filter.Uncategorized -> b.folderId == null || !lib.folderById.containsKey(b.folderId)
            Filter.Favorites -> b.pinned
            Filter.Broken -> b.link == 2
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
    lib: Library, look: Look, filter: Filter, query: String, selected: Set<Long>, status: Sync.Status, toTop: Int, bottom: androidx.compose.ui.unit.Dp,
    onOpen: (Bookmark) -> Unit, onSelect: (Bookmark) -> Unit, onMenu: (Bookmark) -> Unit,
    onTag: (String) -> Unit, onFilter: (Filter) -> Unit, onFolders: () -> Unit, onStatus: () -> Unit,
    onStar: (Bookmark) -> Unit, onMove: (Bookmark) -> Unit, onTrash: (Bookmark) -> Unit,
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
    val newest = remember(lib) { lib.live.sortedByDescending { it.created }.take(10) }
    val day = System.currentTimeMillis() / 86_400_000L
    val again = remember(lib, day) { rediscover(lib, day) }
    val style = remember(look.showTags, look.showDesc, look.showSite, look.showFavicon, look.layout, thumbPx, lib.tagColors) {
        CardStyle(look.showTags, look.showDesc, look.showSite, look.showFavicon, thumbPx, lib.tagColors, plain = look.layout == "dock")
    }
    val grid = rememberLazyGridState()
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(filter, query) { if (first) first = false else grid.scrollToItem(0) }
    LaunchedEffect(toTop) { if (toTop > 0) grid.animateScrollToItem(0) }
    val home = filter == Filter.All && query.isBlank()
    val panels = home && look.panels && lib.live.isNotEmpty() && (look.layout == "bar" || look.layout == "menu")
    val hero = home && look.panels && look.layout == "dock" && look.view == "grid" && items.size > 2
    val spacing = if (look.view == "list") 2.dp else if (look.view == "dense") 8.dp else LocalSkin.current.gap.dp
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    LazyVerticalGrid(
        columns = cols, state = grid,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottom),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (status.message.isNotEmpty() && (!status.reached || status.locked || status.signedOut)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "status", contentType = "status") { StatusBanner(status, onStatus) }
        }
        // subfolders of the folder you're in, as chips
        val sub = when (filter) {
            is Filter.InFolder -> lib.shownFolders.filter { it.parentId == filter.id }.sortedBy { it.position }
            else -> emptyList()
        }
        if (sub.isNotEmpty() && query.isBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "folders", contentType = "folders") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(sub, key = { it.id }) { f ->
                        PillChip(f.name, false, hexColor(f.color)) { onFilter(Filter.InFolder(f.id)) }
                    }
                }
            }
        }
        if (panels) {
            item(span = full, key = "stats", contentType = "stats") { StatStrip(lib, onFolders, onFilter) }
            item(span = full, key = "newest", contentType = "newest") {
                Column {
                    Heading("Newest")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(newest, key = { it.id }) { b -> PicCard(b, style, { onOpen(b) }, { onMenu(b) }) }
                    }
                }
            }
            if (look.layout == "bar" && again.isNotEmpty()) item(span = full, key = "again", contentType = "again") {
                Column {
                    Heading("Rediscover", "New ones daily")
                    for (b in again) ListRow(b, style.copy(showDesc = false, showTags = false, thumbPx = 280), lib.folderById[b.folderId ?: 0], b.id in selected, { onOpen(b) }, { onSelect(b) }, { onMenu(b) }, onTag)
                }
            }
        }
        item(span = full, key = "count", contentType = "count") {
            val n = Ui.plural(items.size, "crumb", "crumbs") + if (query.isNotBlank()) " found" else ""
            if (look.layout == "bar" && !home) Text(if (filter == Filter.Uncategorized && query.isBlank()) "$n without a folder" else n, fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            else if (panels) Heading("All crumbs", sortName(look.sort))
            else if (home && look.layout != "compact") Spacer(Modifier.height(1.dp))
            else Column {
                Heading(if (query.isNotBlank() && home) "Search" else titleOf(filter, lib), big = true)
                val extra = if (!home) "" else (if (lib.loose > 0) " · ${lib.loose} to sort" else "") + if (lib.broken > 0) " · " + Ui.plural(lib.broken, "broken link", "broken links") else ""
                Text(n + extra, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
            }
        }
        if (items.isEmpty()) {
            item(span = full, key = "empty", contentType = "empty") { Empty(query.isNotBlank(), filter) }
        }
        items(items, key = { it.id }, contentType = { look.view }, span = { GridItemSpan(if (hero && it.id == items[0].id) maxLineSpan else 1) }) { b ->
            val sel = b.id in selected
            when {
                hero && b.id == items[0].id -> HeroCard(b, style.copy(thumbPx = style.thumbPx * 2), lib.folderById[b.folderId ?: 0], sel, { onOpen(b) }, { onSelect(b) }, { onMenu(b) })
                look.view == "list" -> {
                    val row = @Composable {
                        ListRow(b, style, if (filter is Filter.InFolder) null else lib.folderById[b.folderId ?: 0], sel, { onOpen(b) }, { onSelect(b) }, { onMenu(b) }, onTag)
                    }
                    if (look.swipe && selected.isEmpty()) SwipeRow(b, { onStar(b) }, { onMove(b) }, { onTrash(b) }) { row() } else row()
                }
                look.view == "dense" -> DenseCard(b, style, sel, { onOpen(b) }, { onSelect(b) })
                else -> GridCard(b, style, sel, { onOpen(b) }, { onSelect(b) }, { onMenu(b) }, onTag)
            }
        }
    }
}

@Composable
private fun Empty(search: Boolean, filter: Filter) {
    Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (search) Icons.Filled.Search else Ic.Bookmarks, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(if (search) "Nothing found" else if (filter == Filter.Uncategorized) "Everything has a folder" else "No crumbs here yet", style = MaterialTheme.typography.titleMedium)
        Text(if (search) "Try other words." else when (filter) {
            Filter.Uncategorized -> "New crumbs without a folder land here."
            Filter.Favorites -> "Star a crumb in its ⋮ menu to keep it here."
            Filter.Broken -> "Crumbs checks your links when you ask it to in the web page's settings."
            else -> "Tap + or share a link to Crumbs from any app."
        }, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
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

private val SORTS = listOf("new" to "Newest first", "old" to "Oldest first", "az" to "Name A–Z", "updated" to "Recently changed", "site" to "By site")
private fun sortName(k: String) = SORTS.firstOrNull { it.first == k }?.second.orEmpty()

/** Sorting, the view and a few quick actions. */
@Composable
private fun MoreMenu(look: Look, folder: Folder?, onFolder: (Folder) -> Unit, onSync: () -> Unit) {
    val c = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Ic.Sort, "Sort and view") }
        DropdownMenu(open, { open = false }) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, name, icon) in listOf(Triple("grid", "Grid", Ic.Grid), Triple("list", "List", Ic.ListView), Triple("dense", "Dense", Ic.Dense))) {
                    val on = look.view == k
                    Surface(onClick = { Look.set(c) { it.copy(view = k) } }, shape = RoundedCornerShape(12.dp),
                        color = if (on) MaterialTheme.colorScheme.primary else Color.Transparent, contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) {
                        Box(Modifier.size(64.dp, 48.dp), contentAlignment = Alignment.Center) { Icon(icon, name) }
                    }
                }
            }
            HorizontalDivider()
            for ((k, label) in SORTS) DropdownMenuItem(text = { Text(label, fontWeight = if (look.sort == k) FontWeight.Bold else FontWeight.Normal) },
                trailingIcon = { if (look.sort == k) Icon(Icons.Filled.Check, "Selected") }, onClick = { Look.set(c) { it.copy(sort = k) }; open = false })
            HorizontalDivider()
            if (folder != null) DropdownMenuItem(text = { Text("Folder options") }, leadingIcon = { Icon(Ic.Folder, null) }, onClick = { onFolder(folder); open = false })
            DropdownMenuItem(text = { Text("Sync now") }, leadingIcon = { Icon(Ic.Sync, null) }, onClick = { onSync(); open = false })
            val isDark = LocalSkin.current.dark
            DropdownMenuItem(
                text = { Text(if (isDark) "Light mode" else "Dark mode") },
                leadingIcon = { Icon(if (isDark) Ic.LightMode else Ic.DarkMode, null) },
                onClick = { Look.set(c) { it.copy(dark = if (isDark) "light" else "dark") }; open = false },
            )
        }
    }
}

/** Android 13+: asks once, so the app can tell you about updates. */
@Composable
private fun AskForNotifications() {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    val c = LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val p = Prefs.p(c)
        if (!Updater.autoCheck(c) || p.getBoolean("askedNotify", false)) return@LaunchedEffect
        p.edit().putBoolean("askedNotify", true).apply()
        if (c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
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

// ---- the menu (from the side, or from the bottom) ----

@Composable
private fun NavList(
    lib: Library, look: Look, status: Sync.Status, filter: Filter, tab: Tab, sheet: Boolean,
    onFilter: (Filter) -> Unit, onTab: (Tab) -> Unit, onFolderMenu: (Folder) -> Unit, onNewFolder: () -> Unit,
) {
    val c = LocalContext.current
    val fg = LocalSkin.current.sideFg
    val home = tab == Tab.HOME
    var open by rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<Set<Long>>, LongArray>(
        save = { it.value.toLongArray() }, restore = { mutableStateOf(it.toSet()) })) { mutableStateOf(emptySet()) }
    val user = Prefs.user(c).ifEmpty { "Crumbs" }
    val sync = if (status.running) "Syncing…" else if (!status.reached) "Offline" else "Synced " + Ui.ago(status.lastOk)
    // the tree, with subfolders folded away until you open them
    val rows = remember(lib, open) {
        val out = ArrayList<FolderRow>()
        var hideBelow = Int.MAX_VALUE
        for (r in lib.tree) {
            if (r.depth > hideBelow) continue
            hideBelow = if (r.hasKids && r.folder.id !in open) r.depth else Int.MAX_VALUE
            out.add(r)
        }
        out
    }
    Column(if (sheet) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()) {
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = !sheet), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            val places = listOf(
                NavPlace(Icons.Filled.Home, "Home", lib.live.size, Filter.All),
                NavPlace(Ic.Inbox, "Uncategorized", lib.loose, Filter.Uncategorized),
                NavPlace(Icons.Filled.Star, "Favorites", lib.favorites.size, Filter.Favorites),
            )
            if (sheet) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (p in places.take(2)) NavRow(p.icon, null, p.name, p.n, home && filter == p.filter, Modifier.weight(1f), box = true) { onFilter(p.filter) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NavRow(places[2].icon, null, places[2].name, places[2].n, home && filter == Filter.Favorites, Modifier.weight(1f), box = true) { onFilter(Filter.Favorites) }
                        NavRow(Icons.Filled.Delete, null, "Trash", lib.trash.size, tab == Tab.TRASH, Modifier.weight(1f), box = true) { onTab(Tab.TRASH) }
                    }
                }
            } else item {
                for (p in places) NavRow(p.icon, null, p.name, p.n, home && filter == p.filter) { onFilter(p.filter) }
                NavRow(Icons.Filled.Delete, null, "Trash", lib.trash.size, tab == Tab.TRASH) { onTab(Tab.TRASH) }
            }
            if (lib.broken > 0) item { NavRow(Icons.Filled.Warning, null, "Broken links", lib.broken, home && filter == Filter.Broken) { onFilter(Filter.Broken) } }
            item { NavLabel("Folders") }
            items(rows.size, key = { rows[it].folder.id }) { i ->
                val r = rows[i]
                val f = r.folder
                val total = remember(lib, f.id) { lib.withSubfolders(f.id).sumOf { lib.counts[it] ?: 0 } }
                FolderDrawerRow(f, r.depth, r.hasKids, f.id in open, total, filter == Filter.InFolder(f.id) && home,
                    onClick = { onFilter(Filter.InFolder(f.id)) },
                    onToggle = { open = if (f.id in open) open - f.id else open + f.id },
                    onLong = { onFolderMenu(f) })
            }
            item { NavRow(Icons.Filled.Add, fg.copy(alpha = .66f), "New folder", null, false, muted = true, onClick = onNewFolder) }
            if (look.drawerTags && lib.tags.isNotEmpty()) {
                item { NavLabel("Tags") }
                item {
                    androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((t, _) in lib.tags.take(30)) {
                            val on = home && filter == Filter.WithTag(t)
                            Surface(onClick = { onFilter(Filter.WithTag(t)) }, shape = RoundedCornerShape(10.dp), color = if (on) MaterialTheme.colorScheme.primary else fg.copy(alpha = .1f),
                                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else hexColor(lib.tagColors[t]) ?: fg) {
                                Text("#$t", Modifier.padding(horizontal = 11.dp, vertical = 7.dp), fontSize = 14.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = fg.copy(alpha = .12f))
        Row(Modifier.fillMaxWidth().clickable { onTab(Tab.SETTINGS) }.padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) { Text(user.take(1).uppercase(), fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(user, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sync, fontSize = 12.sp, color = fg.copy(alpha = .66f))
            }
            Icon(Icons.Filled.Settings, "Settings", tint = fg.copy(alpha = .8f))
        }
    }
}

private class NavPlace(val icon: ImageVector, val name: String, val n: Int, val filter: Filter)

@Composable
private fun NavLabel(t: String) = Text(t, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LocalSkin.current.sideFg.copy(alpha = .66f),
    modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp))

@Composable
private fun NavRow(icon: ImageVector, tint: Color?, label: String, count: Int?, on: Boolean, modifier: Modifier = Modifier, box: Boolean = false, muted: Boolean = false, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val side = LocalSkin.current.sideFg
    val fg = if (on) s.onPrimary else side
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) s.primary else if (box) side.copy(alpha = .07f) else Color.Transparent)
        .clickable(onClick = onClick).height(48.dp).padding(horizontal = if (box) 12.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(21.dp), tint = tint ?: fg)
        Spacer(Modifier.width(if (box) 9.dp else 14.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontSize = if (box) 14.sp else 15.sp, fontWeight = FontWeight.Medium,
            color = if (muted) fg.copy(alpha = .66f) else fg)
        if (count != null) Text("$count", fontSize = 13.sp, color = fg.copy(alpha = .7f), modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun FolderDrawerRow(
    f: Folder, depth: Int, hasKids: Boolean, isOpen: Boolean, count: Int, selected: Boolean,
    onClick: () -> Unit, onToggle: () -> Unit, onLong: () -> Unit,
) {
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else LocalSkin.current.sideFg
    val dim = fg.copy(alpha = .7f)
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(start = (depth * 16).dp)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(14.dp))
            .androidx_combined(onClick, onLong),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp, 48.dp).clickable(enabled = hasKids, onClick = onToggle), contentAlignment = Alignment.Center) {
            if (hasKids) Icon(Ic.Expand, if (isOpen) "Fold" else "Unfold",
                Modifier.size(18.dp).then(if (isOpen) Modifier.rotate90() else Modifier), tint = dim)
        }
        Icon(if (isOpen) Ic.FolderOpen else Ic.Folder, null, Modifier.size(20.dp), tint = hexColor(f.color) ?: dim)
        Spacer(Modifier.width(12.dp))
        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontSize = 15.sp, color = fg,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (f.pending) Icon(Ic.Sync, "Waiting to sync", Modifier.size(14.dp), tint = dim)
        Text("$count", fontSize = 12.sp, color = dim, modifier = Modifier.padding(start = 6.dp, end = 16.dp))
    }
}

private fun Modifier.androidx_combined(onClick: () -> Unit, onLong: () -> Unit) =
    this.then(Modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(onClick = onClick, onLongClick = onLong))

private fun Modifier.rotate90() = this.then(Modifier.graphicsLayer(rotationZ = 90f))

// ---- small sheets and dialogs ----

@Composable
private fun BookmarkMenu(
    b: Bookmark, lib: Library, onDismiss: () -> Unit,
    onEdit: () -> Unit, onMove: () -> Unit, onSelect: () -> Unit, onStar: () -> Unit, onTrash: () -> Unit,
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
            MenuRow(Icons.Filled.Star, if (b.pinned) "Remove from favorites" else "Add to favorites", onStar)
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
