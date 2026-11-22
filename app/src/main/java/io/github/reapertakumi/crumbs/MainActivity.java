package io.github.reapertakumi.crumbs;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Crumbs itself: the same web app you use in the browser, in a full-screen web view. */
public class MainActivity extends Activity {
    private static final int REQ_FILE = 1;

    private View root, offline;
    private WebView web;
    private ProgressBar progress;
    private String loaded;               // the address the web view shows
    private ValueCallback<Uri[]> fileCb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean connecting;

    /** Runs in every Crumbs page: reports the page colour and saves blob downloads (exports). */
    private static final String PAGE_JS = "(function(){if(window.__crumbsApp)return;window.__crumbsApp=1;"
            + "function bg(){try{var c=getComputedStyle(document.documentElement).backgroundColor;"
            + "if(!c||c==='rgba(0, 0, 0, 0)')c=getComputedStyle(document.body).backgroundColor;CrumbsAndroid.theme(c)}catch(e){}}"
            + "bg();new MutationObserver(bg).observe(document.documentElement,{attributes:true});"
            + "try{matchMedia('(prefers-color-scheme: dark)').addEventListener('change',bg)}catch(e){}"
            + "var oc=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){"
            + "if(this.download&&this.href.indexOf('blob:')===0){var n=this.download;"
            + "fetch(this.href).then(function(r){return r.blob()}).then(function(b){var f=new FileReader();"
            + "f.onload=function(){var s=String(f.result);CrumbsAndroid.save(s.substring(s.indexOf(',')+1),n,b.type||'application/octet-stream')};"
            + "f.readAsDataURL(b)});return}return oc.apply(this,arguments)};})();";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        root = findViewById(R.id.root);
        offline = findViewById(R.id.offline);
        web = findViewById(R.id.web);
        progress = findViewById(R.id.progress);
        Ui.edgeToEdge(this, root, root, root);

        findViewById(R.id.offline_retry).setOnClickListener(v -> connect(true));
        findViewById(R.id.offline_settings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        setupWeb();
        if (state != null) web.restoreState(state);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Prefs.configured(this)) {
            startActivity(new Intent(this, SettingsActivity.class).putExtra("first", true));
            finish();
            return;
        }
        askForNotifications();
        connect(false);
    }

    private void askForNotifications() {
        if (Build.VERSION.SDK_INT < 33 || Prefs.p(this).getBoolean("askedNotify", false)) return;
        Prefs.p(this).edit().putBoolean("askedNotify", true).apply();
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    /** Finds an address that answers and shows it, or the "can't reach" screen. */
    private void connect(boolean userAsked) {
        if (connecting) return;
        connecting = true;
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String base = Net.server(this, true);
            ui.post(() -> {
                connecting = false;
                if (isFinishing()) return;
                if (base == null) {
                    progress.setVisibility(View.GONE);
                    showOffline();
                    return;
                }
                boolean wasOffline = offline.getVisibility() == View.VISIBLE;
                offline.setVisibility(View.GONE);
                if (!base.equals(loaded) || wasOffline || userAsked || web.getUrl() == null) {
                    Net.giveCookie(this, base);
                    String path = "/";
                    String cur = web.getUrl();
                    if (cur != null && loaded != null && cur.startsWith(loaded)) path = cur.substring(loaded.length());
                    loaded = base;
                    web.loadUrl(base + (path.isEmpty() ? "/" : path));
                } else {
                    progress.setVisibility(View.GONE);
                }
                Sync.kick(this);
            });
        }, "crumbs-connect").start();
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

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setUserAgentString(s.getUserAgentString() + " CrumbsAndroid/" + Ui.version(this));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setBackgroundColor(getColor(R.color.bg));
        web.addJavascriptInterface(new Bridge(), "CrumbsAndroid");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (isCrumbs(u)) return false;
                openOutside(u);
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                progress.setVisibility(View.GONE);
                if (loaded != null && url != null && url.startsWith(loaded)) {
                    Net.captureCookie(MainActivity.this, loaded);
                    v.evaluateJavascript(PAGE_JS, null);
                }
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    progress.setVisibility(View.GONE);
                    showOffline();
                }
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

            @Override
            public void onProgressChanged(WebView v, int p) {
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
            }
        });

        // downloads from the server itself, like backups
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (url.startsWith("blob:") || url.startsWith("data:")) return; // handled by PAGE_JS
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

    private boolean isCrumbs(Uri u) {
        if (u == null || loaded == null) return false;
        Uri b = Uri.parse(loaded);
        return u.getHost() != null && u.getHost().equalsIgnoreCase(b.getHost()) && u.getPort() == b.getPort();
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
        if (offline.getVisibility() == View.VISIBLE || loaded == null) {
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
        web.destroy();
        super.onDestroy();
    }

    /** Called from the Crumbs page. */
    private final class Bridge {
        private final Pattern rgb = Pattern.compile("rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)");

        /** The page background changed (light/dark theme): match the status and navigation bars. */
        @JavascriptInterface
        public void theme(String css) {
            Matcher m = rgb.matcher(css == null ? "" : css);
            if (!m.find()) return;
            int r = Integer.parseInt(m.group(1)), g = Integer.parseInt(m.group(2)), b = Integer.parseInt(m.group(3));
            ui.post(() -> {
                root.setBackgroundColor(Color.rgb(r, g, b));
                Ui.bars(MainActivity.this, (r * 299 + g * 587 + b * 114) / 1000 > 140);
            });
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
