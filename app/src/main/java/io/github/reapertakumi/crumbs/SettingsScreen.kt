package io.github.reapertakumi.crumbs

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(onSignedOut: () -> Unit) {
    val c = LocalContext.current
    val look by Look.state.collectAsState()
    val status by Sync.status.collectAsState()
    val lib by Store.lib.collectAsState()
    val scope = rememberCoroutineScope()
    var prefsTick by remember { mutableStateOf(0) } // re-reads plain settings after a switch
    fun bool(key: String, def: Boolean) = prefsTick.let { Prefs.p(c).getBoolean(key, def) }
    fun setBool(key: String, v: Boolean) { Prefs.p(c).edit().putBoolean(key, v).apply(); prefsTick++ }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 96.dp)) {

        // ---- account and server ----
        Section("Crumbs")
        var home by remember { mutableStateOf(Prefs.home(c)) }
        var away by remember { mutableStateOf(Prefs.remote(c)) }
        var test by remember { mutableStateOf("") }
        var trust by remember { mutableStateOf<Connect.Result.Untrusted?>(null) }
        var confirmOut by remember { mutableStateOf(false) }
        Text(
            if (Prefs.guest(c)) "Login is off on your Crumbs" else "Signed in as ${Prefs.user(c).ifEmpty { Prefs.username(c) }}",
            fontWeight = FontWeight.Medium,
        )
        OutlinedTextField(home, { home = it }, label = { Text("Home address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        OutlinedTextField(away, { away = it }, label = { Text("Away address (Tailscale)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                test = "Checking…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) { Connect.find(c, home, away) }
                    test = when (r) {
                        is Connect.Result.Found -> when {
                            r.state.optBoolean("locked") -> "Crumbs at ${r.base} is locked. Unlock it in a browser or sign in again."
                            r.state.optJSONObject("user") == null -> "Found Crumbs at ${r.base}, but you're signed out."
                            else -> "Connected to ${r.base}"
                        }
                        is Connect.Result.Untrusted -> { trust = r; "The Pi's certificate needs your OK." }
                        is Connect.Result.Failed -> r.why
                    }
                    if (r is Connect.Result.Found) Sync.now(c)
                }
            }) { Text("Save & test") }
            TextButton(onClick = { confirmOut = true }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
        }
        if (test.isNotEmpty()) Text(test, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        if (status.signedOut || status.locked) {
            Button(onClick = { Connect.signOut(c); onSignedOut() }, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (status.locked) "Unlock Crumbs" else "Sign in again")
            }
        }
        trust?.let { t -> TrustDialog(t, { trust = null }) { Tls.pin(c, t.host, t.fingerprint); trust = null; test = "Trusted. Tap Save & test again." } }
        if (confirmOut) {
            AlertDialog(
                onDismissRequest = { confirmOut = false },
                title = { Text("Sign out on this phone?") },
                text = {
                    val n = lib.pendingCount
                    Text("The copy of your crumbs on this phone is removed. Everything in Crumbs on your Pi stays." +
                        if (n > 0) "\n\n" + Ui.plural(n, "change hasn't", "changes haven't") + " synced yet and will be lost." else "")
                },
                confirmButton = { TextButton(onClick = { confirmOut = false; Connect.signOut(c); onSignedOut() }) { Text("Sign out", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { confirmOut = false }) { Text("Cancel") } },
            )
        }

        // ---- sync ----
        Section("Sync")
        Text(
            when {
                status.running -> "Syncing…"
                status.message.isNotEmpty() -> status.message
                else -> "Everything is synced. Last sync " + Ui.ago(status.lastOk) + "."
            },
            fontSize = 14.sp,
        )
        Text("Changes you make on the phone are sent to your Pi as soon as it can be reached, at home or over Tailscale. " +
            "When a crumb was changed in both places, the newest change wins.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        Button(onClick = { Sync.now(c) }, enabled = !status.running, modifier = Modifier.padding(top = 8.dp)) { Text("Sync now") }
        val waiting = lib.bookmarks.filter { it.pending }
        if (waiting.isNotEmpty()) {
            Text("Waiting on this phone", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
            for (b in waiting.take(50)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        Text(b.error.ifEmpty { pendingWhat(b) }, fontSize = 12.sp, maxLines = 2,
                            color = if (b.error.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { Store.discard(b.id) }) { Text("Remove") }
                }
            }
        }
        Toggle("Keep thumbnails on the phone", "Download every thumbnail after a sync, so your crumbs look complete offline.",
            bool("offlineThumbs", true)) { setBool("offlineThumbs", it) }
        Toggle("…also on mobile data", "Otherwise only on Wi-Fi. Thumbnails you scroll to always load.",
            bool("thumbsOnMobile", false)) { setBool("thumbsOnMobile", it) }
        var size by remember { mutableLongStateOf(-1L) }
        LaunchedEffect(prefsTick, status.lastOk) { size = withContext(Dispatchers.IO) { Thumbs.size(c) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Thumbnails use " + if (size < 0) "…" else "%.1f MB".format(size / 1048576.0), fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { Thumbs.clear(c); prefsTick++ }) { Text("Clear") }
        }

        // ---- look ----
        Section("Appearance")
        Label("Colors")
        Choice(listOf("crumbs" to "Crumbs", "dynamic" to "Material You"), look.palette) { v -> Look.set(c) { it.copy(palette = v) } }
        if (look.palette == "dynamic" && Build.VERSION.SDK_INT < 31) {
            Text("Material You needs Android 12 or newer; Crumbs' colors are used.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Label("Dark mode")
        Choice(listOf("system" to "System", "light" to "Light", "dark" to "Dark"), look.dark) { v -> Look.set(c) { it.copy(dark = v) } }

        Section("Crumbs list")
        Label("View")
        Choice(listOf("grid" to "Grid", "list" to "List", "dense" to "Dense"), look.view) { v -> Look.set(c) { it.copy(view = v) } }
        Toggle("Show tags", null, look.showTags) { v -> Look.set(c) { it.copy(showTags = v) } }
        Toggle("Show descriptions", "In the list view", look.showDesc) { v -> Look.set(c) { it.copy(showDesc = v) } }
        Toggle("Show the site", null, look.showSite) { v -> Look.set(c) { it.copy(showSite = v) } }
        Toggle("Show favicons", null, look.showFavicon) { v -> Look.set(c) { it.copy(showFavicon = v) } }
        Toggle("Folders include their subfolders", null, look.subfolders) { v -> Look.set(c) { it.copy(subfolders = v) } }

        Section("Navigation")
        Toggle("Bottom bar", "Tabs at the bottom of the screen. The side menu is always there.", look.bottomBar) { v -> Look.set(c) { it.copy(bottomBar = v) } }
        if (look.bottomBar) {
            Toggle("  Folders tab", null, look.tabFolders) { v -> Look.set(c) { it.copy(tabFolders = v) } }
            Toggle("  Tags tab", null, look.tabTags) { v -> Look.set(c) { it.copy(tabTags = v) } }
            Toggle("  Trash tab", null, look.tabTrash) { v -> Look.set(c) { it.copy(tabTrash = v) } }
            Toggle("  Settings tab", null, look.tabSettings) { v -> Look.set(c) { it.copy(tabSettings = v) } }
        }
        Toggle("Tags in the side menu", null, look.drawerTags) { v -> Look.set(c) { it.copy(drawerTags = v) } }

        // ---- sharing ----
        Section("Share → Crumbs")
        Label("When I share a link")
        var mode by remember { mutableStateOf(Prefs.p(c).getString("mode", "editor")!!) }
        Choice(listOf("editor" to "Open the editor", "instant" to "Save instantly"), mode) { v ->
            mode = v; Prefs.p(c).edit().putString("mode", v).apply()
        }
        Toggle("Fill in the description", "From the page", bool("autoDesc", true)) { setBool("autoDesc", it) }
        Toggle("Pick a thumbnail", "The page's preview picture", bool("autoThumb", true)) { setBool("autoThumb", it) }
        Toggle("Start in the last folder I used", null, bool("rememberFolder", true)) { setBool("rememberFolder", it) }
        Toggle("Remove tracking bits from links", "utm_source, fbclid and the like", bool("cleanLinks", true)) { setBool("cleanLinks", it) }

        // ---- updates ----
        Section("Updates")
        UpdatesSection(bool("updCheck", true), bool("updInstall", false), { setBool("updCheck", it); Updater.schedule(c) }) { setBool("updInstall", it) }

        Section("About")
        Text("Crumbs for Android ${Ui.version(c)}", fontSize = 14.sp)
        Text("A native app for your self-hosted Crumbs. It talks only to your Pi and, for updates, to GitHub.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun pendingWhat(b: Bookmark) = when {
    b.local -> "New, not on the Pi yet"
    b.op == Bookmark.OP_TRASH -> "Moved to the trash"
    b.op == Bookmark.OP_RESTORE -> "Restored"
    b.op == Bookmark.OP_DELETE -> "Deleted for good"
    b.dirty -> "Edited"
    else -> "New picture"
}

@Composable
private fun UpdatesSection(check: Boolean, install: Boolean, onCheck: (Boolean) -> Unit, onInstall: (Boolean) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf(Updater.known(c)) }
    var msg by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(-2) }
    Toggle("Check for updates automatically", "From GitHub Releases", check, onCheck)
    Toggle("Install updates as soon as they're found", null, install, onInstall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            msg = "Checking…"
            scope.launch {
                msg = try {
                    val r = withContext(Dispatchers.IO) { Updater.check(c) }
                    found = r
                    if (r == null) "You have the newest version." else "Crumbs ${r.version} is ready."
                } catch (e: Exception) {
                    "Couldn't check: ${e.message}"
                }
            }
        }) { Text("Check now") }
        found?.let { r ->
            Button(enabled = progress < 0, onClick = {
                val a = c as? Activity ?: return@Button
                if (!Updater.mayInstall(a)) return@Button
                progress = 0
                Updater.install(c, r, object : Updater.Progress {
                    override fun at(percent: Int) { progress = percent }
                    override fun failed(why: String) { progress = -2; msg = "Update failed: $why" }
                })
            }) { Text("Update to ${r.version}") }
        }
    }
    if (progress >= 0) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun Label(t: String) = Text(t, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))

@Composable
private fun Toggle(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(on, onChange)
    }
}

@Composable
private fun Choice(options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (k, label) ->
            SegmentedButton(selected = value == k, onClick = { onPick(k) }, shape = SegmentedButtonDefaults.itemShape(i, options.size),
                label = { Text(label, maxLines = 1, fontSize = 13.sp) }, icon = {})
        }
    }
}

