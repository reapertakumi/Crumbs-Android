package io.github.reapertakumi.crumbs

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Share → Crumbs from any app. Opens the editor as a sheet over the app you
 * shared from (or saves at once, if you chose that). The bookmark is kept on
 * the phone first and synced to your Pi as soon as it can be reached.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val text = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> intent?.getStringExtra(Intent.EXTRA_TEXT)
        }.orEmpty()
        val found = Links.find(text)
        if (found == null) {
            Toast.makeText(this, "There's no link to save in what you shared", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (!Prefs.configured(this) || !signedIn(this)) {
            Toast.makeText(this, "Open Crumbs and connect to your Pi first", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        val url = if (Prefs.cleanLinks(this)) Links.clean(found) else found
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val name = Links.titleFrom(text, found).ifEmpty { subject.takeIf { !Links.isHttp(it) }.orEmpty() }
        val last = Prefs.lastFolder(this).takeIf { it > 0 && Prefs.rememberFolder(this) }

        if (Prefs.instant(this)) {
            Store.init(this)
            Thread {
                while (!Store.ready.value) Thread.sleep(20)
                val target = Prefs.instantTarget(this).takeIf { it > 0 && Store.lib.value.folderById.containsKey(it) }
                if (Store.lib.value.findUrl(url) == null) {
                    Store.add(Store.Draft(name, url, "", target, emptyList(),
                        if (Prefs.autoThumb(this)) Store.ThumbChange.Auto else Store.ThumbChange.Keep, fillMeta = true))
                    runOnUiThread { Toast.makeText(this, "Saved to Crumbs ✓", Toast.LENGTH_SHORT).show() }
                } else runOnUiThread { Toast.makeText(this, "Already in Crumbs", Toast.LENGTH_SHORT).show() }
                runOnUiThread { finish() }
            }.start()
            return
        }

        setContent {
            CrumbsTheme {
                val ready by Store.ready.collectAsState()
                val lib by Store.lib.collectAsState()
                if (!ready) return@CrumbsTheme
                val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                var start by remember {
                    // already saved: edit that one instead of making a copy
                    val have = lib.findUrl(url)
                    mutableStateOf(if (have != null) EditorStart(bookmark = have)
                    else EditorStart(url = url, name = name, folderId = last?.takeIf { lib.folderById.containsKey(it) }))
                }
                ModalBottomSheet(onDismissRequest = { finish() }, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
                    Box(Modifier.imePadding()) {
                        androidx.compose.runtime.key(start) {
                            BookmarkEditor(
                                start, lib,
                                onSave = { d ->
                                    val b = start.bookmark
                                    if (b == null) Store.add(d) else Store.edit(b.id, d)
                                    Toast.makeText(this@ShareActivity, if (b == null) "Saved to Crumbs ✓" else "Updated ✓", Toast.LENGTH_SHORT).show()
                                    finish()
                                },
                                onCancel = { finish() },
                                onOpenExisting = { start = EditorStart(bookmark = it) },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
