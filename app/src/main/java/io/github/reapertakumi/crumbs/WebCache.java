package io.github.reapertakumi.crumbs;

import android.content.Context;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes Crumbs open instantly.
 *
 *  - Thumbnails, favicons and profile pictures have their version in the URL
 *    (?v=3), so once downloaded they are kept on the phone for good.
 *  - The web app's own files (index.html, app.js, style.css…) are shown from
 *    the phone straight away and refreshed in the background; a newer version
 *    is used from the next start (or right away if the page just opened).
 *  - A small start-up script is added to the page so the app can share the
 *    sign-in, the folder list and downloads with the web app.
 */
final class WebCache {
    static final String BOOT = "/__crumbs_app.js";
    private static final long MAX_IMAGES = 200L << 20;

    interface Listener { void webFilesChanged(); }

    private final Context c;
    private final File imgDir, webDir;
    private final Listener listener;
    private final Set<String> refreshed = ConcurrentHashMap.newKeySet();

    WebCache(Context c, Listener l) {
        this.c = c.getApplicationContext();
        this.listener = l;
        imgDir = new File(c.getCacheDir(), "crumbs-img");
        webDir = new File(c.getFilesDir(), "crumbs-web");
        imgDir.mkdirs();
        webDir.mkdirs();
    }

    WebResourceResponse intercept(WebResourceRequest req, String base) {
        if (base == null || !"GET".equalsIgnoreCase(req.getMethod())) return null;
        Uri u = req.getUrl();
        String host = u.getHost();
        if (host == null || !host.equalsIgnoreCase(Uri.parse(base).getHost())) return null;
        String path = u.getPath() == null || u.getPath().isEmpty() ? "/" : u.getPath();
        if (path.equals(BOOT)) return response("application/javascript", BOOT_JS.getBytes(StandardCharsets.UTF_8), 200, "no-store");
        if (path.startsWith("/api/")) return null;
        String origin = u.getScheme() + "://" + u.getEncodedAuthority();
        try {
            if ((path.startsWith("/img/") || path.startsWith("/avatar/")) && u.getQueryParameter("v") != null) {
                return image(origin, path + "?" + u.getEncodedQuery());
            }
            if (path.equals("/") || path.equals("/index.html")
                    || path.matches("/[\\w./-]+\\.(js|css|svg|png|ico|webmanifest|woff2?|json)")) {
                return webFile(origin, path.equals("/") ? "/index.html" : path, path);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    // ---- pictures ----

    private WebResourceResponse image(String origin, String pathQuery) throws IOException {
        File f = new File(imgDir, hash(pathQuery));
        if (f.exists()) {
            f.setLastModified(System.currentTimeMillis());
            byte[] b = Files.readAllBytes(f.toPath());
            return response(sniff(b), b, 200, "private, max-age=31536000, immutable");
        }
        Got g = fetch(origin + pathQuery);
        if (g == null) return null;
        if (g.code == 200 && g.body.length > 0) save(f, g.body);
        return response(g.code == 200 ? sniff(g.body) : g.type, g.body, g.code, g.code == 200 ? "private, max-age=31536000, immutable" : "no-store");
    }

    // ---- the web app's files ----

    private WebResourceResponse webFile(String origin, String key, String path) throws IOException {
        File f = new File(webDir, hash(key));
        File t = new File(webDir, hash(key) + ".type");
        if (f.exists() && t.exists()) {
            byte[] b = Files.readAllBytes(f.toPath());
            String type = new String(Files.readAllBytes(t.toPath()), StandardCharsets.UTF_8);
            if (refreshed.add(key)) refreshLater(origin, key, path, f, t, b);
            return response(type, prepare(key, b), 200, "no-store");
        }
        Got g = fetch(origin + path);
        if (g == null || g.code != 200) return null; // let the web view show the real error
        save(f, g.body);
        save(t, g.type.getBytes(StandardCharsets.UTF_8));
        refreshed.add(key);
        return response(g.type, prepare(key, g.body), 200, "no-store");
    }

    private void refreshLater(String origin, String key, String path, File f, File t, byte[] old) {
        new Thread(() -> {
            try {
                Got g = fetch(origin + path);
                if (g == null || g.code != 200 || Arrays.equals(g.body, old)) return;
                save(f, g.body);
                save(t, g.type.getBytes(StandardCharsets.UTF_8));
                if (listener != null) listener.webFilesChanged();
            } catch (Exception ignored) {
            }
        }, "crumbs-web-refresh").start();
    }

    /** Adds the start-up script to the page, before any of Crumbs' own scripts. */
    private static byte[] prepare(String key, byte[] b) {
        if (!key.equals("/index.html")) return b;
        String html = new String(b, StandardCharsets.UTF_8);
        String tag = "<script src=\"" + BOOT + "\"></script>";
        int i = html.indexOf("<script");
        if (i < 0) i = html.indexOf("</head>");
        html = i < 0 ? tag + html : html.substring(0, i) + tag + html.substring(i);
        return html.getBytes(StandardCharsets.UTF_8);
    }

    // ---- plumbing ----

    private static final class Got {
        int code;
        String type;
        byte[] body;
    }

    private Got fetch(String url) {
        try {
            HttpURLConnection con = Net.open(c, url, 15_000);
            try {
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) con.setRequestProperty("Cookie", cookie);
                con.setRequestProperty("Accept", "*/*");
                Got g = new Got();
                g.code = con.getResponseCode();
                if (g.code >= 300 && g.code < 400) return null;
                String type = con.getContentType();
                g.type = type == null ? "application/octet-stream" : type.split(";")[0].trim();
                InputStream in = g.code >= 400 ? con.getErrorStream() : con.getInputStream();
                g.body = in == null ? new byte[0] : Net.readAll(in, 16 << 20);
                return g;
            } finally {
                con.disconnect();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static WebResourceResponse response(String type, byte[] body, int code, String cache) {
        Map<String, String> h = new HashMap<>();
        h.put("Cache-Control", cache);
        String mime = type == null ? "application/octet-stream" : type;
        String enc = mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") || mime.contains("svg") ? "utf-8" : null;
        String reason = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 423 ? "Locked" : code == 401 ? "Unauthorized" : "Error";
        if (code < 200 || (code >= 300 && code < 400) || code > 599) code = 502;
        return new WebResourceResponse(mime, enc, code, reason, h, new ByteArrayInputStream(body));
    }

    private static void save(File f, byte[] b) {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(b);
        } catch (IOException e) {
            return;
        }
        tmp.renameTo(f);
    }

    private static String sniff(byte[] b) {
        if (b.length > 3 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8) return "image/jpeg";
        if (b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P') return "image/png";
        if (b.length > 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "image/gif";
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[8] == 'W' && b[9] == 'E') return "image/webp";
        if (b.length > 0 && (b[0] == '<' || b[0] == ' ')) return "image/svg+xml";
        return "application/octet-stream";
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (byte x : d) out.append(String.format("%02x", x));
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** Keeps the picture cache under 200 MB (oldest-used go first). Run off the UI thread. */
    void trim() {
        File[] files = imgDir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= MAX_IMAGES) return;
        Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : files) {
            if (total <= MAX_IMAGES * 3 / 4) break;
            total -= f.length();
            f.delete();
        }
    }

    static void clear(Context c) {
        for (String d : new String[]{"crumbs-img"}) del(new File(c.getCacheDir(), d));
        del(new File(c.getFilesDir(), "crumbs-web"));
    }

    private static void del(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) del(x);
        f.delete();
    }

    /**
     * Runs first in every Crumbs page (served by the app at BOOT):
     *  - tells the app the page colour, so the status bar matches (light, dark, color themes)
     *  - after you sign in, asks Crumbs for a one-year token, so the app stays signed in
     *  - hands the folder list, tags and saved links to the app (for the share sheet)
     *  - saves exports (blob links) to Downloads
     */
    static final String BOOT_JS = "(function(){if(window.__crumbsApp)return;window.__crumbsApp=1;"
            + "var A=window.CrumbsAndroid;if(!A)return;"
            + "function bg(){try{var c=getComputedStyle(document.documentElement).backgroundColor;"
            + "if((!c||c==='rgba(0, 0, 0, 0)')&&document.body)c=getComputedStyle(document.body).backgroundColor;A.theme(c||'')}catch(e){}}"
            + "var bgT;function bgSoon(){clearTimeout(bgT);bgT=setTimeout(bg,60)}"
            + "document.addEventListener('DOMContentLoaded',function(){bg();var o={attributes:true,attributeFilter:['data-theme','class','style']};"
            + "new MutationObserver(bgSoon).observe(document.documentElement,o);if(document.body)new MutationObserver(bgSoon).observe(document.body,o)});"
            + "try{matchMedia('(prefers-color-scheme: dark)').addEventListener('change',bgSoon)}catch(e){}"
            + "var of=window.fetch;window.fetch=function(u,o){var p=of.apply(this,arguments);try{"
            + "var path=(typeof u==='string'?u:(u&&u.url)||'').replace(location.origin,'').split('?')[0];"
            + "var m=((o&&o.method)||'GET').toUpperCase();"
            + "if(m==='POST'&&(path==='/api/login'||path==='/api/setup'||path==='/api/register')&&o&&typeof o.body==='string'){var b=o.body;"
            + "p.then(function(r){if(r.ok)of('/api/token',{method:'POST',headers:{'Content-Type':'application/json'},body:b})"
            + ".then(function(t){return t.ok?t.json():null}).then(function(j){if(j&&j.token)A.token(j.token)}).catch(function(){})}).catch(function(){})}"
            + "else if(m==='POST'&&path==='/api/logout'){p.then(function(){A.token('')}).catch(function(){})}"
            + "else if(m==='GET'&&path==='/api/bookmarks'){p.then(function(r){if(!r.ok)return;r.clone().json().then(function(d){"
            + "setTimeout(function(){try{A.data(JSON.stringify({folders:d.folders||[],rows:(d.bookmarks||[]).map(function(x){return[x.url,x.folderId,x.tags||[]]})}))}catch(e){}},1200)})}).catch(function(){})}"
            + "}catch(e){}return p};"
            + "var oc=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){"
            + "if(this.download&&this.href.indexOf('blob:')===0){var n=this.download;"
            + "fetch(this.href).then(function(r){return r.blob()}).then(function(b){var f=new FileReader();"
            + "f.onload=function(){var s=String(f.result);A.save(s.substring(s.indexOf(',')+1),n,b.type||'application/octet-stream')};"
            + "f.readAsDataURL(b)});return}return oc.apply(this,arguments)};})();";
}
