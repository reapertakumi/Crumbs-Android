package io.github.reapertakumi.crumbs;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A small copy of your Crumbs on the phone: folders, tags (most used first)
 * and which links are already saved. The web view refreshes it every time
 * Crumbs loads, so the share sheet never has to download your whole list.
 */
final class Folders {
    private Folders() {}

    static final class F {
        final long id;
        final String name;
        final int depth;
        F(long id, String name, int depth) { this.id = id; this.name = name; this.depth = depth; }
        String label() {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < depth; i++) s.append("    ");
            return s.append(depth > 0 ? "└ " : "").append(name).toString();
        }
    }

    private static volatile List<F> cache;

    /** Folders in tree order (each parent followed by its subfolders). */
    static List<F> list(Context c) {
        List<F> l = cache;
        if (l != null) return l;
        List<F> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.p(c).getString("folders", "[]"));
            Map<Long, List<JSONObject>> kids = new HashMap<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject f = a.getJSONObject(i);
                long parent = f.isNull("parentId") ? 0 : f.optLong("parentId", 0);
                kids.computeIfAbsent(parent, k -> new ArrayList<>()).add(f);
            }
            walk(kids, 0, 0, out, 0);
        } catch (Exception ignored) {
        }
        cache = out;
        return out;
    }

    private static void walk(Map<Long, List<JSONObject>> kids, long parent, int depth, List<F> out, int guard) {
        List<JSONObject> l = kids.get(parent);
        if (l == null || guard > 20) return;
        for (JSONObject f : l) {
            long id = f.optLong("id");
            out.add(new F(id, f.optString("name"), depth));
            walk(kids, id, depth + 1, out, guard + 1);
        }
    }

    static String name(Context c, long id) {
        if (id == Prefs.NONE) return "Uncategorized";
        for (F f : list(c)) if (f.id == id) return f.name;
        return null;
    }

    /** Milliseconds since the copy was last refreshed. */
    static long age(Context c) {
        return System.currentTimeMillis() - Prefs.p(c).getLong("foldersAt", 0);
    }

    /** Your tags, most used first. */
    static List<String> tags(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.p(c).getString("tags", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    /** From a full /api/bookmarks answer. */
    static void store(Context c, JSONObject all) {
        JSONArray folders = all.optJSONArray("folders");
        JSONArray bms = all.optJSONArray("bookmarks");
        if (folders == null) return;
        JSONArray rows = new JSONArray();
        if (bms != null) {
            for (int i = 0; i < bms.length(); i++) {
                JSONObject b = bms.optJSONObject(i);
                if (b == null) continue;
                JSONArray row = new JSONArray();
                row.put(b.optString("url"));
                row.put(b.isNull("folderId") ? JSONObject.NULL : b.opt("folderId"));
                row.put(b.optJSONArray("tags") == null ? new JSONArray() : b.optJSONArray("tags"));
                rows.put(row);
            }
        }
        storeRows(c, folders, rows);
    }

    /** From the web view: {"folders":[...], "rows":[[url, folderId, [tags]], ...]}. */
    static void storeCompact(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray folders = o.optJSONArray("folders");
            if (folders != null) storeRows(c, folders, o.optJSONArray("rows"));
        } catch (Exception ignored) {
        }
    }

    private static void storeRows(Context c, JSONArray folders, JSONArray rows) {
        Map<Long, String> names = new HashMap<>();
        for (int i = 0; i < folders.length(); i++) {
            JSONObject f = folders.optJSONObject(i);
            if (f != null) names.put(f.optLong("id"), f.optString("name"));
        }
        JSONObject saved = new JSONObject();
        Map<String, Integer> counts = new HashMap<>();
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONArray r = rows.optJSONArray(i);
                if (r == null) continue;
                String where = r.isNull(1) ? "Uncategorized" : names.get(r.optLong(1));
                try { saved.put(Links.key(r.optString(0)), where == null ? "Crumbs" : where); }
                catch (Exception ignored) {}
                JSONArray t = r.optJSONArray(2);
                if (t != null) for (int k = 0; k < t.length(); k++) counts.merge(t.optString(k), 1, Integer::sum);
            }
        }
        List<String> tags = new ArrayList<>(counts.keySet());
        tags.remove("");
        tags.sort((a, b) -> counts.get(b) - counts.get(a) != 0 ? counts.get(b) - counts.get(a) : a.compareTo(b));
        Prefs.p(c).edit()
                .putString("folders", folders.toString())
                .putString("saved", saved.toString())
                .putString("tags", new JSONArray(tags).toString())
                .putLong("foldersAt", System.currentTimeMillis())
                .apply();
        cache = null;
    }

    static void addOne(Context c, JSONObject folder) {
        try {
            JSONArray a = new JSONArray(Prefs.p(c).getString("folders", "[]"));
            a.put(folder);
            Prefs.p(c).edit().putString("folders", a.toString()).apply();
            cache = null;
        } catch (Exception ignored) {
        }
    }

    /** The folder name the link is already saved in, or null. */
    static String savedIn(Context c, String url) {
        try {
            JSONObject s = new JSONObject(Prefs.p(c).getString("saved", "{}"));
            String k = Links.key(url);
            return s.has(k) ? s.getString(k) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
