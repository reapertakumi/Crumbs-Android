package io.github.reapertakumi.crumbs;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Updates the app from GitHub Releases (reapertakumi/Crumbs-Android).
 *
 * Checks at most every 6 hours (and once a day in the background), shows a
 * bar in the app, and installs with Android's package installer. Android only
 * accepts the update if it is signed with the same key as the installed app.
 */
final class Updater {
    private Updater() {}

    static final String REPO = "reapertakumi/Crumbs-Android";
    static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final String DOWNLOADS = "https://github.com/" + REPO + "/releases/download/";
    static final int JOB_ID = 2;
    private static final String CHANNEL = "updates";

    static final class Release {
        String version = "", apk = "", notes = "", page = "";
        long size;

        JSONObject json() {
            JSONObject o = new JSONObject();
            try { o.put("version", version).put("apk", apk).put("notes", notes).put("page", page).put("size", size); }
            catch (Exception ignored) {}
            return o;
        }

        static Release of(JSONObject o) {
            Release r = new Release();
            r.version = o.optString("version");
            r.apk = o.optString("apk");
            r.notes = o.optString("notes");
            r.page = o.optString("page");
            r.size = o.optLong("size");
            return r;
        }
    }

    interface Progress {
        void at(int percent);
        void failed(String why);
    }

    static boolean autoCheck(Context c) { return Prefs.p(c).getBoolean("updCheck", true); }
    static boolean autoInstall(Context c) { return Prefs.p(c).getBoolean("updInstall", false); }

    /** A release newer than this app that was found earlier, or null. */
    static Release known(Context c) {
        try {
            Release r = Release.of(new JSONObject(Prefs.p(c).getString("updRelease", "{}")));
            return newer(r.version, Ui.version(c)) && !r.apk.isEmpty() ? r : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Asks GitHub for the latest release. Returns it when it's newer than this app, else null. */
    static Release check(Context c) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(LATEST).openConnection();
        try {
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setRequestProperty("Accept", "application/vnd.github+json");
            con.setRequestProperty("User-Agent", "CrumbsAndroid/" + Ui.version(c));
            String etag = Prefs.p(c).getString("updEtag", "");
            if (!etag.isEmpty()) con.setRequestProperty("If-None-Match", etag);
            int code = con.getResponseCode();
            Prefs.p(c).edit().putLong("updChecked", System.currentTimeMillis()).apply();
            if (code == 304) return known(c);
            if (code != 200) throw new IOException("GitHub answered " + code);
            JSONObject o = new JSONObject(new String(Net.readAll(con.getInputStream(), 2 << 20), "UTF-8"));
            Release r = new Release();
            r.version = o.optString("tag_name").replaceFirst("^v", "");
            r.notes = o.optString("body");
            r.page = o.optString("html_url");
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    String url = a.optString("browser_download_url");
                    if (a.optString("name").endsWith(".apk") && url.startsWith(DOWNLOADS)) {
                        r.apk = url;
                        r.size = a.optLong("size");
                        break;
                    }
                }
            }
            Prefs.p(c).edit().putString("updRelease", r.json().toString())
                    .putString("updEtag", con.getHeaderField("ETag") == null ? "" : con.getHeaderField("ETag")).apply();
            return newer(r.version, Ui.version(c)) && !r.apk.isEmpty() ? r : null;
        } catch (org.json.JSONException e) {
            throw new IOException("unexpected answer from GitHub");
        } finally {
            con.disconnect();
        }
    }

    /** Checks in the background if it's been a while. Calls back (on any thread) with a newer release. */
    interface OnNewer { void accept(Release r); }

    static void maybeCheck(Context c, OnNewer onNewer) {
        if (!autoCheck(c)) return;
        Release k = known(c);
        if (k != null) {
            onNewer.accept(k);
            return;
        }
        if (System.currentTimeMillis() - Prefs.p(c).getLong("updChecked", 0) < 6 * 3600_000L) return;
        new Thread(() -> {
            try {
                Release r = check(c);
                if (r != null) onNewer.accept(r);
            } catch (Exception ignored) {
            }
        }, "crumbs-update-check").start();
    }

    /** "1.10.0" > "1.9.2"; "0.0.5-dev" counts as 0.0.5. */
    static boolean newer(String a, String b) {
        int[] x = parts(a), y = parts(b);
        for (int i = 0; i < 3; i++) if (x[i] != y[i]) return x[i] > y[i];
        return false;
    }

    private static int[] parts(String v) {
        int[] out = new int[3];
        String[] p = (v == null ? "" : v).replaceAll("[^0-9.].*$", "").split("\\.");
        for (int i = 0; i < 3 && i < p.length; i++) {
            try { out[i] = Integer.parseInt(p[i]); } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    /** True when Android lets this app install updates; otherwise opens the setting for it. */
    static boolean mayInstall(Activity a) {
        if (Build.VERSION.SDK_INT < 26 || a.getPackageManager().canRequestPackageInstalls()) return true;
        a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
        return false;
    }

    /** Downloads the APK into a package-installer session and asks Android to install it. */
    static void install(Context ctx, Release r, Progress p) {
        Context c = ctx.getApplicationContext();
        new Thread(() -> {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                if (!r.apk.startsWith(DOWNLOADS)) throw new IOException("not a Crumbs-Android release");
                PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                sp.setAppPackageName(c.getPackageName());
                if (r.size > 0) sp.setSize(r.size);
                if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                id = pi.createSession(sp);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    HttpURLConnection con = (HttpURLConnection) new URL(r.apk).openConnection();
                    con.setConnectTimeout(10_000);
                    con.setReadTimeout(30_000);
                    con.setRequestProperty("User-Agent", "CrumbsAndroid/" + Ui.version(c));
                    con.setInstanceFollowRedirects(true);
                    int code = con.getResponseCode();
                    if (code != 200) throw new IOException("download answered " + code);
                    long total = con.getContentLength() > 0 ? con.getContentLength() : r.size;
                    try (InputStream in = con.getInputStream(); OutputStream out = s.openWrite("crumbs.apk", 0, total > 0 ? total : -1)) {
                        byte[] buf = new byte[64 * 1024];
                        long done = 0;
                        int n, last = -1;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            done += n;
                            int pct = total > 0 ? (int) (done * 100 / total) : -1;
                            if (pct != last) { last = pct; p.at(pct); }
                        }
                        s.fsync(out);
                    } finally {
                        con.disconnect();
                    }
                    Intent done = new Intent(c, UpdateReceiver.class).setAction(UpdateReceiver.ACTION);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    s.commit(PendingIntent.getBroadcast(c, id, done, flags).getIntentSender());
                }
                p.at(100);
            } catch (Exception e) {
                if (id >= 0) try { pi.abandonSession(id); } catch (Exception ignored) {}
                p.failed(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "crumbs-update").start();
    }

    // ---- daily background check ----

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (!autoCheck(c)) {
            js.cancel(JOB_ID);
            return;
        }
        if (js.getPendingJob(JOB_ID) != null) return;
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPeriodic(24 * 3600_000L)
                .setPersisted(true)
                .build());
    }

    /** From the background job: tells you once per version that an update is ready. */
    static void backgroundCheck(Context c) {
        try {
            Release r = check(c);
            if (r == null || r.version.equals(Prefs.p(c).getString("updNotified", ""))) return;
            Prefs.p(c).edit().putString("updNotified", r.version).apply();
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_LOW));
            }
            PendingIntent open = PendingIntent.getActivity(c, 2,
                    new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            nm.notify(2, nb
                    .setSmallIcon(R.drawable.ic_notify)
                    .setContentTitle("Crumbs " + r.version + " is ready")
                    .setContentText("Open Crumbs and tap Update.")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
        } catch (Exception ignored) {
        }
    }
}
