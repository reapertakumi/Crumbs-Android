package io.github.reapertakumi.crumbs;

import android.app.Activity;
import android.app.AlertDialog;
import android.webkit.CookieManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The app's own settings: server addresses, how sharing behaves, and the sync queue. */
public class SettingsActivity extends Activity {
    static final String RELEASES = "https://github.com/reapertakumi/Crumbs-Android/releases";
    static final String SYNC = "io.github.reapertakumi.crumbs.SYNC";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText home, remote;
    private RadioGroup mode;
    private Spinner instantFolder;
    private Switch autoDesc, autoThumb, rememberFolder, cleanLinks, updCheck, updInstall;
    private TextView testResult, syncStatus, updResult;
    private LinearLayout queue;
    private Button syncBtn;
    private List<Folders.F> folders = new ArrayList<>();
    private boolean syncing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        View root = findViewById(R.id.root);
        Ui.edgeToEdge(this, root, root, findViewById(R.id.footer));

        home = findViewById(R.id.home);
        remote = findViewById(R.id.remote);
        mode = findViewById(R.id.mode);
        instantFolder = findViewById(R.id.instant_folder);
        autoDesc = findViewById(R.id.auto_desc);
        autoThumb = findViewById(R.id.auto_thumb);
        rememberFolder = findViewById(R.id.remember_folder);
        cleanLinks = findViewById(R.id.clean_links);
        updCheck = findViewById(R.id.upd_check);
        updInstall = findViewById(R.id.upd_install);
        updResult = findViewById(R.id.upd_result);
        testResult = findViewById(R.id.test_result);
        syncStatus = findViewById(R.id.sync_status);
        queue = findViewById(R.id.queue);
        syncBtn = findViewById(R.id.sync);

        boolean first = getIntent().getBooleanExtra("first", false) || !Prefs.configured(this);
        findViewById(R.id.welcome).setVisibility(first ? View.VISIBLE : View.GONE);

        home.setText(Prefs.home(this));
        remote.setText(Prefs.remote(this));
        mode.check(Prefs.instant(this) ? R.id.mode_instant : R.id.mode_editor);
        autoDesc.setChecked(Prefs.autoDesc(this));
        autoThumb.setChecked(Prefs.autoThumb(this));
        rememberFolder.setChecked(Prefs.rememberFolder(this));
        cleanLinks.setChecked(Prefs.cleanLinks(this));
        updCheck.setChecked(Updater.autoCheck(this));
        updInstall.setChecked(Updater.autoInstall(this));
        updInstall.setEnabled(updCheck.isChecked());
        updCheck.setOnCheckedChangeListener((v, on) -> { updInstall.setEnabled(on); save(); Updater.schedule(this); });
        fillFolders();

        ((TextView) findViewById(R.id.version)).setText("Crumbs for Android " + Ui.version(this));
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.test).setOnClickListener(v -> test());
        findViewById(R.id.updates).setOnClickListener(v -> checkUpdate());
        findViewById(R.id.releases).setOnClickListener(v -> open(RELEASES));
        findViewById(R.id.signout).setOnClickListener(v -> signOut());
        syncBtn.setOnClickListener(v -> syncNow());
        findViewById(R.id.done).setOnClickListener(v -> {
            save();
            if (!Prefs.configured(this)) {
                home.setError("Type your Crumbs address");
                home.requestFocus();
                return;
            }
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        });

        showQueue();
        if (SYNC.equals(getIntent().getAction())) syncNow();
    }

    @Override
    protected void onPause() {
        super.onPause();
        save();
    }

    private void save() {
        String h = Prefs.cleanAddress(home.getText().toString());
        String r = Prefs.cleanAddress(remote.getText().toString());
        int fp = instantFolder.getSelectedItemPosition();
        long f = fp <= 0 ? Prefs.LAST_USED : fp == 1 ? Prefs.NONE
                : fp - 2 < folders.size() ? folders.get(fp - 2).id : Prefs.LAST_USED;
        Prefs.p(this).edit()
                .putString("home", h)
                .putString("remote", r)
                .putString("mode", mode.getCheckedRadioButtonId() == R.id.mode_instant ? "instant" : "editor")
                .putLong("instantFolder", f)
                .putBoolean("autoDesc", autoDesc.isChecked())
                .putBoolean("autoThumb", autoThumb.isChecked())
                .putBoolean("rememberFolder", rememberFolder.isChecked())
                .putBoolean("cleanLinks", cleanLinks.isChecked())
                .putBoolean("updCheck", updCheck.isChecked())
                .putBoolean("updInstall", updInstall.isChecked())
                .apply();
    }

    private void fillFolders() {
        folders = Folders.list(this);
        List<String> labels = new ArrayList<>();
        labels.add("The last folder I used");
        labels.add("Uncategorized");
        long cur = Prefs.instantFolder(this);
        int pos = cur == Prefs.NONE ? 1 : 0;
        for (int i = 0; i < folders.size(); i++) {
            labels.add(folders.get(i).label());
            if (folders.get(i).id == cur) pos = i + 2;
        }
        Ui.fill(instantFolder, labels);
        instantFolder.setSelection(pos);
    }

    /** Tries both addresses and says which answer, whether you're signed in, and whether it's locked. */
    private void test() {
        save();
        testResult.setText("Testing…");
        new Thread(() -> {
            StringBuilder s = new StringBuilder();
            Tls.Untrusted ask = null;
            String[][] list = {{"Home", Prefs.home(this)}, {"Away", Prefs.remote(this)}};
            for (String[] a : list) {
                if (a[1].isEmpty()) continue;
                if (s.length() > 0) s.append('\n');
                s.append(a[0]).append(": ");
                try {
                    Net.Resp r = Net.call(this, a[1], "GET", "/api/state", null, null, 4000);
                    JSONObject st = r.json();
                    String via = r.origin.equals(a[1]) ? "" : " (via " + r.origin + ")";
                    if (st.optBoolean("locked")) s.append("🔒 locked: open Crumbs and type the key").append(via);
                    else if (!st.has("loginRequired")) s.append("answers, but it isn't Crumbs");
                    else if (st.optJSONObject("user") != null && !st.optBoolean("guest"))
                        s.append("✓ signed in as ").append(st.optJSONObject("user").optString("username")).append(via);
                    else if (st.optJSONObject("user") != null) s.append("✓ works (login is off)").append(via);
                    else s.append("✓ works, sign in in the app").append(via);
                } catch (Exception e) {
                    Tls.Untrusted u = Tls.untrusted(e);
                    if (u != null) {
                        s.append("certificate not trusted yet");
                        if (ask == null) ask = u;
                    } else {
                        s.append("✗ no answer");
                    }
                }
            }
            if (s.length() == 0) s.append("Type an address first.");
            final Tls.Untrusted fa = ask;
            ui.post(() -> {
                testResult.setText(s.toString());
                if (fa != null) {
                    new AlertDialog.Builder(this)
                            .setTitle("Trust your Pi's certificate?")
                            .setMessage(fa.host + " uses its own HTTPS certificate, which phones don't know.\n\n"
                                    + "Fingerprint (SHA-256):\n" + fa.fingerprint + "\n\n"
                                    + "Trust it if this is your Crumbs. If it ever changes, you'll be asked again.")
                            .setPositiveButton("Trust", (d, w) -> { Tls.pin(this, fa.host, fa.fingerprint); Net.forget(); test(); })
                            .setNegativeButton("Cancel", null)
                            .show();
                }
            });
        }, "crumbs-test").start();
    }

    private void checkUpdate() {
        updResult.setText("Checking…");
        new Thread(() -> {
            String msg;
            Updater.Release r = null;
            try {
                r = Updater.check(this);
                msg = r == null ? "You have the latest version." : "Crumbs " + r.version + " is ready.";
            } catch (Exception e) {
                msg = "Couldn't check: " + e.getMessage();
            }
            final String fm = msg;
            final Updater.Release fr = r;
            ui.post(() -> {
                updResult.setText(fm);
                if (fr == null) return;
                new AlertDialog.Builder(this)
                        .setTitle("Crumbs " + fr.version)
                        .setMessage(fr.notes.isEmpty() ? "A new version is ready." : fr.notes)
                        .setPositiveButton("Install", (d, w) -> {
                            if (!Updater.mayInstall(this)) {
                                Toast.makeText(this, "Allow Crumbs to install updates, then tap Check now again.", Toast.LENGTH_LONG).show();
                                return;
                            }
                            updResult.setText("Downloading…");
                            Updater.install(this, fr, new Updater.Progress() {
                                @Override public void at(int pct) {
                                    ui.post(() -> updResult.setText(pct >= 100 ? "Installing…" : pct < 0 ? "Downloading…" : "Downloading · " + pct + "%"));
                                }
                                @Override public void failed(String why) {
                                    ui.post(() -> updResult.setText("Update failed: " + why));
                                }
                            });
                        })
                        .setNegativeButton("Later", null)
                        .show();
            });
        }, "crumbs-update-now").start();
    }

    /** Forgets the sign-in, cookies and cached pages on this phone (bookmarks waiting to sync stay). */
    private void signOut() {
        new AlertDialog.Builder(this)
                .setTitle("Sign out on this phone?")
                .setMessage("The app forgets your sign-in and its cached pages. Bookmarks still waiting to sync stay on the phone.")
                .setPositiveButton("Sign out", (d, w) -> {
                    String token = Prefs.session(this);
                    String base = Net.lastGood(this);
                    CookieManager.getInstance().removeAllCookies(null);
                    CookieManager.getInstance().flush();
                    new Thread(() -> {
                        // end the session on the server too, if it can be reached
                        if (!token.isEmpty() && !base.isEmpty()) {
                            try {
                                Net.call(this, base, "POST", "/api/logout", new byte[0], "application/json", 4000);
                            } catch (Exception ignored) {
                            }
                        }
                        Prefs.setSession(this, "");
                        WebCache.clear(this);
                    }, "crumbs-signout").start();
                    Toast.makeText(this, "Signed out", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void syncNow() {
        if (syncing) return;
        save();
        syncing = true;
        syncBtn.setEnabled(false);
        syncBtn.setText("Syncing…");
        new Thread(() -> {
            Sync.Result r = Sync.run(this, true);
            if (r.left > 0) Sync.schedule(this);
            ui.post(() -> {
                syncing = false;
                syncBtn.setEnabled(true);
                syncBtn.setText("Sync now");
                Toast.makeText(this, r.summary(), Toast.LENGTH_LONG).show();
                fillFolders();
                showQueue();
            });
        }, "crumbs-sync-now").start();
    }

    private void showQueue() {
        List<Pending.Item> items = Pending.all(this);
        long last = Prefs.lastSync(this);
        String user = Prefs.user(this);
        StringBuilder s = new StringBuilder();
        s.append(items.isEmpty() ? "Nothing waiting. Everything is on your Pi."
                : Ui.plural(items.size(), "bookmark is", "bookmarks are") + " saved on this phone, waiting for Crumbs:");
        if (last > 0) {
            s.append("\nLast sync ").append(DateUtils.getRelativeTimeSpanString(last));
            if (!user.isEmpty()) s.append(" as ").append(user);
            s.append('.');
        }
        syncStatus.setText(s.toString());

        queue.removeAllViews();
        float dp = getResources().getDisplayMetrics().density;
        for (Pending.Item it : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.card);
            row.setPadding((int) (14 * dp), (int) (10 * dp), (int) (6 * dp), (int) (10 * dp));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = (int) (8 * dp);
            row.setLayoutParams(lp);

            TextView t = new TextView(this);
            String sub = it.error.isEmpty() ? it.url : "⚠ " + it.error;
            t.setText(it.title() + "\n" + sub);
            t.setTextColor(getColor(R.color.fg));
            t.setTextSize(14);
            t.setMaxLines(3);
            t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(t);

            Button del = new Button(this, null, 0, R.style.Crumbs_Button);
            del.setText("Remove");
            del.setTextSize(13);
            del.setOnClickListener(v -> {
                Pending.remove(this, it.id);
                showQueue();
            });
            row.addView(del);
            queue.addView(row);
        }
        syncBtn.setVisibility(Prefs.configured(this) ? View.VISIBLE : View.GONE);
    }

    private void open(String u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
        } catch (Exception ignored) {
        }
    }
}
