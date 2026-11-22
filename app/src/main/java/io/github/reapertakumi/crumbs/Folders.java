package io.github.reapertakumi.crumbs;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A copy of your Crumbs folders (and which links are already saved), kept on
 * the phone so the share sheet works offline. Refreshed on every sync.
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

    /** Folders in tree order (each parent followed by its subfolders). */
    static List<F> list(Context c) {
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

    /** Saves the folder list and a url-key → folder-name map from a /api/bookmarks answer. */
    static void store(Context c, JSONObject all) {
        JSONArray folders = all.optJSONArray("folders");
        JSONArray bms = all.optJSONArray("bookmarks");
        if (folders == null) return;
        Map<Long, String> names = new HashMap<>();
        for (int i = 0; i < folders.length(); i++) {
            JSONObject f = folders.optJSONObject(i);
            if (f != null) names.put(f.optLong("id"), f.optString("name"));
        }
        JSONObject saved = new JSONObject();
        if (bms != null) {
            for (int i = 0; i < bms.length(); i++) {
                JSONObject b = bms.optJSONObject(i);
                if (b == null) continue;
                String where = b.isNull("folderId") ? "Uncategorized" : names.get(b.optLong("folderId"));
                try { saved.put(Links.key(b.optString("url")), where == null ? "Crumbs" : where); }
                catch (Exception ignored) {}
            }
        }
        Prefs.p(c).edit().putString("folders", folders.toString()).putString("saved", saved.toString()).apply();
    }

    static void addOne(Context c, JSONObject folder) {
        try {
            JSONArray a = new JSONArray(Prefs.p(c).getString("folders", "[]"));
            a.put(folder);
            Prefs.p(c).edit().putString("folders", a.toString()).apply();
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
