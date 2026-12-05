package io.github.reapertakumi.crumbs

import android.content.Context

/** Small helpers shared with the Java classes. */
object Ui {
    @JvmStatic
    fun version(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }

    @JvmStatic
    fun plural(n: Int, one: String, many: String) = "$n " + if (n == 1) one else many

    /** "just now", "5 min ago", "yesterday", "3 days ago", or a date. */
    fun ago(ms: Long): String {
        if (ms <= 0) return "never"
        val s = (System.currentTimeMillis() - ms) / 1000
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> Ui.plural((s / 3600).toInt(), "hour", "hours") + " ago"
            s < 2 * 86400 -> "yesterday"
            s < 30 * 86400 -> "${s / 86400} days ago"
            else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
        }
    }
}
