package io.github.reapertakumi.crumbs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The phone's copy of your Crumbs. Every change lands here first (so the app
 * never waits for the network) and is sent to the Pi by [Sync].
 */
object Store {
    private lateinit var app: Context
    private val _lib = MutableStateFlow(Library())
    val lib: StateFlow<Library> = _lib

    /** True once the copy on the phone has been read. */
    val ready = MutableStateFlow(false)

    private val io = Executors.newSingleThreadScheduledExecutor { Thread(it, "crumbs-store") }
    @Volatile private var saveQueued = false
    private var nextLocal = -1L

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        io.execute {
            val l = read()
            synchronized(this) {
                _lib.value = l
                nextLocal = minOf(-1L, (l.bookmarks.minOfOrNull { it.id } ?: 0L) - 1, (l.folders.minOfOrNull { it.id } ?: 0L) - 1)
            }
            migrateV1()
            ready.value = true
        }
    }

    private val file get() = File(app.filesDir, "library.json")

    /** Pictures made on the phone, waiting to be uploaded. */
    fun pendingDir(c: Context = app): File = File(c.filesDir, "pending").apply { mkdirs() }

    private fun read(): Library = try {
        val o = JSONObject(file.readText())
        Library(
            bookmarks = o.optJSONArray("bookmarks").objects().map(Bookmark::of),
            folders = o.optJSONArray("folders").objects().map(Folder::of),
            savedTags = o.optJSONArray("tags").strings(),
            tagColors = o.optJSONObject("tagColors").stringMap(),
            trashDays = o.optInt("trashDays", 30),
        )
    } catch (_: Exception) {
        Library()
    }

    private fun write() {
        saveQueued = false
        val l = _lib.value
        val o = JSONObject()
            .put("bookmarks", JSONArray().apply { l.bookmarks.forEach { put(it.json()) } })
            .put("folders", JSONArray().apply { l.folders.forEach { put(it.json()) } })
            .put("tags", JSONArray(l.savedTags))
            .put("tagColors", JSONObject(l.tagColors as Map<*, *>))
            .put("trashDays", l.trashDays)
        val tmp = File(file.path + ".tmp")
        try {
            tmp.outputStream().use { out ->
                out.write(o.toString().toByteArray())
                out.fd.sync()
            }
            tmp.renameTo(file)
        } catch (_: Exception) {
        }
    }

    private fun save() {
        if (saveQueued) return
        saveQueued = true
        io.schedule({ write() }, 250, TimeUnit.MILLISECONDS)
    }

    /** Applies a change to the library and saves it. */
    fun update(fn: (Library) -> Library) {
        synchronized(this) { _lib.value = fn(_lib.value) }
        save()
    }

    /** A change made by you: saved, then synced as soon as Crumbs can be reached. */
    private fun change(fn: (Library) -> Library) {
        update(fn)
        Sync.soon(app)
    }

    @Synchronized fun newLocalId(): Long = nextLocal--

    private fun now() = System.currentTimeMillis() / 1000

    // ---- bookmarks ----

    /** What the editor hands over when you save. */
    data class Draft(
        val name: String,
        val url: String,
        val description: String,
        val folderId: Long?,
        val tags: List<String>,
        /** Unchanged, a new picture (file in [pendingDir]), removed, or "pick it from the page". */
        val thumb: ThumbChange = ThumbChange.Keep,
        val fillMeta: Boolean = false,
    )

    sealed interface ThumbChange {
        data object Keep : ThumbChange
        data object Remove : ThumbChange
        data object Auto : ThumbChange
        data class File(val name: String) : ThumbChange
    }

    fun add(d: Draft): Bookmark {
        val t = now()
        val b = Bookmark(
            id = newLocalId(), folderId = d.folderId, name = d.name.trim(), url = d.url.trim(),
            description = d.description.trim(), tags = d.tags, created = t, updated = t, editedAt = t,
            localThumb = (d.thumb as? ThumbChange.File)?.name.orEmpty(),
            autoThumb = d.thumb == ThumbChange.Auto, autoIcon = true, fillMeta = d.fillMeta,
        )
        change { l -> l.copy(bookmarks = listOf(b) + l.bookmarks) }
        return b
    }

    fun edit(id: Long, d: Draft) = change { l ->
        l.copy(bookmarks = l.bookmarks.map { b ->
            if (b.id != id) return@map b
            val fieldsChanged = b.name != d.name.trim() || b.url != d.url.trim() ||
                b.description != d.description.trim() || b.folderId != d.folderId || b.tags != d.tags
            var n = b.copy(
                name = d.name.trim(), url = d.url.trim(), description = d.description.trim(),
                folderId = d.folderId, tags = d.tags, rev = b.rev + 1, error = "",
            )
            if (fieldsChanged && !b.local) n = n.copy(dirty = true, editedAt = now())
            when (val th = d.thumb) {
                ThumbChange.Keep -> {}
                ThumbChange.Remove -> {
                    dropFile(b.localThumb)
                    n = n.copy(localThumb = "", autoThumb = false, dropThumb = !b.local && b.thumb.isNotEmpty(), thumb = "")
                }
                ThumbChange.Auto -> n = n.copy(autoThumb = true, dropThumb = false)
                is ThumbChange.File -> {
                    if (b.localThumb != th.name) dropFile(b.localThumb)
                    n = n.copy(localThumb = th.name, autoThumb = false, dropThumb = false)
                }
            }
            n
        })
    }

    /** Several bookmarks to another folder. */
    fun move(ids: Collection<Long>, folderId: Long?) = editMany(ids) { it.copy(folderId = folderId) }

    fun star(ids: Collection<Long>, on: Boolean) = change { l ->
        val set = ids.toHashSet()
        l.copy(bookmarks = l.bookmarks.map { b ->
            if (b.id !in set || b.pinned == on) b else b.copy(pinned = on, pinDirty = true, rev = b.rev + 1)
        })
    }

    fun addTag(ids: Collection<Long>, tag: String) = editMany(ids) {
        if (it.tags.any { t -> t.equals(tag, true) }) it else it.copy(tags = it.tags + tag)
    }

    fun removeTag(ids: Collection<Long>, tag: String) = editMany(ids) { it.copy(tags = it.tags.filterNot { t -> t == tag }) }

    private fun editMany(ids: Collection<Long>, fn: (Bookmark) -> Bookmark) = change { l ->
        val set = ids.toHashSet()
        val t = now()
        l.copy(bookmarks = l.bookmarks.map { b ->
            if (b.id !in set) return@map b
            val n = fn(b)
            if (n == b) b
            else n.copy(rev = b.rev + 1, dirty = !b.local || b.dirty, editedAt = if (b.local) b.editedAt else t)
        })
    }

    fun trash(ids: Collection<Long>) = change { l ->
        val set = ids.toHashSet()
        val t = now()
        val out = ArrayList<Bookmark>(l.bookmarks.size)
        for (b in l.bookmarks) {
            if (b.id !in set) { out.add(b); continue }
            when {
                b.local -> dropFiles(b) // never reached the server: just forget it
                // it was in the server's trash and you had restored it on the phone: stay trashed
                b.op == Bookmark.OP_RESTORE -> out.add(b.copy(op = Bookmark.OP_NONE, deleted = t, rev = b.rev + 1))
                else -> out.add(b.copy(op = Bookmark.OP_TRASH, deleted = t, rev = b.rev + 1))
            }
        }
        l.copy(bookmarks = out)
    }

    fun restore(ids: Collection<Long>) = change { l ->
        val set = ids.toHashSet()
        l.copy(bookmarks = l.bookmarks.map { b ->
            when {
                b.id !in set -> b
                b.op == Bookmark.OP_TRASH -> b.copy(op = Bookmark.OP_NONE, deleted = 0, rev = b.rev + 1)
                else -> b.copy(op = Bookmark.OP_RESTORE, deleted = 0, rev = b.rev + 1)
            }
        })
    }

    fun deleteForever(ids: Collection<Long>) = change { l ->
        val set = ids.toHashSet()
        val out = ArrayList<Bookmark>(l.bookmarks.size)
        for (b in l.bookmarks) {
            if (b.id !in set) out.add(b)
            else if (b.local) dropFiles(b)
            else out.add(b.copy(op = Bookmark.OP_DELETE, rev = b.rev + 1))
        }
        l.copy(bookmarks = out)
    }

    fun emptyTrash() = deleteForever(_lib.value.trash.map { it.id })

    /** Forgets what is waiting for one bookmark (Settings → Sync → Remove). */
    fun discard(id: Long) = update { l ->
        val out = ArrayList<Bookmark>()
        for (b in l.bookmarks) {
            if (b.id != id) out.add(b)
            else if (!b.local) {
                dropFiles(b)
                out.add(b.copy(dirty = false, pinDirty = false, pinned = b.pinned != b.pinDirty, op = Bookmark.OP_NONE, localThumb = "", localIcon = "", dropThumb = false,
                    autoThumb = false, autoIcon = false, fillMeta = false, error = "",
                    deleted = if (b.op == Bookmark.OP_TRASH) 0 else if (b.op == Bookmark.OP_RESTORE) b.updated else b.deleted))
            } else dropFiles(b)
        }
        l.copy(bookmarks = out)
    }

    private fun dropFiles(b: Bookmark) {
        dropFile(b.localThumb)
        dropFile(b.localIcon)
    }

    fun dropFile(name: String) {
        if (name.isNotEmpty()) File(pendingDir(), name).delete()
    }

    fun newPictureName() = UUID.randomUUID().toString() + ".jpg"

    // ---- folders ----

    fun createFolder(name: String, parentId: Long?, color: String = ""): Folder {
        val siblings = _lib.value.shownFolders.filter { it.parentId == parentId }
        val f = Folder(id = newLocalId(), name = name.trim(), parentId = parentId, color = color,
            position = (siblings.maxOfOrNull { it.position } ?: -1) + 1, created = now())
        change { l -> l.copy(folders = l.folders + f) }
        return f
    }

    fun editFolder(id: Long, name: String, parentId: Long?, color: String) = change { l ->
        // a folder can't go inside itself or its own subfolders
        val parent = if (parentId != null && parentId in l.withSubfolders(id)) l.folderById[id]?.parentId else parentId
        l.copy(folders = l.folders.map { f ->
            if (f.id != id) f
            else f.copy(name = name.trim(), parentId = parent, color = color, dirty = !f.local, rev = f.rev + 1)
        })
    }

    /** Like Crumbs: subfolders and bookmarks move up to the parent. */
    fun deleteFolder(id: Long) = change { l ->
        val f = l.folderById[id] ?: return@change l
        val parent = f.parentId
        val t = now()
        l.copy(
            folders = l.folders.mapNotNull { g ->
                when {
                    g.id == id -> if (g.local) null else g.copy(gone = true, rev = g.rev + 1)
                    // the server moves these itself when it deletes the folder
                    g.parentId == id -> g.copy(parentId = parent)
                    else -> g
                }
            },
            bookmarks = l.bookmarks.map { b ->
                if (b.folderId != id) b
                else if (f.local) b.copy(folderId = parent, rev = b.rev + 1, dirty = !b.local || b.dirty,
                    editedAt = if (b.local) b.editedAt else t)
                else b.copy(folderId = parent) // the server does the same, nothing to send
            },
        )
    }

    // ---- v1 ----

    /**
     * Crumbs for Android 1.x kept shares that hadn't synced yet in pending.json.
     * They become phone-only bookmarks here, so nothing is lost by the update.
     */
    private fun migrateV1() {
        val old = File(app.filesDir, "pending.json")
        if (!old.exists()) return
        try {
            val items = JSONArray(old.readText()).objects()
            val add = ArrayList<Bookmark>()
            for (o in items) {
                if (o.optLong("serverId") != 0L) continue // already on the server
                val url = o.optString("url")
                if (url.isEmpty()) continue
                var thumb = ""
                val pic = File(File(app.filesDir, "pictures"), o.optString("id") + ".jpg")
                if (o.optString("thumb") == "file" && pic.exists()) {
                    thumb = newPictureName()
                    pic.renameTo(File(pendingDir(), thumb))
                }
                val folder = o.optLong("folder", -1L)
                val t = o.optLong("created", System.currentTimeMillis()) / 1000
                add.add(Bookmark(
                    id = newLocalId(), url = url, name = o.optString("name"), description = o.optString("desc"),
                    folderId = if (folder > 0) folder else null, tags = o.optJSONArray("tags").strings(),
                    created = t, updated = t, editedAt = t, localThumb = thumb,
                    autoThumb = thumb.isEmpty() && o.optString("thumb").isNotEmpty(), autoIcon = true,
                    fillMeta = o.optBoolean("fillName") || o.optBoolean("fillDesc"),
                ))
            }
            if (add.isNotEmpty()) change { l -> l.copy(bookmarks = add + l.bookmarks) }
            old.delete()
            File(app.filesDir, "pictures").deleteRecursively()
        } catch (_: Exception) {
        }
    }

    /** Signing out: forget everything on the phone. */
    fun clear() {
        update { Library() }
        pendingDir().deleteRecursively()
        Thumbs.clear(app)
    }
}

internal fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}
