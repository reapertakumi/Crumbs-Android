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

    /** "today", "3 d", "2 wk", "4 mo", "1 y" for a time in seconds, like the web page. */
    fun shortAge(sec: Long): String {
        if (sec <= 0) return ""
        val d = (System.currentTimeMillis() / 1000 - sec) / 86400
        return if (d < 1) "today" else if (d < 14) "$d d" else if (d < 60) "${d / 7} wk" else if (d < 730) "${(d / 30.4).toInt()} mo" else "${d / 365} y"
    }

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
