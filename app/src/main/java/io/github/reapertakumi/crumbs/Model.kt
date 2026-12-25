package io.github.reapertakumi.crumbs

import org.json.JSONArray
import org.json.JSONObject

/**
 * A bookmark ("crumb") as the phone keeps it: the server's fields plus what
 * still has to be sent to the server.
 *
 * Phone-only bookmarks (saved while Crumbs couldn't be reached) have a
 * negative id until the server gives them a real one.
 */
data class Bookmark(
    val id: Long,
    val folderId: Long? = null,
    val name: String = "",
    val url: String = "",
    val description: String = "",
    /** Server path of the thumbnail ("/img/12/thumb?v=…") or "". */
    val thumb: String = "",
    val icon: String = "",
    val created: Long = 0,
    val updated: Long = 0,
    /** When it went to the trash (seconds), 0 when it isn't in the trash. */
    val deleted: Long = 0,
    val tags: List<String> = emptyList(),
    /** Link check: 1 works, 2 broken. */
    val link: Int = 0,
    /** A favorite. */
    val pinned: Boolean = false,

    // ---- waiting to be synced ----
    /** Name, URL, description, folder or tags were changed on the phone. */
    val dirty: Boolean = false,
    /** Starred or unstarred on the phone. */
    val pinDirty: Boolean = false,
    /** When they were changed (seconds). Newest edit wins against the server. */
    val editedAt: Long = 0,
    /** The server's `updated` when the phone last saw this bookmark. */
    val baseUpdated: Long = 0,
    val op: Int = OP_NONE,
    /** A picture made on the phone, waiting to be uploaded (file name in Store.pendingDir). */
    val localThumb: String = "",
    val localIcon: String = "",
    /** The thumbnail was removed on the phone. */
    val dropThumb: Boolean = false,
    /** Let the sync pick the thumbnail / favicon from the page (through the Pi). */
    val autoThumb: Boolean = false,
    val autoIcon: Boolean = false,
    /** Fill an empty name or description from the page during the sync. */
    val fillMeta: Boolean = false,
    /** The last sync error for this bookmark, shown in Settings → Sync. */
    val error: String = "",
    /** Counts every change on the phone, so a sync never clears a change it didn't send. */
    val rev: Int = 0,
) {
    val local get() = id < 0
    val inTrash get() = deleted > 0
    val pending
        get() = local || dirty || pinDirty || op != OP_NONE || localThumb.isNotEmpty() || localIcon.isNotEmpty() ||
            dropThumb || autoThumb || autoIcon
    val title get() = name.ifBlank { Links.host(url) }
    val host get() = Links.host(url)

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("folderId", folderId ?: JSONObject.NULL).put("name", name).put("url", url)
        .put("description", description).put("thumb", thumb).put("icon", icon).put("created", created)
        .put("updated", updated).put("deleted", deleted).put("tags", JSONArray(tags)).put("link", link).put("pinned", pinned).put("pinDirty", pinDirty)
        .put("dirty", dirty).put("editedAt", editedAt).put("baseUpdated", baseUpdated).put("op", op)
        .put("localThumb", localThumb).put("localIcon", localIcon).put("dropThumb", dropThumb)
        .put("autoThumb", autoThumb).put("autoIcon", autoIcon).put("fillMeta", fillMeta)
        .put("error", error).put("rev", rev)

    companion object {
        const val OP_NONE = 0
        const val OP_TRASH = 1
        const val OP_DELETE = 2
        const val OP_RESTORE = 3

        /** Reads the phone's own copy, or (without the sync fields) a bookmark from the server. */
        fun of(o: JSONObject): Bookmark {
            val updated = o.optLong("updated")
            return Bookmark(
                id = o.optLong("id"),
                folderId = if (o.isNull("folderId")) null else o.optLong("folderId"),
                name = o.optString("name"),
                url = o.optString("url"),
                description = o.optString("description"),
                thumb = o.optString("thumb"),
                icon = o.optString("icon"),
                created = o.optLong("created"),
                updated = updated,
                deleted = o.optLong("deleted"),
                tags = o.optJSONArray("tags").strings(),
                link = o.optInt("link"),
                pinned = o.optBoolean("pinned"),
                pinDirty = o.optBoolean("pinDirty"),
                dirty = o.optBoolean("dirty"),
                editedAt = o.optLong("editedAt"),
                baseUpdated = if (o.has("baseUpdated")) o.optLong("baseUpdated") else updated,
                op = o.optInt("op"),
                localThumb = o.optString("localThumb"),
                localIcon = o.optString("localIcon"),
                dropThumb = o.optBoolean("dropThumb"),
                autoThumb = o.optBoolean("autoThumb"),
                autoIcon = o.optBoolean("autoIcon"),
                fillMeta = o.optBoolean("fillMeta"),
                error = o.optString("error"),
                rev = o.optInt("rev"),
            )
        }
    }
}

data class Folder(
    val id: Long,
    val name: String,
    val parentId: Long? = null,
    /** "" or "#rrggbb". */
    val color: String = "",
    val icon: String = "",
    val position: Long = 0,
    val created: Long = 0,
    /** Renamed, moved or recolored on the phone. */
    val dirty: Boolean = false,
    /** Deleted on the phone, not yet on the server. */
    val gone: Boolean = false,
    val rev: Int = 0,
) {
    val local get() = id < 0
    val pending get() = local || dirty || gone

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("parentId", parentId ?: JSONObject.NULL).put("color", color)
        .put("icon", icon).put("position", position).put("created", created).put("dirty", dirty)
        .put("gone", gone).put("rev", rev)

    companion object {
        fun of(o: JSONObject) = Folder(
            id = o.optLong("id"),
            name = o.optString("name"),
            parentId = if (o.isNull("parentId")) null else o.optLong("parentId"),
            color = o.optString("color"),
            icon = o.optString("icon"),
            position = o.optLong("position"),
            created = o.optLong("created"),
            dirty = o.optBoolean("dirty"),
            gone = o.optBoolean("gone"),
            rev = o.optInt("rev"),
        )
    }
}

/** A folder with its depth in the tree, in sidebar order. */
data class FolderRow(val folder: Folder, val depth: Int, val hasKids: Boolean)

/** Everything the phone knows about your Crumbs. */
data class Library(
    val bookmarks: List<Bookmark> = emptyList(),
    val folders: List<Folder> = emptyList(),
    /** Tags made with "Add tag" in Crumbs, listed even while no bookmark has them. */
    val savedTags: List<String> = emptyList(),
    val tagColors: Map<String, String> = emptyMap(),
    val trashDays: Int = 30,
) {
    val live: List<Bookmark> by lazy { bookmarks.filter { !it.inTrash && it.op != Bookmark.OP_DELETE } }
    val trash: List<Bookmark> by lazy { bookmarks.filter { it.inTrash && it.op != Bookmark.OP_DELETE } }
    val shownFolders: List<Folder> by lazy { folders.filter { !it.gone } }
    val folderById: Map<Long, Folder> by lazy { shownFolders.associateBy { it.id } }

    /** Folders in tree order: each one followed by its subfolders. */
    val tree: List<FolderRow> by lazy {
        val kids = shownFolders.groupBy { it.parentId?.takeIf { p -> folderById.containsKey(p) } ?: 0L }
        val out = ArrayList<FolderRow>()
        val seen = HashSet<Long>()
        fun walk(parent: Long, depth: Int) {
            val list = kids[parent].orEmpty().sortedWith(
                compareBy<Folder>({ it.position }, { it.name.lowercase() }, { it.id })
            )
            for (f in list) {
                if (!seen.add(f.id) || depth > 30) continue
                out.add(FolderRow(f, depth, kids[f.id].orEmpty().isNotEmpty()))
                walk(f.id, depth + 1)
            }
        }
        walk(0L, 0)
        out
    }

    /** A folder and every folder under it. */
    fun withSubfolders(id: Long): Set<Long> {
        val out = HashSet<Long>()
        val kids = shownFolders.groupBy { it.parentId }
        fun add(f: Long) {
            if (!out.add(f)) return
            kids[f].orEmpty().forEach { add(it.id) }
        }
        add(id)
        return out
    }

    fun folderPath(id: Long?): String {
        if (id == null) return ""
        val names = ArrayList<String>()
        var cur = folderById[id]
        var guard = 0
        while (cur != null && guard++ < 40) {
            names.add(0, cur.name)
            cur = cur.parentId?.let { folderById[it] }
        }
        return names.joinToString(" / ")
    }

    /** Every tag, most used first. */
    val tags: List<Pair<String, Int>> by lazy {
        val count = HashMap<String, Int>()
        for (b in live) for (t in b.tags) count[t] = (count[t] ?: 0) + 1
        for (t in savedTags) if (t !in count) count[t] = 0
        count.entries.sortedWith(compareBy({ -it.value }, { it.key.lowercase() })).map { it.key to it.value }
    }

    /** How many live bookmarks are directly in each folder (key null = Uncategorized). */
    val counts: Map<Long?, Int> by lazy { live.groupingBy { it.folderId }.eachCount() }

    /** Crumbs without a folder, favorites, and links that no longer work. */
    val loose: Int by lazy { live.count { it.folderId == null || !folderById.containsKey(it.folderId) } }
    val favorites: List<Bookmark> by lazy { live.filter { it.pinned } }
    val broken: Int by lazy { live.count { it.link == 2 } }

    /** Folders in the order you used them last, for the quick picks when you add a crumb. */
    val recentFolders: List<Folder> by lazy {
        (live.sortedByDescending { it.created }.mapNotNull { folderById[it.folderId ?: 0] } + tree.map { it.folder }).distinct()
    }

    val pendingCount: Int by lazy { bookmarks.count { it.pending } + folders.count { it.pending } }

    /** The saved bookmark with the same link, if any. */
    fun findUrl(url: String, except: Long = 0): Bookmark? {
        val k = Links.key(url)
        return live.firstOrNull { it.id != except && Links.key(it.url) == k }
    }
}

internal fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
    return out
}

internal fun JSONObject?.stringMap(): Map<String, String> {
    if (this == null) return emptyMap()
    val out = HashMap<String, String>()
    for (k in keys()) out[k] = optString(k)
    return out
}
