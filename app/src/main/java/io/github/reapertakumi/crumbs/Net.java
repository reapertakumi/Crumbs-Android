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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;

/**
 * Talks to the Crumbs server.
 *
 * Finding the server is fast: home and away addresses are tried at the same
 * time, and home wins if it answers within a moment. The answer is remembered
 * until the network changes. Requests are signed with the app's token
 * (Authorization: Bearer), which is the same session the web view uses.
 */
final class Net {
    private Net() {}

    static final String COOKIE = "crumbs_session";

    private static volatile String active = null;
    private static volatile long activeAt = 0;

    static final class Resp {
        final int code;
        final byte[] body;
        /** The address that finally answered (after redirects, e.g. http:9099 → https:9443). */
        final String origin;
        Resp(int code, byte[] body, String origin) { this.code = code; this.body = body; this.origin = origin; }
        String text() { return new String(body, StandardCharsets.UTF_8); }
        JSONObject json() {
            try { return new JSONObject(text()); } catch (Exception e) { return new JSONObject(); }
        }
        boolean ok() { return code >= 200 && code < 300; }
        boolean locked() { return code == 423 || json().optBoolean("locked"); }
        String error() {
            String e = json().optString("error", "");
            return e.isEmpty() ? "Crumbs answered " + code : e;
        }
    }

    /** Forget the cached address, e.g. when the phone switches networks. */
    static void forget() { active = null; }

    /** The last address that worked, without probing (for an instant start). */
    static String lastGood(Context c) {
        String a = active;
        if (a != null) return a;
        String g = Prefs.p(c).getString("lastGood", "");
        if (!g.isEmpty()) return g;
        return Prefs.home(c).isEmpty() ? Prefs.remote(c) : Prefs.home(c);
    }

    /** The address that answers right now, or null. Cached for two minutes unless fresh. */
    static String server(Context c, boolean fresh) {
        String a = active;
        if (!fresh && a != null && System.currentTimeMillis() - activeAt < 120_000) return a;
        String home = Prefs.home(c), remote = Prefs.remote(c);
        String found;
        if (home.isEmpty() || remote.isEmpty()) {
            found = probe(c, home.isEmpty() ? remote : home, 4000);
        } else {
            found = race(c, home, remote);
        }
        active = found;
        activeAt = System.currentTimeMillis();
        if (found != null) Prefs.p(c).edit().putString("lastGood", found).apply();
        return found;
    }

    /** Both at once; home wins if it answers within 700 ms of the away address. */
    private static String race(Context c, String home, String remote) {
        final String[] got = new String[2];
        final CountDownLatch homeDone = new CountDownLatch(1), remoteDone = new CountDownLatch(1);
        new Thread(() -> { got[0] = probe(c, home, 3500); homeDone.countDown(); }, "probe-home").start();
        new Thread(() -> { got[1] = probe(c, remote, 4000); remoteDone.countDown(); }, "probe-away").start();
        try {
            if (homeDone.await(900, TimeUnit.MILLISECONDS) && got[0] != null) return got[0];
            // home is slow or gone: take away as soon as it answers
            remoteDone.await(4500, TimeUnit.MILLISECONDS);
            if (got[1] != null) return got[0] != null ? got[0] : got[1];
            homeDone.await(4000, TimeUnit.MILLISECONDS);
            return got[0];
        } catch (InterruptedException ignored) {
        }
        return got[0] != null ? got[0] : got[1];
    }

    /** Returns the origin that answers for base (following a redirect to https), or null. */
    static String probe(Context c, String base, int timeout) {
        if (base == null || base.isEmpty()) return null;
        try {
            Resp r = call(c, base, "GET", "/api/state", null, null, timeout);
            return r.code > 0 ? r.origin : null;
        } catch (IOException e) {
            return null;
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

    /** Opens a connection with the Crumbs trust rules (pinned self-signed certificates). */
    static HttpURLConnection open(Context c, String url, int timeout) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        if (con instanceof HttpsURLConnection) Tls.apply(c, (HttpsURLConnection) con);
        con.setConnectTimeout(Math.min(timeout, 3000));
        con.setReadTimeout(timeout);
        con.setInstanceFollowRedirects(false);
        con.setUseCaches(false);
        con.setRequestProperty("User-Agent", "CrumbsAndroid/" + Ui.version(c));
        return con;
    }

    static Resp call(Context c, String base, String method, String path, byte[] body, String type, int timeout)
            throws IOException {
        String origin = base;
        for (int hop = 0; hop < 3; hop++) {
            HttpURLConnection con = open(c, origin + path, timeout);
            try {
                con.setRequestMethod(method);
                con.setRequestProperty("Accept", "application/json, image/*;q=0.9, */*;q=0.5");
                String token = Prefs.session(c);
                if (!token.isEmpty()) con.setRequestProperty("Authorization", "Bearer " + token);
                if (body != null) {
                    con.setDoOutput(true);
                    if (type != null) con.setRequestProperty("Content-Type", type);
                    con.setFixedLengthStreamingMode(body.length);
                    try (OutputStream o = con.getOutputStream()) { o.write(body); }
                }
                int code = con.getResponseCode();
                if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                    // Crumbs can send http visitors to https: follow it on the same machine only
                    Uri to = Uri.parse(new URL(new URL(origin + path), con.getHeaderField("Location")).toString());
                    Uri from = Uri.parse(origin);
                    if (to.getHost() == null || !to.getHost().equalsIgnoreCase(from.getHost())) {
                        return new Resp(code, new byte[0], origin);
                    }
                    origin = to.getScheme() + "://" + to.getEncodedAuthority();
                    continue;
                }
                InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream();
                return new Resp(code, in == null ? new byte[0] : readAll(in, 12 << 20), origin);
            } finally {
                con.disconnect();
            }
        }
        throw new IOException("too many redirects");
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

    // ---- one sign-in for the web view and the app ----

    /** Copies the session cookie the web view holds into the app (UI thread). */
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

    /** Puts the app's token into the web view as its session cookie, for every Crumbs address. */
    static void giveCookie(Context c, boolean overwrite) {
        String token = Prefs.session(c);
        if (token.isEmpty()) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            for (String base : new String[]{Prefs.home(c), Prefs.remote(c), lastGood(c)}) {
                if (base == null || base.isEmpty()) continue;
                String have = cm.getCookie(base);
                if (!overwrite && have != null && have.contains(COOKIE + "=")) continue;
                boolean https = base.startsWith("https:");
                cm.setCookie(base, COOKIE + "=" + token + "; Path=/; Max-Age=31536000; SameSite=Lax"
                        + (https ? "; Secure" : ""));
            }
            cm.flush();
        } catch (Exception ignored) {
        }
    }
}
