package io.github.reapertakumi.crumbs;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Crumbs itself: the same web app as in the browser, made fast.
 *
 * It opens straight away at the last address that worked (the page comes
 * from the phone's copy), while both addresses are checked in the background.
 * If the phone changes networks, it switches between home and Tailscale.
 */
public class MainActivity extends Activity implements WebCache.Listener {
    private static final int REQ_FILE = 1;

    private View root, offline, updateBar;
    private WebView web;
    private ProgressBar progress;
    private String loaded;               // the address the web view shows
    private ValueCallback<Uri[]> fileCb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebCache cache;
    private boolean probing, resumed, netChanged;
    private long pausedAt, pageAt;
    private ConnectivityManager.NetworkCallback netCb;
    private Updater.Release update;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Prefs.configured(this)) {
            startActivity(new Intent(this, SettingsActivity.class).putExtra("first", true));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);
        root = findViewById(R.id.root);
        offline = findViewById(R.id.offline);
        updateBar = findViewById(R.id.update_bar);
        web = findViewById(R.id.web);
        progress = findViewById(R.id.progress);
        Ui.edgeToEdge(this, root, root, root);

        findViewById(R.id.offline_retry).setOnClickListener(v -> check(true));
        findViewById(R.id.offline_settings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.update_close).setOnClickListener(v -> updateBar.setVisibility(View.GONE));
        findViewById(R.id.update_go).setOnClickListener(v -> installUpdate());

        cache = new WebCache(this, this);
        setupWeb();
        Net.giveCookie(this, false);

        // open right away at the last address that worked; check in the background
        if (state != null && web.restoreState(state) != null) {
            loaded = Prefs.p(this).getString("loaded", Net.lastGood(this));
        } else {
            show(Net.lastGood(this));
        }
        check(false);
        watchNetwork();
        new Thread(() -> cache.trim(), "crumbs-trim").start();
        Updater.schedule(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (web == null) return;
        web.onResume();
        // after a while in the background, or a network change, make sure the address still works
        if (netChanged || (pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt > 90_000)) check(false);
        netChanged = false;
        if (Pending.count(this) > 0) Sync.kick(this);
        askForNotifications();
        Updater.maybeCheck(this, r -> ui.post(() -> offerUpdate(r)));
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        pausedAt = SystemClock.elapsedRealtime();
        if (web != null) web.onPause();
        CookieManager.getInstance().flush();
    }

    private void askForNotifications() {
        if (Build.VERSION.SDK_INT < 33 || Prefs.p(this).getBoolean("askedNotify", false)) return;
        Prefs.p(this).edit().putBoolean("askedNotify", true).apply();
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    // ---- finding the server ----

    private void show(String base) {
        if (base == null || base.isEmpty()) return;
        String path = "/";
        String cur = web.getUrl();
        if (cur != null && loaded != null && cur.startsWith(loaded)) path = cur.substring(loaded.length());
        loaded = base;
        Prefs.p(this).edit().putString("loaded", base).apply();
        Net.giveCookie(this, false);
        web.loadUrl(base + (path.isEmpty() ? "/" : path));
    }

    /** Checks both addresses (in parallel) and switches if the one on screen stopped working. */
    private void check(boolean userAsked) {
        if (probing) return;
        probing = true;
        if (userAsked) progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String base = Net.server(this, true);
            ui.post(() -> {
                probing = false;
                if (isFinishing() || isDestroyed()) return;
                if (base == null) {
                    progress.setVisibility(View.GONE);
                    showOffline();
                    return;
                }
                boolean wasOffline = offline.getVisibility() == View.VISIBLE;
                offline.setVisibility(View.GONE);
                if (!base.equals(loaded)) show(base);
                else if (wasOffline || userAsked) web.reload();
                else progress.setVisibility(View.GONE);
                if (Pending.count(this) > 0) Sync.kick(this);
            });
        }, "crumbs-check").start();
    }

    /** When the phone switches networks (Wi-Fi ↔ mobile), check again. */
    private void watchNetwork() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm == null) return;
        netCb = new ConnectivityManager.NetworkCallback() {
            private boolean first = true;
            @Override public void onAvailable(Network n) {
                if (first) { first = false; return; } // the network we started on
                Net.forget();
                ui.post(() -> { if (resumed) check(false); else netChanged = true; });
            }
            @Override public void onLost(Network n) {
                Net.forget();
                netChanged = true;
            }
        };
        try { cm.registerDefaultNetworkCallback(netCb); } catch (Exception ignored) {}
    }

    private void showOffline() {
        offline.setVisibility(View.VISIBLE);
        StringBuilder s = new StringBuilder();
        String home = Prefs.home(this), remote = Prefs.remote(this);
        if (!home.isEmpty()) s.append("Home: ").append(home).append('\n');
        if (!remote.isEmpty()) s.append("Away: ").append(remote).append('\n');
        s.append(remote.isEmpty()
                ? "Are you on your home Wi-Fi? Add a Tailscale address in Settings to reach it from anywhere."
                : "Are you on your home Wi-Fi, or is Tailscale on?");
        ((TextView) findViewById(R.id.offline_text)).setText(s.toString());
        int n = Pending.count(this);
        TextView q = findViewById(R.id.offline_queue);
        q.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        q.setText(Ui.plural(n, "bookmark is", "bookmarks are") + " saved on this phone and will sync when Crumbs is back.");
        root.setBackgroundColor(getColor(R.color.bg));
        Ui.bars(this, !Ui.night(this));
        if (n > 0) Sync.schedule(this);
    }

    /** The web app's files changed on the server (Crumbs was updated). */
    @Override
    public void webFilesChanged() {
        ui.post(() -> {
            // just opened: reload quietly; otherwise the new version is used next time
            if (web != null && SystemClock.elapsedRealtime() - pageAt < 6000) web.reload();
        });
    }

    // ---- the web view ----

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setOffscreenPreRaster(true);
        s.setUserAgentString(s.getUserAgentString() + " CrumbsAndroid/" + Ui.version(this));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setBackgroundColor(getColor(R.color.bg));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "CrumbsAndroid");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (isCrumbs(u)) {
                    // Crumbs moved us to https (or another port): remember the new address
                    if (req.isRedirect()) loaded = u.getScheme() + "://" + u.getEncodedAuthority();
                    return false;
                }
                openOutside(u);
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                return cache.intercept(req, loaded);
            }

            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                pageAt = SystemClock.elapsedRealtime();
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                progress.setVisibility(View.GONE);
                if (loaded != null && url != null && url.startsWith(loaded)) Net.captureCookie(MainActivity.this, loaded);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    progress.setVisibility(View.GONE);
                    Net.forget();
                    check(false);
                }
            }

            /** The Pi's own (self-signed) HTTPS certificate: ask once, then trust exactly that one. */
            @Override
            public void onReceivedSslError(WebView v, SslErrorHandler h, SslError err) {
                String host = Uri.parse(err.getUrl()).getHost();
                String fp = Tls.fingerprint(err.getCertificate());
                if (host != null && !fp.isEmpty() && fp.equals(Tls.pinned(MainActivity.this, host))) {
                    h.proceed();
                    return;
                }
                if (host == null || !isCrumbs(Uri.parse(err.getUrl())) || fp.isEmpty()) {
                    h.cancel();
                    return;
                }
                trustDialog(host, fp, h::proceed, h::cancel);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }

            /** Links that open in a new tab (target=_blank) go to your browser. */
            @Override
            public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, Message msg) {
                WebView.HitTestResult hit = v.getHitTestResult();
                String direct = hit == null ? null : hit.getExtra();
                if (direct != null && URLUtil.isNetworkUrl(direct)) {
                    openOutside(Uri.parse(direct));
                    return false;
                }
                WebView catcher = new WebView(MainActivity.this);
                catcher.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                        openOutside(r.getUrl());
                        w.destroy();
                        return true;
                    }
                });
                ((WebView.WebViewTransport) msg.obj).setWebView(catcher);
                msg.sendToTarget();
                return true;
            }
        });

        // downloads from the server itself, like backups
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (url.startsWith("blob:") || url.startsWith("data:")) return; // handled by the start-up script
            try {
                String name = URLUtil.guessFileName(url, disposition, mime);
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url))
                        .setMimeType(mime)
                        .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url))
                        .addRequestHeader("User-Agent", agent)
                        .setTitle(name)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                getSystemService(DownloadManager.class).enqueue(r);
                Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Couldn't download: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    void trustDialog(String host, String fp, Runnable yes, Runnable no) {
        new AlertDialog.Builder(this)
                .setTitle("Trust your Pi's certificate?")
                .setMessage(host + " uses its own HTTPS certificate, which phones don't know.\n\n"
                        + "Fingerprint (SHA-256):\n" + fp + "\n\n"
                        + "Trust it if this is your Crumbs. If the certificate ever changes, you'll be asked again.")
                .setPositiveButton("Trust", (d, w) -> { Tls.pin(this, host, fp); yes.run(); })
                .setNegativeButton("Cancel", (d, w) -> no.run())
                .setOnCancelListener(d -> no.run())
                .show();
    }

    /** Any page on your Crumbs machine (any port, http or https). */
    private boolean isCrumbs(Uri u) {
        if (u == null || u.getHost() == null) return false;
        for (String b : new String[]{loaded, Prefs.home(this), Prefs.remote(this)}) {
            if (b == null || b.isEmpty()) continue;
            String h = Uri.parse(b).getHost();
            if (h != null && h.equalsIgnoreCase(u.getHost())) return true;
        }
        return false;
    }

    private void openOutside(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open " + u, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(code, data));
            fileCb = null;
            return;
        }
        super.onActivityResult(req, code, data);
    }

    /** Back closes an open dialog first, then goes back, then leaves the app. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web == null || offline.getVisibility() == View.VISIBLE || loaded == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("document.querySelectorAll('dialog[open]').length", v -> {
            if (v != null && !v.equals("0") && !v.equals("null")) {
                web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE));
                web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE));
            } else if (web.canGoBack()) {
                web.goBack();
            } else {
                moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (netCb != null) {
            try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(netCb); } catch (Exception ignored) {}
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    // ---- updates ----

    private void offerUpdate(Updater.Release r) {
        if (isFinishing() || r == null) return;
        update = r;
        if (Updater.autoInstall(this) && !r.version.equals(Prefs.p(this).getString("updTried", ""))) {
            Prefs.p(this).edit().putString("updTried", r.version).apply();
            installUpdate();
            return;
        }
        ((TextView) findViewById(R.id.update_text)).setText("Crumbs " + r.version + " is ready");
        updateBar.setVisibility(View.VISIBLE);
    }

    private void installUpdate() {
        if (update == null) return;
        if (!Updater.mayInstall(this)) {
            Toast.makeText(this, "Allow Crumbs to install updates, then tap Update again.", Toast.LENGTH_LONG).show();
            updateBar.setVisibility(View.VISIBLE);
            return;
        }
        Button go = findViewById(R.id.update_go);
        TextView t = findViewById(R.id.update_text);
        updateBar.setVisibility(View.VISIBLE);
        go.setEnabled(false);
        t.setText("Downloading " + update.version + "…");
        Updater.install(this, update, new Updater.Progress() {
            @Override public void at(int pct) {
                ui.post(() -> t.setText(pct >= 100 ? "Installing " + update.version + "…"
                        : pct < 0 ? "Downloading…" : "Downloading " + update.version + " · " + pct + "%"));
            }
            @Override public void failed(String why) {
                ui.post(() -> {
                    go.setEnabled(true);
                    t.setText("Update failed: " + why);
                });
            }
        });
    }

    // ---- called from the Crumbs page ----

    private final class Bridge {
        private final Pattern rgb = Pattern.compile("rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)");
        private String lastTheme = "";

        /** The page background changed (light/dark/color theme): match the status and navigation bars. */
        @JavascriptInterface
        public void theme(String css) {
            if (css == null || css.equals(lastTheme)) return;
            lastTheme = css;
            Matcher m = rgb.matcher(css);
            if (!m.find()) return;
            int r = Integer.parseInt(m.group(1)), g = Integer.parseInt(m.group(2)), b = Integer.parseInt(m.group(3));
            ui.post(() -> {
                root.setBackgroundColor(Color.rgb(r, g, b));
                Ui.bars(MainActivity.this, (r * 299 + g * 587 + b * 114) / 1000 > 140);
            });
        }

        /** You signed in (a one-year token) or out (""). */
        @JavascriptInterface
        public void token(String t) {
            Prefs.setSession(MainActivity.this, t == null ? "" : t);
            if (t != null && !t.isEmpty()) {
                ui.post(() -> Net.giveCookie(MainActivity.this, true));
                if (Pending.count(MainActivity.this) > 0) Sync.kick(MainActivity.this);
            }
        }

        /** For the "Android app" section in Crumbs' Settings. */
        @JavascriptInterface
        public String appInfo() {
            return info(null).toString();
        }

        @JavascriptInterface
        public void openSettings() {
            ui.post(() -> startActivity(new Intent(MainActivity.this, SettingsActivity.class)));
        }

        @JavascriptInterface
        public void checkUpdate() {
            new Thread(() -> {
                String err = null;
                Updater.Release r = null;
                try {
                    r = Updater.check(MainActivity.this);
                } catch (Exception e) {
                    err = "couldn't check (" + e.getMessage() + ")";
                }
                final Updater.Release fr = r;
                final String js = "window.__crumbsAppInfo&&__crumbsAppInfo(" + info(err) + ")";
                ui.post(() -> {
                    if (web != null) web.evaluateJavascript(js, null);
                    if (fr != null) offerUpdate(fr);
                });
            }, "crumbs-update-check").start();
        }

        @JavascriptInterface
        public void installUpdate() {
            ui.post(() -> {
                if (update == null) update = Updater.known(MainActivity.this);
                MainActivity.this.installUpdate();
            });
        }

        private org.json.JSONObject info(String error) {
            org.json.JSONObject o = new org.json.JSONObject();
            Updater.Release k = Updater.known(MainActivity.this);
            try {
                o.put("version", Ui.version(MainActivity.this))
                        .put("update", k == null ? "" : k.version)
                        .put("checked", Prefs.p(MainActivity.this).getLong("updChecked", 0) > 0)
                        .put("error", error == null ? "" : error);
            } catch (Exception ignored) {
            }
            return o;
        }

        /** Folders, tags and saved links, for the share sheet. */
        @JavascriptInterface
        public void data(String json) {
            Folders.storeCompact(MainActivity.this, json);
        }

        /** An export made in the page (a blob link): save it to Downloads. */
        @JavascriptInterface
        public void save(String base64, String name, String mime) {
            String file = name == null || name.isEmpty() ? "crumbs-export" : name.replaceAll("[\\\\/:*?\"<>|]", "_");
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, file);
                    v.put(MediaStore.Downloads.MIME_TYPE, mime);
                    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u == null) throw new Exception("no Downloads folder");
                    try (OutputStream o = getContentResolver().openOutputStream(u)) {
                        if (o == null) throw new Exception("can't write");
                        o.write(data);
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                        ui.post(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 3));
                    }
                    if (dir == null) throw new Exception("no Downloads folder");
                    dir.mkdirs();
                    try (FileOutputStream o = new FileOutputStream(new File(dir, file))) { o.write(data); }
                }
                ui.post(() -> Toast.makeText(MainActivity.this, "Saved to Downloads: " + file, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(MainActivity.this, "Couldn't save " + file + ": " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }
    }
}
