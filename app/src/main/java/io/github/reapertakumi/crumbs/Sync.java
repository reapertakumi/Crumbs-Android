package io.github.reapertakumi.crumbs;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Sends the bookmarks saved on the phone to Crumbs. */
final class Sync {
    private Sync() {}

    private static final Object LOCK = new Object();
    private static final int JOB_ID = 1;
    private static final String CHANNEL = "sync";

    static final class Result {
        boolean reached, signedIn = true, locked;
        int saved, dupes, failed, left;
        final List<String> notes = new ArrayList<>();

        String summary() {
            if (!reached) return left > 0 ? "Can't reach Crumbs. " + Ui.plural(left, "bookmark", "bookmarks") + " will sync later." : "Can't reach Crumbs.";
            if (locked) return "Crumbs is locked. Open the app and type the key to finish syncing " + Ui.plural(left, "bookmark", "bookmarks") + ".";
            if (!signedIn) return "Sign in to Crumbs to finish syncing " + Ui.plural(left, "bookmark", "bookmarks") + ".";
            StringBuilder s = new StringBuilder();
            if (saved > 0) s.append("Saved ").append(Ui.plural(saved, "bookmark", "bookmarks")).append(". ");
            if (dupes > 0) s.append(Ui.plural(dupes, "link was", "links were")).append(" already in Crumbs. ");
            if (failed > 0) s.append(Ui.plural(failed, "bookmark", "bookmarks")).append(" couldn't be saved. ");
            if (s.length() == 0) s.append("Everything is synced.");
            return s.toString().trim();
        }
    }

    private static final class Offline extends Exception {}
    private static final class SignedOut extends Exception {}
    private static final class Locked extends Exception {}

    /** Runs a sync on a background thread. */
    static void kick(Context c) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            Result r = run(app, false);
            if (r.left > 0) schedule(app);
        }, "crumbs-sync").start();
    }

    /** Asks Android to run the sync job when the network is up (retries with backoff). */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build();
        js.schedule(job);
    }

    /** retryFailed: also try items that failed before (the Sync now button). */
    static Result run(Context c, boolean retryFailed) {
        synchronized (LOCK) {
            Result r = new Result();
            String base = Net.server(c, true);
            if (base == null) {
                r.left = Pending.count(c);
                return r;
            }
            r.reached = true;
            try {
                Net.Resp st = Net.get(c, base, "/api/state");
                if (st.locked()) throw new Locked();
                JSONObject user = st.json().optJSONObject("user");
                if (user == null) throw new SignedOut();
                String name = user.optString("displayName");
                Prefs.p(c).edit().putString("user", name.isEmpty() ? user.optString("username") : name).apply();

                for (Pending.Item it : Pending.all(c)) {
                    if (!it.error.isEmpty() && !retryFailed) continue;
                    one(c, base, it, r);
                }
                // the folder list on the phone: refreshed by the web view whenever you open Crumbs,
                // so only download everything here when it's old
                if (Folders.age(c) > 30 * 60_000L) {
                    Net.Resp all = Net.get(c, base, "/api/bookmarks");
                    if (all.ok()) Folders.store(c, all.json());
                }
                Prefs.p(c).edit().putLong("lastSync", System.currentTimeMillis()).apply();
            } catch (SignedOut e) {
                r.signedIn = false;
            } catch (Locked e) {
                r.locked = true;
            } catch (Offline | IOException e) {
                r.reached = false;
            }
            for (Pending.Item it : Pending.all(c)) if (it.error.isEmpty()) r.left++;
            return r;
        }
    }

    private static void one(Context c, String base, Pending.Item it, Result r) throws Offline, SignedOut, Locked {
        try {
            JSONObject meta = null;
            if (it.serverId == 0) {
                boolean needMeta = (it.fillName && it.name.isEmpty()) || (it.fillDesc && it.desc.isEmpty())
                        || Pending.AUTO.equals(it.thumb) || Pending.AUTO.equals(it.icon);
                if (needMeta) meta = meta(c, base, it.url);
                if (meta != null) {
                    if (it.name.isEmpty()) it.name = meta.optString("title");
                    if (it.fillDesc && it.desc.isEmpty()) it.desc = meta.optString("description");
                }
                JSONObject body = new JSONObject()
                        .put("name", it.name).put("url", it.url).put("description", it.desc)
                        .put("tags", new JSONArray(it.tags))
                        .put("folderId", it.folder > 0 ? it.folder : JSONObject.NULL);
                Net.Resp res = Net.postJson(c, base, "/api/bookmarks", body);
                if (res.code == 400 && it.folder > 0 && res.error().contains("folder")) {
                    // the folder was deleted in the meantime: save it without a folder
                    it.folder = Prefs.NONE;
                    body.put("folderId", JSONObject.NULL);
                    res = Net.postJson(c, base, "/api/bookmarks", body);
                }
                if (res.code == 401) throw new SignedOut();
                if (res.locked()) throw new Locked();
                if (res.code == 409) {
                    r.dupes++;
                    r.notes.add(it.title() + ": " + res.error());
                    Pending.remove(c, it.id);
                    return;
                }
                if (res.code >= 500 && res.code != 507) throw new Offline();
                if (!res.ok()) {
                    it.error = res.error();
                    Pending.update(c, it);
                    r.failed++;
                    r.notes.add(it.title() + ": " + it.error);
                    return;
                }
                it.serverId = res.json().optLong("id");
                it.error = "";
                Pending.update(c, it);
            }

            // pictures: failures here never lose the bookmark itself
            byte[] thumb = null;
            if ("file".equals(it.thumb)) {
                try { thumb = Files.readAllBytes(Pending.picture(c, it.id).toPath()); } catch (IOException ignored) {}
            } else if (Pending.AUTO.equals(it.thumb) || Links.isHttp(it.thumb)) {
                List<String> cands = new ArrayList<>();
                if (Links.isHttp(it.thumb)) cands.add(it.thumb);
                if (Pending.AUTO.equals(it.thumb)) {
                    if (meta == null) meta = meta(c, base, it.url);
                    if (meta != null) cands.addAll(strings(meta.optJSONArray("images")));
                }
                thumb = firstImage(c, base, cands, false);
            }
            if (thumb != null) Net.put(c, base, "/api/bookmarks/" + it.serverId + "/thumb", thumb, "image/jpeg");

            List<String> icons = new ArrayList<>();
            if (Links.isHttp(it.icon)) icons.add(it.icon);
            if (Pending.AUTO.equals(it.icon) || icons.isEmpty()) {
                if (meta == null) meta = meta(c, base, it.url);
                if (meta != null) icons.addAll(strings(meta.optJSONArray("icons")));
            }
            byte[] icon = firstImage(c, base, icons, true);
            if (icon != null) Net.put(c, base, "/api/bookmarks/" + it.serverId + "/icon", icon, "image/png");

            Pending.remove(c, it.id);
            r.saved++;
        } catch (IOException e) {
            throw new Offline();
        } catch (org.json.JSONException e) {
            it.error = "bad data";
            Pending.update(c, it);
            r.failed++;
        }
    }

    static JSONObject meta(Context c, String base, String url) throws IOException {
        Net.Resp m = Net.call(c, base, "GET", "/api/meta?url=" + Net.enc(url), null, null, 25_000);
        return m.ok() ? m.json() : null;
    }

    /** Downloads candidates through the server's image relay until one can be used. */
    static byte[] firstImage(Context c, String base, List<String> urls, boolean icon) throws IOException {
        int tries = 0;
        for (String u : urls) {
            if (!Links.isHttp(u) || ++tries > 6) continue;
            byte[] img = fetch(c, base, u);
            if (img == null) continue;
            byte[] out = icon ? Images.icon(img) : Images.thumb(img);
            if (out != null) return out;
        }
        return null;
    }

    static byte[] fetch(Context c, String base, String url) throws IOException {
        Net.Resp res = Net.call(c, base, "GET", "/api/fetch?url=" + Net.enc(url), null, null, 20_000);
        return res.ok() ? res.body : null;
    }

    static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    // ---- notifications (only for things that need you, or for saves that finished in the background) ----

    static void notifyResult(Context c, Result r) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Sync", NotificationManager.IMPORTANCE_LOW));
        }
        String title = null, text = null;
        if (r.locked && r.left > 0) {
            title = "Crumbs is locked";
            text = "Open Crumbs and type the key. " + Ui.plural(r.left, "bookmark is", "bookmarks are") + " waiting on your phone.";
        } else if (r.reached && !r.signedIn && r.left > 0) {
            title = "Sign in to Crumbs";
            text = Ui.plural(r.left, "bookmark is", "bookmarks are") + " waiting on your phone.";
        } else if (r.saved > 0 || r.dupes > 0 || r.failed > 0) {
            title = "Crumbs";
            text = r.summary();
        }
        if (title == null) return;
        Intent open = new Intent(c, r.signedIn && !r.locked ? SettingsActivity.class : MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(
                        r.notes.isEmpty() ? text : text + "\n" + String.join("\n", r.notes)))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try {
            nm.notify(1, b.build());
        } catch (SecurityException ignored) {
            // notifications are turned off for the app
        }
    }
}
