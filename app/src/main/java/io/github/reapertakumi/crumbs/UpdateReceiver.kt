package io.github.reapertakumi.crumbs

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/** Hears back from Android's package installer, and from Android once the new version is in place. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) return updated(c)
        if (i.action != ACTION) return
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android wants you to confirm ("Update this app?")
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else i.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                Updater.failed("") // the bar offers Update again when you say no
                val version = Prefs.p(c).getString("updInstalling", "")
                if (Updater.visible > 0) try { c.startActivity(confirm) } catch (_: Exception) {}
                else Updater.notify(c, "Crumbs $version is ready", "Tap to install it.", PendingIntent.getActivity(c, 3, confirm,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.failed("")
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.failed("Update cancelled")
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.failed("Update failed: not enough space on the phone")
            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                Updater.failed("Update failed: the app you have is signed with another key. Uninstall it and install the new one from GitHub.")
            else -> Updater.failed("Update failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android said no"))
        }
    }

    private fun updated(c: Context) {
        val v = Ui.version(c)
        val mine = Prefs.p(c).getString("updInstalling", "") == v
        Prefs.p(c).edit().remove("updInstalling").remove("updLater").remove("updTried").apply()
        c.getSystemService(NotificationManager::class.java)?.cancel(Updater.NOTE_ID) // "… is ready" is over
        if (mine) Updater.notify(c, "Crumbs was updated to $v", "Tap to open it.", Updater.openApp(c))
    }

    companion object {
        const val ACTION = "io.github.reapertakumi.crumbs.UPDATE_STATUS"
    }
}
