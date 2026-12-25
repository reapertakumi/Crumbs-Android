package io.github.reapertakumi.crumbs

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Two-way sync between the phone and Crumbs on the Pi.
 *
 * 1. Changes made on the phone are sent (folders first, then bookmarks, then pictures).
 *    When a bookmark was changed both here and in Crumbs, the newest edit wins.
 * 2. The whole list is downloaded and becomes the phone's copy, keeping anything
 *    that is still waiting to be sent.
 * 3. Thumbnails are downloaded so the app works offline.
 *
 * It runs when the app opens, after every change, on pull-to-refresh, and in the
 * background whenever Android sees a network (home Wi-Fi or Tailscale).
 */
object Sync {
    data class Status(
        val running: Boolean = false,
        /** Crumbs answered on the last try. */
        val reached: Boolean = true,
        val locked: Boolean = false,
        val signedOut: Boolean = false,
        val lastOk: Long = 0,
        val message: String = "",
        /** Things the last sync wants you to know (duplicates, errors). */
        val notes: List<String> = emptyList(),
    )

    val status = MutableStateFlow(Status())

    private val lock = Any()
    private const val JOB_ID = 1
    @Volatile private var soonQueued = false

    private class Offline : Exception()
    private class SignedOut : Exception()
    private class Locked : Exception()

    fun init(c: Context) {
        status.value = status.value.copy(lastOk = Prefs.lastSync(c))
    }

    /** Sync a moment after a change, so a burst of edits goes in one sync. */
    fun soon(c: Context) {
        if (soonQueued) return
        soonQueued = true
        val app = c.applicationContext
        Thread({
            try { Thread.sleep(1200) } catch (_: InterruptedException) {}
            soonQueued = false
            run(app, manual = false)
        }, "crumbs-sync-soon").start()
    }

    /** Sync now on a background thread (app start, pull-to-refresh, the Sync button). */
    fun now(c: Context, manual: Boolean = true) {
        val app = c.applicationContext
        Thread({ run(app, manual) }, "crumbs-sync").start()
    }

    /** Ask Android to run the sync job when there is a network (it retries with backoff). */
    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        js.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(c, SyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build()
        )
    }

    /** Returns true when everything is on the server. */
    fun run(c: Context, manual: Boolean): Boolean {
        if (!Prefs.configured(c)) return true
        val done = sync(c, manual)
        // pictures last, outside the lock: the list is already up to date while they download
        val s = status.value
        if (s.reached && !s.locked && !s.signedOut && Prefs.offlineThumbs(c) && (Prefs.thumbsOnMobile(c) || unmetered(c)) &&
            prefetching.compareAndSet(false, true)) {
            try { Net.server(c, false)?.let { Thumbs.prefetch(c, it, Store.lib.value) } } catch (_: Exception) {} finally { prefetching.set(false) }
        }
        return done
    }

    private val prefetching = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun sync(c: Context, manual: Boolean): Boolean {
        synchronized(lock) {
            status.value = status.value.copy(running = true)
            val notes = ArrayList<String>()
            var s = status.value
            try {
                val base = Net.server(c, manual) ?: throw Offline()
                val st = Net.get(c, base, "/api/state")
                if (st.locked()) throw Locked()
                val user = st.json().optJSONObject("user") ?: throw SignedOut()
                Prefs.setUser(c, user, st.json().optBoolean("guest"))

                var server = download(c, base)
                if (push(c, base, server, manual, notes)) server = download(c, base)
                merge(server)
                WebLook.pick(server.prefs).let { w -> if (w.isNotEmpty()) Look.set(c) { it.copy(web = w) } }
                Thumbs.retryFailed()

                val t = System.currentTimeMillis()
                Prefs.p(c).edit().putLong("lastSync", t).apply()
                s = Status(reached = true, lastOk = t, notes = notes,
                    message = if (Store.lib.value.pendingCount > 0) waiting(Store.lib.value.pendingCount) else "")
            } catch (e: Locked) {
                s = s.copy(reached = true, locked = true, signedOut = false, message = "Crumbs is locked. Type the database key to sync.")
            } catch (e: SignedOut) {
                s = s.copy(reached = true, locked = false, signedOut = true, message = "Sign in to Crumbs to sync.")
            } catch (e: Exception) {
                val n = Store.lib.value.pendingCount
                val untrusted = Tls.untrusted(e)
                s = s.copy(reached = false, locked = false, signedOut = false,
                    message = when {
                        untrusted != null -> "Crumbs' certificate isn't trusted yet. Open Settings and tap Save & test to trust it."
                        n > 0 -> "Can't reach Crumbs. " + waiting(n)
                        else -> "Can't reach Crumbs. You're seeing the copy on your phone."
                    })
            }
            val left = Store.lib.value.pendingCount
            status.value = s.copy(running = false, notes = notes)
            if (left > 0 && (!s.reached || s.locked || s.signedOut)) schedule(c)
            return left == 0
        }
    }

    private fun waiting(n: Int) = Ui.plural(n, "change is", "changes are") + " waiting on your phone."

    private fun unmetered(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    // ---- the server's copy ----

    private class Snapshot(
        val bookmarks: List<Bookmark>,
        val folders: List<Folder>,
        val tags: List<String>,
        val tagColors: Map<String, String>,
        val trashDays: Int,
        /** Your look settings on the web page. */
        val prefs: JSONObject?,
    ) {
        val byId = bookmarks.associateBy { it.id }
        val folderIds = folders.map { it.id }.toHashSet()
    }

    private fun download(c: Context, base: String): Snapshot {
        val r = check(Net.get(c, base, "/api/bookmarks"))
        val o = r.json()
        val list = ArrayList<Bookmark>()
        o.optJSONArray("bookmarks").objects().mapTo(list, Bookmark::of)
        o.optJSONArray("trash").objects().mapTo(list, Bookmark::of)
        return Snapshot(
            bookmarks = list,
            folders = o.optJSONArray("folders").objects().map(Folder::of),
            tags = o.optJSONArray("tags").strings(),
            tagColors = o.optJSONObject("tagColors").stringMap(),
            trashDays = o.optInt("trashDays", 30),
            prefs = o.optJSONObject("prefs"),
        )
    }

    /** The server's list becomes the phone's copy; what still waits to be sent stays on top of it. */
    private fun merge(s: Snapshot) = Store.update { l ->
        val folders = ArrayList<Folder>(s.folders)
        val folderIdx = HashMap<Long, Int>().apply { folders.forEachIndexed { i, f -> put(f.id, i) } }
        for (f in l.folders) {
            if (!f.pending) continue
            if (f.local) folders.add(f)
            else folderIdx[f.id]?.let { i -> folders[i] = if (f.gone) folders[i].copy(gone = true, rev = f.rev) else f }
        }
        val out = ArrayList<Bookmark>(s.bookmarks.size + 8)
        val pending = l.bookmarks.filter { it.pending }.associateBy { it.id }
        for (b in l.bookmarks) if (b.local) out.add(b)
        for (sv in s.bookmarks) {
            val p = pending[sv.id]
            out.add(
                when {
                    p == null -> sv
                    p.dirty -> p.copy(thumb = sv.thumb, icon = sv.icon, link = sv.link, pinned = if (p.pinDirty) p.pinned else sv.pinned, created = sv.created, updated = sv.updated)
                    else -> sv.copy(
                        op = p.op, deleted = if (p.op == Bookmark.OP_TRASH || p.op == Bookmark.OP_RESTORE) p.deleted else sv.deleted,
                        localThumb = p.localThumb, localIcon = p.localIcon, dropThumb = p.dropThumb,
                        thumb = if (p.dropThumb) "" else sv.thumb, autoThumb = p.autoThumb, autoIcon = p.autoIcon,
                        fillMeta = p.fillMeta, error = p.error, rev = p.rev,
                        pinned = if (p.pinDirty) p.pinned else sv.pinned, pinDirty = p.pinDirty,
                    )
                }
            )
        }
        // pictures of bookmarks the server no longer has
        for (p in pending.values) if (!p.local && !s.byId.containsKey(p.id)) {
            Store.dropFile(p.localThumb); Store.dropFile(p.localIcon)
        }
        l.copy(bookmarks = out, folders = folders, savedTags = s.tags, tagColors = s.tagColors, trashDays = s.trashDays)
    }

    // ---- sending changes ----

    /** Returns true when something was sent (so the list is downloaded again). */
    private fun push(c: Context, base: String, s: Snapshot, manual: Boolean, notes: MutableList<String>): Boolean {
        var sent = false
        // folders: parents before children, so new subfolders get their parent's real id
        while (true) {
            val f = Store.lib.value.folders.firstOrNull { it.local && it.parentId.let { p -> p == null || p > 0 } } ?: break
            val res = Net.postJson(c, base, "/api/folders", folderBody(f.copy(parentId = f.parentId?.takeIf { it in s.folderIds || it > 0 })))
            check(res, allow = setOf(400))
            if (!res.ok()) { notes.add("Folder \"${f.name}\": ${res.error()}"); dropFolder(f.id); continue }
            remapFolder(f.id, res.json().optLong("id"), f.rev)
            sent = true
        }
        for (f in Store.lib.value.folders.filter { !it.local && (it.dirty || it.gone) }) {
            val res = if (f.gone) Net.call(c, base, "DELETE", "/api/folders/${f.id}", null, null, 20_000)
            else Net.call(c, base, "PUT", "/api/folders/${f.id}", folderBody(f).toString().toByteArray(), "application/json", 20_000)
            check(res, allow = setOf(400, 404))
            if (!res.ok() && res.code != 404) notes.add("Folder \"${f.name}\": ${res.error()}")
            Store.update { l ->
                l.copy(folders = l.folders.mapNotNull { g ->
                    if (g.id != f.id || g.rev != f.rev) g else if (f.gone || res.code == 404) null else g.copy(dirty = false)
                })
            }
            sent = true
        }

        for (b0 in Store.lib.value.bookmarks.filter { it.pending }) {
            if (b0.error.isNotEmpty() && !manual) continue
            // waiting for its new folder (which failed above): try next time
            if ((b0.folderId ?: 0) < 0) continue
            val b = Store.lib.value.bookmarks.firstOrNull { it.id == b0.id } ?: continue
            try {
                if (one(c, base, s, b, notes)) sent = true
            } catch (e: IOException) {
                throw Offline()
            }
        }
        return sent
    }

    /** Sends one bookmark's changes. */
    private fun one(c: Context, base: String, s: Snapshot, b0: Bookmark, notes: MutableList<String>): Boolean {
        var b = b0
        var meta: JSONObject? = null
        fun meta(): JSONObject? {
            if (meta == null) meta = pageMeta(c, base, b.url)
            return meta
        }

        if (b.local) {
            if (b.fillMeta && (b.name.isBlank() || b.description.isBlank())) {
                meta()?.let { m ->
                    b = b.copy(
                        name = b.name.ifBlank { m.optString("title") },
                        description = b.description.ifBlank { if (Prefs.autoDesc(c)) m.optString("description") else "" },
                    )
                }
            }
            var res = Net.postJson(c, base, "/api/bookmarks", bookmarkBody(b))
            if (res.code == 400 && b.folderId != null && res.error().contains("folder")) {
                // the folder was deleted in the meantime: keep the bookmark, without a folder
                b = b.copy(folderId = null)
                res = Net.postJson(c, base, "/api/bookmarks", bookmarkBody(b))
            }
            check(res, allow = setOf(400, 409, 413, 507))
            if (res.code == 409) {
                notes.add("${b.title}: ${res.error()}")
                Store.update { l -> l.copy(bookmarks = l.bookmarks.filterNot { it.id == b.id }) }
                Store.dropFile(b.localThumb); Store.dropFile(b.localIcon)
                return true
            }
            if (!res.ok()) return fail(b, res.error(), notes)
            val sv = Bookmark.of(res.json())
            val sent = b
            Store.update { l ->
                l.copy(bookmarks = l.bookmarks.map { x ->
                    if (x.id != sent.id) x
                    else {
                        val same = x.rev == b0.rev
                        sv.copy(
                            // edits made while it was being sent are sent next time
                            name = if (same) sv.name else x.name, url = if (same) sv.url else x.url,
                            description = if (same) sv.description else x.description,
                            folderId = if (same) sv.folderId else x.folderId, tags = if (same) sv.tags else x.tags,
                            dirty = !same, editedAt = x.editedAt, rev = x.rev,
                            localThumb = x.localThumb, localIcon = x.localIcon, autoThumb = x.autoThumb, autoIcon = x.autoIcon,
                            op = x.op, deleted = if (x.op == Bookmark.OP_TRASH) x.deleted else 0,
                            pinned = x.pinned, pinDirty = x.pinDirty,
                        )
                    }
                })
            }
            b = Store.lib.value.bookmarks.firstOrNull { it.id == sv.id } ?: return true
        } else {
            val sv = s.byId[b.id]
            if (sv == null) {
                // deleted for good in Crumbs: the server wins
                Store.update { l -> l.copy(bookmarks = l.bookmarks.filterNot { it.id == b.id }) }
                Store.dropFile(b.localThumb); Store.dropFile(b.localIcon)
                return true
            }
            if (b.op == Bookmark.OP_DELETE || b.op == Bookmark.OP_TRASH) {
                val forever = b.op == Bookmark.OP_DELETE
                // already in the server's trash: a plain DELETE would delete it for good
                if (!forever && sv.inTrash) return clearOp(b)
                val res = Net.call(c, base, "DELETE", "/api/bookmarks/${b.id}" + if (forever) "?forever=1" else "", null, null, 20_000)
                check(res, allow = setOf(404))
                if (forever) {
                    Store.update { l -> l.copy(bookmarks = l.bookmarks.filterNot { it.id == b.id }) }
                    Store.dropFile(b.localThumb); Store.dropFile(b.localIcon)
                    return true
                }
                clearOp(b)
            } else if (b.op == Bookmark.OP_RESTORE) {
                val res = Net.postJson(c, base, "/api/bookmarks/${b.id}/restore", JSONObject())
                check(res, allow = setOf(404))
                clearOp(b)
            }
            if (b.dirty) {
                // changed in Crumbs since the phone last saw it, and later than your edit: Crumbs wins
                if (sv.updated > b.baseUpdated && sv.updated >= b.editedAt) {
                    notes.add("${b.title}: changed in Crumbs after your edit, kept that version")
                    Store.update { l -> l.copy(bookmarks = l.bookmarks.map { x -> if (x.id == b.id && x.rev == b.rev) x.copy(dirty = false) else x }) }
                } else {
                    val res = Net.call(c, base, "PUT", "/api/bookmarks/${b.id}", bookmarkBody(b).toString().toByteArray(), "application/json", 20_000)
                    check(res, allow = setOf(400, 404, 409))
                    if (res.code == 404) {
                        Store.update { l -> l.copy(bookmarks = l.bookmarks.filterNot { it.id == b.id }) }
                        return true
                    }
                    if (!res.ok()) return fail(b, res.error(), notes)
                    val up = Bookmark.of(res.json())
                    Store.update { l ->
                        l.copy(bookmarks = l.bookmarks.map { x ->
                            if (x.id == b.id && x.rev == b.rev) x.copy(dirty = false, baseUpdated = up.updated, updated = up.updated, error = "") else x
                        })
                    }
                }
            }
            b = Store.lib.value.bookmarks.firstOrNull { it.id == b.id } ?: return true
        }

        if (b.pinDirty) {
            val was = b.pinned
            check(Net.postJson(c, base, "/api/bookmarks/bulk",
                JSONObject().put("ids", JSONArray(listOf(b.id))).put("action", if (was) "pin" else "unpin")), allow = setOf(400, 404))
            Store.update { l -> l.copy(bookmarks = l.bookmarks.map { x -> if (x.id == b.id && x.pinned == was) x.copy(pinDirty = false) else x }) }
            b = Store.lib.value.bookmarks.firstOrNull { it.id == b.id } ?: return true
        }

        // ---- pictures: failures here never lose the bookmark itself ----
        val id = b.id
        var thumbPath: String? = null
        var iconPath: String? = null
        if (b.dropThumb) {
            val res = Net.call(c, base, "DELETE", "/api/bookmarks/$id/thumb", null, null, 20_000)
            check(res, allow = setOf(404))
        }
        val pic = if (b.localThumb.isNotEmpty()) File(Store.pendingDir(c), b.localThumb) else null
        if (pic != null && pic.exists()) {
            val res = Net.put(c, base, "/api/bookmarks/$id/thumb?manual=1", pic.readBytes(), "image/jpeg")
            check(res, allow = setOf(400, 413, 415, 507))
            if (res.ok()) {
                thumbPath = Bookmark.of(res.json()).thumb
                Thumbs.adopt(c, thumbPath, pic)
            } else notes.add("${b.title}: thumbnail not saved (${res.error()})")
        } else if (b.autoThumb) {
            val img = firstImage(c, base, meta()?.optJSONArray("images").strings(), icon = false)
            if (img != null) {
                val res = Net.put(c, base, "/api/bookmarks/$id/thumb", img, "image/jpeg")
                check(res, allow = setOf(400, 413, 415, 507))
                if (res.ok()) thumbPath = Bookmark.of(res.json()).thumb
            }
        }
        if (b.autoIcon) {
            val img = firstImage(c, base, meta()?.optJSONArray("icons").strings(), icon = true)
            if (img != null) {
                val res = Net.put(c, base, "/api/bookmarks/$id/icon", img, "image/png")
                check(res, allow = setOf(400, 413, 415, 507))
                if (res.ok()) iconPath = Bookmark.of(res.json()).icon
            }
        }
        val done = b
        Store.update { l ->
            l.copy(bookmarks = l.bookmarks.map { x ->
                if (x.id != id) x
                else x.copy(
                    localThumb = if (x.localThumb == done.localThumb) "" else x.localThumb,
                    autoThumb = if (x.localThumb == done.localThumb && x.rev == done.rev) false else x.autoThumb,
                    autoIcon = false, dropThumb = false, fillMeta = false, error = "",
                    thumb = thumbPath ?: x.thumb, icon = iconPath ?: x.icon,
                )
            })
        }
        if (pic != null && b.localThumb.isNotEmpty() && thumbPath != null) pic.delete()
        return true
    }

    private fun clearOp(b: Bookmark): Boolean {
        Store.update { l ->
            l.copy(bookmarks = l.bookmarks.map { x ->
                when {
                    x.id != b.id -> x
                    x.op == b.op -> x.copy(op = Bookmark.OP_NONE)
                    // undone on the phone while the trash was on its way: now Crumbs has to restore it
                    b.op == Bookmark.OP_TRASH && x.op == Bookmark.OP_NONE && x.deleted == 0L -> x.copy(op = Bookmark.OP_RESTORE)
                    // trashed again while the restore was on its way
                    b.op == Bookmark.OP_RESTORE && x.op == Bookmark.OP_NONE && x.deleted != 0L -> x.copy(op = Bookmark.OP_TRASH)
                    else -> x
                }
            })
        }
        return true
    }

    private fun fail(b: Bookmark, why: String, notes: MutableList<String>): Boolean {
        notes.add("${b.title}: $why")
        Store.update { l -> l.copy(bookmarks = l.bookmarks.map { x -> if (x.id == b.id) x.copy(error = why) else x }) }
        return false
    }

    private fun dropFolder(id: Long) = Store.update { l ->
        l.copy(
            folders = l.folders.filterNot { it.id == id }.map { if (it.parentId == id) it.copy(parentId = null) else it },
            bookmarks = l.bookmarks.map { if (it.folderId == id) it.copy(folderId = null) else it },
        )
    }

    /** A folder made on the phone got its real id: point everything at it. */
    private fun remapFolder(old: Long, new: Long, rev: Int) = Store.update { l ->
        l.copy(
            folders = l.folders.map { f ->
                when {
                    f.id == old -> f.copy(id = new, dirty = f.rev != rev)
                    f.parentId == old -> f.copy(parentId = new)
                    else -> f
                }
            },
            bookmarks = l.bookmarks.map { if (it.folderId == old) it.copy(folderId = new) else it },
        )
    }

    private fun folderBody(f: Folder) = JSONObject()
        .put("name", f.name).put("parentId", f.parentId?.takeIf { it > 0 } ?: JSONObject.NULL)
        .put("color", f.color).put("icon", f.icon)

    private fun bookmarkBody(b: Bookmark) = JSONObject()
        .put("name", b.name).put("url", b.url).put("description", b.description)
        .put("tags", JSONArray(b.tags)).put("folderId", b.folderId?.takeIf { it > 0 } ?: JSONObject.NULL)

    /** Throws for answers that stop the whole sync; returns the answer otherwise. */
    private fun check(r: Net.Resp, allow: Set<Int> = emptySet()): Net.Resp {
        if (r.code == 401) throw SignedOut()
        if (r.locked()) throw Locked()
        if (r.ok() || r.code in allow) return r
        throw Offline() // 5xx, redirects to elsewhere and the like: try again later
    }

    // ---- page info through the Pi ----

    fun pageMeta(c: Context, base: String, url: String): JSONObject? = try {
        val m = Net.call(c, base, "GET", "/api/meta?url=" + Net.enc(url), null, null, 25_000)
        if (m.ok()) m.json() else null
    } catch (_: IOException) {
        null
    }

    /** Downloads candidates through the Pi's image relay until one makes a picture. */
    fun firstImage(c: Context, base: String, urls: List<String>, icon: Boolean): ByteArray? {
        var tries = 0
        for (u in urls) {
            if (!Links.isHttp(u) || ++tries > 6) continue
            val res = try { Net.call(c, base, "GET", "/api/fetch?url=" + Net.enc(u), null, null, 20_000) } catch (_: IOException) { continue }
            if (!res.ok()) continue
            val out = if (icon) Images.icon(res.body) else Images.thumb(res.body)
            if (out != null) return out
        }
        return null
    }
}
