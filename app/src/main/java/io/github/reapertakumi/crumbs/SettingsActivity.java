package io.github.reapertakumi.crumbs;

import android.app.Activity;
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
    static final String RELEASES = "https://github.com/reapertakumi/Crumbs-Android/releases/latest";
    static final String SYNC = "io.github.reapertakumi.crumbs.SYNC";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText home, remote;
    private RadioGroup mode;
    private Spinner instantFolder;
    private Switch autoDesc, autoThumb, rememberFolder, cleanLinks;
    private TextView testResult, syncStatus;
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
        fillFolders();

        ((TextView) findViewById(R.id.version)).setText("Crumbs for Android " + Ui.version(this));
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.test).setOnClickListener(v -> test());
        findViewById(R.id.updates).setOnClickListener(v -> open(RELEASES));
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

    /** Tries both addresses and says which answer and whether you're signed in. */
    private void test() {
        save();
        testResult.setText("Testing…");
        new Thread(() -> {
            StringBuilder s = new StringBuilder();
            String[][] list = {{"Home", Prefs.home(this)}, {"Away", Prefs.remote(this)}};
            for (String[] a : list) {
                if (a[1].isEmpty()) continue;
                if (s.length() > 0) s.append('\n');
                s.append(a[0]).append(": ");
                try {
                    Net.Resp r = Net.call(this, a[1], "GET", "/api/state", null, null, 4000);
                    JSONObject st = r.json();
                    if (!st.has("loginRequired")) s.append("answers, but it isn't Crumbs");
                    else if (st.optJSONObject("user") != null && !st.optBoolean("guest"))
                        s.append("✓ signed in as ").append(st.optJSONObject("user").optString("username"));
                    else if (st.optJSONObject("user") != null) s.append("✓ works (login is off)");
                    else s.append("✓ works, sign in in the app");
                } catch (Exception e) {
                    s.append("✗ no answer");
                }
            }
            if (s.length() == 0) s.append("Type an address first.");
            ui.post(() -> testResult.setText(s.toString()));
        }, "crumbs-test").start();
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
