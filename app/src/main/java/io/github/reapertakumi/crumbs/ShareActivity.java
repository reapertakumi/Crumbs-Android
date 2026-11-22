package io.github.reapertakumi.crumbs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MultiAutoCompleteTextView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Share → Crumbs. Either saves straight away or shows a small editor,
 * depending on Settings. Either way the bookmark is stored on the phone
 * first and synced to the server (now, or as soon as it can be reached).
 */
public class ShareActivity extends Activity {
    private static final int REQ_PHOTO = 1;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private String sharedUrl, sharedTitle;
    private EditText name, url, desc;
    private MultiAutoCompleteTextView tags;
    private Spinner folder;
    private ImageView thumb, favicon;
    private TextView thumbEmpty, thumbCount, status;
    private ProgressBar thumbBusy;
    private Button thumbPrev, thumbNext, thumbFind, descFill;
    private View sheet;

    private List<Folders.F> folders = new ArrayList<>();
    private String base;                     // reachable server, or null when offline
    private JSONObject meta;                 // what the server found on the page
    private boolean metaLoading;
    private final List<String> candidates = new ArrayList<>();
    private int candIndex = -1;
    private byte[] thumbBytes;               // the picture that will be saved
    private boolean thumbChosenByUser;       // a photo, or the user cleared it
    private String iconUrl;
    private boolean closing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent in = getIntent();
        String text;
        if (Intent.ACTION_PROCESS_TEXT.equals(in.getAction())) {
            CharSequence t = in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
            text = t == null ? "" : t.toString();
        } else {
            text = in.getStringExtra(Intent.EXTRA_TEXT);
        }
        String subject = in.getStringExtra(Intent.EXTRA_SUBJECT);
        if (subject == null) subject = in.getStringExtra(Intent.EXTRA_TITLE);

        sharedUrl = Links.find(text);
        if (sharedUrl == null) sharedUrl = Links.find(subject);
        if (sharedUrl == null) {
            Toast.makeText(this, "There's no link in what you shared.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (Prefs.cleanLinks(this)) sharedUrl = Links.clean(sharedUrl);
        sharedTitle = subject != null && !subject.trim().isEmpty() && !Links.isHttp(subject.trim())
                ? subject.trim() : Links.titleFrom(text, sharedUrl);

        if (!Prefs.configured(this)) {
            Toast.makeText(this, "Set up Crumbs first: type your server address.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, SettingsActivity.class).putExtra("first", true));
            finish();
            return;
        }
        if (Prefs.instant(this)) {
            saveInstantly();
            return;
        }
        buildEditor();
    }

    // ---- instant save ----

    private void saveInstantly() {
        Pending.Item it = new Pending.Item();
        it.url = sharedUrl;
        it.name = sharedTitle;
        it.fillName = true;
        it.fillDesc = Prefs.autoDesc(this);
        it.thumb = Prefs.autoThumb(this) ? Pending.AUTO : "";
        it.folder = Prefs.instantTarget(this);
        Pending.add(this, it);
        String where = Folders.name(this, it.folder);
        Toast.makeText(this, where == null ? "Saved to Crumbs" : "Saved to Crumbs · " + where, Toast.LENGTH_SHORT).show();
        Sync.kick(this);
        finish();
    }

    // ---- editor ----

    private void buildEditor() {
        setContentView(R.layout.activity_share);
        View scrim = findViewById(R.id.scrim);
        sheet = findViewById(R.id.sheet);
        Ui.edgeToEdge(this, scrim, scrim, findViewById(R.id.footer));
        Ui.bars(this, false);

        name = findViewById(R.id.name);
        url = findViewById(R.id.url);
        tags = findViewById(R.id.tags);
        desc = findViewById(R.id.desc);
        folder = findViewById(R.id.folder);
        thumb = findViewById(R.id.thumb);
        favicon = findViewById(R.id.favicon);
        thumbEmpty = findViewById(R.id.thumb_empty);
        thumbCount = findViewById(R.id.thumb_count);
        thumbBusy = findViewById(R.id.thumb_busy);
        thumbPrev = findViewById(R.id.thumb_prev);
        thumbNext = findViewById(R.id.thumb_next);
        thumbFind = findViewById(R.id.thumb_find);
        descFill = findViewById(R.id.desc_fill);
        status = findViewById(R.id.status);

        // 16:9 thumbnail box
        FrameLayout box = findViewById(R.id.thumb_box);
        box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int want = (r - l) * 9 / 16;
            if (v.getHeight() != want) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                lp.height = want;
                v.post(() -> v.setLayoutParams(lp));
            }
        });
        box.setClipToOutline(true);

        name.setText(sharedTitle);
        url.setText(sharedUrl);
        fillFolders(Prefs.rememberFolder(this) ? Prefs.lastFolder(this) : Prefs.NONE);
        setupTags();
        descFill.setVisibility(Prefs.autoDesc(this) ? View.GONE : View.VISIBLE);
        showThumb();

        scrim.setOnClickListener(v -> close());
        findViewById(R.id.cancel).setOnClickListener(v -> close());
        findViewById(R.id.save).setOnClickListener(v -> save());
        findViewById(R.id.gear).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.folder_add).setOnClickListener(v -> addFolder());
        thumbPrev.setOnClickListener(v -> step(-1));
        thumbNext.setOnClickListener(v -> step(1));
        thumbFind.setOnClickListener(v -> {
            if (meta != null) step(1);
            else loadMeta(true);
        });
        findViewById(R.id.thumb_pick).setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(pick, "Thumbnail"), REQ_PHOTO);
        });
        findViewById(R.id.thumb_clear).setOnClickListener(v -> {
            thumbBytes = null;
            thumbChosenByUser = true;
            candIndex = -1;
            showThumb();
        });
        descFill.setOnClickListener(v -> {
            if (meta != null) fillDescription(true);
            else loadMeta(true);
        });

        String saved = Folders.savedIn(this, sharedUrl);
        if (saved != null) setStatus("Already saved in " + saved + ".");

        // slide the sheet up
        sheet.setTranslationY(2000);
        sheet.post(() -> sheet.animate().translationY(0).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2f)).start());

        loadMeta(false);
    }

    private void fillFolders(long select) {
        folders = Folders.list(this);
        List<String> labels = new ArrayList<>();
        labels.add("Uncategorized");
        int pos = 0;
        for (int i = 0; i < folders.size(); i++) {
            labels.add(folders.get(i).label());
            if (folders.get(i).id == select) pos = i + 1;
        }
        Ui.fill(folder, labels);
        folder.setSelection(pos);
    }

    private long selectedFolder() {
        int p = folder.getSelectedItemPosition();
        return p <= 0 || p > folders.size() ? Prefs.NONE : folders.get(p - 1).id;
    }

    private void setStatus(String s) {
        status.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        status.setText(s);
    }

    /**
     * Asks the server what's on the page (title, description, pictures). The
     * folder list comes from the phone's copy; it is only downloaded again
     * when that copy is old, and in parallel.
     */
    private void loadMeta(boolean userAsked) {
        if (metaLoading) return;
        metaLoading = true;
        thumbBusy.setVisibility(View.VISIBLE);
        final String link = sharedUrl;
        new Thread(() -> {
            String b = Net.server(this, false);
            String problem = null;
            JSONObject m = null;
            if (b != null) {
                if (Folders.age(this) > 10 * 60_000L) refreshFolders(b);
                try {
                    Net.Resp r = Net.call(this, b, "GET", "/api/meta?url=" + Net.enc(link), null, null, 25_000);
                    if (r.ok()) m = r.json();
                    else if (r.locked()) problem = "locked";
                    else if (r.code == 401) problem = "signin";
                } catch (Exception e) {
                    Tls.Untrusted u = Tls.untrusted(e);
                    problem = u != null ? "cert" : "offline";
                }
            }
            final String fb = b, fp = problem;
            final JSONObject fm = m;
            ui.post(() -> {
                metaLoading = false;
                if (closing) return;
                thumbBusy.setVisibility(View.GONE);
                if (fb == null || "offline".equals(fp)) {
                    setStatus("Crumbs can't be reached right now. This is saved on your phone and syncs later.");
                } else if ("locked".equals(fp)) {
                    setStatus("🔒 Crumbs is locked. Saving still works: open the app and type the key to sync.");
                } else if ("signin".equals(fp)) {
                    setStatus("You're signed out of Crumbs. Saving still works: open the app and sign in to sync.");
                } else if ("cert".equals(fp)) {
                    setStatus("Your Pi's HTTPS certificate isn't trusted yet. Open Settings → Test connection.");
                }
                if (fp != null || fb == null) {
                    base = null;
                    showThumb();
                    return;
                }
                base = fb;
                meta = fm == null ? new JSONObject() : fm;
                String title = meta.optString("title");
                String cur = name.getText().toString().trim();
                if (!title.isEmpty() && (cur.isEmpty() || cur.equals(sharedUrl))) name.setText(title);
                if (Prefs.autoDesc(this) || userAsked) fillDescription(userAsked);
                candidates.clear();
                for (String s : Sync.strings(meta.optJSONArray("images"))) if (Links.isHttp(s)) candidates.add(s);
                loadIcon(Sync.strings(meta.optJSONArray("icons")));
                if (!thumbChosenByUser && (Prefs.autoThumb(this) || userAsked)) step(1);
                else showThumb();
                if (userAsked && candidates.isEmpty()) Toast.makeText(this, "No preview found on that page.", Toast.LENGTH_SHORT).show();
            });
        }, "crumbs-meta").start();
    }

    /** Downloads the folder list again (in its own thread) and updates the picker. */
    private void refreshFolders(String b) {
        new Thread(() -> {
            try {
                Net.Resp r = Net.get(this, b, "/api/bookmarks");
                if (!r.ok()) return;
                Folders.store(this, r.json());
                ui.post(() -> {
                    if (closing) return;
                    fillFolders(selectedFolder());
                    setupTags();
                    String saved = Folders.savedIn(this, sharedUrl);
                    if (saved != null) setStatus("Already saved in " + saved + ".");
                });
            } catch (Exception ignored) {
            }
        }, "crumbs-folders").start();
    }

    /** Autocomplete from your tags, and the most used ones as chips to tap. */
    private void setupTags() {
        List<String> all = Folders.tags(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, R.layout.spinner_drop, all);
        tags.setAdapter(ad);
        tags.setTokenizer(new MultiAutoCompleteTextView.CommaTokenizer());
        LinearLayout row = findViewById(R.id.tag_chips);
        row.removeAllViews();
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < Math.min(12, all.size()); i++) {
            String t = all.get(i);
            TextView chip = new TextView(this);
            chip.setText("#" + t);
            chip.setTextSize(13);
            chip.setTextColor(getColorStateList(R.color.chip_text));
            chip.setBackgroundResource(R.drawable.chip);
            chip.setPadding((int) (12 * dp), (int) (6 * dp), (int) (12 * dp), (int) (6 * dp));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = (int) (6 * dp);
            chip.setLayoutParams(lp);
            chip.setSelected(currentTags().contains(t));
            chip.setOnClickListener(v -> {
                List<String> cur = currentTags();
                if (cur.contains(t)) cur.remove(t); else cur.add(t);
                tags.setText(cur.isEmpty() ? "" : String.join(", ", cur) + ", ");
                tags.setSelection(tags.getText().length());
                v.setSelected(cur.contains(t));
            });
            row.addView(chip);
        }
        findViewById(R.id.tag_row).setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private List<String> currentTags() {
        List<String> out = new ArrayList<>();
        for (String t : tags.getText().toString().split(",")) {
            t = t.trim().replaceFirst("^#", "").toLowerCase(java.util.Locale.ROOT);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    private void fillDescription(boolean force) {
        String d = meta == null ? "" : meta.optString("description");
        if (d.isEmpty()) {
            if (force) Toast.makeText(this, "That page has no description.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (force || desc.getText().toString().trim().isEmpty()) desc.setText(d);
    }

    /** Shows the next (or previous) picture from the page that can be used. */
    private void step(int dir) {
        if (candidates.isEmpty() || base == null) {
            showThumb();
            return;
        }
        int start = candIndex < 0 ? (dir > 0 ? 0 : candidates.size() - 1)
                : (candIndex + dir + candidates.size()) % candidates.size();
        thumbBusy.setVisibility(View.VISIBLE);
        final String b = base;
        new Thread(() -> {
            int idx = start;
            byte[] got = null;
            for (int n = 0; n < candidates.size(); n++) {
                try {
                    byte[] raw = Sync.fetch(this, b, candidates.get(idx));
                    got = raw == null ? null : Images.thumb(raw);
                } catch (Exception ignored) {
                }
                if (got != null) break;
                idx = (idx + dir + candidates.size()) % candidates.size();
            }
            final int fi = idx;
            final byte[] fg = got;
            ui.post(() -> {
                if (closing) return;
                thumbBusy.setVisibility(View.GONE);
                if (fg != null) {
                    candIndex = fi;
                    thumbBytes = fg;
                    thumbChosenByUser = false;
                } else if (candIndex < 0) {
                    candidates.clear();
                }
                showThumb();
            });
        }, "crumbs-thumb").start();
    }

    private void loadIcon(List<String> icons) {
        final String b = base;
        new Thread(() -> {
            for (String u : icons) {
                if (!Links.isHttp(u)) continue;
                try {
                    byte[] raw = Sync.fetch(this, b, u);
                    byte[] ic = raw == null ? null : Images.icon(raw);
                    if (ic != null) {
                        ui.post(() -> {
                            iconUrl = u;
                            favicon.setImageBitmap(Images.show(ic));
                            favicon.setVisibility(View.VISIBLE);
                        });
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        }, "crumbs-icon").start();
    }

    private void showThumb() {
        thumb.setImageBitmap(thumbBytes == null ? null : Images.show(thumbBytes));
        thumbEmpty.setVisibility(thumbBytes == null ? View.VISIBLE : View.GONE);
        boolean many = candidates.size() > 1 && base != null;
        thumbPrev.setVisibility(many ? View.VISIBLE : View.GONE);
        thumbNext.setVisibility(many ? View.VISIBLE : View.GONE);
        thumbCount.setVisibility(many && candIndex >= 0 ? View.VISIBLE : View.GONE);
        thumbCount.setText((candIndex + 1) + " / " + candidates.size());
        // "Find preview": nothing shown yet, the server is reachable, and the page may have pictures
        boolean canFind = thumbBytes == null && base != null && !metaLoading && (meta == null || !candidates.isEmpty());
        thumbFind.setVisibility(canFind ? View.VISIBLE : View.GONE);
        if (thumbBytes == null) {
            if (metaLoading) thumbEmpty.setText("Looking for a preview…");
            else if (base == null && Prefs.autoThumb(this) && !thumbChosenByUser) thumbEmpty.setText("A preview is picked when it syncs");
            else thumbEmpty.setText("No thumbnail");
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req != REQ_PHOTO || code != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        thumbBusy.setVisibility(View.VISIBLE);
        new Thread(() -> {
            byte[] out = null;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                if (in != null) out = Images.photo(Net.readAll(in, 30 << 20));
            } catch (Exception ignored) {
            }
            final byte[] fo = out;
            ui.post(() -> {
                thumbBusy.setVisibility(View.GONE);
                if (fo == null) {
                    Toast.makeText(this, "That picture can't be used.", Toast.LENGTH_SHORT).show();
                    return;
                }
                thumbBytes = fo;
                thumbChosenByUser = true;
                candIndex = -1;
                showThumb();
            });
        }, "crumbs-photo").start();
    }

    private void addFolder() {
        if (base == null) {
            Toast.makeText(this, "Connect to Crumbs to add a folder.", Toast.LENGTH_SHORT).show();
            return;
        }
        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        in.setHint("Folder name");
        FrameLayout wrap = new FrameLayout(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(in);
        long parent = selectedFolder();
        String parentName = Folders.name(this, parent);
        new AlertDialog.Builder(this)
                .setTitle(parent == Prefs.NONE ? "New folder" : "New folder in " + parentName)
                .setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Add", (d, w) -> {
                    String n = in.getText().toString().trim();
                    if (n.isEmpty()) return;
                    final String b = base;
                    new Thread(() -> {
                        String err;
                        try {
                            JSONObject body = new JSONObject().put("name", n)
                                    .put("parentId", parent == Prefs.NONE ? JSONObject.NULL : parent);
                            Net.Resp r = Net.postJson(this, b, "/api/folders", body);
                            if (r.ok()) {
                                JSONObject f = r.json();
                                Folders.addOne(this, f);
                                ui.post(() -> fillFolders(f.optLong("id")));
                                return;
                            }
                            err = r.error();
                        } catch (Exception e) {
                            err = "Crumbs can't be reached.";
                        }
                        final String fe = err;
                        ui.post(() -> Toast.makeText(this, fe, Toast.LENGTH_LONG).show());
                    }).start();
                })
                .show();
        in.requestFocus();
    }

    private void save() {
        String link = url.getText().toString().trim();
        if (!Links.isHttp(link)) {
            String found = Links.find(link);
            if (found == null) {
                url.setError("Type a web address (https://…)");
                return;
            }
            link = found;
        }
        Pending.Item it = new Pending.Item();
        it.url = link;
        it.name = name.getText().toString().trim();
        it.desc = desc.getText().toString().trim();
        it.folder = selectedFolder();
        it.tags = currentTags();
        boolean metaKnown = meta != null && link.equals(sharedUrl);
        it.fillName = !metaKnown;
        it.fillDesc = !metaKnown && Prefs.autoDesc(this);
        if (thumbBytes != null) {
            try (FileOutputStream o = new FileOutputStream(Pending.picture(this, it.id))) {
                o.write(thumbBytes);
                it.thumb = "file";
            } catch (Exception e) {
                it.thumb = Pending.AUTO;
            }
        } else if (thumbChosenByUser || metaKnown) {
            it.thumb = "";
        } else {
            it.thumb = Prefs.autoThumb(this) ? Pending.AUTO : "";
        }
        it.icon = metaKnown && iconUrl != null ? iconUrl : Pending.AUTO;
        Pending.add(this, it);
        Prefs.p(this).edit().putLong("lastFolder", it.folder).apply();
        Sync.kick(this);
        Toast.makeText(this, base != null ? "Saved to Crumbs" : "Saved on your phone. It syncs when Crumbs is back.",
                Toast.LENGTH_SHORT).show();
        close();
    }

    private void close() {
        if (closing) return;
        closing = true;
        if (sheet == null) {
            finish();
            return;
        }
        sheet.animate().translationY(sheet.getHeight() + 200).setDuration(180)
                .withEndAction(() -> {
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        close();
    }
}
