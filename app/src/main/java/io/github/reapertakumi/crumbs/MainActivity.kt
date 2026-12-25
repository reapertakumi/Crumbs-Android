package io.github.reapertakumi.crumbs

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A launcher shortcut that still has to be handled: add, sync or settings. */
    val action = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        action.value = intent?.action?.substringAfterLast('.')
        setContent { CrumbsTheme { CrumbsAppUi(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        action.value = intent.action?.substringAfterLast('.')
    }

    override fun onResume() {
        super.onResume()
        Updater.onOpen(this)
        if (Prefs.configured(this) && signedIn(this)) Sync.now(this, manual = false)
    }
}

fun signedIn(c: Context) = Prefs.session(c).isNotEmpty() || Prefs.guest(c)

/** Opens a link in your default browser. */
fun openLink(c: Context, url: String) {
    try {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(c, "No app can open this link", Toast.LENGTH_SHORT).show()
    }
}

fun shareLink(c: Context, b: Bookmark) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, b.url).putExtra(Intent.EXTRA_SUBJECT, b.title)
    c.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun copyLink(c: Context, url: String) {
    val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Link", url))
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(c, "Link copied", Toast.LENGTH_SHORT).show()
}

/** A link on the clipboard, for "Add crumb". */
fun clipboardLink(c: Context): String? = try {
    val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()?.let { Links.find(it) }
} catch (_: Exception) {
    null
}
