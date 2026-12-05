package io.github.reapertakumi.crumbs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Thumbnails and favicons, kept on the phone so lists scroll smoothly and work offline.
 *
 * Crumbs puts a version in every picture URL (/img/12/thumb?v=…), so a stored
 * file never goes stale: a new picture simply has a new name.
 */
object Thumbs {
    /** Decoded pictures in memory: an eighth of what the app may use. */
    private val mem = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 2 / 1024 + 1
    }
    /** Goes up when new pictures arrived in the background, so cards still without one try again. */
    val arrived = kotlinx.coroutines.flow.MutableStateFlow(0)
    private val failed = Collections.synchronizedSet(HashSet<String>())
    private val netDispatcher = Dispatchers.IO.limitedParallelism(4)
    private val diskDispatcher = Dispatchers.IO.limitedParallelism(4)

    fun dir(c: Context) = File(c.noBackupFilesDir, "img").apply { mkdirs() }

    /** "/img/12/thumb?v=34" -> "12_thumb_34". */
    private fun key(path: String): String? {
        val m = Regex("""^/img/(\d+)/(thumb|icon)\?v=(\d+)""").find(path) ?: return null
        return "${m.groupValues[1]}_${m.groupValues[2]}_${m.groupValues[3]}"
    }

    private fun file(c: Context, path: String): File? = key(path)?.let { File(dir(c), it) }

    /** A picture that was just uploaded from the phone: keep it as the server's copy, no download needed. */
    fun adopt(c: Context, path: String, src: File) {
        val f = file(c, path) ?: return
        try {
            src.copyTo(f, overwrite = true)
        } catch (_: Exception) {
        }
    }

    fun clear(c: Context) {
        mem.evictAll()
        dir(c).deleteRecursively()
    }

    /** How much the stored pictures take, in bytes. */
    fun size(c: Context): Long = dir(c).listFiles()?.sumOf { it.length() } ?: 0L

    /** Forget earlier failures (after the server or network changed). */
    fun retryFailed() {
        failed.clear()
        offlineUntil = 0
        arrived.value++
    }

    private fun memKey(src: String, px: Int) = "$src@${if (px <= 200) 1 else if (px <= 400) 2 else 3}"

    fun fromMemory(src: String, px: Int): ImageBitmap? = if (src.isEmpty()) null else mem.get(memKey(src, px))

    /**
     * Loads a picture: from memory, from the phone, or downloaded from Crumbs.
     * src is a server path (/img/…) or "file:name" for a picture still waiting to be uploaded.
     */
    suspend fun load(c: Context, src: String, px: Int): ImageBitmap? {
        if (src.isEmpty()) return null
        val mk = memKey(src, px)
        mem.get(mk)?.let { return it }
        val f: File = if (src.startsWith("file:")) File(Store.pendingDir(c), src.removePrefix("file:"))
        else file(c, src) ?: return null
        if (!f.exists()) {
            if (src.startsWith("file:") || src in failed) return null
            val ok = withContext(netDispatcher) { download(c, null, src, f) }
            if (!ok) return null
        }
        val img = withContext(diskDispatcher) { decode(f, px) } ?: return null
        mem.put(mk, img)
        return img
    }

    private fun decode(f: File, px: Int): ImageBitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        if (o.outWidth > 0) while (o.outWidth / (sample * 2) >= px) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            // thumbnails are JPEGs without transparency: half the memory
            inPreferredConfig = if (f.name.contains("_icon_") || f.length() < 12_000) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(f.path, opts)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }

    /** While Crumbs can't be reached, don't look for it again for every picture. */
    @Volatile private var offlineUntil = 0L

    private fun download(c: Context, base0: String?, path: String, f: File): Boolean {
        if (base0 == null && System.currentTimeMillis() < offlineUntil) return false
        val base = base0 ?: Net.server(c, false)
        if (base == null) {
            offlineUntil = System.currentTimeMillis() + 30_000
            return false
        }
        return try {
            val r = Net.call(c, base, "GET", path, null, null, 15_000)
            if (!r.ok() || r.body.isEmpty()) {
                if (r.code == 404) failed.add(path)
                return false
            }
            // older versions of the same picture are no longer needed
            val prefix = f.name.substringBeforeLast('_') + "_"
            dir(c).listFiles()?.forEach { if (it.name.startsWith(prefix) && it.name != f.name && !it.name.endsWith(".tmp")) it.delete() }
            val tmp = File(f.path + ".tmp")
            tmp.writeBytes(r.body)
            tmp.renameTo(f)
        } catch (_: Exception) {
            false
        }
    }

    /** After a sync: download every missing picture, and delete the ones nobody uses any more. */
    fun prefetch(c: Context, base: String, lib: Library) {
        val want = HashSet<String>()
        val missing = ArrayList<Pair<String, File>>()
        for (b in lib.bookmarks) for (p in listOf(b.thumb, b.icon)) {
            if (p.isEmpty()) continue
            val f = file(c, p) ?: continue
            want.add(f.name)
            if (!f.exists() && p !in failed) missing.add(p to f)
        }
        dir(c).listFiles()?.forEach { if (it.name !in want && !it.name.endsWith(".tmp")) it.delete() }
        if (missing.isEmpty()) return
        val pool = Executors.newFixedThreadPool(4)
        for ((p, f) in missing) pool.execute { download(c, base, p, f) }
        pool.shutdown()
        pool.awaitTermination(10, TimeUnit.MINUTES)
        arrived.value++
    }
}

enum class Pic { THUMB, ICON }

/** The thumbnail or favicon of a bookmark, loaded in the background; null until it's there. */
@Composable
fun rememberPic(b: Bookmark, kind: Pic, px: Int): ImageBitmap? {
    val src = when (kind) {
        Pic.THUMB -> if (b.localThumb.isNotEmpty()) "file:" + b.localThumb else if (b.dropThumb) "" else b.thumb
        Pic.ICON -> if (b.localIcon.isNotEmpty()) "file:" + b.localIcon else b.icon
    }
    val c = LocalContext.current
    var img by remember(src) { mutableStateOf(Thumbs.fromMemory(src, px)) }
    if (img == null && src.isNotEmpty()) {
        val arrived by Thumbs.arrived.collectAsState()
        LaunchedEffect(src, arrived) { img = Thumbs.load(c, src, px) }
    }
    return img
}
