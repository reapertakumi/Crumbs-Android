package io.github.reapertakumi.crumbs;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Bookmarks saved on the phone that are not on the server yet. Every share
 * lands here first, so nothing is lost when Crumbs can't be reached.
 */
final class Pending {
    private Pending() {}

    static final String AUTO = "auto";

    static final class Item {
        String id = UUID.randomUUID().toString();
        String url = "", name = "", desc = "";
        long folder = Prefs.NONE;
        List<String> tags = new ArrayList<>();
        /** "" none, "auto" pick from the page, an image URL, or "file" (a picture saved next to the queue). */
        String thumb = "";
        /** "auto" or a favicon URL. */
        String icon = AUTO;
        boolean fillName, fillDesc;
        long created = System.currentTimeMillis();
        /** The bookmark id once it is on the server (its pictures may still be on the way). */
        long serverId = 0;
        String error = "";

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id).put("url", url).put("name", name).put("desc", desc).put("folder", folder)
                        .put("tags", new JSONArray(tags)).put("thumb", thumb).put("icon", icon)
                        .put("fillName", fillName).put("fillDesc", fillDesc).put("created", created)
                        .put("serverId", serverId).put("error", error);
            } catch (Exception ignored) {
            }
            return o;
        }

        static Item of(JSONObject o) {
            Item i = new Item();
            i.id = o.optString("id", i.id);
            i.url = o.optString("url");
            i.name = o.optString("name");
            i.desc = o.optString("desc");
            i.folder = o.optLong("folder", Prefs.NONE);
            JSONArray t = o.optJSONArray("tags");
            if (t != null) for (int k = 0; k < t.length(); k++) i.tags.add(t.optString(k));
            i.thumb = o.optString("thumb");
            i.icon = o.optString("icon", AUTO);
            i.fillName = o.optBoolean("fillName");
            i.fillDesc = o.optBoolean("fillDesc");
            i.created = o.optLong("created", i.created);
            i.serverId = o.optLong("serverId");
            i.error = o.optString("error");
            return i;
        }

        String title() { return name.isEmpty() ? url : name; }
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "pending.json"); }

    static File picture(Context c, String id) {
        File d = new File(c.getFilesDir(), "pictures");
        d.mkdirs();
        return new File(d, id + ".jpg");
    }

    static synchronized List<Item> all(Context c) {
        List<Item> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Item.of(a.getJSONObject(i)));
        } catch (Exception ignored) {
        }
        return out;
    }

    static int count(Context c) { return all(c).size(); }

    private static void write(Context c, List<Item> items) {
        JSONArray a = new JSONArray();
        for (Item i : items) a.put(i.json());
        File f = file(c), tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(a.toString().getBytes(StandardCharsets.UTF_8));
            o.getFD().sync();
        } catch (IOException e) {
            return;
        }
        tmp.renameTo(f);
    }

    static synchronized void add(Context c, Item item) {
        List<Item> l = all(c);
        l.add(item);
        write(c, l);
    }

    static synchronized void update(Context c, Item item) {
        List<Item> l = all(c);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(item.id)) l.set(i, item);
        write(c, l);
    }

    static synchronized void remove(Context c, String id) {
        List<Item> l = all(c);
        l.removeIf(i -> i.id.equals(id));
        write(c, l);
        picture(c, id).delete();
    }
}
