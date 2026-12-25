package io.github.reapertakumi.crumbs

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The four layouts: id, name, what it is. */
val LAYOUTS = listOf(
    Triple("bar", "Bottom bar", "Home, Folders, Add, Search and You within thumb reach"),
    Triple("dock", "Search at the bottom", "One bar with menu, search and Add; folders to swipe through on top"),
    Triple("compact", "Compact list", "Small pictures and full names, the most crumbs per screen"),
    Triple("menu", "Side menu", "Menu, search and Add at the top, like the web page"),
)

/** The cookie. White on dark backgrounds, with real holes, on any theme. */
@Composable
fun Logo(size: Int, color: Color = LocalSkin.current.topFg) {
    Canvas(Modifier.size(size.dp).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        scale(this.size.width / 64f, this.size.height / 64f, Offset.Zero) {
            drawCircle(color, 24f, Offset(29f, 33f))
            for ((x, y, r) in listOf(Triple(50f, 13f, 9f), Triple(57f, 25f, 6f), Triple(40f, 6f, 6f), Triple(20f, 24f, 3.4f),
                Triple(33f, 41f, 3.8f), Triple(18f, 42f, 2.6f), Triple(37f, 26f, 2.5f), Triple(27f, 33f, 1.9f)))
                drawCircle(Color.Black, r, Offset(x, y), blendMode = BlendMode.Clear)
            fun crumb(x: Float, y: Float, s: Float, r: Float, deg: Float) = rotate(deg, Offset(x + s / 2, y + s / 2)) {
                drawRoundRect(color, Offset(x, y), Size(s, s), CornerRadius(r, r))
            }
            crumb(52f, 39f, 5.5f, 1.3f, 22f)
            crumb(56f, 50f, 4.2f, 1f, -18f)
            crumb(47.5f, 55f, 3.2f, .8f, 35f)
        }
    }
}

// ---- top bars ----

/** A bar at the top in the theme's colors, under the status bar. */
@Composable
fun TopStrip(below: @Composable () -> Unit = {}, content: @Composable RowScope.() -> Unit) {
    val skin = LocalSkin.current
    Surface(color = skin.top, contentColor = skin.topFg) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
            below()
        }
    }
}

@Composable
fun RowScope.BarTitle(title: String, status: Sync.Status) {
    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = if (status.running) "Syncing…" else if (!status.reached) "Offline" else ""
        if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, lineHeight = 14.sp, color = LocalSkin.current.topFg.copy(alpha = .7f))
    }
}

/** The search box, used by every layout. */
@Composable
fun SearchBox(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "Search crumbs", focus: Boolean = false,
    color: Color = MaterialTheme.colorScheme.surfaceContainer) {
    val requester = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
    val fg = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(modifier.height(50.dp), shape = RoundedCornerShape(16.dp), color = color, contentColor = fg) {
        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, Modifier.size(21.dp), tint = muted)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                query, onQuery, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = fg), cursorBrush = SolidColor(fg),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { fm.clearFocus() }),
                modifier = Modifier.weight(1f).focusRequester(requester).semantics { contentDescription = hint },
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(hint, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                },
            )
            if (query.isNotEmpty()) IconButton(onClick = { onQuery(""); fm.clearFocus() }) { Icon(Icons.Filled.Close, "Clear search", tint = muted) }
            else Spacer(Modifier.width(12.dp))
        }
    }
}

/** The letter of your name, opens You. */
@Composable
fun Avatar(onClick: () -> Unit) {
    val c = LocalContext.current
    val n = Prefs.user(c).ifEmpty { Prefs.username(c) }
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.padding(horizontal = 6.dp).size(40.dp).semantics { contentDescription = "You and settings" }) {
        Box(contentAlignment = Alignment.Center) {
            if (n.isEmpty()) Icon(Icons.Filled.Person, null, Modifier.size(22.dp)) else Text(n.take(1).uppercase(), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SolidAdd(onClick: () -> Unit, size: Int = 44) {
    Surface(onClick = onClick, shape = RoundedCornerShape((size * .32f).dp), color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 4.dp).size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, "Add crumb") }
    }
}

@Composable
fun PillChip(label: String, on: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = CircleShape, color = if (on) s.primary else s.surfaceContainerHighest, contentColor = if (on) s.onPrimary else s.onSurface) {
        Row(Modifier.heightIn(min = 38.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) { Box(Modifier.size(10.dp).background(dot, RoundedCornerShape(3.dp))); Spacer(Modifier.width(7.dp)) }
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Search at the bottom: where you are, as a row to swipe through. */
@Composable
fun FilterChips(lib: Library, filter: Filter, onFilter: (Filter) -> Unit) {
    val folders = remember(lib) { lib.tree.filter { it.depth == 0 }.map { it.folder } }
    val list = rememberLazyListState()
    val top = (filter as? Filter.InFolder)?.let { f -> // the chip of the folder at the top of the tree you're in
        var cur = lib.folderById[f.id]
        var guard = 0
        while (cur?.parentId != null && lib.folderById[cur.parentId] != null && guard++ < 40) cur = lib.folderById[cur.parentId]
        cur?.id
    }
    val extra = (if (lib.loose > 0) 1 else 0) + (if (lib.favorites.isNotEmpty()) 1 else 0)
    LaunchedEffect(filter) {
        val i = folders.indexOfFirst { it.id == top }
        list.animateScrollToItem(if (i >= 0) (i + extra).coerceAtLeast(0) else 0)
    }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 8.dp)) {
        item(key = "all") { PillChip("Home", filter == Filter.All) { onFilter(Filter.All) } }
        if (lib.loose > 0) item(key = "loose") { PillChip("To sort ${lib.loose}", filter == Filter.Uncategorized) { onFilter(Filter.Uncategorized) } }
        if (lib.favorites.isNotEmpty()) item(key = "fav") { PillChip("Favorites", filter == Filter.Favorites) { onFilter(Filter.Favorites) } }
        items(folders, key = { it.id }) { f -> PillChip(f.name, f.id == top, hexColor(f.color)) { onFilter(Filter.InFolder(f.id)) } }
    }
}

// ---- bottom bars ----

/** Bottom bar: Home, Folders, Add, Search, You. */
@Composable
fun BottomBar(tab: Tab, searching: Boolean, onHome: () -> Unit, onFolders: () -> Unit, onAdd: () -> Unit, onSearch: () -> Unit, onYou: () -> Unit) {
    val skin = LocalSkin.current
    Surface(color = skin.side, contentColor = skin.sideFg) {
        Row(Modifier.windowInsetsPadding(WindowInsets.navigationBars).fillMaxWidth().height(68.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BarItem(Icons.Filled.Home, "Home", tab == Tab.HOME && !searching, onHome)
            BarItem(Ic.Folder, "Folders", tab == Tab.FOLDERS || tab == Tab.TAGS, onFolders)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { SolidAdd(onAdd, 50) }
            BarItem(Icons.Filled.Search, "Search", tab == Tab.HOME && searching, onSearch)
            BarItem(Icons.Filled.Person, "You", tab == Tab.SETTINGS || tab == Tab.TRASH, onYou)
        }
    }
}

@Composable
private fun RowScope.BarItem(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val fg = LocalSkin.current.sideFg
    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(54.dp, 30.dp).background(if (on) fg.copy(alpha = .14f) else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(23.dp), tint = if (on) fg else fg.copy(alpha = .66f))
        }
        Text(label, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
            color = if (on) fg else fg.copy(alpha = .66f))
    }
}

/** Search at the bottom: menu, search and Add in one bar, above the keyboard while you type. */
@Composable
fun Dock(query: String, hint: String, onQuery: (String) -> Unit, onMenu: () -> Unit, onAdd: () -> Unit) {
    val bg = MaterialTheme.colorScheme.background
    val box = LocalSkin.current.side.let { if (it == bg) MaterialTheme.colorScheme.surfaceContainer else it }
    Row(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(bg.copy(alpha = 0f), bg.copy(alpha = .94f), bg)))
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(onClick = onMenu, shape = RoundedCornerShape(16.dp), color = box, contentColor = LocalSkin.current.sideFg, modifier = Modifier.size(50.dp),
            shadowElevation = 3.dp) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Menu, "Menu") } }
        SearchBox(query, onQuery, Modifier.weight(1f), hint = hint, color = MaterialTheme.colorScheme.surfaceContainerHighest)
        Surface(onClick = onAdd, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(50.dp),
            contentColor = MaterialTheme.colorScheme.onPrimary, shadowElevation = 3.dp) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, "Add crumb") }
        }
    }
}

// ---- Home ----

@Composable
fun StatStrip(lib: Library, onFolders: () -> Unit, onFilter: (Filter) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        verticalAlignment = Alignment.CenterVertically) {
        Stat(lib.live.size, "Crumbs", null)
        Stat(lib.shownFolders.size, "Folders", onFolders)
        Stat(lib.favorites.size, "Favorites") { onFilter(Filter.Favorites) }
        Stat(lib.loose, "To sort") { onFilter(Filter.Uncategorized) }
    }
}

@Composable
private fun RowScope.Stat(n: Int, label: String, onClick: (() -> Unit)?) {
    Column(Modifier.weight(1f).clickable(enabled = onClick != null) { onClick?.invoke() }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$n", fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp)
        Text(label, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Heading(text: String, note: String = "", big: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = if (big) 2.dp else 12.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = if (big) 26.sp else 17.sp, lineHeight = if (big) 32.sp else 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (note.isNotEmpty()) Text(note, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A few older crumbs, others every day. */
fun rediscover(lib: Library, day: Long): List<Bookmark> {
    val old = lib.live.sortedByDescending { it.created }.drop(10)
    return old.shuffled(kotlin.random.Random(day)).take(3)
}

// ---- swiping a row ----

/** Swipe a row to the left for Star, Move and Trash. Swiping to the right still opens the side menu. */
@Composable
fun SwipeRow(b: Bookmark, onStar: () -> Unit, onMove: () -> Unit, onTrash: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val x = remember(b.id) { Animatable(0f) }
    val wide = with(LocalDensity.current) { 204.dp.toPx() }
    fun close() { scope.launch { x.animateTo(0f) } }
    Box(Modifier.clip(MaterialTheme.shapes.medium)) {
        if (x.value < -1f) Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
            SwipeButton(Icons.Filled.Star, if (b.pinned) "Unstar" else "Star", Color(0xFF8A6A1C)) { onStar(); close() }
            SwipeButton(Ic.Move, "Move", Color(0xFF3451B8)) { onMove(); close() }
            SwipeButton(Icons.Filled.Delete, "Trash", Color(0xFFA83A3E)) { onTrash(); close() }
        }
        Box(
            Modifier.offset { IntOffset(x.value.roundToInt(), 0) }.background(MaterialTheme.colorScheme.background)
                .pointerInput(b.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { ch, over -> if (over < 0 || x.value < 0f) ch.consume() } ?: return@awaitEachGesture
                        var to = x.value
                        val speed = androidx.compose.ui.input.pointer.util.VelocityTracker()
                        speed.addPosition(start.uptimeMillis, start.position)
                        horizontalDrag(start.id) { ch ->
                            to = (to + ch.position.x - ch.previousPosition.x).coerceIn(-wide * 1.08f, 0f)
                            speed.addPosition(ch.uptimeMillis, ch.position)
                            ch.consume()
                            scope.launch { x.snapTo(to) }
                        }
                        val v = speed.calculateVelocity().x
                        val open = if (kotlin.math.abs(v) > 600f) v < 0 else to < -wide / 2
                        scope.launch { x.animateTo(if (open) -wide else 0f) }
                    }
                },
        ) { content() }
    }
}

@Composable
private fun SwipeButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(Modifier.width(68.dp).fillMaxHeight().background(color).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---- updates ----

/** "Crumbs 2.1.0 is ready", above the bottom bar, until you update or say Later. */
@Composable
fun UpdateBar() {
    val c = LocalContext.current
    val s by Updater.state.collectAsState()
    var notes by remember { mutableStateOf(false) }
    val r = s.release ?: return
    var later by remember(r.version) { mutableStateOf(Updater.hidden(c, r)) }
    if (later && !s.busy) return
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = scheme.inverseSurface, contentColor = scheme.inverseOnSurface,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shadowElevation = 4.dp) {
        Column(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(enabled = !s.busy) { notes = true }.padding(vertical = 4.dp)) {
                    Text(if (s.percent == 100) "Installing Crumbs ${r.version}…" else if (s.busy) "Downloading Crumbs ${r.version}… ${s.percent}%" else "Crumbs ${r.version} is ready",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (!s.busy) Text(s.message.takeIf { it.startsWith("Update") } ?: "Tap to see what's new", fontSize = 12.sp, maxLines = 3)
                }
                if (!s.busy) {
                    TextButton(onClick = { Updater.hide(c, r); later = true }) { Text("Later", color = scheme.inverseOnSurface) }
                    Button(onClick = { startUpdate(c as? Activity, r) }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = scheme.inverseOnSurface, contentColor = scheme.inverseSurface)) { Text("Update") }
                }
            }
            if (s.busy) LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(end = 10.dp, bottom = 6.dp),
                color = scheme.inverseOnSurface, trackColor = scheme.inverseOnSurface.copy(alpha = .25f))
        }
    }
    if (notes) NotesDialog(r) { notes = false }
}

fun startUpdate(a: Activity?, r: Updater.Release) {
    if (a != null && Updater.mayInstall(a)) Updater.install(a, r)
}

@Composable
fun NotesDialog(r: Updater.Release, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's new in ${r.version}") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { Text(r.notes.replace("**", "").replace(Regex("(?m)^#+ *"), "").replace(Regex("(?m)^[-*] "), "• ")
                    .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1").trim().ifEmpty { "No notes for this version." }, fontSize = 14.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

// ---- choosing a layout and a theme ----

/** Four small drawings of the layouts. */
@Composable
fun LayoutPicker(value: String, onPick: (String) -> Unit) {
    val s = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (pair in LAYOUTS.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((id, name, note) in pair) {
                val on = value == id
                Surface(onClick = { onPick(id) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp), color = s.surfaceContainer,
                    border = BorderStroke(if (on) 2.dp else 1.dp, if (on) s.primary else s.outlineVariant)) {
                    Column(Modifier.padding(10.dp)) {
                        Canvas(Modifier.fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(10.dp)).background(s.background)) { drawLayout(id, s.onSurfaceVariant.copy(alpha = .4f), s.primary) }
                        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                        Text(note, fontSize = 12.sp, lineHeight = 15.sp, color = s.onSurfaceVariant, minLines = 3)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawLayout(id: String, line: Color, accent: Color) {
    val w = size.width / 100f
    val h = size.height / 74f
    fun box(x: Int, y: Int, ww: Int, hh: Int, c: Color = line, r: Float = 2f) = drawRoundRect(c, Offset(x * w, y * h), Size(ww * w, hh * h), CornerRadius(r * w, r * w))
    when (id) {
        "bar" -> {
            box(8, 7, 84, 9)
            box(8, 21, 40, 22); box(52, 21, 40, 22); box(8, 47, 84, 8)
            for (x in listOf(10, 28, 66, 84)) box(x, 64, 6, 5)
            box(44, 61, 12, 10, accent, 3f)
        }
        "dock" -> {
            box(8, 7, 18, 6, accent, 3f); box(29, 7, 18, 6, r = 3f); box(50, 7, 18, 6, r = 3f)
            box(8, 17, 84, 20); box(8, 41, 40, 16); box(52, 41, 40, 16)
            box(8, 61, 10, 9); box(21, 61, 56, 9); box(80, 61, 12, 9, accent)
        }
        "compact" -> {
            for (y in 8..56 step 12) { box(8, y, 14, 9); box(26, y + 1, 48, 3); box(26, y + 5, 30, 2) }
            box(78, 56, 14, 13, accent, 4f)
        }
        else -> {
            box(8, 6, 7, 2); box(8, 10, 7, 2); box(80, 5, 12, 9, accent); box(8, 18, 84, 8)
            for (y in listOf(31, 52)) for (x in listOf(8, 52)) box(x, y, 40, 17)
        }
    }
}

/** Every theme as a small sample, in rows to swipe through. */
@Composable
fun ThemePicker(look: Look, onPick: (String) -> Unit) {
    val dark = LocalSkin.current.dark
    val web = remember(look.web) { WebLook(look.web) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigTheme("Same as web page", if (web.known) web.name else "after the next sync", look.theme == "web", remember(look.web, dark) { makeSkin(web.palette, web, dark) }) { onPick("web") }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val c = LocalContext.current
            val s = remember(dark) { (if (dark) androidx.compose.material3.dynamicDarkColorScheme(c) else androidx.compose.material3.dynamicLightColorScheme(c)) }
            BigTheme("Material You", "from your wallpaper", look.theme == "dynamic", Skin(s, dark, s.background, s.onBackground, s.surfaceContainer, s.onSurface)) { onPick("dynamic") }
        }
    }
    for ((title, list) in listOf("Color themes" to Palettes.COLORS, "From the web page's styles" to Palettes.STYLES)) {
        Text(title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        val at = rememberLazyListState(list.indexOfFirst { it.id == look.theme }.coerceAtLeast(0))
        LazyRow(state = at, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { t ->
                val skin = remember(t.id, dark) { makeSkin(t.id, null, dark) }
                val on = look.theme == t.id
                Column(Modifier.width(84.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton) { onPick(t.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Sample(skin, on, Modifier.fillMaxWidth().height(60.dp))
                    Text(t.name, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(vertical = 5.dp))
                }
            }
        }
    }
}

@Composable
private fun RowScope.BigTheme(name: String, note: String, on: Boolean, skin: Skin, onClick: () -> Unit) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton, onClick = onClick)) {
        Sample(skin, on, Modifier.fillMaxWidth().height(60.dp))
        Text(name, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(top = 5.dp))
        Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun Sample(skin: Skin, on: Boolean, modifier: Modifier) {
    val s = MaterialTheme.colorScheme
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(skin.scheme.background)
        .border(if (on) 3.dp else 1.dp, if (on) s.primary else s.outline, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Aa", color = skin.scheme.onBackground, fontWeight = FontWeight.Bold, fontFamily = skin.font)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(10.dp).background(skin.scheme.primary, RoundedCornerShape(3.dp)))
            Box(Modifier.fillMaxWidth().height(10.dp).background(skin.scheme.surfaceContainerHighest, RoundedCornerShape(3.dp)))
        }
    }
}

@Composable
fun BackButton(label: String, onClick: () -> Unit) = IconButton(onClick = onClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, label) }
