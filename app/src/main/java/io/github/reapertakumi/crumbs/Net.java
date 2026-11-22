package io.github.reapertakumi.crumbs;

import android.content.Context;
import android.net.Uri;
import android.webkit.CookieManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Talks to the Crumbs server. Picks whichever address answers (home first,
 * then Tailscale) and signs requests with the session token that the web view
 * got when you signed in.
 */
final class Net {
    private Net() {}

    static final String COOKIE = "crumbs_session";

    private static volatile String active = null;
    private static volatile long activeAt = 0;

    static final class Resp {
        final int code;
        final byte[] body;
        Resp(int code, byte[] body) { this.code = code; this.body = body; }
        String text() { return new String(body, StandardCharsets.UTF_8); }
        JSONObject json() {
            try { return new JSONObject(text()); } catch (Exception e) { return new JSONObject(); }
        }
        boolean ok() { return code >= 200 && code < 300; }
        /** The {"error": "..."} message Crumbs sends, or the status code. */
        String error() {
            String e = json().optString("error", "");
            return e.isEmpty() ? "Crumbs answered " + code : e;
        }
    }

    /** The address that answers right now, or null. Cached for a minute unless fresh is true. */
    static String server(Context c, boolean fresh) {
        String a = active;
        if (!fresh && a != null && System.currentTimeMillis() - activeAt < 60_000) return a;
        for (String base : new String[]{Prefs.home(c), Prefs.remote(c)}) {
            if (base.isEmpty()) continue;
            if (reachable(c, base)) {
                active = base;
                activeAt = System.currentTimeMillis();
                return base;
            }
        }
        active = null;
        return null;
    }

    /** The last address that answered, without probing. */
    static String lastServer(Context c) {
        String a = active;
        return a != null ? a : (Prefs.home(c).isEmpty() ? Prefs.remote(c) : Prefs.home(c));
    }

    static boolean reachable(Context c, String base) {
        try {
            return call(c, base, "GET", "/api/state", null, null, 2500).code > 0;
        } catch (IOException e) {
            return false;
        }
    }

    static Resp get(Context c, String base, String path) throws IOException {
        return call(c, base, "GET", path, null, null, 15_000);
    }

    static Resp postJson(Context c, String base, String path, JSONObject body) throws IOException {
        return call(c, base, "POST", path, body.toString().getBytes(StandardCharsets.UTF_8), "application/json", 20_000);
    }

    static Resp put(Context c, String base, String path, byte[] body, String type) throws IOException {
        return call(c, base, "PUT", path, body, type, 30_000);
    }

    static Resp call(Context c, String base, String method, String path, byte[] body, String type, int timeout)
            throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(base + path).openConnection();
        try {
            con.setRequestMethod(method);
            con.setConnectTimeout(Math.min(timeout, 8000));
            con.setReadTimeout(timeout);
            con.setInstanceFollowRedirects(false);
            con.setUseCaches(false);
            con.setRequestProperty("User-Agent", "CrumbsAndroid/" + Ui.version(c));
            con.setRequestProperty("Accept", "application/json, image/*;q=0.9, */*;q=0.5");
            String token = Prefs.session(c);
            if (!token.isEmpty()) con.setRequestProperty("Cookie", COOKIE + "=" + token);
            if (body != null) {
                con.setDoOutput(true);
                if (type != null) con.setRequestProperty("Content-Type", type);
                con.setFixedLengthStreamingMode(body.length);
                try (OutputStream o = con.getOutputStream()) { o.write(body); }
            }
            int code = con.getResponseCode();
            InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream();
            return new Resp(code, in == null ? new byte[0] : readAll(in, 12 << 20));
        } finally {
            con.disconnect();
        }
    }

    static byte[] readAll(InputStream in, int max) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = s.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > max) throw new IOException("response too large");
            }
            return out.toByteArray();
        }
    }

    static String enc(String s) { return Uri.encode(s); }

    // ---- sharing the sign-in between the web view and the rest of the app ----

    /** Copies the session cookie the web view holds for base into the app (call on the UI thread). */
    static void captureCookie(Context c, String base) {
        try {
            String all = CookieManager.getInstance().getCookie(base);
            if (all == null) return;
            for (String part : all.split(";")) {
                String p = part.trim();
                if (p.startsWith(COOKIE + "=")) {
                    String token = p.substring(COOKIE.length() + 1);
                    if (!token.isEmpty()) Prefs.setSession(c, token);
                    return;
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Hands the app's session to the web view for base, so one sign-in covers both addresses. */
    static void giveCookie(Context c, String base) {
        String token = Prefs.session(c);
        if (token.isEmpty() || base.isEmpty()) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            String have = cm.getCookie(base);
            if (have != null && have.contains(COOKIE + "=")) return;
            cm.setCookie(base, COOKIE + "=" + token + "; Path=/; Max-Age=2592000; HttpOnly; SameSite=Lax");
            cm.flush();
        } catch (Exception ignored) {
        }
    }
}
