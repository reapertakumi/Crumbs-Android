package io.github.reapertakumi.crumbs;

import android.content.Context;
import android.content.SharedPreferences;

/** App settings, kept in one SharedPreferences file. */
final class Prefs {
    private Prefs() {}

    /** instantFolder: use the last folder picked in the editor. */
    static final long LAST_USED = -2;
    /** folder id meaning "no folder" (Uncategorized). */
    static final long NONE = -1;

    static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("crumbs", Context.MODE_PRIVATE);
    }

    static String home(Context c) { return p(c).getString("home", ""); }
    static String remote(Context c) { return p(c).getString("remote", ""); }
    static boolean configured(Context c) { return !home(c).isEmpty() || !remote(c).isEmpty(); }

    static boolean instant(Context c) { return "instant".equals(p(c).getString("mode", "editor")); }
    static boolean autoDesc(Context c) { return p(c).getBoolean("autoDesc", true); }
    static boolean autoThumb(Context c) { return p(c).getBoolean("autoThumb", true); }
    static boolean rememberFolder(Context c) { return p(c).getBoolean("rememberFolder", true); }
    static boolean cleanLinks(Context c) { return p(c).getBoolean("cleanLinks", true); }
    static long lastFolder(Context c) { return p(c).getLong("lastFolder", NONE); }
    static long instantFolder(Context c) { return p(c).getLong("instantFolder", LAST_USED); }

    /** The folder an instant save goes to. */
    static long instantTarget(Context c) {
        long f = instantFolder(c);
        return f == LAST_USED ? lastFolder(c) : f;
    }

    /** The Crumbs session token (the crumbs_session cookie) copied from the web view. */
    static String session(Context c) { return p(c).getString("session", ""); }
    static void setSession(Context c, String token) {
        if (!token.equals(session(c))) p(c).edit().putString("session", token).apply();
    }

    static String user(Context c) { return p(c).getString("user", ""); }
    static long lastSync(Context c) { return p(c).getLong("lastSync", 0); }

    /** Turns "192.168.1.20:9099/" into "http://192.168.1.20:9099". */
    static String cleanAddress(String s) {
        s = s == null ? "" : s.trim();
        if (s.isEmpty()) return "";
        if (!s.matches("(?i)^https?://.*")) s = "http://" + s;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
