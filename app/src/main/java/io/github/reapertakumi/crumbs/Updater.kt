package io.github.reapertakumi.crumbs

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Updates the app from GitHub Releases (reapertakumi/Crumbs-Android).
 *
 * It looks when you open the app (at most every 6 hours) and once a day in the background. A new version
 * shows a bar in the app; with "Install by itself" on, it is installed while you aren't using the app.
 * The download is checked against the size and SHA-256 GitHub lists, and Android only accepts it when it's
 * signed with the same key as the app you have.
 */
object Updater {
    const val REPO = "reapertakumi/Crumbs-Android"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    private const val DOWNLOADS = "https://github.com/$REPO/releases/download/"
    const val JOB_ID = 2
    /** One time, a moment after you leave the app: installs an update that was found while you used it. */
    const val INSTALL_JOB_ID = 3
    private const val CHANNEL = "updates"
    const val NOTE_ID = 2

    data class Release(val version: String, val apk: String, val notes: String = "", val size: Long = 0, val sha256: String = "") {
        fun json(): JSONObject = JSONObject().put("version", version).put("apk", apk).put("notes", notes).put("size", size).put("sha256", sha256)

        companion object {
            fun of(o: JSONObject) = Release(o.optString("version"), o.optString("apk"), o.optString("notes"), o.optLong("size"), o.optString("sha256"))
        }
    }

    /** What the bar at the bottom and Settings show. */
    data class State(
        val release: Release? = null,
        val checking: Boolean = false,
        /** 0..100 while downloading, 100 while Android installs it, -1 otherwise. */
        val percent: Int = -1,
        val message: String = "",
    ) {
        val busy get() = percent >= 0
    }

    val state = MutableStateFlow(State())
    private val installing = AtomicBoolean(false)

    fun autoCheck(c: Context) = Prefs.p(c).getBoolean("updCheck", true)
    fun autoInstall(c: Context) = Prefs.p(c).getBoolean("updInstall", true)

    /** You tapped "Later" on this version: the bar stays away until the next one. */
    fun hidden(c: Context, r: Release) = Prefs.p(c).getString("updLater", "") == r.version
    fun hide(c: Context, r: Release) {
        Prefs.p(c).edit().putString("updLater", r.version).apply()
        state.value = state.value.copy(message = "")
    }

    fun init(c: Context) {
        state.value = State(release = known(c))
        schedule(c)
    }

    /** A release newer than this app that was found earlier, or null. */
    fun known(c: Context): Release? = try {
        Release.of(JSONObject(Prefs.p(c).getString("updRelease", "{}")!!)).takeIf { newer(it.version, Ui.version(c)) && it.apk.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    /** Reads GitHub's answer about the latest release. */
    fun parse(text: String): Release {
        val o = JSONObject(text)
        val a = o.optJSONArray("assets").objects().firstOrNull {
            it.optString("name").endsWith(".apk") && it.optString("browser_download_url").startsWith(DOWNLOADS)
        }
        return Release(
            version = o.optString("tag_name").removePrefix("v"),
            apk = a?.optString("browser_download_url").orEmpty(),
            notes = o.optString("body"),
            size = a?.optLong("size") ?: 0,
            sha256 = a?.optString("digest").orEmpty().let { if (it.startsWith("sha256:")) it.removePrefix("sha256:").lowercase() else "" },
        )
    }

    /** Asks GitHub for the latest release. Returns it when it's newer than this app, else null. */
    fun check(c: Context): Release? {
        val con = URL(LATEST).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 8000
            con.readTimeout = 12000
            con.setRequestProperty("Accept", "application/vnd.github+json")
            con.setRequestProperty("User-Agent", "CrumbsAndroid/" + Ui.version(c))
            // only when the last answer is still here: "not modified" alone would say nothing
            val etag = Prefs.p(c).getString("updEtag", "")!!
            if (etag.isNotEmpty() && Prefs.p(c).contains("updRelease")) con.setRequestProperty("If-None-Match", etag)
            val code = con.responseCode
            if (code != 304) {
                if (code != 200) throw IOException(if (code == 403 || code == 429) "GitHub is busy, try again later" else "GitHub answered $code")
                val r = parse(String(Net.readAll(con.inputStream, 2 shl 20)))
                Prefs.p(c).edit().putString("updRelease", r.json().toString()).putString("updEtag", con.getHeaderField("ETag") ?: "").apply()
            }
            Prefs.p(c).edit().putLong("updChecked", System.currentTimeMillis()).apply()
            val found = known(c)
            state.value = state.value.copy(release = found)
            return found
        } catch (_: JSONException) {
            throw IOException("unexpected answer from GitHub")
        } finally {
            con.disconnect()
        }
    }

    /** "Check now" in Settings. */
    fun checkNow(c: Context) {
        if (state.value.checking) return
        state.value = state.value.copy(checking = true, message = "")
        val app = c.applicationContext
        Thread({
            val msg = try {
                val r = check(app)
                Prefs.p(app).edit().remove("updLater").apply()
                if (r == null) "You have the newest version." else "Crumbs ${r.version} is ready."
            } catch (e: Exception) {
                "Couldn't check: " + if (e is java.net.UnknownHostException) "no internet connection" else e.message ?: "$e"
            }
            state.value = state.value.copy(checking = false, message = msg)
        }, "crumbs-update-check").start()
    }

    /** When you open the app: looks again if it's been a while. */
    fun onOpen(c: Context) {
        if (!autoCheck(c) || System.currentTimeMillis() - Prefs.p(c).getLong("updChecked", 0) < 6 * 3600_000L) return
        val app = c.applicationContext
        Thread({ try { check(app) } catch (_: Exception) {} }, "crumbs-update-check").start()
    }

    /** "1.10.0" > "1.9.2"; "0.0.5-dev" counts as 0.0.5. */
    fun newer(a: String, b: String): Boolean {
        val x = parts(a)
        val y = parts(b)
        for (i in 0..2) if (x[i] != y[i]) return x[i] > y[i]
        return false
    }

    private fun parts(v: String): List<Int> {
        val p = v.takeWhile { it.isDigit() || it == '.' }.split('.').map { it.toIntOrNull() ?: 0 }
        return List(3) { p.getOrElse(it) { 0 } }
    }

    fun allowed(c: Context) = Build.VERSION.SDK_INT < 26 || c.packageManager.canRequestPackageInstalls()

    /** True when Android lets this app install updates; otherwise opens the setting for it. */
    fun mayInstall(a: Activity): Boolean {
        if (allowed(a)) return true
        try {
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
        } catch (_: Exception) {
            state.value = state.value.copy(message = "Allow Crumbs to install apps in Android's settings, then tap Update again.")
        }
        return false
    }

    /** The Update button: downloads and installs in the background, with progress in [state]. */
    fun install(c: Context, r: Release) {
        val app = c.applicationContext
        Thread({ installNow(app, r) }, "crumbs-update").start()
    }

    /** Downloads the APK into a package-installer session, checks it and asks Android to install it. */
    fun installNow(c: Context, r: Release): Boolean {
        if (!installing.compareAndSet(false, true)) return false
        val pi = c.packageManager.packageInstaller
        var id = -1
        try {
            state.value = state.value.copy(percent = 0, message = "")
            if (!r.apk.startsWith(DOWNLOADS)) throw IOException("not a Crumbs-Android release")
            // sessions an earlier try left behind would keep their download
            for (s in pi.mySessions) try { pi.abandonSession(s.sessionId) } catch (_: Exception) {}
            val sp = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            sp.setAppPackageName(c.packageName)
            if (r.size > 0) sp.setSize(r.size)
            if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            id = pi.createSession(sp)
            pi.openSession(id).use { s ->
                download(c, r, s)
                val done = Intent(c, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                Prefs.p(c).edit().putString("updInstalling", r.version).commit()
                state.value = state.value.copy(percent = 100)
                s.commit(PendingIntent.getBroadcast(c, id, done, flags).intentSender)
            }
            return true
        } catch (e: Exception) {
            if (id >= 0) try { pi.abandonSession(id) } catch (_: Exception) {}
            failed("Update failed: " + if (e is java.net.UnknownHostException) "no internet connection" else e.message ?: "$e")
            return false
        } finally {
            installing.set(false)
        }
    }

    private fun download(c: Context, r: Release, s: PackageInstaller.Session) {
        val con = URL(r.apk).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 10_000
            con.readTimeout = 30_000
            con.setRequestProperty("User-Agent", "CrumbsAndroid/" + Ui.version(c))
            if (con.responseCode != 200) throw IOException("download answered ${con.responseCode}")
            val total = if (r.size > 0) r.size else con.contentLength.toLong()
            val sha = MessageDigest.getInstance("SHA-256")
            var done = 0L
            con.inputStream.use { input ->
                s.openWrite("crumbs.apk", 0, if (total > 0) total else -1).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sha.update(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 99 / total).toInt().coerceIn(0, 99) else 0
                        if (pct != last) { last = pct; state.value = state.value.copy(percent = pct) }
                    }
                    s.fsync(out)
                }
            }
            if (r.size > 0 && done != r.size) throw IOException("the download stopped early, try again")
            if (r.sha256.isNotEmpty() && sha.digest().joinToString("") { "%02x".format(it) } != r.sha256) throw IOException("the download is damaged, try again")
        } finally {
            con.disconnect()
        }
    }

    fun failed(why: String) {
        state.value = state.value.copy(percent = -1, message = why)
    }

    // ---- in the background ----

    /** Counts the app's visible screens, so an update never closes the app while you use it. */
    @Volatile var visible = 0

    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        if (!autoCheck(c)) {
            js.cancel(JOB_ID)
            js.cancel(INSTALL_JOB_ID)
            return
        }
        // planned again once per version, because the rules below can change
        val v = Ui.version(c)
        if (jobPending(js, JOB_ID) && Prefs.p(c).getString("updPlanned", "") == v) return
        js.schedule(JobInfo.Builder(JOB_ID, ComponentName(c, SyncJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(24 * 3600_000L)
            .setPersisted(true)
            .build())
        Prefs.p(c).edit().putString("updPlanned", v).apply()
    }

    private fun jobPending(js: JobScheduler, id: Int) = js.allPendingJobs.any { it.id == id }

    /** You left the app: a waiting update can be installed now, on Wi-Fi. */
    fun onLeave(c: Context) {
        val r = known(c) ?: return
        if (!autoCheck(c) || !autoInstall(c) || !allowed(c) || tried(c, r)) return
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        js.schedule(JobInfo.Builder(INSTALL_JOB_ID, ComponentName(c, SyncJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setMinimumLatency(60_000)
            .build())
    }

    /** Already tried this version by itself today: don't download it over and over. */
    private fun tried(c: Context, r: Release) = Prefs.p(c).getString("updTried", "") == r.version &&
        System.currentTimeMillis() - Prefs.p(c).getLong("updTriedAt", 0) < 20 * 3600_000L

    /** From the background job: finds an update, and installs it or tells you about it (once per version). */
    fun background(c: Context, look: Boolean) {
        try {
            val r = (if (look) check(c) else known(c)) ?: return
            if (autoInstall(c) && allowed(c) && visible == 0 && unmetered(c) && !tried(c, r)) {
                Prefs.p(c).edit().putString("updTried", r.version).putLong("updTriedAt", System.currentTimeMillis()).apply()
                if (installNow(c, r)) return
            }
            if (r.version == Prefs.p(c).getString("updNotified", "") || visible > 0) return
            if (notify(c, "Crumbs ${r.version} is ready", "Open Crumbs and tap Update.", openApp(c)))
                Prefs.p(c).edit().putString("updNotified", r.version).apply()
        } catch (_: Exception) {
        }
    }

    private fun unmetered(c: Context) = c.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false

    fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(c, 2,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Returns false when Android doesn't let the app show it. */
    fun notify(c: Context, title: String, text: String, tap: PendingIntent): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return false
        @Suppress("DEPRECATION")
        val nb = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else Notification.Builder(c)
        nm.notify(NOTE_ID, nb.setSmallIcon(R.drawable.ic_notify).setContentTitle(title).setContentText(text)
            .setContentIntent(tap).setAutoCancel(true).build())
        return true
    }
}
